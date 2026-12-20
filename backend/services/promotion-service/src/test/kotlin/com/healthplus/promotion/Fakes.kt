package com.healthplus.promotion

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.promotion.clients.AuditRecord
import com.healthplus.promotion.clients.FinanceBill
import com.healthplus.promotion.clients.FinanceClient
import com.healthplus.promotion.clients.IssueBill
import com.healthplus.promotion.clients.MediaClient
import com.healthplus.promotion.clients.MediaInfo
import com.healthplus.promotion.clients.PayFromWallet
import com.healthplus.promotion.clients.ProductsClient
import com.healthplus.promotion.clients.ShopClient
import com.healthplus.promotion.clients.ShopNoticeView
import feign.FeignException
import feign.Request
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import java.math.BigDecimal

/** products-service as promotions read it: products added by the test. */
class FakeProducts(private val json: ObjectMapper) : ProductsClient {
    val items = linkedMapOf<Long, ObjectNode>()

    fun add(id: Long, shopId: Long, number: String, name: String, price: String?, stock: Int = 20, status: String = "SELLING", kind: String = "VITAMIN") {
        items[id] = json.createObjectNode().apply {
            put("id", id); put("shopId", shopId); put("number", number); put("name", name); put("kind", kind); put("inventoryId", "INV-$id")
            put("listingStatus", status); if (price != null) put("price", BigDecimal(price)) else putNull("price"); put("stock", stock)
            put("costPrice", BigDecimal("1.00")); put("imageUrl", "/api/shop/media/p$id.jpg")
        }
    }

    override fun products(ids: List<Long>): List<ObjectNode> = ids.mapNotNull { items[it] }

    override fun candidates(shopId: Long, q: String?, page: Int, size: Int): PageResult<ObjectNode> {
        val all = items.values.filter {
            it["shopId"].asLong() == shopId && it["listingStatus"].asText() == "SELLING" && !it["price"].isNull &&
                (q.isNullOrBlank() || it["name"].asText().contains(q, true) || it["number"].asText().contains(q, true))
        }.reversed()
        return PageResult(all.drop((page - 1) * size).take(size), all.size.toLong(), page, size)
    }

    override fun sellingNumbers(shopId: Long, numbers: List<String>): List<String> = items.values
        .filter { it["shopId"].asLong() == shopId && it["listingStatus"].asText() == "SELLING" && it["number"].asText().uppercase() in numbers }
        .map { it["number"].asText().uppercase() }
}

/** finance-service: bills and the RMB wallet. */
class FakeFinance : FinanceClient {
    val bills = mutableListOf<FinanceBill>()
    val sources = mutableMapOf<String, Pair<String, Long>>()
    val balances = mutableMapOf<Long, BigDecimal>()

    override fun issue(req: IssueBill): FinanceBill {
        val b = FinanceBill("BL%06d".format(bills.size + 1), req.shopId, req.kind, "WAITING_PAYMENT", req.amount)
        bills += b; sources[b.number] = req.sourceType to req.sourceId
        return b
    }

    override fun bySource(shopId: Long, sourceType: String, sourceId: Long): FinanceBill =
        bills.lastOrNull { it.shopId == shopId && sources[it.number] == sourceType to sourceId } ?: throw ApiException.notFound("Bill")

    override fun payFromWallet(number: String, req: PayFromWallet): FinanceBill {
        val i = bills.indexOfFirst { it.number == number }
        val b = bills[i]
        val have = balances[b.shopId] ?: BigDecimal.ZERO
        if (have < b.amount) throw ApiException.conflict("INSUFFICIENT_BALANCE", "The wallet is short")
        balances[b.shopId] = have - b.amount
        return b.copy(status = "COMPLETED").also { bills[i] = it }
    }

    override fun cancelUnpaid(number: String, shopId: Long) {
        bills.removeIf { it.number == number && it.status == "WAITING_PAYMENT" }
    }
}

/** shops-service: the shops' notices, and the audit entries it is sent. */
class FakeShop : ShopClient {
    val notices = mutableMapOf<Long, MutableList<Pair<Boolean, ShopNoticeView>>>()
    val audits = mutableListOf<AuditRecord>()

    override fun notices(id: Long, image: Boolean): List<ShopNoticeView> = notices[id].orEmpty().filter { it.first == image }.map { it.second }

    override fun audit(entry: AuditRecord) {
        audits += entry
    }
}

/** media-service: "ok*" keys are approved pictures of every shop, "draft*" ones are not approved, the rest do not exist. */
class FakeMedia : MediaClient {
    override fun media(shopId: Long, key: String): MediaInfo = when {
        key.startsWith("ok") -> MediaInfo(key, key, "IMAGE", "APPROVED")
        key.startsWith("draft") -> MediaInfo(key, key, "IMAGE", "DRAFT")
        else -> throw FeignException.NotFound("missing", Request.create(Request.HttpMethod.GET, "/", emptyMap(), null, null, null), null, null)
    }
}

@TestConfiguration
class FakesConfig {
    @Bean @Primary fun fakeProducts(json: ObjectMapper) = FakeProducts(json)
    @Bean @Primary fun fakeFinance() = FakeFinance()
    @Bean @Primary fun fakeShop() = FakeShop()
    @Bean @Primary fun fakeMedia() = FakeMedia()
}
