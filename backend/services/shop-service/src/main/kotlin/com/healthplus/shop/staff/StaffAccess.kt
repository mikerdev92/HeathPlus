package com.healthplus.shop.staff

import com.healthplus.common.error.ApiException
import com.healthplus.common.web.Headers
import com.healthplus.shop.domain.BuiltinRole
import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.domain.ShopRoleRepository
import com.healthplus.shop.domain.ShopStatus
import com.healthplus.shop.domain.StaffKind
import com.healthplus.shop.domain.StaffRepository
import com.healthplus.shop.domain.StaffStatus
import com.healthplus.shop.shop.ShopRef
import com.healthplus.shop.shop.UserClient
import com.healthplus.shop.support.Caller
import org.springframework.cache.annotation.Cacheable
import org.springframework.http.HttpMethod
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.util.AntPathMatcher
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.HandlerInterceptor
import java.io.Serializable
import javax.servlet.http.HttpServletRequest
import javax.servlet.http.HttpServletResponse

/*
 * Shop staff in the app. Every app account is a Normal user (the store); a shop's employee or deliverer is the
 * account whose Net ID is the staff member's username (Net IDs are unique). Such a user sees "To my role page" and,
 * while on that side, the app sends X-Shop-Id: the shop's pages then answer for that shop, limited to what the
 * staff member's role permits (StaffRules). Without the header nothing changes: an owner's calls work as before.
 */

/** A shop the user works for, with their role's permissions (what the app shows and allows). */
data class MembershipView(
    val shopId: Long,
    val shopName: String,
    val shopStatus: ShopStatus,
    val staffId: Long,
    val kind: StaffKind,
    val roleId: Long,
    val roleName: String,
    val builtIn: BuiltinRole?,
    val permissions: List<String>,
) : Serializable

@Service
class StaffMemberships(
    private val staff: StaffRepository,
    private val roles: ShopRoleRepository,
    private val shops: ShopRepository,
    private val users: UserClient,
) {
    /** Memberships of [userId] the shop has not switched off (at most one today: staff usernames are unique). Cached; staff changes evict. */
    // Not @Transactional: a failure here (user-service down) must not mark the caller's transaction rollback-only.
    @Cacheable(cacheNames = [CACHE], key = "#userId")
    fun of(userId: Long): ArrayList<MembershipView> {
        val netId = try {
            users.get(userId).netId
        } catch (e: Exception) {
            throw ApiException(503, "USER_SERVICE_UNAVAILABLE", "Cannot check your shop role right now; try again")
        }
        if (netId.isNullOrBlank()) return ArrayList()
        val out = ArrayList<MembershipView>()
        staff.findByUsernameIgnoreCase(netId).filter { it.status != StaffStatus.DISABLED }.forEach { s ->
            val shop = shops.findById(s.shopId).orElse(null) ?: return@forEach
            if (shop.status == ShopStatus.CLOSED) return@forEach
            val role = roles.findByShopIdAndRoleNo(s.shopId, s.roleNo) ?: return@forEach
            out += MembershipView(shop.id!!, shop.name, shop.status, s.id!!, s.kind, role.roleNo, role.name, role.builtin, role.permissionSet.sorted())
        }
        return out
    }

    companion object {
        const val CACHE = "staffMemberships"
    }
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
        Rule(HttpMethod.POST, "/listings/*/reset", p("PRODUCT_RESET")),
        Rule(HttpMethod.PATCH, "/listings/*/price", p("PRODUCT_PRICE")),
        Rule(HttpMethod.PATCH, "/listings/*/inventory", p("PRODUCT_INVENTORY", "STORAGE_MANAGEMENT")),
        Rule(HttpMethod.PUT, "/listings/*/trash-class", p("PRODUCT_TRASH")),
        Rule(null, "/listings/*/picture", p("PRODUCT_EDIT")),
        Rule(null, "/listings/*/pictures/*", p("PRODUCT_EDIT")),
        Rule(HttpMethod.PUT, "/listings/*", p("PRODUCT_EDIT")),
        Rule(HttpMethod.POST, "/listings/*/trash", p("PRODUCT_TO_TRASH")),
        Rule(HttpMethod.POST, "/listings/*/restore", p("PRODUCT_RESTORE")),
        Rule(HttpMethod.POST, "/listings/*/unban", p("PRODUCT_RESTORE")),
        Rule(HttpMethod.DELETE, "/listings/*", p("PRODUCT_DELETE")),
        Rule(null, "/trash-classes/**", p("PRODUCT_TRASH")), Rule(null, "/trash-classes", p("PRODUCT_TRASH")),
        Rule(GET, "/submissions/**", p("PRODUCT_LOAD", "PRODUCT_INQUIRY")), Rule(GET, "/submissions", p("PRODUCT_LOAD", "PRODUCT_INQUIRY")),
        Rule(HttpMethod.PATCH, "/submissions/*/price", p("PRODUCT_PRICE")),
        Rule(HttpMethod.PATCH, "/submissions/*/inventory", p("PRODUCT_INVENTORY", "STORAGE_MANAGEMENT")),
        Rule(HttpMethod.POST, "/submissions/*/trash", p("PRODUCT_TO_TRASH")),
        Rule(HttpMethod.POST, "/submissions/*/restore", p("PRODUCT_RESTORE")),
        Rule(HttpMethod.DELETE, "/submissions/*", p("PRODUCT_DELETE")),
        Rule(null, "/submissions/**", p("PRODUCT_LOAD")), Rule(null, "/submissions", p("PRODUCT_LOAD")),
        Rule(null, "/duplicates", p("PRODUCT_DUPLICATE")),
        Rule(null, "/photo-requests/**", p("PRODUCT_EDIT")), Rule(null, "/photo-requests", p("PRODUCT_EDIT")),
        Rule(null, "/lowest-price/**", p("PRODUCT_LOWEST_PRICE")), Rule(null, "/lowest-price", p("PRODUCT_LOWEST_PRICE")),
        // Orders and delivery.
        Rule(GET, "/operations", p("ORDER_PROGRESS")),
        Rule(HttpMethod.POST, "/operations/resume", p("ORDER_ACCEPT")),
        Rule(GET, "/deliveries", p("ORDER_PENDING_DELIVERY", "ORDER_START_DELIVERY", "DELIVERY_ORDER_SHIPPING")),
        // Order processing (before the general order rules).
        Rule(GET, "/order-processing/summary", p("ORDER_PRINT", "ORDER_PRINT_STATUS", "ORDER_PACKING", "ORDER_CONSOLIDATE", "ORDER_RETURNS", "ORDER_DOWNLOAD")),
        Rule(GET, "/orders/print-queue", p("ORDER_PRINT", "ORDER_PRINT_STATUS")),
        Rule(HttpMethod.POST, "/orders/print", p("ORDER_PRINT")),
        Rule(HttpMethod.PATCH, "/orders/print-status", p("ORDER_PRINT_STATUS")),
        Rule(GET, "/orders/packing", p("ORDER_PACKING")),
        Rule(HttpMethod.POST, "/orders/*/pack", p("ORDER_PACKING")), Rule(HttpMethod.POST, "/orders/*/unpack", p("ORDER_PACKING")),
        Rule(null, "/orders/shipments", p("ORDER_CONSOLIDATE")),
        Rule(HttpMethod.POST, "/orders/*/leave-shipment", p("ORDER_CONSOLIDATE")),
        Rule(GET, "/orders/returnable", p("ORDER_RETURNS")), Rule(GET, "/orders/refunds", p("ORDER_RETURNS")),
        Rule(HttpMethod.POST, "/orders/*/return", p("ORDER_RETURNS")),
        Rule(HttpMethod.POST, "/orders/*/return-request/reject", p("ORDER_RETURNS")),
        Rule(GET, "/orders/export", p("ORDER_DOWNLOAD")),
        // Assign a deliverer before delivery, change them during it (the service checks which applies).
        Rule(GET, "/orders/deliverer-options", p("ORDER_ASSIGN", "ORDER_CHANGE_DELIVERER")),
        Rule(HttpMethod.PUT, "/orders/*/deliverer", p("ORDER_ASSIGN", "ORDER_CHANGE_DELIVERER")),
        // Order history is shown in an order's details, so it opens the orders too.
        Rule(GET, "/orders", group("ORDER")), Rule(GET, "/orders/**", ORDER_DETAIL_READERS),
        Rule(HttpMethod.POST, "/orders/*/accept", p("ORDER_ACCEPT")),
        Rule(HttpMethod.POST, "/orders/*/await-service", p("ORDER_START_DELIVERY", "ORDER_ASSIGN")),
        Rule(HttpMethod.POST, "/orders/*/arrive", p("ORDER_COMPLETE")),
        Rule(HttpMethod.POST, "/orders/*/cancel", p("ORDER_CANCEL")),
        Rule(HttpMethod.PUT, "/orders/*/delivery-info", p("ORDER_DELIVERY_INFO")),
        Rule(HttpMethod.PUT, "/orders/*/products", p("ORDER_ITEMS")),
        Rule(HttpMethod.PUT, "/orders/*/delivery-time", p("ORDER_DELIVERY_TIME")),
        Rule(HttpMethod.PUT, "/orders/*", p("ORDER_ITEMS", "ORDER_DELIVERY_INFO")),
        Rule(HttpMethod.PATCH, "/orders/delivery-fee", p("ORDER_DELIVERY_FEE")),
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
        Rule(HttpMethod.POST, "/staff/*/password", p("EMPLOYEE_PASSWORD")),
        Rule(HttpMethod.PATCH, "/staff/*/status", p("EMPLOYEE_APPROVAL")),
        Rule(null, "/staff/*", p("EMPLOYEE_EDIT")),
        // Finance.
        Rule(GET, "/wallet", p("FINANCE_WALLET", "FINANCE_WALLET_MANAGE", "AD_WALLET")),
        Rule(GET, "/bills/**", p("FINANCE_INVOICES", "FINANCE_INVOICE_STATUS")), Rule(GET, "/bills", p("FINANCE_INVOICES", "FINANCE_INVOICE_STATUS")),
        Rule(HttpMethod.POST, "/bills/*/pay", p("FINANCE_INVOICE_STATUS", "FINANCE_WALLET_MANAGE")),
        Rule(GET, "/deposits", p("FINANCE_WALLET", "FINANCE_WALLET_MANAGE")), Rule(HttpMethod.POST, "/deposits", p("FINANCE_WALLET_MANAGE")),
        // Ads, promotions, prices.
        Rule(GET, "/ads/**", group("AD")), Rule(GET, "/ads", group("AD")),
        Rule(HttpMethod.POST, "/ads/*/pay-wallet", p("AD_WALLET")),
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
        Rule(HttpMethod.POST, "/receipts/*/verify", p("STORAGE_VERIFICATION")),
        Rule(HttpMethod.POST, "/receipts/*/reject", p("STORAGE_VERIFICATION")),
        Rule(GET, "/returns", p("STORAGE_RETURNS", "ORDER_RETURNS")),
        Rule(HttpMethod.POST, "/returns/*/restock", p("STORAGE_RETURNS")),
        Rule(HttpMethod.POST, "/returns/*/discard", p("STORAGE_RETURNS")),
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
        *com.healthplus.shop.history.HistoryType.entries.map { Rule(GET, "/history/${it.path}", p(it.permission)) }.toTypedArray(),
        Rule(GET, "/history/*", com.healthplus.shop.history.HistoryType.entries.map { it.permission }.toSet()),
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

/**
 * Applies [StaffRules] to /api/shop calls that carry X-Shop-Id. The owner of that shop passes unchecked; an active
 * member is limited to their role, and their calls then act on that shop (see ShopContext.of).
 */
@Component
class StaffAccessInterceptor(
    private val memberships: StaffMemberships,
    private val shops: ShopRepository,
) : HandlerInterceptor {
    override fun preHandle(request: HttpServletRequest, response: HttpServletResponse, handler: Any): Boolean {
        val shopId = request.getHeader(SHOP_HEADER)?.toLongOrNull() ?: return true
        val path = request.requestURI.removePrefix(request.contextPath).removePrefix("/api/shop")
        if (OPEN.any { path == it || path.startsWith("$it/") }) return true
        if (request.method == "OPTIONS") return true
        val userId = request.getHeader(Headers.USER_ID)?.toLongOrNull() ?: throw ApiException.unauthorized("Sign-in required")
        if (shops.findByOwnerUserId(userId)?.id == shopId) return true
        val member = memberships.of(userId).firstOrNull { it.shopId == shopId }
            ?: throw ApiException(403, "NOT_STAFF", "You do not work for this shop")
        if (!StaffRules.allows(request.method, path, member.permissions)) {
            throw ApiException(403, "PERMISSION_DENIED", "Your role does not allow this")
        }
        request.setAttribute(ACTING_SHOP, ShopRef(member.shopId, member.shopStatus))
        request.setAttribute(ACTING_PERMISSIONS, member.permissions.toSet())
        return true
    }

    companion object {
        const val SHOP_HEADER = "X-Shop-Id"
        /** Request attribute: the ShopRef a staff member acts on. */
        const val ACTING_SHOP = "healthplus.actingShop"
        /** Request attribute: the permissions of the staff member making the call (absent for the owner). */
        const val ACTING_PERMISSIONS = "healthplus.actingPermissions"
        /** Paths that are about the user themself, never a shop's. */
        private val OPEN = listOf("/store", "/notifications", "/me/roles", "/consignor")
    }
}

@RestController
@RequestMapping("/api/shop/me")
class MembershipController(
    private val memberships: StaffMemberships,
    private val staff: StaffRepository,
    private val audit: com.healthplus.shop.support.Auditor,
    private val clock: java.time.Clock,
) {
    /** The shops the signed-in user works for, with role and permissions ("To my role page"). */
    @GetMapping("/roles")
    fun roles(caller: Caller): com.healthplus.common.api.ApiResponse<List<MembershipView>> =
        com.healthplus.common.api.ApiResponse.ok(memberships.of(caller.requireUser()))

    /**
     * The user opened their role page in the app: Employee management then shows the join (last sign-in, device) and
     * an employee who had not signed in yet becomes Active.
     */
    @org.springframework.web.bind.annotation.PostMapping("/roles/{shopId}/join")
    @org.springframework.cache.annotation.CacheEvict(cacheNames = [StaffMemberships.CACHE], key = "#caller.requireUser()")
    @org.springframework.transaction.annotation.Transactional
    fun join(caller: Caller, @org.springframework.web.bind.annotation.PathVariable shopId: Long): com.healthplus.common.api.ApiResponse<MembershipView> {
        val m = memberships.of(caller.requireUser()).firstOrNull { it.shopId == shopId }
            ?: throw ApiException(403, "NOT_STAFF", "You do not work for this shop")
        val s = staff.findByIdAndShopId(m.staffId, shopId) ?: throw ApiException.notFound("Staff member")
        s.lastJoinedAt = java.time.Instant.now(clock)
        s.joinDevice = com.healthplus.shop.domain.JoinDevice.MOBILE_NETWORK
        s.device = "Android app"
        if (s.status == StaffStatus.INACTIVE) s.status = StaffStatus.ACTIVE
        audit.record(caller, "STAFF_JOIN", "Staff", s.id, shopId, s.username)
        return com.healthplus.common.api.ApiResponse.ok(m)
    }
}

/**
 * Finer checks inside one endpoint (a save that touches several areas, an action whose permission depends on the
 * order's state): the calling staff member's permissions, or null for the owner (who may do everything).
 */
object ActingPermissions {
    fun current(): Set<String>? {
        @Suppress("UNCHECKED_CAST")
        return org.springframework.web.context.request.RequestContextHolder.getRequestAttributes()
            ?.getAttribute(StaffAccessInterceptor.ACTING_PERMISSIONS, org.springframework.web.context.request.RequestAttributes.SCOPE_REQUEST) as? Set<String>
    }

    /** Whether the caller holds any of [names] (the owner always does). */
    fun has(vararg names: String): Boolean = current()?.let { p -> names.any { it in p } } ?: true

    /** 403 PERMISSION_DENIED unless the caller holds one of [names]. */
    fun require(vararg names: String) {
        if (!has(*names)) throw com.healthplus.common.error.ApiException(403, "PERMISSION_DENIED", "Your role does not allow this")
    }
}
