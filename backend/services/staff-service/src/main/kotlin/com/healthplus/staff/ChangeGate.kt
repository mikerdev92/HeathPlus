package com.healthplus.staff

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.common.error.ApiException
import com.healthplus.kit.Caller
import com.healthplus.staff.clients.PendingChange
import com.healthplus.staff.clients.ShopClient
import com.healthplus.staff.clients.SubmitChange
import com.healthplus.staff.domain.MessageReview
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service

/**
 * Shop live writes wait for the Administration Department: staff and role changes are sent to the shared change
 * queue (in shops-service) instead of applied, and run here when approved ([InternalStaffController.applyChange]).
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

    fun pendingFor(shopId: Long, entityType: String, ids: Collection<Long>): Map<Long, PendingChange> {
        if (!gate || ids.isEmpty()) return emptyMap()
        return try {
            shops.pendingChanges(shopId, entityType, ids.toList()).mapNotNull { c -> c.entityId?.let { it to c } }.toMap()
        } catch (e: Exception) {
            emptyMap() // the list still shows; only the "waiting for approval" marks are missing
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

fun StaffView.queued(c: PendingChange) = copy(review = MessageReview.valueOf(c.review), pendingKind = c.kind, pendingSummary = c.summary)
fun RoleView.queued(c: PendingChange) = copy(review = MessageReview.valueOf(c.review), pendingKind = c.kind, pendingSummary = c.summary)
