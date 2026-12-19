package com.healthplus.products.admin

import com.healthplus.common.error.ApiException
import com.healthplus.kit.Caller
import com.healthplus.products.domain.HistoryReason
import com.healthplus.products.domain.ListingStatus
import com.healthplus.products.domain.Product
import com.healthplus.products.domain.ProductRepository
import com.healthplus.products.domain.ReviewStatus
import com.healthplus.products.product.BulkResult
import com.healthplus.products.product.ListingService
import com.healthplus.products.product.ProductView
import com.healthplus.products.product.view
import com.healthplus.products.support.Auditor
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant

/** Product moderation by the Administration Department: the review queue and bans. */
@Service
class ProductAdminService(
    private val products: ProductRepository,
    private val listings: ListingService,
    private val audit: Auditor,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun get(id: Long): ProductView = product(id).view()

    /** Approve a submission under review: it becomes a Selling listing; its stock enters the history as Product add. */
    @Transactional
    fun approve(caller: Caller, id: Long): ProductView = product(id).also { approve(caller, it) }.view()

    @Transactional
    fun reject(caller: Caller, id: Long, reason: String): ProductView = product(id).also { reject(caller, it, reason) }.view()

    @Transactional
    fun ban(caller: Caller, id: Long, reason: String): ProductView = product(id).also { ban(caller, it, reason) }.view()

    @Transactional
    fun unban(caller: Caller, id: Long): ProductView = product(id).also { unban(caller, it) }.view()

    /** Bulk action over up to 200 products; each one succeeds or fails on its own (reported per id). */
    @Transactional
    fun bulk(caller: Caller, action: String, ids: List<Long>, reason: String?): BulkResult {
        val found = products.findAllById(ids.distinct()).associateBy { it.id!! }
        val ok = mutableListOf<Long>()
        val failed = linkedMapOf<Long, String>()
        ids.distinct().forEach { id ->
            val p = found[id] ?: run { failed[id] = "NOT_FOUND"; return@forEach }
            try {
                when (action) {
                    "approve" -> approve(caller, p)
                    "reject" -> reject(caller, p, reason ?: throw ApiException.badRequest("REASON_REQUIRED", "reason required"))
                    "ban" -> ban(caller, p, reason ?: throw ApiException.badRequest("REASON_REQUIRED", "reason required"))
                    "unban" -> unban(caller, p)
                    else -> throw ApiException.badRequest("UNKNOWN_ACTION", "Unknown bulk action: $action")
                }
                ok += id
            } catch (e: ApiException) {
                if (e.code == "UNKNOWN_ACTION") throw e
                failed[id] = e.code
            }
        }
        return BulkResult(ok, failed)
    }

    private fun approve(caller: Caller, p: Product) {
        if (p.reviewStatus != ReviewStatus.REVIEWING) throw ApiException.conflict("NOT_UNDER_REVIEW", "Only products under review can be approved")
        val now = Instant.now(clock)
        val stock = p.stock
        p.reviewStatus = null
        p.listingStatus = ListingStatus.SELLING
        p.approvedAt = now
        p.rejectReason = null
        p.updatedAt = now
        p.stock = null
        listings.changeStock(p, stock ?: 1, HistoryReason.PRODUCT_ADD, "Approved")
        audit.record(caller, "PRODUCT_APPROVE", "Product", p.id, p.shopId, p.productNo)
    }

    private fun reject(caller: Caller, p: Product, reason: String) {
        if (p.reviewStatus != ReviewStatus.REVIEWING) throw ApiException.conflict("NOT_UNDER_REVIEW", "Only products under review can be rejected")
        p.reviewStatus = ReviewStatus.REJECTED
        p.rejectReason = reason.trim()
        p.updatedAt = Instant.now(clock)
        audit.record(caller, "PRODUCT_REJECT", "Product", p.id, p.shopId, reason)
    }

    private fun ban(caller: Caller, p: Product, reason: String) {
        if (p.listingStatus == null) throw ApiException.conflict("NOT_A_LISTING", "Only approved listings can be banned")
        if (p.listingStatus == ListingStatus.BANNED) throw ApiException.conflict("ALREADY_BANNED", "The listing is already banned")
        p.listingStatus = ListingStatus.BANNED
        p.banReason = reason.trim()
        p.updatedAt = Instant.now(clock)
        audit.record(caller, "LISTING_BAN", "Product", p.id, p.shopId, reason)
    }

    private fun unban(caller: Caller, p: Product) {
        if (p.listingStatus != ListingStatus.BANNED && p.banReason == null) throw ApiException.conflict("NOT_BANNED", "The listing is not banned")
        if (p.listingStatus == ListingStatus.BANNED) p.listingStatus = ListingStatus.SELLING
        p.banReason = null
        p.updatedAt = Instant.now(clock)
        audit.record(caller, "LISTING_UNBAN", "Product", p.id, p.shopId)
    }

    private fun product(id: Long) = products.findById(id).orElseThrow { ApiException.notFound("Product") }
}
