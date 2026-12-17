package com.healthplus.app.data.store

import com.healthplus.app.data.warehouse.ConsignKind
import com.healthplus.app.domain.Permission
import com.healthplus.app.domain.PermissionGroup
import com.healthplus.app.ui.history.HistoryType
import com.healthplus.app.ui.main.AdMenuItem
import com.healthplus.app.ui.main.DeliveryMenuItem
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.FeedbackMenuItem
import com.healthplus.app.ui.main.FinanceMenuItem
import com.healthplus.app.ui.main.MainTab
import com.healthplus.app.ui.main.ReduceMenuItem
import com.healthplus.app.ui.main.StatsMenuItem
import com.healthplus.app.ui.orders.processing.ProcessingTab
import com.healthplus.app.ui.warehouse.ConsignTab
import com.healthplus.app.ui.warehouse.WarehouseTab
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a staff member sees in the app with exactly one permission (the server checks the same; see PermissionMatrixTests). */
class RoleAccessTest {
    @After
    fun reset() { AppMode.testPermissions = null }

    /** Every page and menu entry open to a member holding exactly [permissions]. */
    private fun open(vararg permissions: String): Set<String> {
        AppMode.testPermissions = permissions.toSet()
        val out = mutableSetOf<String>()
        MainTab.entries.filter { it != MainTab.HOME && RoleAccess.allowed(it) }.forEach { out += "tab:$it" }
        DrawerItem.entries.filter { it !in ALWAYS && RoleAccess.allowed(it) }.forEach { out += "drawer:$it" }
        DeliveryMenuItem.entries.filter(RoleAccess::allowed).forEach { out += "delivery:$it" }
        ReduceMenuItem.entries.filter(RoleAccess::allowed).forEach { out += "reduce:$it" }
        AdMenuItem.entries.filter(RoleAccess::allowed).forEach { out += "ad:$it" }
        StatsMenuItem.entries.filter(RoleAccess::allowed).forEach { out += "stats:$it" }
        FinanceMenuItem.entries.filter(RoleAccess::allowed).forEach { out += "finance:$it" }
        FeedbackMenuItem.entries.filter(RoleAccess::allowed).forEach { out += "feedback:$it" }
        WarehouseTab.entries.filter(RoleAccess::allowed).forEach { out += "warehouse:$it" }
        ConsignTab.entries.filter(RoleAccess::allowed).forEach { out += "consign:$it" }
        ProcessingTab.entries.filter(RoleAccess::allowed).forEach { out += "processing:$it" }
        com.healthplus.app.domain.ProductMenuItem.entries.filter(RoleAccess::allowed).forEach { out += "products:$it" }
        ConsignKind.entries.filter(RoleAccess::allowed).forEach { out += "consign-kind:$it" }
        HistoryType.entries.filter { it.allowed }.forEach { out += "history:$it" }
        return out
    }

    /** Where each permission's own feature is reached from (a group's page unless named here). */
    private fun expected(p: Permission): String = SPECIFIC[p.name] ?: when (p.group) {
        PermissionGroup.ORDER -> "tab:ORDERS"
        PermissionGroup.DELIVERY -> "drawer:DELIVERY"
        PermissionGroup.PRODUCTS -> "tab:PRODUCTS"
        PermissionGroup.STORAGE -> "drawer:WAREHOUSE"
        PermissionGroup.SERVICE -> "drawer:SUGGESTION_BOX"
        PermissionGroup.FINANCIAL -> "drawer:FINANCE"
        PermissionGroup.AD -> "drawer:AD"
        PermissionGroup.EMPLOYEE -> "drawer:EMPLOYEES"
        PermissionGroup.FILES -> "drawer:FILES"
        PermissionGroup.SITE -> "drawer:MANAGEMENT_INFO"
        PermissionGroup.ANALYZE -> "drawer:STATS"
        PermissionGroup.CONSIGNMENT -> "drawer:CONSIGNMENT"
        PermissionGroup.HISTORY -> "drawer:HISTORY"
    }

    @Test
    fun `every permission opens its own page`() {
        val missing = Permission.entries.mapNotNull { p ->
            val reached = open(p.name)
            val want = expected(p)
            if (want in reached) null else "${p.name}: expected $want, got $reached"
        }
        assertTrue(missing.joinToString("\n"), missing.isEmpty())
    }

    @Test
    fun `every permission also opens the group page that leads to it`() {
        val missing = Permission.entries.mapNotNull { p ->
            val page = GROUP_PAGE[p.group] ?: return@mapNotNull null
            if (page in open(p.name)) null else "${p.name}: $page is closed"
        }
        assertTrue(missing.joinToString("\n"), missing.isEmpty())
    }

    @Test
    fun `one permission opens nothing of other groups`() {
        assertEquals(setOf("drawer:FILES"), open("FILES_VIEW"))
        assertEquals(setOf("drawer:HISTORY", "history:${HistoryType.entries.first { it.permission == "HISTORY_ACCOUNT" }}"), open("HISTORY_ACCOUNT"))
        assertEquals(setOf("drawer:STATS", "stats:MONTHLY"), open("ANALYZE_MONTHLY"))
        assertFalse("tab:ORDERS" in open("PRODUCT_INQUIRY"))
        assertEquals(setOf("tab:PRODUCTS", "drawer:PRODUCTS", "products:APPROVED"), open("PRODUCT_FEATURED"))
    }

    @Test
    fun `actions follow their own permissions`() {
        open("ORDER_CANCEL")
        assertTrue(RoleAccess.cancelOrders && RoleAccess.orderDetails)
        assertFalse(RoleAccess.acceptOrders || RoleAccess.orderHistory || RoleAccess.changeDeliverer)
        open("ORDER_PRINT")
        assertFalse(RoleAccess.orderDetails)
        open("PRODUCT_FEATURED")
        assertTrue(RoleAccess.featureProducts)
        assertFalse(RoleAccess.editProducts || RoleAccess.deleteProducts || RoleAccess.productHints || RoleAccess.resetProducts)
        open("EMPLOYEE_APPROVAL")
        assertTrue(RoleAccess.approveStaff)
        assertFalse(RoleAccess.editStaff || RoleAccess.addStaff || RoleAccess.staffPasswords || RoleAccess.manageRoles)
        open("STORAGE_VERIFICATION")
        assertTrue(RoleAccess.verifyGoods && RoleAccess.receiveGoods)
        assertFalse(RoleAccess.processReturns)
        open("FINANCE_SALES_DOWNLOAD")
        assertTrue(RoleAccess.downloadSales)
        assertFalse(RoleAccess.downloadProducts || RoleAccess.downloadInventory)
    }

    @Test
    fun `an owner sees everything`() {
        AppMode.testPermissions = Permission.entries.map { it.name }.toSet()
        assertTrue(DrawerItem.entries.all(RoleAccess::allowed))
        assertTrue(StatsMenuItem.entries.all(RoleAccess::allowed))
        assertTrue(DeliveryMenuItem.entries.all(RoleAccess::allowed))
        assertTrue(com.healthplus.app.domain.ProductMenuItem.entries.all(RoleAccess::allowed))
    }

    private companion object {
        val ALWAYS = setOf(DrawerItem.HOME, DrawerItem.FAQ, DrawerItem.NOTICES, DrawerItem.SETTINGS)

        val GROUP_PAGE = mapOf(
            PermissionGroup.DELIVERY to "drawer:DELIVERY", PermissionGroup.STORAGE to "drawer:WAREHOUSE",
            PermissionGroup.FINANCIAL to "drawer:FINANCE", PermissionGroup.AD to "drawer:AD", PermissionGroup.EMPLOYEE to "drawer:EMPLOYEES",
            PermissionGroup.FILES to "drawer:FILES", PermissionGroup.SITE to "drawer:MANAGEMENT_INFO", PermissionGroup.ANALYZE to "drawer:STATS",
            PermissionGroup.CONSIGNMENT to "drawer:CONSIGNMENT", PermissionGroup.ORDER to "tab:ORDERS", PermissionGroup.PRODUCTS to "drawer:PRODUCTS",
        )

        val SPECIFIC = mapOf(
            // Orders: own pages.
            "ORDER_PRINT" to "processing:PRINT", "ORDER_PRINT_STATUS" to "processing:PRINT", "ORDER_PACKING" to "processing:PACK",
            "ORDER_CONSOLIDATE" to "processing:SHIP", "ORDER_RETURNS" to "processing:RETURNS", "ORDER_DOWNLOAD" to "processing:DOWNLOAD",
            "ORDER_PENDING_DELIVERY" to "delivery:ORDERS", "ORDER_DELIVERY_FEE" to "delivery:ORDER_SERVICE",
            // Delivery menu.
            "DELIVERY_FEE" to "delivery:METHOD", "DELIVERY_METHOD" to "delivery:METHOD", "DELIVERY_FREE" to "delivery:METHOD",
            "DELIVERY_REGION" to "delivery:REGION", "DELIVERY_REGION_SHIPPING" to "delivery:REGION",
            "DELIVERY_ORDER_SHIPPING" to "delivery:ORDERS", "DELIVERY_TOTAL_COST" to "delivery:COSTS",
            // Products and prices.
            "PRODUCT_PRICE" to "reduce:NORMAL", "PRODUCT_LOWEST_PRICE" to "products:LOWEST_PRICE",
            "PRODUCT_DUPLICATE" to "products:DUPLICATES", "PRODUCT_LOAD" to "products:UNDER_REVIEW", "PRODUCT_INQUIRY" to "products:UNDER_REVIEW",
            "PRODUCT_EDIT" to "products:PHOTOGRAPHY",
            // Warehouse.
            "STORAGE_MANAGEMENT" to "warehouse:RECEIPTS", "STORAGE_VERIFICATION" to "warehouse:RECEIPTS", "STORAGE_RETURNS" to "warehouse:RETURNS",
            // Service.
            "SERVICE_ANNOUNCEMENTS" to "drawer:CENSOR", "SERVICE_PRODUCT_FEEDBACK" to "feedback:PRODUCT", "SERVICE_COMPANY_FEEDBACK" to "feedback:COMPANY",
            // Finance.
            "FINANCE_SALES_VIEW" to "finance:SALES_REPORT", "FINANCE_SALES_DOWNLOAD" to "finance:SALES_REPORT",
            "FINANCE_INVOICES" to "finance:BILLS", "FINANCE_INVOICE_STATUS" to "finance:BILLS",
            "FINANCE_WALLET" to "finance:WALLET", "FINANCE_WALLET_MANAGE" to "finance:WALLET",
            // Ads.
            "AD_BUNDLES" to "reduce:BUNDLE", "AD_BUNDLE_EDIT" to "reduce:BUNDLE", "AD_PRIORITY" to "ad:NOTICE_NEWS",
            "AD_CATEGORY" to "ad:CLASSIFICATION", "AD_WALLET" to "ad:NOTICE_NEWS",
            // Analyze menu.
            "ANALYZE_COMPREHENSIVE" to "stats:SUMMARY", "ANALYZE_PRODUCTS" to "stats:PRODUCTS", "ANALYZE_EARNINGS" to "stats:EARNING", "ANALYZE_ORDERS" to "stats:ORDERS",
            "ANALYZE_CLIENTS" to "stats:CLIENTS", "ANALYZE_VISITORS" to "stats:VISITORS", "ANALYZE_DELIVERY" to "stats:DELIVERERS",
            "ANALYZE_STAFF" to "stats:EMPLOYEES", "ANALYZE_PRODUCT_TYPES" to "stats:PRODUCT_TYPES", "ANALYZE_MONTHLY" to "stats:MONTHLY",
            "ANALYZE_INVENTORY" to "stats:INVENTORY", "ANALYZE_PRICE_COMPARE" to "stats:PRICE_COMPARE", "ANALYZE_DOWNLOAD" to "stats:DOWNLOAD",
            // Consignment tabs.
            "CONSIGN_PRODUCTS" to "consign:PRODUCTS", "CONSIGN_CONSIGNORS" to "consign:CONSIGNORS", "CONSIGN_FINANCE" to "consign:FINANCE",
            "CONSIGN_REFUNDS" to "consign:REFUNDS", "CONSIGN_INVENTORY_REQUESTS" to "consign-kind:INVENTORY",
            "CONSIGN_PRICE_REQUESTS" to "consign-kind:PRICE", "CONSIGN_PAYMENT_REQUESTS" to "consign-kind:PAYMENT",
            // History.
            "HISTORY_SCORE" to "drawer:SCORE_HISTORY",
        )
    }
}
