package com.healthplus.app.ui.employee

import androidx.annotation.StringRes
import com.healthplus.app.R
import com.healthplus.app.domain.Permission
import com.healthplus.app.domain.PermissionGroup

/** Label of a permission area (Add role list). */
@StringRes
internal fun PermissionGroup.label(): Int = when (this) {
    PermissionGroup.ORDER -> R.string.perm_group_order
    PermissionGroup.DELIVERY -> R.string.perm_group_delivery
    PermissionGroup.PRODUCTS -> R.string.perm_group_products
    PermissionGroup.STORAGE -> R.string.perm_group_storage
    PermissionGroup.SERVICE -> R.string.perm_group_service
    PermissionGroup.FINANCIAL -> R.string.perm_group_financial
    PermissionGroup.AD -> R.string.perm_group_ad
    PermissionGroup.EMPLOYEE -> R.string.perm_group_employee
    PermissionGroup.FILES -> R.string.perm_group_files
    PermissionGroup.SITE -> R.string.perm_group_site
    PermissionGroup.ANALYZE -> R.string.perm_group_analyze
    PermissionGroup.CONSIGNMENT -> R.string.perm_group_consignment
    PermissionGroup.HISTORY -> R.string.perm_group_history
}

/** Label of one permission (checkbox in Add role). */
@StringRes
internal fun Permission.label(): Int = when (this) {
    Permission.ORDER_PROGRESS -> R.string.perm_order_progress
    Permission.ORDER_DETAILS -> R.string.perm_order_details
    Permission.ORDER_HISTORY -> R.string.perm_order_history
    Permission.ORDER_CANCEL -> R.string.perm_order_cancel
    Permission.ORDER_ACCEPT -> R.string.perm_order_accept
    Permission.ORDER_ASSIGN -> R.string.perm_order_assign
    Permission.ORDER_PENDING_DELIVERY -> R.string.perm_order_pending_delivery
    Permission.ORDER_CHANGE_DELIVERER -> R.string.perm_order_change_deliverer
    Permission.ORDER_START_DELIVERY -> R.string.perm_order_start_delivery
    Permission.ORDER_COMPLETE -> R.string.perm_order_complete
    Permission.ORDER_DELIVERY_TIME -> R.string.perm_order_delivery_time
    Permission.ORDER_DELIVERY_INFO -> R.string.perm_order_delivery_info
    Permission.ORDER_DELIVERY_FEE -> R.string.perm_order_delivery_fee
    Permission.ORDER_ITEMS -> R.string.perm_order_items
    Permission.ORDER_PRINT_STATUS -> R.string.perm_order_print_status
    Permission.ORDER_PRINT -> R.string.perm_order_print
    Permission.ORDER_CONSOLIDATE -> R.string.perm_order_consolidate
    Permission.ORDER_PACKING -> R.string.perm_order_packing
    Permission.ORDER_RETURNS -> R.string.perm_order_returns
    Permission.ORDER_DOWNLOAD -> R.string.perm_order_download
    Permission.DELIVERY_FEE -> R.string.perm_delivery_fee
    Permission.DELIVERY_REGION -> R.string.perm_delivery_region
    Permission.DELIVERY_METHOD -> R.string.perm_delivery_method
    Permission.DELIVERY_REGION_SHIPPING -> R.string.perm_delivery_region_shipping
    Permission.DELIVERY_FREE -> R.string.perm_delivery_free
    Permission.DELIVERY_ORDER_SHIPPING -> R.string.perm_delivery_order_shipping
    Permission.DELIVERY_TOTAL_COST -> R.string.perm_delivery_total_cost
    Permission.PRODUCT_INQUIRY -> R.string.perm_product_inquiry
    Permission.PRODUCT_LOAD -> R.string.perm_product_load
    Permission.PRODUCT_EDIT -> R.string.perm_product_edit
    Permission.PRODUCT_TRASH -> R.string.perm_product_trash
    Permission.PRODUCT_TO_TRASH -> R.string.perm_product_to_trash
    Permission.PRODUCT_RESTORE -> R.string.perm_product_restore
    Permission.PRODUCT_DELETE -> R.string.perm_product_delete
    Permission.PRODUCT_DUPLICATE -> R.string.perm_product_duplicate
    Permission.PRODUCT_FEATURED -> R.string.perm_product_featured
    Permission.PRODUCT_PREVIEW -> R.string.perm_product_preview
    Permission.PRODUCT_RESET -> R.string.perm_product_reset
    Permission.PRODUCT_DOWNLOAD -> R.string.perm_product_download
    Permission.PRODUCT_INVENTORY -> R.string.perm_product_inventory
    Permission.PRODUCT_INVENTORY_DOWNLOAD -> R.string.perm_product_inventory_download
    Permission.PRODUCT_PRICE -> R.string.perm_product_price
    Permission.PRODUCT_QA -> R.string.perm_product_qa
    Permission.PRODUCT_HINTS -> R.string.perm_product_hints
    Permission.PRODUCT_LOWEST_PRICE -> R.string.perm_product_lowest_price
    Permission.STORAGE_MANAGEMENT -> R.string.perm_storage_management
    Permission.STORAGE_VERIFICATION -> R.string.perm_storage_verification
    Permission.STORAGE_RETURNS -> R.string.perm_storage_returns
    Permission.SERVICE_ANNOUNCEMENTS -> R.string.perm_service_announcements
    Permission.SERVICE_WRITE_FEEDBACK -> R.string.perm_service_write_feedback
    Permission.SERVICE_RESPOND -> R.string.perm_service_respond
    Permission.SERVICE_PRODUCT_FEEDBACK -> R.string.perm_service_product_feedback
    Permission.SERVICE_COMPANY_FEEDBACK -> R.string.perm_service_company_feedback
    Permission.SERVICE_MORE_ITEMS -> R.string.perm_service_more_items
    Permission.FINANCE_SALES_VIEW -> R.string.perm_finance_sales_view
    Permission.FINANCE_SALES_DOWNLOAD -> R.string.perm_finance_sales_download
    Permission.FINANCE_INVOICES -> R.string.perm_finance_invoices
    Permission.FINANCE_INVOICE_STATUS -> R.string.perm_finance_invoice_status
    Permission.FINANCE_WALLET -> R.string.perm_finance_wallet
    Permission.FINANCE_WALLET_MANAGE -> R.string.perm_finance_wallet_manage
    Permission.AD_BUNDLES -> R.string.perm_ad_bundles
    Permission.AD_BUNDLE_EDIT -> R.string.perm_ad_bundle_edit
    Permission.AD_PRIORITY -> R.string.perm_ad_priority
    Permission.AD_CATEGORY -> R.string.perm_ad_category
    Permission.AD_WALLET -> R.string.perm_ad_wallet
    Permission.EMPLOYEE_VIEW -> R.string.perm_employee_view
    Permission.EMPLOYEE_ADD -> R.string.perm_employee_add
    Permission.EMPLOYEE_APPROVAL -> R.string.perm_employee_approval
    Permission.EMPLOYEE_EDIT -> R.string.perm_employee_edit
    Permission.EMPLOYEE_PASSWORD -> R.string.perm_employee_password
    Permission.EMPLOYEE_ROLES -> R.string.perm_employee_roles
    Permission.FILES_VIEW -> R.string.perm_files_view
    Permission.SITE_COMPANY -> R.string.perm_site_company
    Permission.SITE_ABOUT -> R.string.perm_site_about
    Permission.SITE_TEAM -> R.string.perm_site_team
    Permission.ANALYZE_COMPREHENSIVE -> R.string.perm_analyze_comprehensive
    Permission.ANALYZE_ORDERS -> R.string.perm_analyze_orders
    Permission.ANALYZE_PRODUCTS -> R.string.perm_analyze_products
    Permission.ANALYZE_EARNINGS -> R.string.perm_analyze_earnings
    Permission.ANALYZE_CLIENTS -> R.string.perm_analyze_clients
    Permission.ANALYZE_PRODUCT_TYPES -> R.string.perm_analyze_product_types
    Permission.ANALYZE_VISITORS -> R.string.perm_analyze_visitors
    Permission.ANALYZE_DELIVERY -> R.string.perm_analyze_delivery
    Permission.ANALYZE_STAFF -> R.string.perm_analyze_staff
    Permission.ANALYZE_PRICE_COMPARE -> R.string.perm_analyze_price_compare
    Permission.ANALYZE_INVENTORY -> R.string.perm_analyze_inventory
    Permission.ANALYZE_DOWNLOAD -> R.string.perm_analyze_download
    Permission.ANALYZE_MONTHLY -> R.string.perm_analyze_monthly
    Permission.CONSIGN_PRODUCTS -> R.string.perm_consign_products
    Permission.CONSIGN_INVENTORY_REQUESTS -> R.string.perm_consign_inventory_requests
    Permission.CONSIGN_PRICE_REQUESTS -> R.string.perm_consign_price_requests
    Permission.CONSIGN_PAYMENT_REQUESTS -> R.string.perm_consign_payment_requests
    Permission.CONSIGN_CONSIGNORS -> R.string.perm_consign_consignors
    Permission.CONSIGN_FINANCE -> R.string.perm_consign_finance
    Permission.CONSIGN_REFUNDS -> R.string.perm_consign_refunds
    Permission.HISTORY_ACCOUNT -> R.string.perm_history_account
    Permission.HISTORY_COMPANY -> R.string.perm_history_company
    Permission.HISTORY_PRODUCT -> R.string.perm_history_product
    Permission.HISTORY_SHIPPING -> R.string.perm_history_shipping
    Permission.HISTORY_REVIEW -> R.string.perm_history_review
    Permission.HISTORY_COMMENT -> R.string.perm_history_comment
    Permission.HISTORY_FILE -> R.string.perm_history_file
    Permission.HISTORY_DELIVERER -> R.string.perm_history_deliverer
    Permission.HISTORY_CONSIGNOR -> R.string.perm_history_consignor
    Permission.HISTORY_CLASSIFICATION -> R.string.perm_history_classification
    Permission.HISTORY_ORDER_ITEM -> R.string.perm_history_order_item
    Permission.HISTORY_FINANCIAL -> R.string.perm_history_financial
    Permission.HISTORY_DISCOUNT -> R.string.perm_history_discount
    Permission.HISTORY_WASTE -> R.string.perm_history_waste
    Permission.HISTORY_SCORE -> R.string.perm_history_score
    Permission.HISTORY_INVENTORY -> R.string.perm_history_inventory
}
