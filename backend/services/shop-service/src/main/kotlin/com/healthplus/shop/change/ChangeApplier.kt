package com.healthplus.shop.change

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shop.consign.AssignBody
import com.healthplus.shop.consign.ConsignmentService
import com.healthplus.shop.consign.ConsignorBody
import com.healthplus.shop.consign.ConsignorStatusBody
import com.healthplus.shop.domain.ConsignRequestKind
import com.healthplus.shop.order.CancelRequest
import com.healthplus.shop.order.DeliveryFeeRequest
import com.healthplus.shop.order.DeliveryInfoRequest
import com.healthplus.shop.order.DeliveryTimeRequest
import com.healthplus.shop.order.IdsRequest
import com.healthplus.shop.order.OrderEditRequest
import com.healthplus.shop.order.OrderProcessingService
import com.healthplus.shop.order.OrderService
import com.healthplus.shop.order.ProductsEditRequest
import com.healthplus.shop.order.RejectReturnRequest
import com.healthplus.shop.order.ReturnRequest
import com.healthplus.shop.settings.DeliverySettingsBody
import com.healthplus.shop.settings.RegionServiceBody
import com.healthplus.shop.settings.ShopSettingsService
import com.healthplus.shop.support.Caller
import com.healthplus.shop.warehouse.ReasonBody
import com.healthplus.shop.warehouse.WarehouseService
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component

/** Runs the original shop action after Administration Department approval (applyApproved so it does not queue again). */
@Component
class ChangeApplier(
    private val json: ObjectMapper,
    @Lazy private val catalog: com.healthplus.shop.catalog.ProductCatalog,
    @Lazy private val orders: OrderService,
    @Lazy private val processing: OrderProcessingService,
    @Lazy private val settings: ShopSettingsService,
    @Lazy private val staff: com.healthplus.shop.staff.StaffDirectory,
    @Lazy private val warehouse: WarehouseService,
    @Lazy private val consign: ConsignmentService,
) {
    fun apply(caller: Caller, row: ShopChangeRequest) {
        val shopId = row.shopId
        val id = row.entityId
        when (row.kind) {
            // Listings and trash classes live in products-service: it runs the approved change.
            ChangeKind.LISTING_PRICE, ChangeKind.LISTING_INVENTORY, ChangeKind.LISTING_EDIT, ChangeKind.LISTING_TRASH,
            ChangeKind.LISTING_RESTORE, ChangeKind.LISTING_UNBAN, ChangeKind.LISTING_DELETE, ChangeKind.LISTING_FEATURED,
            ChangeKind.LISTING_HINTS, ChangeKind.LISTING_RESET, ChangeKind.LISTING_PICTURE, ChangeKind.LISTING_PICTURE_REMOVE,
            ChangeKind.LISTING_TRASH_CLASS, ChangeKind.TRASH_CLASS_SAVE, ChangeKind.TRASH_CLASS_DELETE ->
                catalog.applyChange(com.healthplus.shop.catalog.ApplyProductChange(
                    shopId, row.kind.name, id, row.payload?.let { json.readTree(it) }, caller.userId, caller.rolesHeader,
                ))
            ChangeKind.ORDER_ACCEPT -> orders.accept(caller, shopId, id!!, true)
            ChangeKind.ORDER_AWAIT_SERVICE -> orders.awaitService(caller, shopId, id!!, true)
            ChangeKind.ORDER_ARRIVED -> orders.arrive(caller, shopId, id!!, true)
            ChangeKind.ORDER_CANCEL -> orders.cancel(caller, shopId, id!!, body<CancelRequest>(row).reason, true)
            ChangeKind.ORDER_EDIT -> orders.edit(caller, shopId, id!!, body(row), true)
            ChangeKind.ORDER_DELIVERY_INFO -> orders.editDelivery(caller, shopId, id!!, body(row), true)
            ChangeKind.ORDER_PRODUCTS -> orders.editProducts(caller, shopId, id!!, body(row), true)
            ChangeKind.ORDER_DELIVERY_TIME -> orders.editDeliveryTime(caller, shopId, id!!, body<DeliveryTimeRequest>(row).at!!, true)
            ChangeKind.ORDER_DELIVERY_FEES -> body<DeliveryFeeRequest>(row).let { orders.editDeliveryFees(caller, shopId, it.ids, it.fee!!, true) }
            ChangeKind.ORDER_DELIVERER -> orders.setDeliverer(caller, shopId, id!!, body<DelivererBody>(row).delivererId, true)
            ChangeKind.ORDER_PRINT -> {
                val tree = json.readTree(row.payload ?: "{}")
                val ids = tree.path("ids").map { it.asLong() }
                if (tree.has("printed")) processing.setPrintStatus(caller, shopId, ids, tree.get("printed").asBoolean(), true)
                else processing.markPrinted(caller, shopId, ids, true)
            }
            ChangeKind.ORDER_PACK -> processing.pack(caller, shopId, id!!, true)
            ChangeKind.ORDER_UNPACK -> processing.unpack(caller, shopId, id!!, true)
            ChangeKind.ORDER_SHIP -> processing.shipTogether(caller, shopId, body<IdsRequest>(row).ids, true)
            ChangeKind.ORDER_LEAVE_SHIPMENT -> processing.leaveShipment(caller, shopId, id!!, true)
            ChangeKind.ORDER_RETURN -> processing.returnItems(caller, shopId, id!!, body(row), true)
            ChangeKind.ORDER_REJECT_RETURN -> processing.rejectReturn(caller, shopId, id!!, body(row), true)
            ChangeKind.DELIVERY_SETTINGS -> settings.saveDelivery(caller, shopId, body(row), true)
            ChangeKind.REGION_SAVE -> settings.saveRegion(caller, shopId, id, body(row), true)
            ChangeKind.REGION_DELETE -> settings.deleteRegion(caller, shopId, id!!, true)
            // Staff and roles live in staff-service: it runs the approved change.
            ChangeKind.STAFF_CREATE, ChangeKind.STAFF_UPDATE, ChangeKind.STAFF_DELETE, ChangeKind.STAFF_PASSWORD,
            ChangeKind.STAFF_STATUS, ChangeKind.ROLE_CREATE, ChangeKind.ROLE_UPDATE, ChangeKind.ROLE_DELETE ->
                staff.applyChange(com.healthplus.shop.staff.ApplyChangeDto(
                    shopId, row.kind.name, id, row.payload?.let { json.readTree(it) }, caller.userId, caller.rolesHeader,
                ))
            ChangeKind.RECEIPT_VERIFY -> warehouse.verify(caller, shopId, id!!, true)
            ChangeKind.RECEIPT_REJECT -> warehouse.reject(caller, shopId, id!!, body<ReasonBody>(row).reason, true)
            ChangeKind.RETURN_RESTOCK -> warehouse.restock(caller, shopId, id!!, body<ReasonBody>(row).reason, true)
            ChangeKind.RETURN_DISCARD -> warehouse.discard(caller, shopId, id!!, body<ReasonBody>(row).reason, true)
            ChangeKind.CONSIGNOR_CREATE -> consign.create(caller, shopId, body(row), true)
            ChangeKind.CONSIGNOR_UPDATE -> consign.update(caller, shopId, id!!, body(row), true)
            ChangeKind.CONSIGNOR_STATUS -> consign.setStatus(caller, shopId, id!!, body<ConsignorStatusBody>(row).status!!, true)
            ChangeKind.CONSIGN_ASSIGN -> consign.assign(caller, shopId, id!!, body<AssignBody>(row).consignorId, true)
            ChangeKind.CONSIGN_APPROVE -> consign.approve(caller, shopId, kindOf(row), id!!, true)
            ChangeKind.CONSIGN_REJECT -> consign.reject(caller, shopId, kindOf(row), id!!, body<ReasonBody>(row).reason, true)
        }
    }

    private inline fun <reified T> body(row: ShopChangeRequest): T =
        json.readValue(row.payload ?: "{}", T::class.java)

    private fun kindOf(row: ShopChangeRequest): ConsignRequestKind =
        json.readTree(row.payload ?: "{}").path("kind").asText("INVENTORY").let { ConsignRequestKind.valueOf(it) }

    private data class DelivererBody(val delivererId: Long? = null)
}
