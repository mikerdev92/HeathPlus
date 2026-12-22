package com.healthplus.app.ui.navigation

import android.net.Uri
import android.os.Bundle
import androidx.fragment.app.Fragment
import androidx.navigation.NavController
import androidx.navigation.NavGraph
import androidx.navigation.NavType
import androidx.navigation.createGraph
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.fragment.fragment
import com.healthplus.app.ui.delivery.DeliveryMethodFragment
import com.healthplus.app.ui.delivery.OrderServiceFragment
import com.healthplus.app.ui.delivery.RegionEditFragment
import com.healthplus.app.ui.delivery.RegionServiceFragment
import com.healthplus.app.ui.home.HomeFragment
import com.healthplus.app.ui.login.LoginFragment
import com.healthplus.app.ui.main.DeliveryMenuItem
import com.healthplus.app.ui.main.MainTab
import com.healthplus.app.ui.main.AdMenuItem
import com.healthplus.app.ui.main.CensorMenuItem
import com.healthplus.app.ui.main.StatsMenuItem
import com.healthplus.app.ui.main.FinanceMenuItem
import com.healthplus.app.ui.main.FeedbackMenuItem
import com.healthplus.app.ui.feedback.FeedbackFragment
import com.healthplus.app.ui.employee.AddRoleFragment
import com.healthplus.app.ui.employee.EmployeeManagementFragment
import com.healthplus.app.ui.finance.BillListFragment
import com.healthplus.app.ui.finance.ShopWalletFragment
import com.healthplus.app.ui.finance.DepositHistoryFragment
import com.healthplus.app.ui.finance.SalesReportFragment
import com.healthplus.app.ui.finance.SalesProductFragment
import com.healthplus.app.domain.SummaryRange
import com.healthplus.app.ui.stats.AnalyzeSummaryFragment
import com.healthplus.app.ui.stats.DelivererStatsFragment
import com.healthplus.app.ui.stats.EarningStatsFragment
import com.healthplus.app.ui.stats.EmployeeStatsFragment
import com.healthplus.app.ui.stats.ProductHistoryFragment
import com.healthplus.app.ui.stats.ProductStatsFragment
import com.healthplus.app.ui.stats.SearchCountFragment
import com.healthplus.app.ui.stats.StatsPlaceholderFragment
import com.healthplus.app.ui.main.ReduceMenuItem
import com.healthplus.app.ui.ad.AdPlaceholderFragment
import com.healthplus.app.ui.ad.NoticeNewsFragment
import com.healthplus.app.ui.ad.ClassificationListFragment
import com.healthplus.app.ui.ad.ClassificationProductsFragment
import com.healthplus.app.ui.ad.ClassificationServiceFragment
import com.healthplus.app.ui.ad.HelpTopic
import com.healthplus.app.ui.ad.SaleHelpFragment
import com.healthplus.app.ui.ad.SaleHelpTopicFragment
import com.healthplus.app.domain.AdKind
import com.healthplus.app.ui.reduce.AddReductionFragment
import com.healthplus.app.ui.reduce.BundleEditFragment
import com.healthplus.app.ui.reduce.BundleFragment
import com.healthplus.app.ui.reduce.BundleSelectFragment
import com.healthplus.app.ui.reduce.LowestServiceFragment
import com.healthplus.app.ui.reduce.NormalReduceFragment
import com.healthplus.app.ui.reduce.PreferentialFragment
import com.healthplus.app.ui.main.TabFragment
import com.healthplus.app.ui.notice.ARG_NOTICE_ID
import com.healthplus.app.ui.notice.NoticeDetailFragment
import com.healthplus.app.ui.notice.NoticeListFragment
import com.healthplus.app.ui.orders.OrderDetailFragment
import com.healthplus.app.ui.orders.OrderEditFragment
import com.healthplus.app.ui.orders.OrderRulesFragment
import com.healthplus.app.ui.orders.OrdersFragment
import com.healthplus.app.ui.products.ApprovedProductsFragment
import com.healthplus.app.ui.products.DraftFragment
import com.healthplus.app.ui.products.DraftViewModel
import com.healthplus.app.ui.products.DuplicateProductsFragment
import com.healthplus.app.ui.products.HistoryFragment
import com.healthplus.app.ui.products.HistoryViewModel
import com.healthplus.app.ui.products.LowestPriceFragment
import com.healthplus.app.ui.products.PhotographyFragment
import com.healthplus.app.ui.products.ProductEditFragment
import com.healthplus.app.ui.products.ProductEditViewModel
import com.healthplus.app.ui.products.ReviewProductsFragment
import com.healthplus.app.ui.products.TrashManagementFragment
import com.healthplus.app.ui.register.RegisterFragment
import com.healthplus.app.ui.settings.SettingsFragment
import com.healthplus.app.ui.user.UserFragment

/**
 * Routes of the Navigation graph. A route with `{…}` is the destination's pattern (what
 * [NavController.currentDestination]'s route reports); the functions build the route to navigate to.
 * Argument names are the keys the fragments and their view models read.
 */
object Routes {
    const val ROOT = "root"
    /** Empty start page under the splash, until the session state is known. */
    const val LAUNCH = "launch"
    const val LOGIN = "login"
    const val REGISTER = "register"
    const val HOME = "home"

    const val PRODUCTS = "tab_products"
    const val ORDERS = "tab_orders"
    fun tab(tab: MainTab): String = "tab_${tab.name.lowercase()}"

    const val NOTICE_LIST = "notice_list"
    const val NOTICE_DETAIL = "notice_detail/{$ARG_NOTICE_ID}"
    fun noticeDetail(id: Long): String = "notice_detail/$id"

    const val SETTINGS = "settings"
    const val EMPLOYEES = "employees"
    /** Employee management opened on its Role set tab. */
    const val EMPLOYEE_ROLES = "employee_roles"
    const val MANAGEMENT_INFO = "management_info"
    const val SCORE_HISTORY = "score_history"
    const val SHOP_HISTORY = "shop_history"
    const val FILES = "files"
    const val ORDER_PROCESSING = "order_processing"
    const val ORDER_RETURN_REQUESTS = "order_processing_returns"
    const val WAREHOUSE = "warehouse"
    const val CONSIGNMENT = "consignment"
    /** Store side: the consignor's own page. */
    const val CONSIGNOR_PAGE = "consignor_page"
    const val FAQ = "faq"
    const val FAQ_TYPE = "faq/{${com.healthplus.app.ui.faq.FaqFragment.ARG_TYPE}}"
    fun faq(type: com.healthplus.app.domain.FaqType): String = "faq/${type.name}"
    const val ADD_ROLE = "add_role"
    const val THREAD_CHAT = "thread_chat/{${com.healthplus.app.ui.suggestion.ThreadChatFragment.ARG_ID}}"
    fun threadChat(id: Long): String = "thread_chat/$id"
    const val USER = "user"
    /** Store side (Normal user role). STORE_HOME is the bottom of its back stack, like HOME on the shop side. */
    const val MY_PAGE = "my_page"
    const val STORE_HOME = "store_home"
    const val STORE_CATEGORIES = "store_categories"
    const val STORE_CART = "store_cart"
    const val STORE_ORDERS = "store_orders?tab={tab}"
    fun storeOrders(tab: String): String = "store_orders?tab=$tab"
    const val STORE_PRODUCTS = "store_products?kind={kind}"
    fun storeProducts(kind: String?): String = if (kind == null) "store_products" else "store_products?kind=$kind"
    const val STORE_PRODUCT = "store_product/{id}?preview={preview}"
    fun storeProduct(id: Long, preview: Boolean = false): String = if (preview) "store_product/$id?preview=true" else "store_product/$id"
    const val STORE_CHECKOUT = "store_checkout?product={product}&variant={variant}&qty={qty}"
    fun storeCheckout(productId: Long, variantId: Long?, qty: Int): String = "store_checkout?product=$productId&variant=${variantId ?: 0}&qty=$qty"
    const val STORE_CHECKOUT_CART = "store_checkout"
    const val STORE_ORDER = "store_order/{id}"
    fun storeOrder(id: Long): String = "store_order/$id"
    const val STORE_ADDRESSES = "store_addresses?pick={pick}"
    fun storeAddresses(pick: Boolean): String = "store_addresses?pick=$pick"
    const val STORE_FAVORITES = "store_favorites"
    /** The bell's inbox (both sides). */
    const val NOTIFICATIONS = "notifications"
    const val DUPLICATES = "duplicates"
    const val UNDER_REVIEW = "under_review"
    const val PHOTOGRAPHY = "photography"
    const val LOWEST_PRICE = "lowest_price"
    fun delivery(item: DeliveryMenuItem): String = "delivery_${item.name.lowercase()}"
    fun reduce(item: ReduceMenuItem): String = "reduce_${item.name.lowercase()}"
    fun ad(item: AdMenuItem): String = "ad_${item.name.lowercase()}"
    fun censor(item: CensorMenuItem): String = "censor_${item.name.lowercase()}"
    fun stats(item: StatsMenuItem): String = "stats_${item.name.lowercase()}"
    fun finance(item: FinanceMenuItem): String = "finance_${item.name.lowercase()}"
    fun feedback(item: FeedbackMenuItem): String = "feedback_${item.name.lowercase()}"
    fun suggestion(item: com.healthplus.app.ui.main.SuggestionBoxItem): String = "suggestion_${item.name.lowercase()}"
    const val DEPOSIT_HISTORY = "finance_deposit_history"
    const val SALES_PRODUCT = "finance_sales_product/{${SalesProductFragment.ARG_ID}}?range={${SalesProductFragment.ARG_RANGE}}"
    fun salesProduct(id: Long, range: SummaryRange): String = "finance_sales_product/$id?range=${range.name}"
    const val PRODUCT_HISTORY = "stats_product/{${ProductHistoryFragment.ARG_ID}}?range={${ProductHistoryFragment.ARG_RANGE}}"
    fun productHistory(id: Long, range: SummaryRange): String = "stats_product/$id?range=${range.name}"
    const val CLS_THEME = "cls_theme/{${ClassificationListFragment.ARG_THEME}}"
    fun clsTheme(id: Long): String = "cls_theme/$id"
    const val CLS_PRODUCTS = "cls_products/{${ClassificationProductsFragment.ARG_ID}}"
    fun clsProducts(id: Long): String = "cls_products/$id"
    const val SALE_HELP_TOPIC = "sale_help/{${SaleHelpTopicFragment.ARG_TOPIC}}"
    fun saleHelp(topic: HelpTopic): String = "sale_help/${topic.name}"
    const val ADD_REDUCTION = "add_reduction"
    const val APPROVED_NOTICES = "approved_notices/{${com.healthplus.app.ui.ad.ApprovedNoticesFragment.ARG_SELECTED}}"
    const val APPROVED_IMAGE_ADS = "approved_image_ads/{${com.healthplus.app.ui.ad.ApprovedNoticesFragment.ARG_SELECTED}}"
    const val BUNDLE_EDIT = "bundle_edit/{${BundleEditFragment.ARG_ID}}"
    fun bundleEdit(id: Long): String = "bundle_edit/$id"
    const val BUNDLE_SELECT = "bundle_select?${BundleSelectFragment.ARG_IDS}={${BundleSelectFragment.ARG_IDS}}"
    fun bundleSelect(ids: List<Long>): String = "bundle_select?${BundleSelectFragment.ARG_IDS}=${ids.joinToString(",")}"

    const val HISTORY = "history/{${HistoryViewModel.ARG_PRODUCT}}/{${HistoryViewModel.ARG_KIND}}"
    fun history(productId: Long, kind: HistoryKind): String = "history/$productId/${kind.name}"

    const val PRODUCT_EDIT = "product_edit/{${ProductEditViewModel.ARG_PRODUCT}}"
    fun productEdit(productId: Long): String = "product_edit/$productId"

    const val TRASH = "trash_management"

    const val DRAFT = "draft?${DraftViewModel.ARG_DRAFT}={${DraftViewModel.ARG_DRAFT}}"
    fun draft(draftId: Long?): String = if (draftId == null) "draft" else "draft?${DraftViewModel.ARG_DRAFT}=$draftId"

    const val ORDER_DETAIL = "order_detail/{${OrderDetailFragment.ARG_ID}}?${OrderDetailFragment.ARG_QUERY}={${OrderDetailFragment.ARG_QUERY}}"
    fun orderDetail(id: Long, query: String): String = "order_detail/$id?${OrderDetailFragment.ARG_QUERY}=${Uri.encode(query)}"

    const val ORDER_EDIT = "order_edit/{${OrderEditFragment.ARG_ID}}"
    fun orderEdit(id: Long): String = "order_edit/$id"

    const val ORDER_RULES = "order_rules"

    const val REGION_EDIT = "region_edit?${RegionEditFragment.ARG_ID}={${RegionEditFragment.ARG_ID}}"
    fun regionEdit(id: Long?): String = if (id == null) "region_edit" else "region_edit?${RegionEditFragment.ARG_ID}=$id"
}

/** The app's navigation graph (built in code: the app has no XML layouts or resources for pages). */
fun NavController.buildAppGraph(): NavGraph = createGraph(startDestination = Routes.LAUNCH, route = Routes.ROOT) {
    fragment<LaunchFragment>(Routes.LAUNCH)
    fragment<LoginFragment>(Routes.LOGIN)
    fragment<RegisterFragment>(Routes.REGISTER)
    fragment<HomeFragment>(Routes.HOME)

    // Bottom tabs. Products is the Approved listings page; Orders is also Delivery → Order list.
    fragment<ApprovedProductsFragment>(Routes.PRODUCTS)
    fragment<OrdersFragment>(Routes.ORDERS)
    MainTab.entries.filter { it != MainTab.HOME && it != MainTab.PRODUCTS && it != MainTab.ORDERS && it != MainTab.FEEDBACK &&
        it != MainTab.SUGGESTIONS }.forEach { tab ->
        fragment<TabFragment>(Routes.tab(tab)) {
            argument(TabFragment.ARG_TAB) { type = NavType.StringType; defaultValue = tab.name }
        }
    }

    fragment<NoticeListFragment>(Routes.NOTICE_LIST)
    fragment<NoticeDetailFragment>(Routes.NOTICE_DETAIL) {
        argument(ARG_NOTICE_ID) { type = NavType.LongType }
    }

    fragment<SettingsFragment>(Routes.SETTINGS)
    fragment<EmployeeManagementFragment>(Routes.EMPLOYEES)
    fragment<EmployeeManagementFragment>(Routes.EMPLOYEE_ROLES) {
        argument(EmployeeManagementFragment.ARG_TAB) {
            type = NavType.StringType; defaultValue = com.healthplus.app.ui.employee.EmployeeTab.ROLES.name
        }
    }
    fragment<com.healthplus.app.ui.management.ManagementInfoFragment>(Routes.MANAGEMENT_INFO)
    fragment<com.healthplus.app.ui.score.ScoreHistoryFragment>(Routes.SCORE_HISTORY)
    fragment<com.healthplus.app.ui.history.HistoryFragment>(Routes.SHOP_HISTORY)
    fragment<com.healthplus.app.ui.files.FilesFragment>(Routes.FILES)
    fragment<com.healthplus.app.ui.orders.processing.OrderProcessingFragment>(Routes.ORDER_PROCESSING)
    // Same page opened on Returns (its view model reads the "tab" argument; the Requests list is the first one there).
    fragment<com.healthplus.app.ui.orders.processing.OrderProcessingFragment>(Routes.ORDER_RETURN_REQUESTS) {
        argument("tab") { type = NavType.StringType; defaultValue = com.healthplus.app.ui.orders.processing.ProcessingTab.RETURNS.name }
    }
    fragment<com.healthplus.app.ui.warehouse.WarehouseFragment>(Routes.WAREHOUSE)
    fragment<com.healthplus.app.ui.warehouse.ConsignmentFragment>(Routes.CONSIGNMENT)
    fragment<com.healthplus.app.ui.warehouse.ConsignorPageFragment>(Routes.CONSIGNOR_PAGE)
    fragment<com.healthplus.app.ui.faq.FaqTypesFragment>(Routes.FAQ)
    fragment<com.healthplus.app.ui.faq.FaqFragment>(Routes.FAQ_TYPE) {
        argument(com.healthplus.app.ui.faq.FaqFragment.ARG_TYPE) { type = NavType.StringType }
    }
    // Suggestion Box pages. Users ↔ Company is the Suggestions tab (bottom navigation), like Product feedback is the
    // Feedback tab; Company ↔ Administration Department is the same list page with its own conversations.
    fragment<com.healthplus.app.ui.suggestion.ThreadsFragment>(Routes.tab(MainTab.SUGGESTIONS)) {
        argument(com.healthplus.app.ui.suggestion.ThreadsFragment.ARG_CHANNEL) {
            type = NavType.StringType; defaultValue = com.healthplus.app.domain.ThreadChannel.USERS.name
        }
    }
    fragment<com.healthplus.app.ui.suggestion.ThreadsFragment>(Routes.suggestion(com.healthplus.app.ui.main.SuggestionBoxItem.COMPANY_ADMIN)) {
        argument(com.healthplus.app.ui.suggestion.ThreadsFragment.ARG_CHANNEL) {
            type = NavType.StringType; defaultValue = com.healthplus.app.domain.ThreadChannel.ADMIN.name
        }
    }
    fragment<com.healthplus.app.ui.suggestion.ThreadChatFragment>(Routes.THREAD_CHAT) {
        argument(com.healthplus.app.ui.suggestion.ThreadChatFragment.ARG_ID) { type = NavType.LongType }
    }
    fragment<com.healthplus.app.ui.suggestion.ThreadsFragment>(Routes.suggestion(com.healthplus.app.ui.main.SuggestionBoxItem.PETITION)) {
        argument(com.healthplus.app.ui.suggestion.ThreadsFragment.ARG_CHANNEL) {
            type = NavType.StringType; defaultValue = com.healthplus.app.domain.ThreadChannel.PETITION.name
        }
    }
    fragment<AddRoleFragment>(Routes.ADD_ROLE)
    fragment<UserFragment>(Routes.USER)
    fragment<com.healthplus.app.ui.user.MyPageFragment>(Routes.MY_PAGE)
    fragment<com.healthplus.app.ui.store.StoreProductsFragment>(Routes.STORE_HOME) {
        argument("home") { type = NavType.BoolType; defaultValue = true }
        argument("kind") { type = NavType.StringType; nullable = true; defaultValue = null }
    }
    fragment<com.healthplus.app.ui.store.StoreProductsFragment>(Routes.STORE_PRODUCTS) {
        argument("home") { type = NavType.BoolType; defaultValue = false }
        argument("kind") { type = NavType.StringType; nullable = true; defaultValue = null }
    }
    fragment<com.healthplus.app.ui.store.CategoriesFragment>(Routes.STORE_CATEGORIES)
    fragment<com.healthplus.app.ui.store.CartFragment>(Routes.STORE_CART)
    fragment<com.healthplus.app.ui.store.BuyerOrdersFragment>(Routes.STORE_ORDERS) {
        argument("tab") { type = NavType.StringType; defaultValue = "ALL" }
    }
    fragment<com.healthplus.app.ui.store.StoreProductFragment>(Routes.STORE_PRODUCT) {
        argument("id") { type = NavType.LongType }
        argument("preview") { type = NavType.BoolType; defaultValue = false }
    }
    fragment<com.healthplus.app.ui.store.CheckoutFragment>(Routes.STORE_CHECKOUT) {
        argument("product") { type = NavType.LongType; defaultValue = 0L }
        argument("variant") { type = NavType.LongType; defaultValue = 0L }
        argument("qty") { type = NavType.IntType; defaultValue = 1 }
    }
    fragment<com.healthplus.app.ui.store.CheckoutFragment>(Routes.STORE_CHECKOUT_CART)
    fragment<com.healthplus.app.ui.store.BuyerOrderFragment>(Routes.STORE_ORDER) {
        argument("id") { type = NavType.LongType }
    }
    fragment<com.healthplus.app.ui.store.AddressesFragment>(Routes.STORE_ADDRESSES) {
        argument("pick") { type = NavType.BoolType; defaultValue = false }
    }
    fragment<com.healthplus.app.ui.store.FavoritesFragment>(Routes.STORE_FAVORITES)
    fragment<com.healthplus.app.ui.notify.NotificationsFragment>(Routes.NOTIFICATIONS)

    fragment<DuplicateProductsFragment>(Routes.DUPLICATES)
    fragment<ReviewProductsFragment>(Routes.UNDER_REVIEW)
    fragment<PhotographyFragment>(Routes.PHOTOGRAPHY)
    fragment<LowestPriceFragment>(Routes.LOWEST_PRICE)

    fragment<DeliveryMethodFragment>(Routes.delivery(DeliveryMenuItem.METHOD))
    fragment<RegionServiceFragment>(Routes.delivery(DeliveryMenuItem.REGION))
    fragment<OrderServiceFragment>(Routes.delivery(DeliveryMenuItem.ORDER_SERVICE))
    fragment<com.healthplus.app.ui.stats.ShippingCostsFragment>(Routes.delivery(DeliveryMenuItem.COSTS))

    fragment<NormalReduceFragment>(Routes.reduce(ReduceMenuItem.NORMAL))
    fragment<AddReductionFragment>(Routes.ADD_REDUCTION)
    // News service request → Notice: the approved Publication censorship notices to choose from.
    fragment<com.healthplus.app.ui.ad.ApprovedNoticesFragment>(Routes.APPROVED_NOTICES) {
        argument(com.healthplus.app.ui.ad.ApprovedNoticesFragment.ARG_SELECTED) { type = NavType.LongType; defaultValue = 0L }
    }
    // Image ad request → Image ad: the same page with the approved Publication censorship image ads.
    fragment<com.healthplus.app.ui.ad.ApprovedNoticesFragment>(Routes.APPROVED_IMAGE_ADS) {
        argument(com.healthplus.app.ui.ad.ApprovedNoticesFragment.ARG_SELECTED) { type = NavType.LongType; defaultValue = 0L }
        argument(com.healthplus.app.ui.ad.ApprovedNoticesFragment.ARG_IMAGE) { type = NavType.BoolType; defaultValue = true }
    }
    fragment<BundleEditFragment>(Routes.BUNDLE_EDIT) {
        argument(BundleEditFragment.ARG_ID) { type = NavType.LongType }
    }
    fragment<BundleSelectFragment>(Routes.BUNDLE_SELECT) {
        argument(BundleSelectFragment.ARG_IDS) { type = NavType.StringType; defaultValue = "" }
    }
    fragment<PreferentialFragment>(Routes.reduce(ReduceMenuItem.POINTS))
    fragment<BundleFragment>(Routes.reduce(ReduceMenuItem.BUNDLE))
    fragment<LowestServiceFragment>(Routes.reduce(ReduceMenuItem.LOWEST))
    // Notice news and Image ad: the same page, each with its own list.
    listOf(
        Routes.ad(AdMenuItem.NOTICE_NEWS) to AdKind.NEWS, Routes.ad(AdMenuItem.IMAGE) to AdKind.IMAGE,
        Routes.censor(CensorMenuItem.NOTICE_NEWS) to AdKind.CENSOR_NEWS, Routes.censor(CensorMenuItem.IMAGE) to AdKind.CENSOR_IMAGE,
    ).forEach { (route, kind) ->
        fragment<NoticeNewsFragment>(route) {
            argument(NoticeNewsFragment.ARG_KIND) { type = NavType.StringType; defaultValue = kind.name }
        }
    }
    fragment<ClassificationServiceFragment>(Routes.ad(AdMenuItem.CLASSIFICATION))
    fragment<ClassificationListFragment>(Routes.CLS_THEME) {
        argument(ClassificationListFragment.ARG_THEME) { type = NavType.LongType }
    }
    fragment<ClassificationProductsFragment>(Routes.CLS_PRODUCTS) {
        argument(ClassificationProductsFragment.ARG_ID) { type = NavType.LongType }
    }
    fragment<SaleHelpFragment>(Routes.ad(AdMenuItem.SALE_HELP))
    fragment<SaleHelpTopicFragment>(Routes.SALE_HELP_TOPIC) {
        argument(SaleHelpTopicFragment.ARG_TOPIC) { type = NavType.StringType }
    }
    fragment<AnalyzeSummaryFragment>(Routes.stats(StatsMenuItem.SUMMARY))
    listOf(StatsMenuItem.PRODUCTS, StatsMenuItem.PRODUCT_TYPES, StatsMenuItem.VISITORS).forEach { item ->
        fragment<ProductStatsFragment>(Routes.stats(item)) {
            argument(ProductStatsFragment.ARG_ITEM) { type = NavType.StringType; defaultValue = item.name }
        }
    }
    fragment<SearchCountFragment>(Routes.stats(StatsMenuItem.SEARCH_COUNT))
    fragment<com.healthplus.app.ui.management.SitePagesFragment>("site_pages?tab={tab}") {
        argument("tab") { type = NavType.StringType; defaultValue = "0" }
    }
    fragment<com.healthplus.app.ui.stats.MonthlyTotalFragment>(Routes.stats(StatsMenuItem.MONTHLY))
    fragment<com.healthplus.app.ui.stats.InventoryAnalysisFragment>(Routes.stats(StatsMenuItem.INVENTORY))
    fragment<com.healthplus.app.ui.stats.PriceCompareFragment>(Routes.stats(StatsMenuItem.PRICE_COMPARE))
    fragment<com.healthplus.app.ui.stats.AnalysisDownloadFragment>(Routes.stats(StatsMenuItem.DOWNLOAD))
    fragment<EmployeeStatsFragment>(Routes.stats(StatsMenuItem.EMPLOYEES))
    listOf(StatsMenuItem.DELIVERERS, StatsMenuItem.DELIVERY_REGIONS).forEach { item ->
        fragment<DelivererStatsFragment>(Routes.stats(item)) {
            argument(DelivererStatsFragment.ARG_ITEM) { type = NavType.StringType; defaultValue = item.name }
        }
    }
    listOf(StatsMenuItem.EARNING, StatsMenuItem.ORDERS, StatsMenuItem.CLIENTS).forEach { item ->
        fragment<EarningStatsFragment>(Routes.stats(item)) {
            argument(EarningStatsFragment.ARG_ITEM) { type = NavType.StringType; defaultValue = item.name }
        }
    }
    fragment<ProductHistoryFragment>(Routes.PRODUCT_HISTORY) {
        argument(ProductHistoryFragment.ARG_ID) { type = NavType.LongType }
        argument(ProductHistoryFragment.ARG_RANGE) { type = NavType.StringType; defaultValue = SummaryRange.LAST_30_DAYS.name }
    }
    StatsMenuItem.entries.filter { it !in listOf(StatsMenuItem.SUMMARY, StatsMenuItem.PRODUCTS, StatsMenuItem.EARNING, StatsMenuItem.ORDERS,
        StatsMenuItem.SEARCH_COUNT, StatsMenuItem.PRODUCT_TYPES, StatsMenuItem.CLIENTS,
        StatsMenuItem.VISITORS, StatsMenuItem.DELIVERERS, StatsMenuItem.DELIVERY_REGIONS,
        StatsMenuItem.EMPLOYEES, StatsMenuItem.MONTHLY, StatsMenuItem.INVENTORY, StatsMenuItem.PRICE_COMPARE, StatsMenuItem.DOWNLOAD) }.forEach { item ->
        fragment<StatsPlaceholderFragment>(Routes.stats(item)) {
            argument(StatsPlaceholderFragment.ARG_ITEM) { type = NavType.StringType; defaultValue = item.name }
        }
    }
    fragment<ShopWalletFragment>(Routes.finance(FinanceMenuItem.WALLET))
    fragment<DepositHistoryFragment>(Routes.DEPOSIT_HISTORY)
    fragment<SalesReportFragment>(Routes.finance(FinanceMenuItem.SALES_REPORT))
    fragment<SalesProductFragment>(Routes.SALES_PRODUCT) {
        argument(SalesProductFragment.ARG_ID) { type = NavType.LongType }
        argument(SalesProductFragment.ARG_RANGE) { type = NavType.StringType; defaultValue = SummaryRange.TODAY.name }
    }
    fragment<BillListFragment>(Routes.finance(FinanceMenuItem.BILLS))
    // Product and Company feedback: the same page, each with its own reviews. Product feedback is the Feedback tab
    // (bottom navigation), like the Order list is the Orders tab.
    fragment<FeedbackFragment>(Routes.tab(MainTab.FEEDBACK)) {
        argument(FeedbackFragment.ARG_ITEM) { type = NavType.StringType; defaultValue = FeedbackMenuItem.PRODUCT.name }
    }
    FeedbackMenuItem.entries.filter { it != FeedbackMenuItem.PRODUCT }.forEach { item ->
        fragment<FeedbackFragment>(Routes.feedback(item)) {
            argument(FeedbackFragment.ARG_ITEM) { type = NavType.StringType; defaultValue = item.name }
        }
    }
    AdMenuItem.entries.filter { it == AdMenuItem.RECOMMEND }.forEach { item ->
        fragment<AdPlaceholderFragment>(Routes.ad(item)) {
            argument(AdPlaceholderFragment.ARG_ITEM) { type = NavType.StringType; defaultValue = item.name }
        }
    }

    fragment<HistoryFragment>(Routes.HISTORY) {
        argument(HistoryViewModel.ARG_PRODUCT) { type = NavType.LongType }
        argument(HistoryViewModel.ARG_KIND) { type = NavType.StringType }
    }
    fragment<ProductEditFragment>(Routes.PRODUCT_EDIT) {
        argument(ProductEditViewModel.ARG_PRODUCT) { type = NavType.LongType }
    }
    fragment<TrashManagementFragment>(Routes.TRASH)
    // 0 = a new draft.
    fragment<DraftFragment>(Routes.DRAFT) {
        argument(DraftViewModel.ARG_DRAFT) { type = NavType.LongType; defaultValue = 0L }
    }

    fragment<OrderDetailFragment>(Routes.ORDER_DETAIL) {
        argument(OrderDetailFragment.ARG_ID) { type = NavType.LongType }
        argument(OrderDetailFragment.ARG_QUERY) { type = NavType.StringType; defaultValue = "" }
    }
    fragment<OrderEditFragment>(Routes.ORDER_EDIT) {
        argument(OrderEditFragment.ARG_ID) { type = NavType.LongType }
    }
    fragment<OrderRulesFragment>(Routes.ORDER_RULES)
    // 0 = add a region.
    fragment<RegionEditFragment>(Routes.REGION_EDIT) {
        argument(RegionEditFragment.ARG_ID) { type = NavType.LongType; defaultValue = 0L }
    }
}

/**
 * The page container: a [NavHostFragment] that sets the graph itself, after its saved back stack is restored,
 * so a recreation (e.g. a language switch) comes back on the same pages.
 */
class AppNavHostFragment : NavHostFragment() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        navController.graph = navController.buildAppGraph()
    }
}

/** Blank start destination: covered by the splash until MainActivity routes to Login or Home. */
class LaunchFragment : Fragment()
