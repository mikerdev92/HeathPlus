package com.healthplus.products.product

import com.healthplus.common.error.ApiException
import com.healthplus.kit.Caller
import com.healthplus.products.domain.ProductRepository
import com.healthplus.products.support.Auditor
import com.healthplus.products.support.ChangeGate
import com.healthplus.products.support.Pictures
import com.healthplus.products.support.queued
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import javax.validation.constraints.NotBlank
import javax.validation.constraints.Size

data class PictureRequest(@field:NotBlank @field:Size(max = 120) val key: String)

/** Products → pictures: add an approved picture of the shop's media to a listing, or take pictures off it. */
@Service
class PictureService(
    private val products: ProductRepository,
    private val pictures: Pictures,
    private val audit: Auditor,
    private val clock: Clock,
    @Lazy private val changes: ChangeGate,
) {
    /** Adds the picture to the gallery (cover if it has none); a null key takes every picture off. */
    @Transactional
    fun setPicture(caller: Caller, shopId: Long, productId: Long, key: String?, applyApproved: Boolean = false): ProductView {
        val p = products.findByIdAndShopId(productId, shopId) ?: throw ApiException.notFound("Product")
        if (changes.shouldQueue(applyApproved)) {
            return p.view().queued(
                changes.submit(caller, shopId, "LISTING_PICTURE", "Product", productId, "${p.name}: picture", mapOf("key" to key)),
            )
        }
        if (key == null) {
            pictures.clearGallery(p.id!!)
            p.imageUrl = null
        } else {
            val keys = pictures.addToGallery(shopId, p.id!!, key)
            p.imageUrl = Pictures.PATH + (keys.firstOrNull() ?: key)
        }
        p.updatedAt = Instant.now(clock)
        audit.record(caller, "LISTING_PICTURE", "Product", productId, shopId, key ?: "none")
        return p.view()
    }

    @Transactional
    fun removePicture(caller: Caller, shopId: Long, productId: Long, key: String, applyApproved: Boolean = false): ProductView {
        val p = products.findByIdAndShopId(productId, shopId) ?: throw ApiException.notFound("Product")
        if (changes.shouldQueue(applyApproved)) {
            return p.view().queued(
                changes.submit(caller, shopId, "LISTING_PICTURE_REMOVE", "Product", productId, "${p.name}: remove picture", mapOf("key" to key)),
            )
        }
        val next = pictures.removeFromGallery(p.id!!, key)
        p.imageUrl = next.firstOrNull()?.let { Pictures.PATH + it }
        p.updatedAt = Instant.now(clock)
        audit.record(caller, "LISTING_PICTURE", "Product", productId, shopId, "remove $key")
        return p.view()
    }
}
