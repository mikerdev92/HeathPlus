package com.healthplus.app.ui.navigation

import androidx.fragment.app.Fragment
import com.healthplus.app.domain.ProductMenuItem
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainTab

/** Navigation used by the pages. [com.healthplus.app.MainActivity] implements it with Jetpack Navigation ([Routes]). */
interface AppNav {
    fun openTab(tab: MainTab)
    fun openNotice(id: Long)
    fun openNoticeList()
    /** The bell: the notification inbox, on top of the current page. */
    fun openNotifications()
    fun openDrawerItem(item: DrawerItem)
    /** Order processing on Returns → Requests (a shopper asked for a return). */
    fun openReturnRequests()
    /** Shop sidebar → My page: the store side (Normal user role), on My page. */
    fun openUserPage()

    /** Store side (Normal user role). */
    fun openUserTab(tab: com.healthplus.app.ui.store.UserTab)
    fun openUserItem(item: com.healthplus.app.ui.store.UserDrawerItem)
    /** Store sidebar → To my Shop (only for users who own a shop). */
    fun switchToShop()
    /** Shop sidebar → My page. */
    fun switchToUser()
    /** To the pages of the shop the user works for (their staff role). */
    fun switchToRole()
    /** Store sidebar → To my consignor page (only for consignors). */
    fun openConsignorPage()
    fun openStoreProduct(id: Long)

    /** A listing as customers see it in the store (Preview; it cannot be bought from there). */
    fun openProductPreview(id: Long)

    /** Management information → About us (tab 0) or Team (tab 1). */
    fun openSitePages(tab: Int)
    /** A category's products ([kind] null = all). */
    fun openStoreProducts(kind: String?)
    /** Checkout: [line] for Buy now, null for the cart's selected lines. */
    fun openCheckout(line: com.healthplus.app.data.remote.shop.LineDto?)
    fun openBuyerOrder(id: Long)
    /** My orders on [tab] (replaces the page on top when it is My orders already). */
    fun openBuyerOrders(tab: com.healthplus.app.ui.store.BuyerTab)
    /** Delivery addresses; [pick] = choose one for the checkout and come back. */
    fun openAddresses(pick: Boolean)
    fun openProductMenu(item: ProductMenuItem)
    fun openDeliveryMenu(item: com.healthplus.app.ui.main.DeliveryMenuItem)
    /** Reduce service sheet: Normal reduce service, or a placeholder page for the others. */
    fun openReduceMenu(item: com.healthplus.app.ui.main.ReduceMenuItem)
    /** Ad manage sheet: one page per item (placeholders until specified). */
    fun openAdMenu(item: com.healthplus.app.ui.main.AdMenuItem)
    /** Publication censorship sheet: Notice news / Image ads. */
    fun openCensorMenu(item: com.healthplus.app.ui.main.CensorMenuItem)
    /** Analytical statistics sheet: one page per entry (placeholders until specified). */
    fun openStatsMenu(item: com.healthplus.app.ui.main.StatsMenuItem)
    /** Financial sheet: Shop wallet / Sales report / Bill list (placeholders until specified). */
    fun openFinanceMenu(item: com.healthplus.app.ui.main.FinanceMenuItem)
    /** Feedback sheet (sidebar): Product feedback / Company feedback (the same view-only review page). */
    fun openFeedbackMenu(item: com.healthplus.app.ui.main.FeedbackMenuItem)

    /** Sidebar → Suggestion Box sheet row. */
    fun openSuggestionBox(item: com.healthplus.app.ui.main.SuggestionBoxItem)
    /** Shop wallet → History: all deposit requests. */
    fun openDepositHistory()
    /** Sales report → one product's details and orders, starting on [range]. */
    fun openSalesProduct(productId: Long, range: com.healthplus.app.domain.SummaryRange)
    /** Analyze / Products → one product's history page, starting on [range]. */
    fun openProductHistory(productId: Long, range: com.healthplus.app.domain.SummaryRange)
    /** Classification service → a theme: its classification list. */
    fun openClassificationTheme(id: Long)
    /** Classification list → More: the classification's products. */
    fun openClassificationProducts(id: Long)
    /** Help for good sale → a topic's help page. */
    fun openSaleHelp(topic: com.healthplus.app.ui.ad.HelpTopic)
    /** Normal reduce service → +: Add price reduction (above the list; Back returns to it). */
    fun openAddReduction()
    /** News service request → Notice: approved Publication censorship notices; [selected] the one chosen now (0 = none). */
    fun openApprovedNotices(selected: Long)
    /** Image ad request → Image ad: approved Publication censorship image ads; [selected] the one chosen now (0 = none). */
    fun openApprovedImageAds(selected: Long)
    /** Bundle → tap a bundle: its edit page. */
    fun openBundleEdit(id: Long)
    /** Bundle edit → Select products, starting with [productIds] ticked. */
    fun openBundleSelect(productIds: List<Long>)
    fun openRegister()
    /** Full-page inventory or price history of a listing (from its History button). */
    /** Product Edit page of an approved listing (tap the listing). */
    fun openProductEdit(productId: Long)
    /** Trash management (Trash tab). */
    fun openTrashManagement()
    /** Create draft page ([draftId] null), or Edit draft for a draft made there. */
    fun openDraft(draftId: Long?)
    fun openHistory(productId: Long, kind: HistoryKind)
    /** Orders → See specifically: the order processing rules page. */
    fun openOrderRules()
    /** Service of Region: add ([id] null) or edit a delivery region. */
    fun openRegionEdit(id: Long?)
    /** Order edit: the Edit Order Product page. */
    fun openOrderEdit(id: Long)
    /** Order details; Previous / Next move through the same tab's orders matching [query]. */
    fun openOrder(id: Long, query: String)
    /** Same as the system Back key. */
    /** Employee management → Role set → Add role. */
    fun openAddRole()

    /** Company ↔ Administration Department → a conversation's chat page. */
    fun openThreadChat(id: Long)

    /** FAQ type list → that type's FAQ page. */
    fun openFaq(type: com.healthplus.app.domain.FaqType)

    /** Opens [route] on top of the current page, so Back returns to it (e.g. an FAQ answer's "Go to" button). */
    fun openOnTop(route: String)

    fun back()
}

val Fragment.nav: AppNav get() = requireActivity() as AppNav

/**
 * Which history the History page shows. MIN_PRICE is the price change history opened from Lowest-price
 * management: a table, with the navigation bar and no footer.
 */
enum class HistoryKind { INVENTORY, PRICE, MIN_PRICE }
