package com.healthplus.shop.ads

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.ClassProductStatus
import com.healthplus.shop.domain.ClassThemeItemRepository
import com.healthplus.shop.domain.ClassThemeRepository
import com.healthplus.shop.domain.Classification
import com.healthplus.shop.domain.ClassificationProduct
import com.healthplus.shop.domain.ClassificationProductRepository
import com.healthplus.shop.domain.ClassificationRepository
import com.healthplus.shop.domain.ListingStatus
import com.healthplus.shop.domain.ProductKind
import com.healthplus.shop.domain.ProductRepository
import com.healthplus.shop.domain.ShopClassificationRepository
import com.healthplus.shop.finance.FinanceService
import com.healthplus.shop.product.ProductView
import com.healthplus.shop.product.view
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Queries
import com.healthplus.shop.support.SortBy
import com.healthplus.shop.support.Where
import com.healthplus.shop.support.pageRequest
import com.healthplus.shop.support.toResult
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.io.Serializable
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import javax.validation.constraints.NotNull
import javax.validation.constraints.Size

data class ThemeView(val id: Long, val name: String, val description: String, val icon: String, val classifications: Int) : Serializable

/** A classification as the shop sees it: how many of its products are in it, and whether its service runs. */
data class ClassificationServiceView(
    val id: Long, val group: String, val name: String, val kind: ProductKind, val products: Long, val inService: Boolean, val until: LocalDate?,
)

enum class ClassProductFilter { ALL, IN_STOCK, OUT_OF_STOCK, NO_PRICE }

data class ClassProductView(val listing: ProductView, val status: ClassProductStatus, val rejectReason: String?)

data class ProductIdsRequest(@field:Size(min = 1, max = 200) val productIds: List<Long> = emptyList())

/** Admin queue row. */
data class ClassProductQueueView(
    val id: Long, val shopId: Long, val classificationId: Long, val classification: String, val productId: Long, val productNo: String,
    val productName: String, val status: ClassProductStatus, val rejectReason: String?, val addedAt: Instant,
)

data class ClassProductDecision(@field:NotNull val approve: Boolean?, @field:Size(max = 500) val reason: String? = null)

/**
 * Classification services: platform themes (For holiday, For baby…) group classifications; a shop puts its products
 * on sale into a classification and the platform reviews each one.
 */
@Service
class ClassificationService(
    private val themes: ClassThemeRepository,
    private val classes: ClassificationRepository,
    private val themeItems: ClassThemeItemRepository,
    private val shopClasses: ShopClassificationRepository,
    private val entries: ClassificationProductRepository,
    private val products: ProductRepository,
    private val queries: Queries,
    private val audit: Auditor,
    private val clock: Clock,
) {
    /** Platform data, the same for every shop (a few dozen rows). */
    @Transactional(readOnly = true)
    fun allThemes(): List<ThemeView> {
        val counts = themeItems.allOrdered().groupingBy { it.id.themeId }.eachCount()
        return themes.findAll().sortedWith(compareBy({ it.position }, { it.id })).map { ThemeView(it.id!!, it.name, it.description, it.icon, counts[it.id] ?: 0) }
    }

    @Transactional(readOnly = true)
    fun themes(q: String?): List<ThemeView> {
        val text = q?.trim().orEmpty()
        return allThemes().filter { text.isEmpty() || it.name.contains(text, true) || it.description.contains(text, true) }
    }

    @Transactional(readOnly = true)
    fun services(shopId: Long, themeId: Long, q: String?): List<ClassificationServiceView> {
        themes.findById(themeId).orElseThrow { ApiException.notFound("Theme") }
        val ids = themeItems.allOrdered().filter { it.id.themeId == themeId }.map { it.id.classificationId }
        val byId = classes.findAllById(ids).associateBy { it.id!! }
        val text = q?.trim().orEmpty()
        val views = views(shopId, ids.mapNotNull { byId[it] })
        return views.filter { text.isEmpty() || it.name.contains(text, true) || it.group.contains(text, true) }
    }

    @Transactional(readOnly = true)
    fun service(shopId: Long, id: Long): ClassificationServiceView =
        views(shopId, listOf(classes.findById(id).orElseThrow { ApiException.notFound("Classification") })).first()

    private fun views(shopId: Long, list: List<Classification>): List<ClassificationServiceView> {
        val today = LocalDate.ofInstant(Instant.now(clock), FinanceService.ZONE)
        val counts = entries.countByClassification(shopId).associate { it.key to it.count }
        val until = shopClasses.ofShop(shopId).associate { it.id.classificationId to it.serviceUntil }
        return list.map { c ->
            val u = until[c.id]?.takeIf { !it.isBefore(today) }
            ClassificationServiceView(c.id!!, c.groupName, c.name, c.kind, counts[c.id] ?: 0, u != null, u)
        }
    }

    /** The shop's products in the classification, newest first, narrowed by search, review status, type and stock. */
    @Transactional(readOnly = true)
    fun products(shopId: Long, id: Long, q: String?, status: ClassProductStatus?, kind: ProductKind?, filter: ClassProductFilter): List<ClassProductView> {
        classes.findById(id).orElseThrow { ApiException.notFound("Classification") }
        val list = entries.findByShopIdAndClassificationId(shopId, id).sortedByDescending { it.addedAt }
        val byId = products.findAllById(list.map { it.productId }).associateBy { it.id!! }
        val text = q?.trim().orEmpty()
        return list.mapNotNull { e ->
            val p = byId[e.productId] ?: return@mapNotNull null
            val ok = (text.isEmpty() || p.name.contains(text, true) || p.productNo.contains(text, true)) &&
                (status == null || e.status == status) && (kind == null || p.kind == kind) &&
                when (filter) {
                    ClassProductFilter.ALL -> true
                    ClassProductFilter.IN_STOCK -> (p.stock ?: 0) > 0
                    ClassProductFilter.OUT_OF_STOCK -> (p.stock ?: 0) <= 0
                    ClassProductFilter.NO_PRICE -> p.price == null
                }
            if (ok) ClassProductView(p.view(withVariants = false), e.status, e.rejectReason) else null
        }
    }

    /** Puts products on sale into the classification; each waits for the platform's review. Already present ones are skipped. */
    @Transactional
    fun add(caller: Caller, shopId: Long, id: Long, productIds: List<Long>): Int {
        classes.findById(id).orElseThrow { ApiException.notFound("Classification") }
        val have = entries.findByShopIdAndClassificationId(shopId, id).map { it.productId }.toSet()
        val ok = products.findAllById(productIds.distinct()).filter { it.shopId == shopId && it.listingStatus == ListingStatus.SELLING }
        val missing = productIds.distinct() - ok.map { it.id!! }.toSet()
        if (missing.isNotEmpty()) throw ApiException.badRequest("UNKNOWN_PRODUCTS", "Not products on sale in this shop: ${missing.joinToString(",")}")
        val now = Instant.now(clock)
        val added = ok.filter { it.id !in have }.map { ClassificationProduct(shopId, id, it.id!!, ClassProductStatus.SUBMITTED, addedAt = now) }
        entries.saveAll(added)
        if (added.isNotEmpty()) audit.record(caller, "CLASS_PRODUCTS_ADD", "Classification", id, shopId, added.joinToString(",") { it.productId.toString() })
        return added.size
    }

    @Transactional
    fun remove(caller: Caller, shopId: Long, id: Long, productIds: List<Long>): Int {
        val n = entries.remove(shopId, id, productIds)
        if (n > 0) audit.record(caller, "CLASS_PRODUCTS_REMOVE", "Classification", id, shopId, productIds.joinToString(","))
        return n
    }

    @Transactional(readOnly = true)
    fun queue(status: ClassProductStatus?, page: Int, size: Int): PageResult<ClassProductQueueView> {
        val where: Where<ClassificationProduct> = { r, _, cb -> listOfNotNull(status?.let { cb.equal(r.get<ClassProductStatus>("status"), it) }) }
        val result = queries.page(ClassificationProduct::class.java, where, listOf(SortBy("addedAt", false), SortBy("id", false)), pageRequest(page, size))
        val ps = products.findAllById(result.content.map { it.productId }).associateBy { it.id!! }
        val cs = classes.findAllById(result.content.map { it.classificationId }.distinct()).associateBy { it.id!! }
        return result.toResult { e ->
            val p = ps[e.productId]
            ClassProductQueueView(e.id!!, e.shopId, e.classificationId, cs[e.classificationId]?.name.orEmpty(), e.productId, p?.productNo.orEmpty(),
                p?.name.orEmpty(), e.status, e.rejectReason, e.addedAt)
        }
    }

    @Transactional
    fun decide(caller: Caller, entryId: Long, approve: Boolean, reason: String?) {
        val e = entries.findById(entryId).orElseThrow { ApiException.notFound("Classification product") }
        if (!approve && reason.isNullOrBlank()) throw ApiException.badRequest("VALIDATION_FAILED", "reason: required to reject")
        e.status = if (approve) ClassProductStatus.APPROVED else ClassProductStatus.REJECTED
        e.rejectReason = if (approve) null else reason!!.trim()
        audit.record(caller, if (approve) "CLASS_PRODUCT_APPROVE" else "CLASS_PRODUCT_REJECT", "ClassificationProduct", entryId, e.shopId, reason)
    }
}
