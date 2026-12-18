package com.healthplus.app.domain

/** What an employee does in the shop. */
enum class EmployeeRole {
    MANAGER, PHARMACIST, CASHIER, WAREHOUSE, CUSTOMER_SERVICE, DELIVERER;

    /** This built-in role's id in Role set (roles the shop adds start at 100). */
    val id: Long get() = ordinal + 1L

    companion object {
        fun byId(id: Long): EmployeeRole? = entries.getOrNull((id - 1).toInt())
    }
}

/** How an employee signed in (Join device): a computer on a fixed network, the app on a mobile network, or a phone browser. */
enum class JoinDevice { FIXED_NETWORK, MOBILE_NETWORK, PHONE_BROWSER }

/** Whether an employee's account can be used: in use, not used lately, or switched off by the shop. */
enum class EmployeeStatus { ACTIVE, INACTIVE, DISABLED }

/**
 * A shop employee (Employee management → Employee list). [lastJoinedAt] is the last sign-in, "yyyy-MM-dd HH:mm";
 * [device] is the device used for it. [roleId] is a [ShopRole] id; [phones] are the employee's mobile numbers.
 */
data class Employee(
    val id: Long,
    val name: String,
    val username: String,
    val roleId: Long,
    val lastJoinedAt: String,
    val device: String,
    val status: EmployeeStatus,
    val phones: List<String>,
    /** Null until the employee has signed in. */
    val joinDevice: JoinDevice? = null,
    val pending: Boolean = false,
)

/**
 * A deliverer working for the shop (Employee management → Deliverer list). [roleId] is a [ShopRole] id; [phones] are
 * mobile numbers; [score] is the feedback score, out of 5; [joinDevice] is null until they have signed in.
 */
data class Deliverer(
    val id: Long,
    val name: String,
    val username: String,
    val roleId: Long,
    val phones: List<String>,
    val deliveries: Int,
    val score: Double,
    val status: EmployeeStatus,
    val joinDevice: JoinDevice? = null,
    val pending: Boolean = false,
)

/**
 * Employee list filter: [query] in the name or username; [role] (a [ShopRole] id) and [device] (null = all);
 * [bannedOnly] = only banned ([EmployeeStatus.DISABLED]) employees.
 */
data class EmployeeFilter(val query: String = "", val role: Long? = null, val device: JoinDevice? = null, val bannedOnly: Boolean = false) {
    val active: Boolean get() = query.isNotBlank() || role != null || device != null || bannedOnly
}

/**
 * Deliverer list filter: [query] in the name, username or phone; [role], [device] and [minScore] (feedback score at
 * least this) — null = any; [bannedOnly] = only banned deliverers.
 */
data class DelivererFilter(
    val query: String = "",
    val role: Long? = null,
    val device: JoinDevice? = null,
    val bannedOnly: Boolean = false,
    val minScore: Double? = null,
) {
    val active: Boolean get() = query.isNotBlank() || role != null || device != null || bannedOnly || minScore != null
}

/** Areas of the app a role can be given access to (Role set → Add role), in the order shown. */
enum class PermissionGroup { ORDER, DELIVERY, PRODUCTS, STORAGE, SERVICE, FINANCIAL, AD, EMPLOYEE, FILES, SITE, ANALYZE, CONSIGNMENT, HISTORY }

/** One thing a role may do, inside its [group]. */
enum class Permission(val group: PermissionGroup) {
    ORDER_PROGRESS(PermissionGroup.ORDER), ORDER_DETAILS(PermissionGroup.ORDER), ORDER_HISTORY(PermissionGroup.ORDER),
    ORDER_CANCEL(PermissionGroup.ORDER), ORDER_ACCEPT(PermissionGroup.ORDER), ORDER_ASSIGN(PermissionGroup.ORDER),
    ORDER_PENDING_DELIVERY(PermissionGroup.ORDER), ORDER_CHANGE_DELIVERER(PermissionGroup.ORDER), ORDER_START_DELIVERY(PermissionGroup.ORDER),
    ORDER_COMPLETE(PermissionGroup.ORDER), ORDER_DELIVERY_TIME(PermissionGroup.ORDER), ORDER_DELIVERY_INFO(PermissionGroup.ORDER),
    ORDER_DELIVERY_FEE(PermissionGroup.ORDER), ORDER_ITEMS(PermissionGroup.ORDER), ORDER_PRINT_STATUS(PermissionGroup.ORDER),
    ORDER_PRINT(PermissionGroup.ORDER), ORDER_CONSOLIDATE(PermissionGroup.ORDER), ORDER_PACKING(PermissionGroup.ORDER),
    ORDER_RETURNS(PermissionGroup.ORDER), ORDER_DOWNLOAD(PermissionGroup.ORDER),
    DELIVERY_FEE(PermissionGroup.DELIVERY), DELIVERY_REGION(PermissionGroup.DELIVERY), DELIVERY_METHOD(PermissionGroup.DELIVERY),
    DELIVERY_REGION_SHIPPING(PermissionGroup.DELIVERY), DELIVERY_FREE(PermissionGroup.DELIVERY), DELIVERY_ORDER_SHIPPING(PermissionGroup.DELIVERY),
    DELIVERY_TOTAL_COST(PermissionGroup.DELIVERY),
    PRODUCT_INQUIRY(PermissionGroup.PRODUCTS), PRODUCT_LOAD(PermissionGroup.PRODUCTS), PRODUCT_EDIT(PermissionGroup.PRODUCTS),
    PRODUCT_TRASH(PermissionGroup.PRODUCTS), PRODUCT_TO_TRASH(PermissionGroup.PRODUCTS), PRODUCT_RESTORE(PermissionGroup.PRODUCTS),
    PRODUCT_DELETE(PermissionGroup.PRODUCTS), PRODUCT_DUPLICATE(PermissionGroup.PRODUCTS), PRODUCT_FEATURED(PermissionGroup.PRODUCTS),
    PRODUCT_PREVIEW(PermissionGroup.PRODUCTS), PRODUCT_RESET(PermissionGroup.PRODUCTS), PRODUCT_DOWNLOAD(PermissionGroup.PRODUCTS),
    PRODUCT_INVENTORY(PermissionGroup.PRODUCTS), PRODUCT_INVENTORY_DOWNLOAD(PermissionGroup.PRODUCTS), PRODUCT_PRICE(PermissionGroup.PRODUCTS),
    PRODUCT_QA(PermissionGroup.PRODUCTS), PRODUCT_HINTS(PermissionGroup.PRODUCTS), PRODUCT_LOWEST_PRICE(PermissionGroup.PRODUCTS),
    STORAGE_MANAGEMENT(PermissionGroup.STORAGE), STORAGE_VERIFICATION(PermissionGroup.STORAGE), STORAGE_RETURNS(PermissionGroup.STORAGE),
    SERVICE_ANNOUNCEMENTS(PermissionGroup.SERVICE), SERVICE_WRITE_FEEDBACK(PermissionGroup.SERVICE), SERVICE_RESPOND(PermissionGroup.SERVICE),
    SERVICE_PRODUCT_FEEDBACK(PermissionGroup.SERVICE), SERVICE_COMPANY_FEEDBACK(PermissionGroup.SERVICE), SERVICE_MORE_ITEMS(PermissionGroup.SERVICE),
    FINANCE_SALES_VIEW(PermissionGroup.FINANCIAL), FINANCE_SALES_DOWNLOAD(PermissionGroup.FINANCIAL), FINANCE_INVOICES(PermissionGroup.FINANCIAL),
    FINANCE_INVOICE_STATUS(PermissionGroup.FINANCIAL), FINANCE_WALLET(PermissionGroup.FINANCIAL), FINANCE_WALLET_MANAGE(PermissionGroup.FINANCIAL),
    AD_BUNDLES(PermissionGroup.AD), AD_BUNDLE_EDIT(PermissionGroup.AD), AD_PRIORITY(PermissionGroup.AD),
    AD_CATEGORY(PermissionGroup.AD), AD_WALLET(PermissionGroup.AD),
    EMPLOYEE_VIEW(PermissionGroup.EMPLOYEE), EMPLOYEE_ADD(PermissionGroup.EMPLOYEE), EMPLOYEE_APPROVAL(PermissionGroup.EMPLOYEE),
    EMPLOYEE_EDIT(PermissionGroup.EMPLOYEE), EMPLOYEE_PASSWORD(PermissionGroup.EMPLOYEE), EMPLOYEE_ROLES(PermissionGroup.EMPLOYEE),
    FILES_VIEW(PermissionGroup.FILES),
    SITE_COMPANY(PermissionGroup.SITE), SITE_ABOUT(PermissionGroup.SITE), SITE_TEAM(PermissionGroup.SITE),
    ANALYZE_COMPREHENSIVE(PermissionGroup.ANALYZE), ANALYZE_ORDERS(PermissionGroup.ANALYZE), ANALYZE_PRODUCTS(PermissionGroup.ANALYZE),
    ANALYZE_EARNINGS(PermissionGroup.ANALYZE), ANALYZE_CLIENTS(PermissionGroup.ANALYZE), ANALYZE_PRODUCT_TYPES(PermissionGroup.ANALYZE),
    ANALYZE_VISITORS(PermissionGroup.ANALYZE), ANALYZE_DELIVERY(PermissionGroup.ANALYZE), ANALYZE_STAFF(PermissionGroup.ANALYZE),
    ANALYZE_PRICE_COMPARE(PermissionGroup.ANALYZE), ANALYZE_INVENTORY(PermissionGroup.ANALYZE), ANALYZE_DOWNLOAD(PermissionGroup.ANALYZE),
    ANALYZE_MONTHLY(PermissionGroup.ANALYZE),
    CONSIGN_PRODUCTS(PermissionGroup.CONSIGNMENT), CONSIGN_INVENTORY_REQUESTS(PermissionGroup.CONSIGNMENT), CONSIGN_PRICE_REQUESTS(PermissionGroup.CONSIGNMENT),
    CONSIGN_PAYMENT_REQUESTS(PermissionGroup.CONSIGNMENT), CONSIGN_CONSIGNORS(PermissionGroup.CONSIGNMENT), CONSIGN_FINANCE(PermissionGroup.CONSIGNMENT),
    CONSIGN_REFUNDS(PermissionGroup.CONSIGNMENT),
    HISTORY_ACCOUNT(PermissionGroup.HISTORY), HISTORY_COMPANY(PermissionGroup.HISTORY), HISTORY_PRODUCT(PermissionGroup.HISTORY),
    HISTORY_SHIPPING(PermissionGroup.HISTORY), HISTORY_REVIEW(PermissionGroup.HISTORY), HISTORY_COMMENT(PermissionGroup.HISTORY),
    HISTORY_FILE(PermissionGroup.HISTORY), HISTORY_DELIVERER(PermissionGroup.HISTORY), HISTORY_CONSIGNOR(PermissionGroup.HISTORY),
    HISTORY_CLASSIFICATION(PermissionGroup.HISTORY), HISTORY_ORDER_ITEM(PermissionGroup.HISTORY), HISTORY_FINANCIAL(PermissionGroup.HISTORY),
    HISTORY_DISCOUNT(PermissionGroup.HISTORY), HISTORY_WASTE(PermissionGroup.HISTORY), HISTORY_SCORE(PermissionGroup.HISTORY),
    HISTORY_INVENTORY(PermissionGroup.HISTORY),
    ;

    companion object {
        fun of(group: PermissionGroup): List<Permission> = entries.filter { it.group == group }
    }
}

/**
 * A role in Role set: one of the built-in [EmployeeRole]s ([builtIn], named by the app) or one the shop added
 * ([name]). [employees] = employees with this role.
 */
data class ShopRole(val id: Long, val name: String, val builtIn: EmployeeRole?, val permissions: Set<Permission>, val employees: Int)
