package com.healthplus.shop.settings

import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.Currency
import com.healthplus.shop.domain.CurrencySetting
import com.healthplus.shop.domain.DeliveryRegion
import com.healthplus.shop.domain.DeliveryRegionRepository
import com.healthplus.shop.domain.DeliverySettingsRepository
import com.healthplus.shop.domain.DeliverySettingsRow
import com.healthplus.shop.domain.DeliveryTime
import com.healthplus.shop.domain.FaqItem
import com.healthplus.shop.domain.FaqLink
import com.healthplus.shop.domain.FaqRepository
import com.healthplus.shop.domain.FaqType
import com.healthplus.shop.domain.FreeShipping
import com.healthplus.shop.domain.ManagementInfoRepository
import com.healthplus.shop.domain.ManagementInfoRow
import com.healthplus.shop.domain.ProductKind
import com.healthplus.shop.domain.ShopOrderStatus
import com.healthplus.shop.domain.ShopPayMethod
import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.domain.csv
import com.healthplus.shop.domain.joinCsv
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import org.springframework.cache.annotation.CacheEvict
import org.springframework.cache.annotation.Cacheable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.io.Serializable
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import javax.validation.Valid
import javax.validation.constraints.DecimalMax
import javax.validation.constraints.DecimalMin
import javax.validation.constraints.Digits
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import com.healthplus.shop.staff.ActingPermissions
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Pattern
import javax.validation.constraints.Size

// ---- Delivery method (android domain/DeliverySettings.kt) ----

const val FEE_MAX = "9999.99"

data class DeliveryOptionBody(
    @field:NotNull @field:DecimalMin("0.00") @field:DecimalMax(FEE_MAX) @field:Digits(integer = 4, fraction = 2) val fee: BigDecimal?,
    @field:DecimalMin("0.00") @field:DecimalMax(FEE_MAX) @field:Digits(integer = 4, fraction = 2) val companyFee: BigDecimal? = null,
    @field:NotNull val days: DeliveryTime?,
    /** Order by this time ("HH:mm") for [days]. */
    @field:NotNull @field:Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d$") val by: String?,
)

data class DeliverySettingsBody(
    @field:NotNull val currency: Currency?,
    @field:Size(max = 40) val regions: Set<@Size(max = 30) String> = emptySet(),
    @field:NotNull @field:Valid val normal: DeliveryOptionBody?,
    @field:DecimalMin("0.00") @field:DecimalMax(FEE_MAX) val outFee: BigDecimal? = null,
    val usePaid: Boolean = false,
    @field:NotNull @field:Valid val paid: DeliveryOptionBody?,
    @field:NotNull val freeShipping: FreeShipping?,
    @field:DecimalMin("0.00") @field:DecimalMax("99999999.99") val freeFrom: BigDecimal? = null,
    val review: com.healthplus.shop.domain.MessageReview? = null,
)

data class RegionServiceBody(
    @field:NotBlank @field:Size(max = 60) val name: String = "",
    @field:Size(min = 1, max = 40) val places: Set<String> = emptySet(),
    @field:NotNull @field:Valid val normal: DeliveryOptionBody?,
    @field:Valid val paid: DeliveryOptionBody? = null,
    val noDelivery: Boolean = false,
)

data class RegionServiceView(val id: Long, val name: String, val places: List<String>, val normal: DeliveryOptionBody, val paid: DeliveryOptionBody?, val noDelivery: Boolean, val review: com.healthplus.shop.domain.MessageReview? = null)

// ---- Management information (android domain/ManagementInfo.kt) ----

data class ManagementInfoBody(
    @field:Size(max = 5) val productKinds: Set<ProductKind> = emptySet(),
    @field:Size(max = 20) val customTypes: List<@Size(max = 40) String> = emptyList(),
    val selectedCustom: Set<String> = emptySet(),
    /** Set by the platform; ignored on save. */
    val currency: CurrencySetting? = null,
    @field:Size(max = 5) val contactNumbers: List<String> = emptyList(),
    val orderStatuses: Set<ShopOrderStatus> = emptySet(),
    val payMethods: Set<ShopPayMethod> = emptySet(),
    @field:Min(0) @field:Max(99_999_999_999L) val maxInventoryValue: Long? = null,
    val priceDiscussion: Boolean = false,
    val exceedDeliveryCapacity: Boolean = false,
    val storageManaged: Boolean = false,
    val returnsManaged: Boolean = false,
    /** Orders go out for delivery only once packed. */
    val packingRequired: Boolean = false,
)

// ---- FAQ ----

data class FaqView(val id: Long, val type: FaqType, val question: String, val answer: String, val link: FaqLink, val position: Int = 0) : Serializable

data class FaqBody(
    @field:NotNull val type: FaqType?,
    @field:NotBlank @field:Size(max = 300) val question: String = "",
    @field:NotBlank @field:Size(max = 2000) val answer: String = "",
    @field:NotNull val link: FaqLink?,
    @field:Min(0) @field:Max(9999) val position: Int = 0,
)

/** Delivery method, Service of region, and Management Information Settings: one row (or list) per shop. */
@Service
class ShopSettingsService(
    private val delivery: DeliverySettingsRepository,
    private val regions: DeliveryRegionRepository,
    private val info: ManagementInfoRepository,
    private val shops: ShopRepository,
    private val audit: Auditor,
    private val clock: Clock,
    @org.springframework.context.annotation.Lazy private val changes: com.healthplus.shop.change.ChangeRequestService,
) {
    /** A shop that never saved its delivery method gets the platform defaults (nothing stored until it saves). */
    @Transactional(readOnly = true)
    fun delivery(shopId: Long): DeliverySettingsBody = delivery.findById(shopId).map { it.body() }.orElse(DEFAULT_DELIVERY)

    @Transactional
    fun saveDelivery(caller: Caller, shopId: Long, b: DeliverySettingsBody, applyApproved: Boolean = false): DeliverySettingsBody {
        if (b.freeShipping == FreeShipping.CONDITIONAL && b.freeFrom == null) throw ApiException.badRequest("VALIDATION_FAILED", "freeFrom: required for conditional free shipping")
        val unknown = b.regions - REGIONS.toSet()
        if (unknown.isNotEmpty()) throw ApiException.badRequest("UNKNOWN_REGIONS", "Unknown regions: ${unknown.joinToString(",")}")
        checkDeliveryPermissions(delivery(shopId), b)
        if (changes.shouldQueue(applyApproved)) {
            val ack = changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.DELIVERY_SETTINGS, "DeliverySettings", shopId, "Delivery settings", b)
            return b.copy(review = ack.review)
        }
        val now = Instant.now(clock)
        val row = delivery.findById(shopId).orElse(null)
        val n = b.normal!!
        val p = b.paid!!
        if (row == null) {
            delivery.save(
                DeliverySettingsRow(
                    shopId, b.currency!!, b.regions.toList().joinCsv(), n.fee!!, n.companyFee, n.days!!, n.by!!, b.outFee, b.usePaid, p.fee!!, p.companyFee, p.days!!, p.by!!,
                    b.freeShipping!!, b.freeFrom, now,
                ),
            )
        } else row.apply {
            currency = b.currency!!; regions = b.regions.toList().joinCsv(); normalFee = n.fee!!; normalCompany = n.companyFee; normalDays = n.days!!; normalBy = n.by!!
            outFee = b.outFee; usePaid = b.usePaid; paidFee = p.fee!!; paidCompany = p.companyFee; paidDays = p.days!!; paidBy = p.by!!
            freeShipping = b.freeShipping!!; freeFrom = b.freeFrom; updatedAt = now
        }
        audit.record(caller, "DELIVERY_SETTINGS_SAVE", "DeliverySettings", shopId, shopId, null)
        return b
    }

    /**
     * The delivery method page holds three permissions: Shipping method management (currency, regions, paid delivery,
     * delivery days and times), Shipping fee settings (the fees) and Free shipping conditions. A role may only change
     * the parts it holds (an owner all).
     */
    private fun checkDeliveryPermissions(old: DeliverySettingsBody, b: DeliverySettingsBody) {
        val on = old.normal!!; val op = old.paid!!; val nn = b.normal!!; val np = b.paid!!
        val method = old.currency != b.currency || old.regions != b.regions || old.usePaid != b.usePaid ||
            on.days != nn.days || on.by != nn.by || op.days != np.days || op.by != np.by
        val fees = !same(on.fee, nn.fee) || !same(on.companyFee, nn.companyFee) || !same(old.outFee, b.outFee) ||
            !same(op.fee, np.fee) || !same(op.companyFee, np.companyFee)
        val free = old.freeShipping != b.freeShipping || !same(old.freeFrom, b.freeFrom)
        if (method) ActingPermissions.require("DELIVERY_METHOD")
        if (fees) ActingPermissions.require("DELIVERY_FEE")
        if (free) ActingPermissions.require("DELIVERY_FREE")
    }

    /**
     * Service of region: adding or removing a region, or changing its places or "no delivery", is Shipping region
     * settings; its fees and delivery times are Region-based shipping management.
     */
    private fun checkRegionPermissions(old: RegionServiceView?, b: RegionServiceBody) {
        if (old == null) { ActingPermissions.require("DELIVERY_REGION"); return }
        if (old.name != b.name.trim() || old.places.toSet() != b.places || old.noDelivery != b.noDelivery) ActingPermissions.require("DELIVERY_REGION")
        fun differs(a: DeliveryOptionBody?, c: DeliveryOptionBody?) = (a == null) != (c == null) || (a != null && c != null &&
            (!same(a.fee, c.fee) || !same(a.companyFee, c.companyFee) || a.days != c.days || a.by != c.by))
        if (differs(old.normal, b.normal) || differs(old.paid, b.paid)) ActingPermissions.require("DELIVERY_REGION_SHIPPING")
    }

    private fun same(a: BigDecimal?, b: BigDecimal?) = if (a == null || b == null) a == b else a.compareTo(b) == 0

    @Transactional(readOnly = true)
    fun regionServices(shopId: Long): List<RegionServiceView> = regions.findByShopIdOrderById(shopId).map { it.view() }

    @Transactional
    fun saveRegion(caller: Caller, shopId: Long, id: Long?, b: RegionServiceBody, applyApproved: Boolean = false): RegionServiceView {
        val unknown = b.places - REGIONS.toSet()
        if (unknown.isNotEmpty()) throw ApiException.badRequest("UNKNOWN_REGIONS", "Unknown regions: ${unknown.joinToString(",")}")
        val n = b.normal!!
        val p = b.paid
        checkRegionPermissions(id?.let { regions.findByIdAndShopId(it, shopId)?.view() }, b)
        if (changes.shouldQueue(applyApproved)) {
            val ack = changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.REGION_SAVE, "DeliveryRegion", id, b.name.trim(), b)
            return RegionServiceView(id ?: 0, b.name.trim(), b.places.toList(), n, p, b.noDelivery, ack.review)
        }
        val r = if (id == null) regions.save(
            DeliveryRegion(shopId, b.name.trim(), b.places.joinToString(","), n.fee!!, n.companyFee, n.days!!, n.by!!, p?.fee, p?.companyFee, p?.days, p?.by, b.noDelivery),
        ) else (regions.findByIdAndShopId(id, shopId) ?: throw ApiException.notFound("Region service")).apply {
            name = b.name.trim(); places = b.places.joinToString(","); normalFee = n.fee!!; normalCompany = n.companyFee; normalDays = n.days!!; normalBy = n.by!!
            paidFee = p?.fee; paidCompany = p?.companyFee; paidDays = p?.days; paidBy = p?.by; noDelivery = b.noDelivery
        }
        audit.record(caller, "REGION_SERVICE_SAVE", "DeliveryRegion", r.id, shopId, r.name)
        return r.view()
    }

    @Transactional
    fun deleteRegion(caller: Caller, shopId: Long, id: Long, applyApproved: Boolean = false): RegionServiceView {
        val r = regions.findByIdAndShopId(id, shopId) ?: throw ApiException.notFound("Region service")
        if (changes.shouldQueue(applyApproved)) {
            return r.view().copy(review = changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.REGION_DELETE, "DeliveryRegion", id, r.name, null).review)
        }
        regions.delete(r)
        audit.record(caller, "REGION_SERVICE_DELETE", "DeliveryRegion", id, shopId, r.name)
        return r.view()
    }

    @Transactional(readOnly = true)
    fun managementInfo(shopId: Long): ManagementInfoBody {
        val shop = shops.findById(shopId).orElseThrow { ApiException.notFound("Shop") }
        return info.findById(shopId).map { it.body() }.orElse(
            ManagementInfoBody(
                productKinds = ProductKind.values().toSet(), currency = CurrencySetting.RMB_ONLY, contactNumbers = listOf(shop.phone).filter { it.matches(PHONE) },
                orderStatuses = ShopOrderStatus.values().toSet(), payMethods = setOf(ShopPayMethod.WECHAT, ShopPayMethod.ALIPAY),
            ),
        )
    }

    /** The currency stays what the platform set. */
    @Transactional
    fun saveManagementInfo(caller: Caller, shopId: Long, b: ManagementInfoBody): ManagementInfoBody {
        val bad = b.contactNumbers.filterNot { it.matches(PHONE) }
        if (bad.isNotEmpty()) throw ApiException.badRequest("VALIDATION_FAILED", "contactNumbers: not mobile numbers: ${bad.joinToString(",")}")
        if (!b.customTypes.containsAll(b.selectedCustom)) throw ApiException.badRequest("VALIDATION_FAILED", "selectedCustom: must be custom types")
        if (b.customTypes.any { ',' in it }) throw ApiException.badRequest("VALIDATION_FAILED", "customTypes: commas are not allowed")
        val now = Instant.now(clock)
        val row = info.findById(shopId).orElse(null)
        val currency = row?.currency ?: CurrencySetting.RMB_ONLY
        if (row == null) {
            info.save(
                ManagementInfoRow(
                    shopId, b.productKinds.joinCsv(), b.customTypes.map { it.trim() }.joinCsv(), b.selectedCustom.joinCsv(), currency, b.contactNumbers.joinCsv(),
                    b.orderStatuses.joinCsv(), b.payMethods.joinCsv(), b.maxInventoryValue, b.priceDiscussion, b.exceedDeliveryCapacity, b.storageManaged,
                    b.returnsManaged, now,
                ).apply { packingRequired = b.packingRequired },
            )
        } else row.apply {
            productKinds = b.productKinds.joinCsv(); customTypes = b.customTypes.map { it.trim() }.joinCsv(); selectedCustom = b.selectedCustom.joinCsv()
            contactNumbers = b.contactNumbers.joinCsv(); orderStatuses = b.orderStatuses.joinCsv(); payMethods = b.payMethods.joinCsv()
            maxInventory = b.maxInventoryValue; priceDiscussion = b.priceDiscussion; exceedCapacity = b.exceedDeliveryCapacity
            storageManaged = b.storageManaged; returnsManaged = b.returnsManaged; packingRequired = b.packingRequired; updatedAt = now
        }
        audit.record(caller, "MANAGEMENT_INFO_SAVE", "ManagementInfo", shopId, shopId, null)
        return b.copy(currency = currency)
    }

    companion object {
        // The same mobile rule as everywhere else (11 digits starting with 199 or 197).
        private val PHONE = Regex(com.healthplus.common.validation.Patterns.MOBILE)

        /** Regions a shop can choose (the app shows the same list). */
        val REGIONS = listOf(
            "Beijing", "Shanghai", "Tianjin", "Chongqing", "Guangdong", "Zhejiang", "Jiangsu", "Shandong", "Fujian",
            "Henan", "Hebei", "Hubei", "Hunan", "Sichuan", "Anhui", "Jiangxi", "Shaanxi", "Liaoning", "Jilin",
            "Heilongjiang", "Yunnan", "Guizhou", "Guangxi", "Shanxi", "Hainan", "Inner Mongolia", "Gansu", "Ningxia",
            "Qinghai", "Xinjiang", "Tibet",
        )

        val DEFAULT_DELIVERY = DeliverySettingsBody(
            Currency.RMB, emptySet(), DeliveryOptionBody(BigDecimal.ZERO, null, DeliveryTime.NEXT_DAY, "18:00"), null, false,
            DeliveryOptionBody(BigDecimal.ZERO, null, DeliveryTime.SAME_DAY, "21:00"), FreeShipping.CONDITIONAL, null,
        )
    }
}

private fun DeliverySettingsRow.body() = DeliverySettingsBody(
    currency, regions.csv().toSet(), DeliveryOptionBody(normalFee, normalCompany, normalDays, normalBy), outFee, usePaid,
    DeliveryOptionBody(paidFee, paidCompany, paidDays, paidBy), freeShipping, freeFrom,
)

private fun DeliveryRegion.view() = RegionServiceView(
    id!!, name, places.csv(), DeliveryOptionBody(normalFee, normalCompany, normalDays, normalBy),
    if (paidFee != null && paidDays != null && paidBy != null) DeliveryOptionBody(paidFee, paidCompany, paidDays, paidBy) else null, noDelivery,
)

private fun ManagementInfoRow.body() = ManagementInfoBody(
    productKinds.csv().mapNotNull { runCatching { ProductKind.valueOf(it) }.getOrNull() }.toSet(), customTypes.csv(), selectedCustom.csv().toSet(), currency,
    contactNumbers.csv(), orderStatuses.csv().mapNotNull { runCatching { ShopOrderStatus.valueOf(it) }.getOrNull() }.toSet(),
    payMethods.csv().mapNotNull { runCatching { ShopPayMethod.valueOf(it) }.getOrNull() }.toSet(), maxInventory, priceDiscussion, exceedCapacity,
    storageManaged, returnsManaged, packingRequired,
)

/** Help centre questions; the same for every shop, cached and edited by the platform. */
@Service
class FaqService(private val faq: FaqRepository, private val audit: Auditor, private val clock: Clock) {
    @Cacheable(cacheNames = [CACHE], key = "'all'")
    @Transactional(readOnly = true)
    fun all(): List<FaqView> = faq.allOrdered().map { it.view() }

    @CacheEvict(cacheNames = [CACHE], allEntries = true)
    @Transactional
    fun save(caller: Caller, id: Long?, b: FaqBody): FaqView {
        val now = Instant.now(clock)
        val item = if (id == null) faq.save(FaqItem(b.type!!, b.question.trim(), b.answer.trim(), b.link!!, b.position, now))
        else faq.findById(id).orElseThrow { ApiException.notFound("FAQ item") }.apply {
            type = b.type!!; question = b.question.trim(); answer = b.answer.trim(); link = b.link!!; position = b.position; updatedAt = now
        }
        audit.record(caller, "FAQ_SAVE", "FaqItem", item.id, null, item.question.take(100))
        return item.view()
    }

    @CacheEvict(cacheNames = [CACHE], allEntries = true)
    @Transactional
    fun delete(caller: Caller, id: Long) {
        val item = faq.findById(id).orElseThrow { ApiException.notFound("FAQ item") }
        faq.delete(item)
        audit.record(caller, "FAQ_DELETE", "FaqItem", id, null, item.question.take(100))
    }

    companion object {
        const val CACHE = "faq"
    }
}

private fun FaqItem.view() = FaqView(id!!, type, question, answer, link, position)
