package com.healthplus.products.support

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.common.error.ApiException
import com.healthplus.kit.Caller
import com.healthplus.products.clients.PendingChange
import com.healthplus.products.clients.ShopClient
import com.healthplus.products.clients.SubmitChange
import com.healthplus.products.domain.MessageReview
import com.healthplus.products.outbox.Outbox
import com.healthplus.products.product.ProductView
import com.healthplus.products.sync.ProductSync
import feign.FeignException
import org.springframework.beans.factory.annotation.Value
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service

/** Audit entries go to the platform audit log (shops-service) through the outbox, with the change. */
@Component
class Auditor(private val outbox: Outbox) {
    fun record(actor: Caller, action: String, entityType: String, entityId: Any?, shopId: Long?, detail: String? = null) =
        outbox.audit(actor, action, entityType, entityId, shopId, detail)
}

/**
 * Shop live writes wait for the Administration Department: product changes are sent to the shared change queue (in
 * shops-service) instead of applied, and run here when approved ([com.healthplus.products.api.InternalProductController]).
 * Tests turn the gate off ([healthplus.shop.changes.gate]).
 */
@Service
class ChangeGate(
    private val shops: ShopClient,
    private val json: ObjectMapper,
    @Value("\${healthplus.shop.changes.gate:true}") private val gate: Boolean,
) {
    fun shouldQueue(applyApproved: Boolean): Boolean = gate && !applyApproved

    fun submit(caller: Caller, shopId: Long, kind: String, entityType: String, entityId: Long?, summary: String, payload: Any?): PendingChange =
        call { shops.submitChange(SubmitChange(shopId, caller.userId, caller.rolesHeader, kind, entityType, entityId, summary, payload?.let { json.valueToTree(it) })) }

    /** The latest waiting change of each entity. */
    fun pendingFor(shopId: Long, entityType: String, ids: Collection<Long>): Map<Long, PendingChange> =
        pendingRows(shopId, entityType, ids).groupBy { it.entityId }.mapNotNull { (id, rows) -> id?.let { it to rows.last() } }.toMap()

    fun pendingRows(shopId: Long, entityType: String, ids: Collection<Long>): List<PendingChange> {
        if (!gate || ids.isEmpty()) return emptyList()
        return try {
            shops.pendingChanges(shopId, entityType, ids.toList())
        } catch (e: Exception) {
            emptyList() // the list still shows; only the "waiting for approval" marks are missing
        }
    }

    private fun <T> call(block: () -> T): T = try {
        block()
    } catch (e: ApiException) {
        throw e
    } catch (e: Exception) {
        throw ApiException(503, "SHOP_SERVICE_UNAVAILABLE", "Cannot send the change for approval right now; try again")
    }
}

fun ProductView.queued(c: PendingChange) = copy(review = MessageReview.valueOf(c.review), pendingKind = c.kind, pendingSummary = c.summary)

/**
 * Product pictures: the keys of approved files in the shop's media, cover first. The files themselves (and their
 * review) are media-service's; a key is checked there before it is used.
 */
@Component
class Pictures(
    private val jdbc: JdbcTemplate,
    private val media: com.healthplus.products.clients.MediaClient,
    private val sync: ProductSync,
) {
    fun imagesOf(productId: Long): List<String> = keysOf(productId).map { PATH + it }

    fun imagesOf(productIds: Collection<Long>): Map<Long, List<String>> {
        if (productIds.isEmpty()) return emptyMap()
        val out = linkedMapOf<Long, MutableList<String>>()
        productIds.distinct().chunked(900).forEach { chunk ->
            jdbc.query(
                "SELECT product_id, media_key FROM product_images WHERE product_id IN (${chunk.joinToString(",") { "?" }}) ORDER BY product_id, position, id",
                { rs -> out.getOrPut(rs.getLong(1)) { mutableListOf() } += PATH + rs.getString(2) },
                *chunk.toTypedArray(),
            )
        }
        return out
    }

    fun approvedUrl(shopId: Long, key: String): String = PATH + requireApprovedImage(shopId, key).key

    /** Replaces the product gallery with [keys] (empty = none). Cover is the first key. */
    fun setGallery(shopId: Long, productId: Long, keys: List<String>): List<String> {
        val unique = keys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (unique.size > MAX_IMAGES) throw ApiException.badRequest("TOO_MANY_IMAGES", "A product can show at most $MAX_IMAGES pictures")
        unique.forEach { requireApprovedImage(shopId, it) }
        replaceImages(productId, unique)
        return unique
    }

    /** Adds [key] to the gallery if it is not there yet; returns the gallery keys. */
    fun addToGallery(shopId: Long, productId: Long, key: String): List<String> {
        requireApprovedImage(shopId, key)
        val current = keysOf(productId)
        if (key in current) return current
        if (current.size >= MAX_IMAGES) throw ApiException.badRequest("TOO_MANY_IMAGES", "A product can show at most $MAX_IMAGES pictures")
        replaceImages(productId, current + key)
        return current + key
    }

    fun removeFromGallery(productId: Long, key: String): List<String> {
        val next = keysOf(productId).filter { it != key }
        replaceImages(productId, next)
        return next
    }

    fun clearGallery(productId: Long) = replaceImages(productId, emptyList())

    /** Copy a source product's gallery onto a newly created listing (catalogue keys need not belong to this shop). */
    fun copyImages(fromProductId: Long, toProductId: Long) {
        val keys = keysOf(fromProductId)
        replaceImages(toProductId, keys)
        if (keys.isNotEmpty()) jdbc.update("UPDATE products SET image_url = ? WHERE id = ?", PATH + keys.first(), toProductId)
    }

    /** An approved picture of this shop, or IMAGE_NOT_APPROVED / BAD_TYPE. */
    fun requireApprovedImage(shopId: Long, key: String): com.healthplus.products.clients.MediaInfo {
        val f = try {
            media.media(shopId, key)
        } catch (e: FeignException.NotFound) {
            throw ApiException.notFound("File")
        } catch (e: ApiException) {
            throw e // media-service's own answer (404 File), decoded from its error envelope
        } catch (e: Exception) {
            throw ApiException(503, "MEDIA_SERVICE_UNAVAILABLE", "Cannot check the picture right now; try again")
        }
        if (f.kind != "IMAGE") throw ApiException.badRequest("BAD_TYPE", "Only a picture can be used here")
        if (f.reviewStatus != "APPROVED") {
            throw ApiException.conflict("IMAGE_NOT_APPROVED", "Only pictures the admin has approved can be used on products and ads")
        }
        return f
    }

    private fun keysOf(productId: Long): List<String> = jdbc.query(
        "SELECT media_key FROM product_images WHERE product_id = ? ORDER BY position, id",
        { rs, _ -> rs.getString(1) }, productId,
    )

    private fun replaceImages(productId: Long, keys: List<String>) {
        jdbc.update("DELETE FROM product_images WHERE product_id = ?", productId)
        keys.forEachIndexed { i, k ->
            jdbc.update("INSERT INTO product_images (product_id, media_key, position) VALUES (?, ?, ?)", productId, k, i)
        }
        sync.changed(productId)
    }

    companion object {
        /** Media are served by shops-service at this path (through the gateway). */
        const val PATH = "/api/shop/media/"
        const val MAX_IMAGES = 8
    }
}
