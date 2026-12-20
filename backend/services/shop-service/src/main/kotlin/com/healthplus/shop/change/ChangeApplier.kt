package com.healthplus.shop.change

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shop.consign.AssignBody
import com.healthplus.shop.consign.ConsignmentService
import com.healthplus.shop.consign.ConsignorBody
import com.healthplus.shop.consign.ConsignorStatusBody
import com.healthplus.shop.domain.ConsignRequestKind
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
    @Lazy private val orders: com.healthplus.shop.order.OrderLink,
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
            // Orders live in order-service: it runs the approved change.
            ChangeKind.ORDER_ACCEPT, ChangeKind.ORDER_AWAIT_SERVICE, ChangeKind.ORDER_ARRIVED, ChangeKind.ORDER_CANCEL,
            ChangeKind.ORDER_EDIT, ChangeKind.ORDER_DELIVERY_INFO, ChangeKind.ORDER_PRODUCTS, ChangeKind.ORDER_DELIVERY_TIME,
            ChangeKind.ORDER_DELIVERY_FEES, ChangeKind.ORDER_DELIVERER, ChangeKind.ORDER_PRINT, ChangeKind.ORDER_PACK,
            ChangeKind.ORDER_UNPACK, ChangeKind.ORDER_SHIP, ChangeKind.ORDER_LEAVE_SHIPMENT, ChangeKind.ORDER_RETURN,
            ChangeKind.ORDER_REJECT_RETURN ->
                orders.applyChange(com.healthplus.shop.order.ApplyOrderChange(
                    shopId, row.kind.name, id, row.payload?.let { json.readTree(it) }, caller.userId, caller.rolesHeader,
                ))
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

}
