package com.healthplus.kit.access

import org.springframework.http.HttpMethod
import org.springframework.util.AntPathMatcher

/** The app's built-in roles; role_no = ordinal + 1 (android EmployeeRole.id). Shop roles start at 100. */
enum class BuiltinRole { MANAGER, PHARMACIST, CASHIER, WAREHOUSE, CUSTOMER_SERVICE, DELIVERER;

    val roleNo: Long get() = ordinal + 1L
}


/**
 * Permissions a shop role can grant, by area. Generated from android domain/Employee.kt `Permission` (keep in sync:
 * the app shows these names). Default sets of the built-in roles mirror android data/employee/EmployeeRepository.kt.
 */
object Permissions {
    val GROUPS: Map<String, List<String>> = linkedMapOf(
        "ORDER" to listOf("ORDER_PROGRESS", "ORDER_DETAILS", "ORDER_HISTORY", "ORDER_CANCEL", "ORDER_ACCEPT", "ORDER_ASSIGN", "ORDER_PENDING_DELIVERY", "ORDER_CHANGE_DELIVERER", "ORDER_START_DELIVERY", "ORDER_COMPLETE", "ORDER_DELIVERY_TIME", "ORDER_DELIVERY_INFO", "ORDER_DELIVERY_FEE", "ORDER_ITEMS", "ORDER_PRINT_STATUS", "ORDER_PRINT", "ORDER_CONSOLIDATE", "ORDER_PACKING", "ORDER_RETURNS", "ORDER_DOWNLOAD"),
        "DELIVERY" to listOf("DELIVERY_FEE", "DELIVERY_REGION", "DELIVERY_METHOD", "DELIVERY_REGION_SHIPPING", "DELIVERY_FREE", "DELIVERY_ORDER_SHIPPING", "DELIVERY_TOTAL_COST"),
        "PRODUCTS" to listOf("PRODUCT_INQUIRY", "PRODUCT_LOAD", "PRODUCT_EDIT", "PRODUCT_TRASH", "PRODUCT_TO_TRASH", "PRODUCT_RESTORE", "PRODUCT_DELETE", "PRODUCT_DUPLICATE", "PRODUCT_FEATURED", "PRODUCT_PREVIEW", "PRODUCT_RESET", "PRODUCT_DOWNLOAD", "PRODUCT_INVENTORY", "PRODUCT_INVENTORY_DOWNLOAD", "PRODUCT_PRICE", "PRODUCT_QA", "PRODUCT_HINTS", "PRODUCT_LOWEST_PRICE"),
        "STORAGE" to listOf("STORAGE_MANAGEMENT", "STORAGE_VERIFICATION", "STORAGE_RETURNS"),
        "SERVICE" to listOf("SERVICE_ANNOUNCEMENTS", "SERVICE_WRITE_FEEDBACK", "SERVICE_RESPOND", "SERVICE_PRODUCT_FEEDBACK", "SERVICE_COMPANY_FEEDBACK", "SERVICE_MORE_ITEMS"),
        "FINANCIAL" to listOf("FINANCE_SALES_VIEW", "FINANCE_SALES_DOWNLOAD", "FINANCE_INVOICES", "FINANCE_INVOICE_STATUS", "FINANCE_WALLET", "FINANCE_WALLET_MANAGE"),
        "AD" to listOf("AD_BUNDLES", "AD_BUNDLE_EDIT", "AD_PRIORITY", "AD_CATEGORY", "AD_WALLET"),
        "EMPLOYEE" to listOf("EMPLOYEE_VIEW", "EMPLOYEE_ADD", "EMPLOYEE_APPROVAL", "EMPLOYEE_EDIT", "EMPLOYEE_PASSWORD", "EMPLOYEE_ROLES"),
        "FILES" to listOf("FILES_VIEW"),
        "SITE" to listOf("SITE_COMPANY", "SITE_ABOUT", "SITE_TEAM"),
        "ANALYZE" to listOf("ANALYZE_COMPREHENSIVE", "ANALYZE_ORDERS", "ANALYZE_PRODUCTS", "ANALYZE_EARNINGS", "ANALYZE_CLIENTS", "ANALYZE_PRODUCT_TYPES", "ANALYZE_VISITORS", "ANALYZE_DELIVERY", "ANALYZE_STAFF", "ANALYZE_PRICE_COMPARE", "ANALYZE_INVENTORY", "ANALYZE_DOWNLOAD", "ANALYZE_MONTHLY"),
        "CONSIGNMENT" to listOf("CONSIGN_PRODUCTS", "CONSIGN_INVENTORY_REQUESTS", "CONSIGN_PRICE_REQUESTS", "CONSIGN_PAYMENT_REQUESTS", "CONSIGN_CONSIGNORS", "CONSIGN_FINANCE", "CONSIGN_REFUNDS"),
        "HISTORY" to listOf("HISTORY_ACCOUNT", "HISTORY_COMPANY", "HISTORY_PRODUCT", "HISTORY_SHIPPING", "HISTORY_REVIEW", "HISTORY_COMMENT", "HISTORY_FILE", "HISTORY_DELIVERER", "HISTORY_CONSIGNOR", "HISTORY_CLASSIFICATION", "HISTORY_ORDER_ITEM", "HISTORY_FINANCIAL", "HISTORY_DISCOUNT", "HISTORY_WASTE", "HISTORY_SCORE", "HISTORY_INVENTORY"),
    )

    val ALL: Set<String> = GROUPS.values.flatten().toSet()

    private fun groups(vararg g: String) = g.flatMap { GROUPS.getValue(it) }.toSet()

    fun defaultsFor(role: BuiltinRole): Set<String> = when (role) {
        BuiltinRole.MANAGER -> ALL
        BuiltinRole.PHARMACIST -> groups("PRODUCTS", "STORAGE", "SERVICE") + setOf("ORDER_PROGRESS", "ORDER_DETAILS", "ORDER_HISTORY", "ORDER_ACCEPT", "ORDER_PACKING")
        BuiltinRole.CASHIER -> groups("ORDER") + setOf("FINANCE_WALLET", "FINANCE_INVOICES", "PRODUCT_INQUIRY")
        BuiltinRole.WAREHOUSE -> groups("STORAGE", "CONSIGNMENT") +
            setOf("PRODUCT_INQUIRY", "PRODUCT_INVENTORY", "PRODUCT_INVENTORY_DOWNLOAD", "HISTORY_INVENTORY", "DELIVERY_ORDER_SHIPPING")
        BuiltinRole.CUSTOMER_SERVICE -> groups("SERVICE") + setOf(
            "ORDER_PROGRESS", "ORDER_DETAILS", "ORDER_HISTORY", "ORDER_CANCEL", "ORDER_RETURNS",
            "HISTORY_REVIEW", "HISTORY_COMMENT", "HISTORY_ORDER_ITEM",
        )
        BuiltinRole.DELIVERER -> setOf("ORDER_PROGRESS", "ORDER_DETAILS", "ORDER_START_DELIVERY", "ORDER_COMPLETE", "DELIVERY_ORDER_SHIPPING", "HISTORY_SHIPPING")
    }
}

/** History pages of the app (shops-service HistoryType): path under /history and the permission that opens it. */
enum class HistoryPage(val permission: String) {
    ACCOUNT("HISTORY_ACCOUNT"),
    COMPANY("HISTORY_COMPANY"),
    PRODUCT("HISTORY_PRODUCT"),
    INVENTORY("HISTORY_INVENTORY"),
    ORDER_ITEM("HISTORY_ORDER_ITEM"),
    SHIPPING("HISTORY_SHIPPING"),
    DELIVERER("HISTORY_DELIVERER"),
    REVIEW("HISTORY_REVIEW"),
    COMMENT("HISTORY_COMMENT"),
    FILE("HISTORY_FILE"),
    CONSIGNOR("HISTORY_CONSIGNOR"),
    CLASSIFICATION("HISTORY_CLASSIFICATION"),
    FINANCIAL("HISTORY_FINANCIAL"),
    DISCOUNT("HISTORY_DISCOUNT"),
    WASTE("HISTORY_WASTE"),
    ;

    val path: String get() = name.lowercase().replace('_', '-')
}

/**
 * Which permissions each shop endpoint (path under /api/shop, method) needs from a staff member: any one of them.
 * An empty set means any active member; an endpoint not listed is refused (new endpoints are closed until listed).
 * Owners are never checked.
 */
object StaffRules {
    private class Rule(val method: HttpMethod?, val pattern: String, val any: Set<String>)

    private val matcher = AntPathMatcher()
    private val GET = HttpMethod.GET
    private fun p(vararg names: String) = names.toSet()
    private fun group(name: String) = Permissions.GROUPS.getValue(name).toSet()
    private val ANY: Set<String> = emptySet()

    /**
     * An order's details: seeing them, its history, and the actions taken from them (the order list is open to the
     * whole Orders group; printing, packing, shipping together, returns and downloads have their own pages).
     */
    private val ORDER_DETAIL_READERS = setOf(
        "ORDER_PROGRESS", "ORDER_DETAILS", "ORDER_HISTORY", "ORDER_CANCEL", "ORDER_ACCEPT", "ORDER_ASSIGN", "ORDER_CHANGE_DELIVERER",
        "ORDER_START_DELIVERY", "ORDER_COMPLETE", "ORDER_DELIVERY_TIME", "ORDER_DELIVERY_INFO", "ORDER_ITEMS",
    )

    private val rules: List<Rule> = listOf(
        // Basics every member's pages need.
        Rule(GET, "/config", ANY), Rule(GET, "/me", ANY), Rule(GET, "/faq", ANY), Rule(GET, "/permissions", ANY),
        Rule(GET, "/catalogue/**", ANY), Rule(GET, "/catalogue", ANY), Rule(GET, "/product-menu", ANY),
        Rule(null, "/media/**", ANY), Rule(null, "/media", ANY),
        Rule(GET, "/dashboard/orders", p("ORDER_PROGRESS", "ANALYZE_ORDERS", "ANALYZE_COMPREHENSIVE")),
        Rule(GET, "/dashboard/sales", p("FINANCE_SALES_VIEW", "ANALYZE_EARNINGS", "ANALYZE_COMPREHENSIVE")),
        Rule(GET, "/questions", p("PRODUCT_QA", "SERVICE_RESPOND")),
        Rule(null, "/questions/**", p("PRODUCT_QA", "SERVICE_RESPOND")),
        // Products.
        Rule(GET, "/listings/*/inventory-history", p("PRODUCT_INVENTORY", "HISTORY_INVENTORY")),
        Rule(GET, "/listings/*/price-history", p("PRODUCT_PRICE", "HISTORY_PRODUCT")),
        Rule(GET, "/listings/*/preview", p("PRODUCT_PREVIEW")),
        Rule(GET, "/listings/export", p("PRODUCT_DOWNLOAD")),
        Rule(GET, "/listings/inventory-export", p("PRODUCT_INVENTORY_DOWNLOAD")),
        // Every product permission acts on listed products, so each may read the list (its actions stay its own).
        Rule(GET, "/listings/**", group("PRODUCTS")), Rule(GET, "/listings", group("PRODUCTS")),
        Rule(HttpMethod.PUT, "/listings/*/featured", p("PRODUCT_FEATURED")),
        Rule(HttpMethod.PUT, "/listings/*/hints", p("PRODUCT_HINTS")),
        Rule(HttpMethod.POST, "/listings/*/actions/reset", p("PRODUCT_RESET")),
        Rule(HttpMethod.PUT, "/listings/*/price", p("PRODUCT_PRICE")),
        Rule(HttpMethod.PUT, "/listings/*/inventory", p("PRODUCT_INVENTORY", "STORAGE_MANAGEMENT")),
        Rule(HttpMethod.PUT, "/listings/*/trash-class", p("PRODUCT_TRASH")),
        Rule(null, "/listings/*/picture", p("PRODUCT_EDIT")),
        Rule(null, "/listings/*/pictures/*", p("PRODUCT_EDIT")),
        Rule(HttpMethod.PUT, "/listings/*", p("PRODUCT_EDIT")),
        Rule(HttpMethod.POST, "/listings/*/actions/trash", p("PRODUCT_TO_TRASH")),
        Rule(HttpMethod.POST, "/listings/*/actions/restore", p("PRODUCT_RESTORE")),
        Rule(HttpMethod.POST, "/listings/*/actions/unban", p("PRODUCT_RESTORE")),
        Rule(HttpMethod.DELETE, "/listings/*", p("PRODUCT_DELETE")),
        Rule(null, "/trash-classes/**", p("PRODUCT_TRASH")), Rule(null, "/trash-classes", p("PRODUCT_TRASH")),
        Rule(GET, "/submissions/**", p("PRODUCT_LOAD", "PRODUCT_INQUIRY")), Rule(GET, "/submissions", p("PRODUCT_LOAD", "PRODUCT_INQUIRY")),
        Rule(HttpMethod.PUT, "/submissions/*/price", p("PRODUCT_PRICE")),
        Rule(HttpMethod.PUT, "/submissions/*/inventory", p("PRODUCT_INVENTORY", "STORAGE_MANAGEMENT")),
        Rule(HttpMethod.POST, "/submissions/*/actions/trash", p("PRODUCT_TO_TRASH")),
        Rule(HttpMethod.POST, "/submissions/*/actions/restore", p("PRODUCT_RESTORE")),
        Rule(HttpMethod.DELETE, "/submissions/*", p("PRODUCT_DELETE")),
        Rule(null, "/submissions/**", p("PRODUCT_LOAD")), Rule(null, "/submissions", p("PRODUCT_LOAD")),
        Rule(null, "/duplicates", p("PRODUCT_DUPLICATE")),
        Rule(null, "/photo-requests/**", p("PRODUCT_EDIT")), Rule(null, "/photo-requests", p("PRODUCT_EDIT")),
        Rule(null, "/lowest-price/**", p("PRODUCT_LOWEST_PRICE")), Rule(null, "/lowest-price", p("PRODUCT_LOWEST_PRICE")),
        // Orders and delivery.
        Rule(GET, "/operations", p("ORDER_PROGRESS")),
        Rule(HttpMethod.POST, "/operations/actions/resume", p("ORDER_ACCEPT")),
        Rule(GET, "/deliveries", p("ORDER_PENDING_DELIVERY", "ORDER_START_DELIVERY", "DELIVERY_ORDER_SHIPPING")),
        // Order processing (before the general order rules).
        Rule(GET, "/order-processing/summary", p("ORDER_PRINT", "ORDER_PRINT_STATUS", "ORDER_PACKING", "ORDER_CONSOLIDATE", "ORDER_RETURNS", "ORDER_DOWNLOAD")),
        Rule(GET, "/orders/print-queue", p("ORDER_PRINT", "ORDER_PRINT_STATUS")),
        Rule(HttpMethod.POST, "/orders/actions/print", p("ORDER_PRINT")),
        Rule(HttpMethod.PUT, "/orders/print-status", p("ORDER_PRINT_STATUS")),
        Rule(GET, "/orders/packing", p("ORDER_PACKING")),
        Rule(HttpMethod.POST, "/orders/*/actions/pack", p("ORDER_PACKING")), Rule(HttpMethod.POST, "/orders/*/actions/unpack", p("ORDER_PACKING")),
        Rule(null, "/orders/shipments", p("ORDER_CONSOLIDATE")),
        Rule(HttpMethod.POST, "/orders/*/actions/leave-shipment", p("ORDER_CONSOLIDATE")),
        Rule(GET, "/orders/returnable", p("ORDER_RETURNS")), Rule(GET, "/orders/refunds", p("ORDER_RETURNS")),
        Rule(HttpMethod.POST, "/orders/*/returns", p("ORDER_RETURNS")),
        Rule(HttpMethod.PUT, "/orders/*/return-request/decision", p("ORDER_RETURNS")),
        Rule(GET, "/orders/export", p("ORDER_DOWNLOAD")),
        // Assign a deliverer before delivery, change them during it (the service checks which applies).
        Rule(GET, "/orders/deliverer-options", p("ORDER_ASSIGN", "ORDER_CHANGE_DELIVERER")),
        Rule(HttpMethod.PUT, "/orders/*/deliverer", p("ORDER_ASSIGN", "ORDER_CHANGE_DELIVERER")),
        // Order history is shown in an order's details, so it opens the orders too.
        Rule(GET, "/orders", group("ORDER")), Rule(GET, "/orders/**", ORDER_DETAIL_READERS),
        Rule(HttpMethod.POST, "/orders/*/actions/accept", p("ORDER_ACCEPT")),
        Rule(HttpMethod.POST, "/orders/*/actions/await-service", p("ORDER_START_DELIVERY", "ORDER_ASSIGN")),
        Rule(HttpMethod.POST, "/orders/*/actions/arrive", p("ORDER_COMPLETE")),
        Rule(HttpMethod.POST, "/orders/*/actions/cancel", p("ORDER_CANCEL")),
        Rule(HttpMethod.PUT, "/orders/*/delivery-info", p("ORDER_DELIVERY_INFO")),
        Rule(HttpMethod.PUT, "/orders/*/products", p("ORDER_ITEMS")),
        Rule(HttpMethod.PUT, "/orders/*/delivery-time", p("ORDER_DELIVERY_TIME")),
        // Before "PUT /orders/*", which would also match it.
        Rule(HttpMethod.PUT, "/orders/delivery-fee", p("ORDER_DELIVERY_FEE")),
        Rule(HttpMethod.PUT, "/orders/*", p("ORDER_ITEMS", "ORDER_DELIVERY_INFO")),
        Rule(GET, "/delivery-settings", group("DELIVERY")), Rule(null, "/delivery-settings", p("DELIVERY_METHOD", "DELIVERY_FEE", "DELIVERY_FREE")),
        Rule(GET, "/region-services/**", group("DELIVERY")), Rule(GET, "/region-services", group("DELIVERY")),
        Rule(HttpMethod.DELETE, "/region-services/*", p("DELIVERY_REGION")),
        // Total shipping cost: what delivering each order cost the shop.
        Rule(null, "/shipping-costs/**", p("DELIVERY_TOTAL_COST")), Rule(null, "/shipping-costs", p("DELIVERY_TOTAL_COST")),
        Rule(null, "/region-services/**", p("DELIVERY_REGION", "DELIVERY_REGION_SHIPPING")), Rule(null, "/region-services", p("DELIVERY_REGION", "DELIVERY_REGION_SHIPPING")),
        // Customer service.
        Rule(GET, "/feedback", p("SERVICE_PRODUCT_FEEDBACK", "SERVICE_COMPANY_FEEDBACK")),
        Rule(GET, "/threads/*/items", p("SERVICE_MORE_ITEMS")),
        Rule(GET, "/threads/**", group("SERVICE")), Rule(GET, "/threads", group("SERVICE")),
        Rule(null, "/threads/**", p("SERVICE_WRITE_FEEDBACK", "SERVICE_RESPOND")), Rule(null, "/threads", p("SERVICE_WRITE_FEEDBACK", "SERVICE_RESPOND")),
        Rule(HttpMethod.POST, "/ads/censor-news", p("SERVICE_ANNOUNCEMENTS")), Rule(HttpMethod.POST, "/ads/censor-images", p("SERVICE_ANNOUNCEMENTS")),
        // Employees.
        // Every employee permission works on the staff list, so each may read it.
        Rule(GET, "/employees", group("EMPLOYEE")), Rule(GET, "/deliverers", group("EMPLOYEE")),
        Rule(GET, "/roles", group("EMPLOYEE")), Rule(null, "/roles/**", p("EMPLOYEE_ROLES")), Rule(null, "/roles", p("EMPLOYEE_ROLES")),
        Rule(HttpMethod.POST, "/staff", p("EMPLOYEE_ADD")),
        Rule(HttpMethod.PUT, "/staff/*/password", p("EMPLOYEE_PASSWORD")),
        Rule(HttpMethod.PUT, "/staff/*/status", p("EMPLOYEE_APPROVAL")),
        Rule(null, "/staff/*", p("EMPLOYEE_EDIT")),
        // Finance.
        Rule(GET, "/wallet", p("FINANCE_WALLET", "FINANCE_WALLET_MANAGE", "AD_WALLET")),
        Rule(GET, "/bills/**", p("FINANCE_INVOICES", "FINANCE_INVOICE_STATUS")), Rule(GET, "/bills", p("FINANCE_INVOICES", "FINANCE_INVOICE_STATUS")),
        Rule(HttpMethod.POST, "/bills/*/actions/pay", p("FINANCE_INVOICE_STATUS", "FINANCE_WALLET_MANAGE")),
        Rule(GET, "/deposits", p("FINANCE_WALLET", "FINANCE_WALLET_MANAGE")), Rule(HttpMethod.POST, "/deposits", p("FINANCE_WALLET_MANAGE")),
        // Ads, promotions, prices.
        Rule(GET, "/ads/**", group("AD")), Rule(GET, "/ads", group("AD")),
        Rule(HttpMethod.POST, "/ads/*/actions/pay-wallet", p("AD_WALLET")),
        Rule(null, "/ads/**", p("AD_PRIORITY", "AD_WALLET")),
        Rule(null, "/classification/**", p("AD_CATEGORY")),
        Rule(GET, "/promo/candidates", group("AD") + p("PRODUCT_PRICE")),
        Rule(null, "/lowest-service", p("AD_PRIORITY", "PRODUCT_LOWEST_PRICE")),
        Rule(GET, "/bundles/**", p("AD_BUNDLES", "AD_BUNDLE_EDIT")), Rule(GET, "/bundles", p("AD_BUNDLES", "AD_BUNDLE_EDIT")),
        Rule(null, "/bundles/**", p("AD_BUNDLE_EDIT")), Rule(null, "/bundles", p("AD_BUNDLE_EDIT")),
        Rule(null, "/preferentials", p("PRODUCT_PRICE")),
        Rule(null, "/reductions/**", p("PRODUCT_PRICE")), Rule(null, "/reductions", p("PRODUCT_PRICE")),
        // Warehouse.
        Rule(GET, "/storage/**", group("STORAGE") + p("PRODUCT_INVENTORY")),
        Rule(GET, "/receipts", p("STORAGE_MANAGEMENT", "STORAGE_VERIFICATION")),
        Rule(HttpMethod.POST, "/receipts", p("STORAGE_MANAGEMENT", "STORAGE_VERIFICATION")),
        Rule(HttpMethod.PUT, "/receipts/*/decision", p("STORAGE_VERIFICATION")),
        Rule(GET, "/returns", p("STORAGE_RETURNS", "ORDER_RETURNS")),
        Rule(HttpMethod.POST, "/returns/*/actions/restock", p("STORAGE_RETURNS")),
        Rule(HttpMethod.POST, "/returns/*/actions/discard", p("STORAGE_RETURNS")),
        // Consignment (the consignor's own page, /consignor/**, is open: it is about the user themself).
        Rule(GET, "/consignment/summary", group("CONSIGNMENT")),
        Rule(GET, "/consignors", group("CONSIGNMENT")),
        Rule(null, "/consignors/**", p("CONSIGN_CONSIGNORS")), Rule(null, "/consignors", p("CONSIGN_CONSIGNORS")),
        Rule(GET, "/consignment/products", p("CONSIGN_PRODUCTS")),
        Rule(HttpMethod.PUT, "/consignment/products/*", p("CONSIGN_PRODUCTS")),
        Rule(null, "/consignment/inventory-requests/**", p("CONSIGN_INVENTORY_REQUESTS")), Rule(null, "/consignment/inventory-requests", p("CONSIGN_INVENTORY_REQUESTS")),
        Rule(null, "/consignment/price-requests/**", p("CONSIGN_PRICE_REQUESTS")), Rule(null, "/consignment/price-requests", p("CONSIGN_PRICE_REQUESTS")),
        Rule(null, "/consignment/payment-requests/**", p("CONSIGN_PAYMENT_REQUESTS")), Rule(null, "/consignment/payment-requests", p("CONSIGN_PAYMENT_REQUESTS")),
        Rule(GET, "/consignment/finance", p("CONSIGN_FINANCE")),
        Rule(GET, "/consignment/entries", p("CONSIGN_FINANCE")),
        Rule(GET, "/consignment/refunds", p("CONSIGN_REFUNDS", "CONSIGN_FINANCE")),
        // Shop information and history.
        Rule(GET, "/management-info", group("SITE")), Rule(null, "/management-info", p("SITE_COMPANY")),
        Rule(GET, "/site/**", group("SITE")),
        Rule(null, "/site/about", p("SITE_ABOUT")),
        Rule(null, "/site/team/**", p("SITE_TEAM")), Rule(null, "/site/team", p("SITE_TEAM")),
        Rule(null, "/files/**", p("FILES_VIEW")), Rule(null, "/files", p("FILES_VIEW")),
        Rule(GET, "/score", p("HISTORY_SCORE")),
        *HistoryPage.entries.map { Rule(GET, "/history/${it.path}", p(it.permission)) }.toTypedArray(),
        Rule(GET, "/history/*", HistoryPage.entries.map { it.permission }.toSet()),
        // Statistics.
        // Comprehensive analysis: the summary (sale status, credit) and the search words.
        Rule(GET, "/stats/sale-status", p("ANALYZE_COMPREHENSIVE")), Rule(GET, "/stats/credit", p("ANALYZE_COMPREHENSIVE")),
        Rule(GET, "/stats/search-words", p("ANALYZE_COMPREHENSIVE")),
        Rule(GET, "/stats/employees", p("ANALYZE_STAFF")),
        Rule(GET, "/stats/deliveries", p("ANALYZE_DELIVERY")),
        Rule(GET, "/stats/earning*", p("ANALYZE_EARNINGS")),
        Rule(GET, "/stats/orders", p("ANALYZE_ORDERS")),
        Rule(GET, "/stats/clients", p("ANALYZE_CLIENTS")),
        Rule(GET, "/stats/visitors", p("ANALYZE_VISITORS")),
        // Product figures: Analyze products, the Product types and Visitors pages, and the Sales report (Financial).
        // The list first: "/stats/products/**" also matches "/stats/products" itself.
        // The Sales report page also holds its download, so the download permission opens it too.
        Rule(GET, "/stats/products", p("ANALYZE_PRODUCTS", "ANALYZE_PRODUCT_TYPES", "ANALYZE_VISITORS", "FINANCE_SALES_VIEW", "FINANCE_SALES_DOWNLOAD")),
        Rule(GET, "/stats/products/**", p("ANALYZE_PRODUCTS", "FINANCE_SALES_VIEW", "FINANCE_SALES_DOWNLOAD")),
        Rule(GET, "/stats/monthly", p("ANALYZE_MONTHLY")),
        Rule(GET, "/stats/inventory", p("ANALYZE_INVENTORY")),
        Rule(GET, "/stats/price-compare", p("ANALYZE_PRICE_COMPARE")),
        Rule(GET, "/stats/export/*", p("ANALYZE_DOWNLOAD")),
        Rule(GET, "/sales-report/export", p("FINANCE_SALES_DOWNLOAD")),
        Rule(GET, "/stats/**", group("ANALYZE")),
    )

    /** Whether a member with [permissions] may call [method] [path] (path under /api/shop). */
    fun allows(method: String, path: String, permissions: Collection<String>): Boolean {
        val m = HttpMethod.resolve(method) ?: return false
        val rule = rules.firstOrNull { (it.method == null || it.method == m) && matcher.match(it.pattern, path) } ?: return false
        return rule.any.isEmpty() || rule.any.any { it in permissions }
    }
}
