package com.healthplus.app.data.store

import com.healthplus.app.ui.main.AdMenuItem
import com.healthplus.app.ui.main.CensorMenuItem
import com.healthplus.app.ui.main.DeliveryMenuItem
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.FeedbackMenuItem
import com.healthplus.app.ui.main.FinanceMenuItem
import com.healthplus.app.ui.main.MainTab
import com.healthplus.app.ui.main.ReduceMenuItem
import com.healthplus.app.ui.main.StatsMenuItem
import com.healthplus.app.ui.main.SuggestionBoxItem

/**
 * Which shop pages a staff member's role opens (an owner sees everything). Mirrors the server's StaffRules: the
 * server refuses anything else anyway, this only keeps the menus to what will work.
 */
object RoleAccess {
    private fun can(vararg p: String) = AppMode.can(*p)

    fun allowed(tab: MainTab): Boolean = when (tab) {
        MainTab.HOME -> true
        // Every order permission works on the order list (as on the server).
        MainTab.ORDERS -> AppMode.canGroup("ORDER_")
        MainTab.SUGGESTIONS -> AppMode.canGroup("SERVICE_")
        MainTab.PRODUCTS -> AppMode.canGroup("PRODUCT_")
        MainTab.FEEDBACK -> can("SERVICE_PRODUCT_FEEDBACK", "SERVICE_COMPANY_FEEDBACK")
    }

    fun allowed(item: DrawerItem): Boolean = when (item) {
        DrawerItem.HOME, DrawerItem.FAQ, DrawerItem.NOTICES, DrawerItem.SETTINGS -> true
        DrawerItem.PRODUCTS -> AppMode.canGroup("PRODUCT_")
        DrawerItem.ORDER_PROCESSING -> com.healthplus.app.ui.orders.processing.ProcessingTab.entries.any(::allowed)
        DrawerItem.WAREHOUSE -> com.healthplus.app.ui.warehouse.WarehouseTab.entries.any(::allowed)
        DrawerItem.CONSIGNMENT -> com.healthplus.app.ui.warehouse.ConsignTab.entries.any(::allowed)
        DrawerItem.DELIVERY -> DeliveryMenuItem.entries.any(::allowed)
        DrawerItem.REDUCE -> ReduceMenuItem.entries.any(::allowed)
        DrawerItem.AD -> AdMenuItem.entries.any(::allowed)
        DrawerItem.CENSOR -> can("SERVICE_ANNOUNCEMENTS")
        DrawerItem.STATS -> AppMode.canGroup("ANALYZE_")
        DrawerItem.FINANCE -> FinanceMenuItem.entries.any(::allowed)
        DrawerItem.FEEDBACK -> FeedbackMenuItem.entries.any(::allowed)
        DrawerItem.EMPLOYEES -> AppMode.canGroup("EMPLOYEE_")
        DrawerItem.SUGGESTION_BOX -> AppMode.canGroup("SERVICE_")
        DrawerItem.MANAGEMENT_INFO -> AppMode.canGroup("SITE_")
        DrawerItem.FILES -> can("FILES_VIEW")
        DrawerItem.HISTORY -> com.healthplus.app.ui.history.HistoryType.entries.any { it.allowed }
        DrawerItem.SCORE_HISTORY -> can("HISTORY_SCORE")
    }

    fun allowed(item: DeliveryMenuItem): Boolean = when (item) {
        DeliveryMenuItem.ORDERS -> can("ORDER_PENDING_DELIVERY", "ORDER_START_DELIVERY", "DELIVERY_ORDER_SHIPPING")
        // A role sees a page for any of its permissions; within it, it changes only what those allow.
        DeliveryMenuItem.METHOD -> can("DELIVERY_METHOD", "DELIVERY_FEE", "DELIVERY_FREE")
        DeliveryMenuItem.REGION -> can("DELIVERY_REGION", "DELIVERY_REGION_SHIPPING")
        DeliveryMenuItem.COSTS -> can("DELIVERY_TOTAL_COST")
        DeliveryMenuItem.ORDER_SERVICE -> can("ORDER_DELIVERY_FEE")
    }

    /** Products sheet (mirrors StaffRules for /listings, /submissions, /duplicates, /photo-requests, /lowest-price). */
    fun allowed(item: com.healthplus.app.domain.ProductMenuItem): Boolean = when (item) {
        com.healthplus.app.domain.ProductMenuItem.APPROVED -> allowed(MainTab.PRODUCTS)
        com.healthplus.app.domain.ProductMenuItem.DUPLICATES -> can("PRODUCT_DUPLICATE")
        com.healthplus.app.domain.ProductMenuItem.UNDER_REVIEW -> can("PRODUCT_LOAD", "PRODUCT_INQUIRY")
        com.healthplus.app.domain.ProductMenuItem.PHOTOGRAPHY -> can("PRODUCT_EDIT")
        com.healthplus.app.domain.ProductMenuItem.LOWEST_PRICE -> can("PRODUCT_LOWEST_PRICE")
    }

    fun allowed(item: ReduceMenuItem): Boolean = when (item) {
        ReduceMenuItem.NORMAL, ReduceMenuItem.POINTS -> can("PRODUCT_PRICE")
        ReduceMenuItem.BUNDLE -> can("AD_BUNDLES", "AD_BUNDLE_EDIT")
        ReduceMenuItem.LOWEST -> can("AD_PRIORITY", "PRODUCT_LOWEST_PRICE")
    }

    fun allowed(item: AdMenuItem): Boolean = when (item) {
        AdMenuItem.CLASSIFICATION -> can("AD_CATEGORY")
        else -> AppMode.canGroup("AD_")
    }

    fun allowed(item: CensorMenuItem): Boolean = can("SERVICE_ANNOUNCEMENTS")

    fun allowed(item: StatsMenuItem): Boolean = when (item) {
        StatsMenuItem.PRODUCTS -> can("ANALYZE_PRODUCTS")
        StatsMenuItem.EARNING -> can("ANALYZE_EARNINGS")
        StatsMenuItem.ORDERS -> can("ANALYZE_ORDERS")
        StatsMenuItem.CLIENTS -> can("ANALYZE_CLIENTS")
        StatsMenuItem.VISITORS -> can("ANALYZE_VISITORS")
        StatsMenuItem.DELIVERERS -> can("ANALYZE_DELIVERY")
        StatsMenuItem.EMPLOYEES -> can("ANALYZE_STAFF")
        StatsMenuItem.PRODUCT_TYPES -> can("ANALYZE_PRODUCT_TYPES")
        StatsMenuItem.MONTHLY -> can("ANALYZE_MONTHLY")
        StatsMenuItem.INVENTORY -> can("ANALYZE_INVENTORY")
        StatsMenuItem.PRICE_COMPARE -> can("ANALYZE_PRICE_COMPARE")
        StatsMenuItem.DOWNLOAD -> can("ANALYZE_DOWNLOAD")
        StatsMenuItem.SUMMARY, StatsMenuItem.SEARCH_COUNT -> can("ANALYZE_COMPREHENSIVE")
        StatsMenuItem.DELIVERY_REGIONS -> can("ANALYZE_DELIVERY")
    }

    fun allowed(item: FinanceMenuItem): Boolean = when (item) {
        FinanceMenuItem.WALLET -> can("FINANCE_WALLET", "FINANCE_WALLET_MANAGE")
        FinanceMenuItem.SALES_REPORT -> can("FINANCE_SALES_VIEW", "FINANCE_SALES_DOWNLOAD")
        FinanceMenuItem.BILLS -> can("FINANCE_INVOICES", "FINANCE_INVOICE_STATUS")
    }

    fun allowed(item: FeedbackMenuItem): Boolean = when (item) {
        FeedbackMenuItem.PRODUCT -> can("SERVICE_PRODUCT_FEEDBACK")
        FeedbackMenuItem.COMPANY -> can("SERVICE_COMPANY_FEEDBACK")
    }

    fun allowed(tab: com.healthplus.app.ui.warehouse.WarehouseTab): Boolean = when (tab) {
        com.healthplus.app.ui.warehouse.WarehouseTab.STOCK -> AppMode.canGroup("STORAGE_") || can("PRODUCT_INVENTORY")
        com.healthplus.app.ui.warehouse.WarehouseTab.RECEIPTS -> can("STORAGE_MANAGEMENT", "STORAGE_VERIFICATION")
        com.healthplus.app.ui.warehouse.WarehouseTab.RETURNS -> can("STORAGE_RETURNS", "ORDER_RETURNS")
    }

    fun allowed(tab: com.healthplus.app.ui.warehouse.ConsignTab): Boolean = when (tab) {
        com.healthplus.app.ui.warehouse.ConsignTab.CONSIGNORS -> can("CONSIGN_CONSIGNORS")
        com.healthplus.app.ui.warehouse.ConsignTab.PRODUCTS -> can("CONSIGN_PRODUCTS")
        com.healthplus.app.ui.warehouse.ConsignTab.REQUESTS -> can("CONSIGN_INVENTORY_REQUESTS", "CONSIGN_PRICE_REQUESTS", "CONSIGN_PAYMENT_REQUESTS")
        com.healthplus.app.ui.warehouse.ConsignTab.FINANCE -> can("CONSIGN_FINANCE")
        com.healthplus.app.ui.warehouse.ConsignTab.REFUNDS -> can("CONSIGN_REFUNDS", "CONSIGN_FINANCE")
    }

    fun allowed(tab: com.healthplus.app.ui.orders.processing.ProcessingTab): Boolean = when (tab) {
        com.healthplus.app.ui.orders.processing.ProcessingTab.PRINT -> can("ORDER_PRINT", "ORDER_PRINT_STATUS")
        com.healthplus.app.ui.orders.processing.ProcessingTab.PACK -> can("ORDER_PACKING")
        com.healthplus.app.ui.orders.processing.ProcessingTab.SHIP -> can("ORDER_CONSOLIDATE")
        com.healthplus.app.ui.orders.processing.ProcessingTab.RETURNS -> can("ORDER_RETURNS")
        com.healthplus.app.ui.orders.processing.ProcessingTab.DOWNLOAD -> can("ORDER_DOWNLOAD")
    }

    /** Order processing actions (the server checks them too). */
    val printOrders: Boolean get() = can("ORDER_PRINT")
    val setPrintStatus: Boolean get() = can("ORDER_PRINT_STATUS")

    /** Order detail actions (mirrors the server's order rules). */
    val cancelOrders: Boolean get() = can("ORDER_CANCEL")
    val startDelivery: Boolean get() = can("ORDER_START_DELIVERY", "ORDER_ASSIGN")
    val acceptOrders: Boolean get() = can("ORDER_ACCEPT")
    val completeDelivery: Boolean get() = can("ORDER_COMPLETE")
    val assignDeliverer: Boolean get() = can("ORDER_ASSIGN")
    val changeDeliverer: Boolean get() = can("ORDER_CHANGE_DELIVERER")
    val orderHistory: Boolean get() = can("ORDER_HISTORY")
    /** Opening an order's details (mirrors the server's ORDER_DETAIL_READERS). */
    val orderDetails: Boolean get() = can("ORDER_PROGRESS", "ORDER_DETAILS", "ORDER_HISTORY", "ORDER_CANCEL", "ORDER_ACCEPT", "ORDER_ASSIGN",
        "ORDER_CHANGE_DELIVERER", "ORDER_START_DELIVERY", "ORDER_COMPLETE", "ORDER_DELIVERY_TIME", "ORDER_DELIVERY_INFO", "ORDER_ITEMS")
    val editOrderItems: Boolean get() = can("ORDER_ITEMS")
    val editDeliveryInfo: Boolean get() = can("ORDER_DELIVERY_INFO")
    val editDeliveryTime: Boolean get() = can("ORDER_DELIVERY_TIME")
    val resumeOperations: Boolean get() = can("ORDER_ACCEPT")

    /** Product actions (mirrors StaffRules for /listings and /submissions). */
    val editProducts: Boolean get() = can("PRODUCT_EDIT")
    val loadProducts: Boolean get() = can("PRODUCT_LOAD")
    val setPrice: Boolean get() = can("PRODUCT_PRICE")
    val setTrashClass: Boolean get() = can("PRODUCT_TRASH")
    val moveToTrash: Boolean get() = can("PRODUCT_TO_TRASH")
    val restoreProducts: Boolean get() = can("PRODUCT_RESTORE")
    val deleteProducts: Boolean get() = can("PRODUCT_DELETE")
    val featureProducts: Boolean get() = can("PRODUCT_FEATURED")
    val previewProducts: Boolean get() = can("PRODUCT_PREVIEW")
    val resetProducts: Boolean get() = can("PRODUCT_RESET")
    val productHints: Boolean get() = can("PRODUCT_HINTS")
    val downloadProducts: Boolean get() = can("PRODUCT_DOWNLOAD")
    val downloadInventory: Boolean get() = can("PRODUCT_INVENTORY_DOWNLOAD")
    val downloadSales: Boolean get() = can("FINANCE_SALES_DOWNLOAD")

    /** Employee management actions (mirrors StaffRules for /staff and /roles). */
    val addStaff: Boolean get() = can("EMPLOYEE_ADD")
    val approveStaff: Boolean get() = can("EMPLOYEE_APPROVAL")
    val editStaff: Boolean get() = can("EMPLOYEE_EDIT")
    val staffPasswords: Boolean get() = can("EMPLOYEE_PASSWORD")
    val manageRoles: Boolean get() = can("EMPLOYEE_ROLES")

    /** Warehouse actions (the server checks them too). */
    val adjustStock: Boolean get() = can("PRODUCT_INVENTORY", "STORAGE_MANAGEMENT")
    val receiveGoods: Boolean get() = can("STORAGE_MANAGEMENT", "STORAGE_VERIFICATION")
    val verifyGoods: Boolean get() = can("STORAGE_VERIFICATION")
    val processReturns: Boolean get() = can("STORAGE_RETURNS")

    fun allowed(kind: com.healthplus.app.data.warehouse.ConsignKind): Boolean = when (kind) {
        com.healthplus.app.data.warehouse.ConsignKind.INVENTORY -> can("CONSIGN_INVENTORY_REQUESTS")
        com.healthplus.app.data.warehouse.ConsignKind.PRICE -> can("CONSIGN_PRICE_REQUESTS")
        com.healthplus.app.data.warehouse.ConsignKind.PAYMENT -> can("CONSIGN_PAYMENT_REQUESTS")
    }

    fun allowed(item: SuggestionBoxItem): Boolean = AppMode.canGroup("SERVICE_")

    /** Home page sections. */
    val homeOrders: Boolean get() = can("ORDER_PROGRESS", "ANALYZE_ORDERS", "ANALYZE_COMPREHENSIVE")
    val homeSales: Boolean get() = can("FINANCE_SALES_VIEW", "ANALYZE_EARNINGS", "ANALYZE_COMPREHENSIVE")
    val homeQuestions: Boolean get() = can("PRODUCT_QA", "SERVICE_RESPOND")
    val balance: Boolean get() = can("FINANCE_WALLET", "FINANCE_WALLET_MANAGE")
}
