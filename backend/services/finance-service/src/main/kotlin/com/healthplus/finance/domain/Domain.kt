package com.healthplus.finance.domain

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Id
import javax.persistence.LockModeType
import javax.persistence.Lob
import javax.persistence.Table
import javax.persistence.Version

enum class Currency { RMB, USD }

enum class BillStatus { WAITING_PAYMENT, WAITING_CONFIRM, COMPLETED }

enum class BillKind { NOTICE_NEWS, IMAGE_AD, LOWEST_SERVICE, COMMISSION, DELIVERY }

enum class BillPayMethod { SHOP_WALLET, ALIPAY, WECHAT_PAY, BANK_TRANSFER }

enum class DepositMethod(val currencies: Set<Currency>) {
    BANK_TRANSFER(setOf(Currency.USD, Currency.RMB)), ALIPAY(setOf(Currency.RMB)), WECHAT_PAY(setOf(Currency.RMB)), PAYPAL(setOf(Currency.USD)),
}

enum class DepositStatus { PENDING, COMPLETED, FAILED }

/** A shop's wallet: [balance] is RMB, [walletUsd] the foreign-currency one. */
@Entity
@Table(name = "wallets")
class Wallet(
    @Id @Column(name = "shop_id") val shopId: Long,
    var balance: BigDecimal = BigDecimal.ZERO,
    @Column(name = "wallet_usd") var walletUsd: BigDecimal = BigDecimal.ZERO,
    @Column(name = "updated_at") var updatedAt: Instant,
) {
    @Version var version: Long = 0
}

@Entity
@Table(name = "bills")
class Bill(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "bill_no") var billNo: String,
    @Enumerated(EnumType.STRING) val kind: BillKind,
    @Enumerated(EnumType.STRING) var status: BillStatus,
    val amount: BigDecimal,
    @Column(name = "issued_at") val issuedAt: Instant,
    @Column(name = "due_date") val dueDate: LocalDate,
    @Column(name = "paid_at") var paidAt: Instant? = null,
    @Column(name = "confirmed_at") var confirmedAt: Instant? = null,
    @Enumerated(EnumType.STRING) @Column(name = "pay_method") var payMethod: BillPayMethod? = null,
    @Column(name = "source_type") val sourceType: String? = null,
    @Column(name = "source_id") val sourceId: Long? = null,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0
}

@Entity
@Table(name = "wallet_deposits")
class WalletDeposit(
    @Column(name = "shop_id") val shopId: Long,
    val amount: BigDecimal,
    @Enumerated(EnumType.STRING) val currency: Currency,
    @Enumerated(EnumType.STRING) val method: DepositMethod,
    val collateral: Boolean,
    @Enumerated(EnumType.STRING) var status: DepositStatus = DepositStatus.PENDING,
    @Column(name = "requested_at") val requestedAt: Instant,
    @Column(name = "decided_at") var decidedAt: Instant? = null,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0
}

/** A debit (negative) or credit another service asked for; [ref] makes the request idempotent. */
@Entity
@Table(name = "wallet_moves")
class WalletMove(
    @Column(name = "shop_id") val shopId: Long,
    val ref: String,
    val amount: BigDecimal,
    val reason: String,
    @Column(name = "created_at") val createdAt: Instant,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

@Entity
@Table(name = "outbox_events")
class OutboxEvent(
    @Column(name = "event_id") val eventId: String,
    @Column(name = "event_type") val eventType: String,
    @Lob val body: String,
    @Column(name = "created_at") val createdAt: Instant,
    @Column(name = "sent_at") var sentAt: Instant? = null,
    var attempts: Int = 0,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

interface KeyCount {
    val key: String?
    val count: Long
}

interface WalletRepository : JpaRepository<Wallet, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from Wallet w where w.shopId = :shopId")
    fun lock(@Param("shopId") shopId: Long): Wallet?
}

interface BillRepository : JpaRepository<Bill, Long>, JpaSpecificationExecutor<Bill> {
    fun findByBillNoAndShopId(billNo: String, shopId: Long): Bill?
    fun findByBillNo(billNo: String): Bill?
    fun findFirstByShopIdAndSourceTypeAndSourceIdOrderByIdDesc(shopId: Long, sourceType: String, sourceId: Long): Bill?
    fun findFirstByShopIdAndKindAndSourceTypeAndSourceId(shopId: Long, kind: BillKind, sourceType: String, sourceId: Long): Bill?

    @Query("select b.status as key, count(b) as count from Bill b where b.shopId = :shopId group by b.status")
    fun countByStatus(@Param("shopId") shopId: Long): List<KeyCount>

    @Query("select b.status as key, count(b) as count from Bill b where (:shopId is null or b.shopId = :shopId) and (:q is null or lower(b.billNo) like :q) group by b.status")
    fun countByStatus(@Param("shopId") shopId: Long?, @Param("q") q: String?): List<KeyCount>
}

interface DepositRepository : JpaRepository<WalletDeposit, Long>, JpaSpecificationExecutor<WalletDeposit>

interface WalletMoveRepository : JpaRepository<WalletMove, Long> {
    fun findByRef(ref: String): WalletMove?
}

interface OutboxRepository : JpaRepository<OutboxEvent, Long> {
    fun findTop100BySentAtIsNullOrderByIdAsc(): List<OutboxEvent>

    fun findTop100BySentAtIsNullAndEventTypeInOrderByIdAsc(types: Collection<String>): List<OutboxEvent>

    fun findTop100BySentAtIsNullAndEventTypeNotInOrderByIdAsc(types: Collection<String>): List<OutboxEvent>
}
