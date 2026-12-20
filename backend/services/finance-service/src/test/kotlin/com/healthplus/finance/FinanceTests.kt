package com.healthplus.finance

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.common.error.ApiException
import com.healthplus.finance.domain.BillRepository
import com.healthplus.finance.domain.DepositRepository
import com.healthplus.finance.domain.OutboxRepository
import com.healthplus.finance.domain.WalletMoveRepository
import com.healthplus.finance.domain.WalletRepository
import com.healthplus.finance.shop.ShopClient
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.ArgumentMatchers.isNull
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.request
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FinanceTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var wallets: WalletRepository
    @Autowired lateinit var bills: BillRepository
    @Autowired lateinit var deposits: DepositRepository
    @Autowired lateinit var moves: WalletMoveRepository
    @Autowired lateinit var outbox: OutboxRepository
    @MockBean lateinit var shop: ShopClient
    @MockBean lateinit var promotion: com.healthplus.finance.shop.PromotionClient

    private val owner = 7L
    private val shopId = 70L

    @BeforeEach
    fun setUp() {
        listOf(outbox, moves, deposits, bills, wallets).forEach { it.deleteAll() }
    }

    /** A call as the gateway forwards it; for /api/shop, with the shop it resolved ([acting], [shopStatus]). */
    private fun call(
        method: HttpMethod, url: String, user: Long? = owner, roles: String = "USER", body: Any? = null,
        acting: Long? = if (url.startsWith("/api/shop")) shopId else null, shopStatus: String = "ACTIVE", maintenance: Boolean = false,
    ): ResultActionsDsl =
        mvc.request(method, url) {
            user?.let { header("X-User-Id", it) }
            header("X-User-Roles", roles)
            acting?.let {
                header("X-Acting-Shop-Id", it)
                header("X-Acting-Shop-Status", shopStatus)
                header("X-Maintenance", maintenance.toString())
            }
            body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
        }

    private fun internal(method: HttpMethod, url: String, body: Any? = null) = call(method, url, null, "", body)

    private fun ResultActionsDsl.data(): JsonNode = json.readTree(andReturn().response.contentAsString).let { it["data"] ?: it }

    private fun issue(amount: String, sourceId: Long, kind: String = "LOWEST_SERVICE", source: String = "LOWEST"): String =
        internal(HttpMethod.POST, "/internal/bills", mapOf("shopId" to shopId, "kind" to kind, "amount" to amount, "sourceType" to source, "sourceId" to sourceId))
            .andExpect { status { isOk() } }.data()["number"].asText()

    @Test
    fun `wallet, bills and deposits`() {
        val bill = issue("18.00", 1)
        // Issuing again for the same paid service returns the same bill.
        assertEquals(bill, issue("18.00", 1))
        call(HttpMethod.GET, "/api/shop/bills?status=WAITING_PAYMENT").andExpect {
            jsonPath("$.data.page.items.length()") { value(1) }
            jsonPath("$.data.counts.ALL") { value(1) }
            jsonPath("$.data.counts.WAITING_PAYMENT") { value(1) }
        }
        call(HttpMethod.POST, "/api/shop/bills/$bill/actions/pay", body = mapOf("method" to "SHOP_WALLET"))
            .andExpect { status { isConflict() }; jsonPath("$.error.code") { value("INSUFFICIENT_BALANCE") } }
        // Deposit: Alipay takes RMB only; the balance changes once the platform completes it.
        call(HttpMethod.POST, "/api/shop/deposits", body = mapOf("amount" to "100.00", "currency" to "USD", "method" to "ALIPAY")).andExpect { status { isBadRequest() } }
        val dep = call(HttpMethod.POST, "/api/shop/deposits", body = mapOf("amount" to "100.00", "currency" to "RMB", "method" to "ALIPAY")).data()["id"].asLong()
        call(HttpMethod.GET, "/api/shop/wallet").andExpect { jsonPath("$.data.rmb") { value(0.0) } }
        call(HttpMethod.PUT, "/api/admin/deposits/$dep/decision", 1, "OPERATOR", mapOf("decision" to "APPROVED")).andExpect { status { isForbidden() } }
        call(HttpMethod.PUT, "/api/admin/deposits/$dep/decision", 1, "ADMIN", mapOf("decision" to null)).andExpect { status { isBadRequest() } }
        call(HttpMethod.PUT, "/api/admin/deposits/$dep/decision", 1, "ADMIN", mapOf("decision" to "APPROVED")).andExpect { jsonPath("$.data.status") { value("COMPLETED") } }
        call(HttpMethod.GET, "/api/shop/wallet").andExpect { jsonPath("$.data.rmb") { value(100.0) } }
        call(HttpMethod.POST, "/api/shop/bills/$bill/actions/pay", body = mapOf("method" to "SHOP_WALLET")).andExpect { jsonPath("$.data.status") { value("COMPLETED") } }
        call(HttpMethod.GET, "/api/shop/wallet").andExpect { jsonPath("$.data.rmb") { value(82.0) } }
        call(HttpMethod.POST, "/api/shop/bills/$bill/actions/pay", body = mapOf("method" to "ALIPAY")).andExpect { status { isConflict() } }
        call(HttpMethod.GET, "/api/shop/deposits").andExpect { jsonPath("$.data.items[0].number") { value(org.hamcrest.Matchers.startsWith("DP")) } }

        // shops-service is told: the bill settled, the wallet changed (twice), and the audit entries.
        val types = outbox.findAll().map { it.eventType }
        // A Lowest service bill: its settlement is promotion-service's.
        assertTrue("PROMOTION_BILL_SETTLED" in types)
        assertEquals(2, types.count { it == "WALLET_CHANGED" })
        assertEquals(3, types.count { it == "AUDIT" })
        // ...and its copies for History -> Financial: the bill when issued and when paid (the refused payment changed
        // nothing), the deposit when requested and when completed. Each carries the whole row and its new version.
        val billCopies = outbox.findAll().filter { it.eventType == "BILL_CHANGED" }.map { json.readTree(it.body) }
        assertEquals(listOf("WAITING_PAYMENT", "COMPLETED"), billCopies.map { it["status"].asText() })
        assertEquals(bill, billCopies.last()["billNo"].asText())
        assertEquals(bills.findByBillNo(bill)!!.version, billCopies.last()["version"].asLong())
        assertTrue(billCopies.last()["issuedAt"].asText().endsWith("Z"))
        val depositCopies = outbox.findAll().filter { it.eventType == "DEPOSIT_CHANGED" }.map { json.readTree(it.body) }
        assertEquals(listOf("PENDING", "COMPLETED"), depositCopies.map { it["status"].asText() })
        assertEquals(deposits.findById(dep).get().version, depositCopies.last()["version"].asLong())

        // An unpaid bill withdrawn by the service that asked for it: shops-service drops its copy.
        val withdrawn = issue("5.00", 2)
        internal(HttpMethod.DELETE, "/internal/bills/$withdrawn?shopId=$shopId").andExpect { status { isOk() } }
        val deleted = outbox.findAll().single { it.eventType == "BILL_DELETED" }
        assertEquals(withdrawn, json.readTree(deleted.body)["billNo"].asText())
    }

    @Test
    fun `bank payments wait for the admin's confirmation`() {
        val bill = issue("30.00", 5, "IMAGE_AD", "AD")
        call(HttpMethod.POST, "/api/shop/bills/$bill/actions/pay", body = mapOf("method" to "BANK_TRANSFER")).andExpect { jsonPath("$.data.status") { value("WAITING_CONFIRM") } }
        call(HttpMethod.GET, "/api/admin/bills?status=WAITING_CONFIRM", 1, "OPERATOR").andExpect { jsonPath("$.data.page.items[0].number") { value(bill) } }
        call(HttpMethod.POST, "/api/admin/bills/$bill/actions/confirm", 1, "ADMIN").andExpect { jsonPath("$.data.status") { value("COMPLETED") } }
        val settled = outbox.findAll().single { it.eventType == "PROMOTION_BILL_SETTLED" }
        val body = json.readTree(settled.body)
        assertEquals("BILL_SETTLED", body["type"].asText())
        assertEquals("AD", body["sourceType"].asText())
        assertEquals(5L, body["sourceId"].asLong())
        internal(HttpMethod.GET, "/internal/bills/by-source?shopId=$shopId&sourceType=AD&sourceId=5").andExpect { jsonPath("$.data.status") { value("COMPLETED") } }
    }

    @Test
    fun `staff who do not work for the shop are refused`() {
        // The gateway resolved no shop (it refuses NOT_STAFF / PERMISSION_DENIED itself): nothing to answer for.
        call(HttpMethod.GET, "/api/shop/wallet", user = 99, acting = null).andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("NO_SHOP") } }
        // A suspended shop reads its bills but cannot pay; nor can anyone during maintenance.
        call(HttpMethod.GET, "/api/shop/wallet", shopStatus = "SUSPENDED").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/deposits", shopStatus = "SUSPENDED", body = mapOf("amount" to "1.00", "currency" to "RMB", "method" to "ALIPAY"))
            .andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("SHOP_SUSPENDED") } }
        call(HttpMethod.POST, "/api/shop/deposits", maintenance = true, body = mapOf("amount" to "1.00", "currency" to "RMB", "method" to "ALIPAY"))
            .andExpect { status { isServiceUnavailable() }; jsonPath("$.error.code") { value("MAINTENANCE") } }
        call(HttpMethod.GET, "/api/shop/wallet", user = null).andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `debits are idempotent and refused when the wallet is short`() {
        val debit = mapOf("amount" to "40.00", "ref" to "CONSIGN-1", "reason" to "CONSIGN_PAYOUT")
        internal(HttpMethod.POST, "/internal/wallets/$shopId/actions/debit", debit).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("INSUFFICIENT_BALANCE") } }
        internal(HttpMethod.POST, "/internal/wallets/$shopId/actions/credit", mapOf("amount" to "100.00", "ref" to "TOPUP-1", "reason" to "TEST")).andExpect { jsonPath("$.data.rmb") { value(100.0) } }
        internal(HttpMethod.POST, "/internal/wallets/$shopId/actions/debit", debit).andExpect { jsonPath("$.data.rmb") { value(60.0) } }
        internal(HttpMethod.POST, "/internal/wallets/$shopId/actions/debit", debit).andExpect { jsonPath("$.data.rmb") { value(60.0) } }
        internal(HttpMethod.GET, "/internal/wallets/$shopId").andExpect { jsonPath("$.success") { value(true) }; jsonPath("$.data.rmb") { value(60.0) } }
        // An unpaid bill can be withdrawn; a paid one stays.
        val bill = issue("10.00", 9)
        internal(HttpMethod.DELETE, "/internal/bills/$bill?shopId=$shopId").andExpect { status { isOk() } }
        assertEquals(0, bills.count())
    }
}
