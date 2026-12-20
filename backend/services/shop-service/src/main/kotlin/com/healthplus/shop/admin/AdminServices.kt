package com.healthplus.shop.admin

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.AuditEntry
import com.healthplus.shop.domain.DateRange
import com.healthplus.shop.domain.FeedbackRepository
import com.healthplus.shop.domain.HistoryReason
import com.healthplus.shop.domain.ListingStatus
import com.healthplus.shop.domain.OrderRepository
import com.healthplus.shop.domain.OrderStatus
import com.healthplus.shop.domain.Product
import com.healthplus.shop.domain.ProductKind
import com.healthplus.shop.domain.ProductRepository
import com.healthplus.shop.domain.ReviewStatus
import com.healthplus.shop.domain.Shop
import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.domain.ShopStatus
import com.healthplus.shop.domain.ThreadMessageRepository
import com.healthplus.shop.shop.UserClient
import org.slf4j.LoggerFactory
import com.healthplus.shop.product.BulkResult
import com.healthplus.shop.product.ProductView
import com.healthplus.shop.product.view
import com.healthplus.shop.shop.DashboardService
import com.healthplus.shop.shop.ShopContext
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Queries
import com.healthplus.shop.support.SortBy
import com.healthplus.shop.support.Where
import com.healthplus.shop.support.containsAny
import com.healthplus.shop.support.pageRequest
import com.healthplus.shop.support.toResult
import org.springframework.cache.annotation.CacheEvict
import org.springframework.cache.annotation.Cacheable
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.io.Serializable
import com.healthplus.shop.domain.KeyCount
import java.math.RoundingMode
import java.time.LocalDate
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.persistence.criteria.Predicate
import javax.validation.constraints.Min
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Size

// ---- Shops ----

data class ShopAdminView(
    val id: Long,
    val ownerUserId: Long,
    val name: String,
    val ownerName: String,
    val phone: String,
    val address: String,
    val country: String = "China",
    val province: String? = null,
    val city: String? = null,
    val district: String? = null,
    val hours: String,
    val rating: BigDecimal,
    val balance: BigDecimal,
    val productsPermitted: Int,
    val status: ShopStatus,
    val createdAt: Instant,
    val updatedAt: Instant,
    /** Set while the shop is stopped for overdue orders (it returns to operations itself). */
    val operationStoppedAt: Instant? = null,
    val operationStopOrders: Int? = null,
)

data class ShopUpdateRequest(
    @field:NotBlank @field:Size(max = 100) val name: String,
    @field:NotBlank @field:Size(max = 100) val ownerName: String,
    @field:NotBlank @field:javax.validation.constraints.Pattern(regexp = com.healthplus.common.validation.Patterns.MOBILE, message = "must be 11 digits starting with 199 or 197") val phone: String,
    @field:NotBlank @field:Size(max = 300) val address: String,
    @field:Size(max = 80) val country: String = "China",
    @field:Size(max = 80) val province: String? = null,
    @field:Size(max = 80) val city: String? = null,
    @field:Size(max = 80) val district: String? = null,
    @field:NotBlank @field:Size(max = 60) val hours: String,
    @field:NotNull @field:Min(0) val productsPermitted: Int?,
)

data class ShopStatusRequest(@field:NotNull val status: ShopStatus?, @field:Size(max = 300) val reason: String? = null)

@Service
class ShopAdminService(
    private val shops: ShopRepository,
    private val queries: Queries,
    private val context: ShopContext,
    private val audit: Auditor,
    private val clock: Clock,
    private val staffDirectory: com.healthplus.shop.staff.StaffDirectory,
) {
    @Transactional(readOnly = true)
    fun page(q: String?, status: ShopStatus?, sort: String, ascending: Boolean, page: Int, size: Int, stopped: Boolean? = null): PageResult<ShopAdminView> {
        val where: Where<Shop> = { r, cq, cb ->
            listOfNotNull(
                q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "name", "ownerName", "phone", "address") },
                status?.let { cb.equal(r.get<ShopStatus>("status"), it) },
                stopped?.let { if (it) cb.isNotNull(r.get<Instant>("operationStoppedAt")) else cb.isNull(r.get<Instant>("operationStoppedAt")) },
            )
        }
        val attribute = sort.takeIf { it in SORTABLE } ?: "id"
        return queries.page(Shop::class.java, where, listOf(SortBy(attribute, ascending), SortBy("id", ascending)), pageRequest(page, size)).toResult { it.view() }
    }

    @Transactional(readOnly = true)
    fun get(id: Long): ShopAdminView = shop(id).view()

    @Transactional
    @CacheEvict(cacheNames = ["shopOverview"], allEntries = true)
    fun update(caller: Caller, id: Long, req: ShopUpdateRequest): ShopAdminView {
        val s = shop(id)
        s.name = req.name.trim(); s.ownerName = req.ownerName.trim(); s.phone = req.phone.trim()
        s.address = req.address.trim()
        val country = req.country.trim().ifEmpty { s.country }
        val province = req.province?.trim().orEmpty().ifEmpty { s.province.orEmpty() }
        val city = req.city?.trim().orEmpty().ifEmpty { s.city.orEmpty() }
        val district = req.district?.trim().orEmpty().ifEmpty { s.district.orEmpty() }
        if (province.isNotEmpty() && city.isNotEmpty() && district.isNotEmpty()) {
            com.healthplus.shop.geo.Locations.require(country, province, city, district)
            s.country = country; s.province = province; s.city = city; s.district = district
        } else {
            com.healthplus.shop.geo.Locations.inferChina(s.address)?.let { g ->
                s.country = g.country; s.province = g.province; s.city = g.city; s.district = g.district
            }
        }
        s.hours = req.hours.trim(); s.productsPermitted = req.productsPermitted!!
        s.updatedAt = Instant.now(clock)
        audit.record(caller, "SHOP_UPDATE", "Shop", id, id, s.name)
        staffDirectory.shopChangedAfterCommit(id)
        return s.view()
    }

    /** Suspend (read-only for the shop), close, or reactivate. Evicts the owner's cached shop status. */
    @Transactional
    fun setStatus(caller: Caller, id: Long, status: ShopStatus, reason: String?): ShopAdminView {
        val s = shop(id)
        s.status = status
        s.updatedAt = Instant.now(clock)
        context.evict(s.ownerUserId)
        staffDirectory.shopChangedAfterCommit(id)
        audit.record(caller, "SHOP_STATUS", "Shop", id, id, "$status ${reason.orEmpty()}".trim())
        return s.view()
    }

    private fun shop(id: Long) = shops.findById(id).orElseThrow { ApiException.notFound("Shop") }

    companion object {
        val SORTABLE = setOf("id", "name", "rating", "balance", "createdAt", "status")
    }
}

fun Shop.view() = ShopAdminView(
    id!!, ownerUserId, name, ownerName, phone, address, country, province, city, district, hours, rating, balance, productsPermitted, status, createdAt, updatedAt,
    operationStoppedAt, operationStopOrders,
)

// Product moderation is products-service's.

// The audit trail's admin page is admin-service's (shop-service forwards every entry there).

/** Zone parameter shared by controllers. */
fun zone(tz: String): ZoneId = DashboardService.zoneOf(tz)

/** An Instant as the UTC wall-clock Timestamp stored in TIMESTAMP columns, for plain JDBC queries. */
fun utc(instant: java.time.Instant): java.sql.Timestamp =
    java.sql.Timestamp.valueOf(java.time.LocalDateTime.ofInstant(instant, java.time.ZoneOffset.UTC))
