package com.healthplus.shops.change

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shops.settings.DeliverySettingsBody
import com.healthplus.shops.settings.RegionServiceBody
import com.healthplus.shops.settings.ShopSettingsService
import com.healthplus.shops.support.Caller
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component

/** Runs the original shop action after Administration Department approval (applyApproved so it does not queue again). */
@Component
class ChangeApplier(
    private val json: ObjectMapper,
    @Lazy private val catalog: com.healthplus.shops.catalog.ProductCatalog,
    @Lazy private val orders: com.healthplus.shops.order.OrderLink,
    @Lazy private val settings: ShopSettingsService,
    @Lazy private val staff: com.healthplus.shops.staff.StaffDirectory,
    @Lazy private val warehouse: WarehouseLink,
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
                catalog.applyChange(com.healthplus.shops.catalog.ApplyProductChange(
                    shopId, row.kind.name, id, row.payload?.let { json.readTree(it) }, caller.userId, caller.rolesHeader,
                ))
            // Orders live in order-service: it runs the approved change.
            ChangeKind.ORDER_ACCEPT, ChangeKind.ORDER_AWAIT_SERVICE, ChangeKind.ORDER_ARRIVED, ChangeKind.ORDER_CANCEL,
            ChangeKind.ORDER_EDIT, ChangeKind.ORDER_DELIVERY_INFO, ChangeKind.ORDER_PRODUCTS, ChangeKind.ORDER_DELIVERY_TIME,
            ChangeKind.ORDER_DELIVERY_FEES, ChangeKind.ORDER_DELIVERER, ChangeKind.ORDER_PRINT, ChangeKind.ORDER_PACK,
            ChangeKind.ORDER_UNPACK, ChangeKind.ORDER_SHIP, ChangeKind.ORDER_LEAVE_SHIPMENT, ChangeKind.ORDER_RETURN,
            ChangeKind.ORDER_REJECT_RETURN ->
                orders.applyChange(com.healthplus.shops.order.ApplyOrderChange(
                    shopId, row.kind.name, id, row.payload?.let { json.readTree(it) }, caller.userId, caller.rolesHeader,
                ))
            ChangeKind.DELIVERY_SETTINGS -> settings.saveDelivery(caller, shopId, body(row), true)
            ChangeKind.REGION_SAVE -> settings.saveRegion(caller, shopId, id, body(row), true)
            ChangeKind.REGION_DELETE -> settings.deleteRegion(caller, shopId, id!!, true)
            // Staff and roles live in staff-service: it runs the approved change.
            ChangeKind.STAFF_CREATE, ChangeKind.STAFF_UPDATE, ChangeKind.STAFF_DELETE, ChangeKind.STAFF_PASSWORD,
            ChangeKind.STAFF_STATUS, ChangeKind.ROLE_CREATE, ChangeKind.ROLE_UPDATE, ChangeKind.ROLE_DELETE ->
                staff.applyChange(com.healthplus.shops.staff.ApplyChangeDto(
                    shopId, row.kind.name, id, row.payload?.let { json.readTree(it) }, caller.userId, caller.rolesHeader,
                ))
            // Warehouse and consignment live in warehouse-service: it runs the approved change.
            ChangeKind.RECEIPT_VERIFY, ChangeKind.RECEIPT_REJECT, ChangeKind.RETURN_RESTOCK, ChangeKind.RETURN_DISCARD,
            ChangeKind.CONSIGNOR_CREATE, ChangeKind.CONSIGNOR_UPDATE, ChangeKind.CONSIGNOR_STATUS, ChangeKind.CONSIGN_ASSIGN,
            ChangeKind.CONSIGN_APPROVE, ChangeKind.CONSIGN_REJECT ->
                warehouse.applyChange(ApplyWarehouseChange(
                    shopId, row.kind.name, id, row.payload?.let { json.readTree(it) }, caller.userId, caller.rolesHeader,
                ))
        }
    }

    private inline fun <reified T> body(row: ShopChangeRequest): T =
        json.readValue(row.payload ?: "{}", T::class.java)


}

data class ApplyWarehouseChange(
    val shopId: Long, val kind: String, val entityId: Long?, val payload: com.fasterxml.jackson.databind.JsonNode?, val actorId: Long?, val actorRoles: String,
)

@org.springframework.cloud.openfeign.FeignClient(name = "warehouse-service", url = "\${healthplus.services.warehouse-service}", primary = false)
interface WarehouseClient {
    /** A warehouse or consignment change the Administration Department approved. */
    @org.springframework.web.bind.annotation.PostMapping("/internal/changes/actions/apply")
    fun applyChange(@org.springframework.web.bind.annotation.RequestBody req: ApplyWarehouseChange)
}

@Component
class WarehouseLink(private val client: WarehouseClient) {
    fun applyChange(req: ApplyWarehouseChange) = try {
        client.applyChange(req)
    } catch (e: com.healthplus.common.error.ApiException) {
        throw e
    } catch (e: Exception) {
        throw com.healthplus.common.error.ApiException(503, "WAREHOUSE_SERVICE_UNAVAILABLE", "The warehouse cannot be changed right now; try again")
    }
}
