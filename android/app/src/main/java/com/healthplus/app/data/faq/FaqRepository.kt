package com.healthplus.app.data.faq

import com.healthplus.app.domain.FaqItem
import com.healthplus.app.domain.FaqLink
import com.healthplus.app.domain.FaqType
import javax.inject.Inject
import javax.inject.Singleton

/** FAQ: in-memory example questions (works offline) until the help-centre API exists. */
@Singleton
class FaqRepository @Inject constructor() {
    private val items: List<FaqItem> = CONTENT.flatMap { (type, qa) -> qa.map { type to it } }
        .mapIndexed { i, (type, q) -> FaqItem(i + 1L, type, q.question, q.answer, q.link) }

    /** Question count per type, in type order. Call off the main thread. */
    fun counts(): Map<FaqType, Int> = FaqType.entries.associateWith { t -> items.count { it.type == t } }

    /** The first questions of every type (a preview on the type list). Call off the main thread. */
    fun previews(per: Int): Map<FaqType, List<String>> =
        FaqType.entries.associateWith { t -> items.filter { it.type == t }.take(per).map { it.question } }

    /** Questions of [type] matching [query] (question or answer). Call off the main thread. */
    fun items(type: FaqType, query: String): List<FaqItem> {
        val q = query.trim()
        return items.filter { it.type == type && (q.isEmpty() || it.question.contains(q, true) || it.answer.contains(q, true)) }
    }

    /** A question, its answer and the page it is about. */
    private class Q(val question: String, val answer: String, val link: FaqLink)

    private companion object {
        val CONTENT: Map<FaqType, List<Q>> = mapOf(
            FaqType.ORDERS to listOf(
                Q("How do I accept a new order?", "Open Orders, find the order under Submitted and tap Accept. The customer is told at once and the order moves to Awaiting packaging.", FaqLink.ORDERS),
                Q("Can I cancel an order after accepting it?", "Yes, until it is handed to a deliverer. Open the order and tap Cancel, then choose a reason. Cancelling after acceptance lowers the shop's score by 5 points, so contact the customer first when you can.", FaqLink.ORDERS),
                Q("Where can I print an order?", "Open the order and tap Print. The order sheet lists the products, the delivery address and the payment. Printed orders are marked so they are not printed twice by mistake.", FaqLink.ORDERS),
                Q("How do I merge orders from the same customer?", "Select the orders in the order list and choose Consolidate. Only orders with the same address and delivery time can be merged.", FaqLink.ORDERS),
                Q("What happens when a customer asks for a return?", "The return request appears in Orders → Returns. Check the reason and photos, then approve or reject it. Approved returns change stock through the return process, not at once.", FaqLink.ORDERS),
            ),
            FaqType.DELIVERY to listOf(
                Q("How do I set the delivery fee?", "Go to Delivery → Delivery method. Set a fee per method and, if you like, a free-shipping amount. Regions can have their own fee in Delivery → Regions.", FaqLink.DELIVERY_METHOD),
                Q("How do I add a delivery region?", "Go to Delivery → Regions and tap +. Pick the districts, then set the delivery time and fee for that region.", FaqLink.DELIVERY_REGION),
                Q("A deliverer cannot take an order. What can I do?", "Open the order and tap Change deliverer to give it to someone else. If all deliverers are busy, turn on Exceeding delivery capacity in Management Information Settings so customers know delivery may be late.", FaqLink.MANAGEMENT_INFO),
                Q("How do customers see the delivery time?", "The delivery time of the region (or the default one) is shown on the product page and again at checkout.", FaqLink.DELIVERY_REGION),
            ),
            FaqType.PRODUCTS to listOf(
                Q("How do I add a new product?", "Go to Products and tap +. Fill in the name, type, price and photos, then submit it. New products are checked before they go on sale.", FaqLink.NEW_PRODUCT),
                Q("Why was my product rejected?", "The reason is shown on the product in Products → Rejected. The most common reasons are missing licence numbers, unclear photos or a price above the guide price. Fix it and submit again.", FaqLink.UNDER_REVIEW),
                Q("Can I copy an existing product?", "Yes. Open the product and choose Duplicate. Change what is different (for example the pack size) and submit the copy.", FaqLink.PRODUCTS),
                Q("What is the lowest price service?", "It shows your product as the lowest price in its classification for a fee. It is charged once per request; see Reduce service → Lowest service.", FaqLink.LOWEST_PRICE),
                Q("How do I move a product to the trash?", "Open the product and choose Move to trash. Trashed products are hidden from customers and can be restored for 30 days.", FaqLink.TRASH),
            ),
            FaqType.STORAGE to listOf(
                Q("How is stock updated after a sale?", "When an order is completed the sold quantity is taken from stock. If Manage all products via Storage is on, every change goes through Storage so it can be checked.", FaqLink.MANAGEMENT_INFO),
                Q("How do I record stock that arrived?", "Go to Storage, choose the product and enter the received quantity with the batch number and expiry date.", FaqLink.PRODUCTS),
                Q("What is the max inventory value?", "The highest total value of stock the shop may hold, set in Management Information Settings. You are warned before an order or delivery would go above it.", FaqLink.MANAGEMENT_INFO),
            ),
            FaqType.PAYMENTS to listOf(
                Q("When is money paid into the shop wallet?", "Sales are settled every week. The amount appears in Financial → Wallet once the settlement is confirmed.", FaqLink.WALLET),
                Q("Which pay methods can customers use?", "The ones turned on in Management Information Settings → Pay method, for example WeChat Pay, Alipay, PayPal or cash on delivery.", FaqLink.MANAGEMENT_INFO),
                Q("How do I download an invoice?", "Go to Financial → Invoices, open the invoice and tap Download.", FaqLink.BILLS),
                Q("Why was a fee taken from my wallet?", "Paid services (ads, lowest price service, notice news) and delivery company fees are taken from the wallet. Each one is listed in Financial → Bills with its reason.", FaqLink.BILLS),
            ),
            FaqType.ADVERTISING to listOf(
                Q("How do I advertise a product?", "Go to Ad manage, choose a classification and add the products to show there. The ad runs until the date you chose.", FaqLink.AD_CLASSIFICATION),
                Q("How long does ad review take?", "Usually one working day. You can see the state of each product (Submitted, Approved, Rejected) in the classification.", FaqLink.AD_CLASSIFICATION),
                Q("Can I stop an ad early?", "Yes, but the fee for the days already paid is not returned.", FaqLink.AD_CLASSIFICATION),
            ),
            FaqType.EMPLOYEES to listOf(
                Q("How do I add an employee?", "Go to Employee management → Employee list and tap +. Enter the user ID, role, password and phone number.", FaqLink.EMPLOYEES),
                Q("How do I limit what an employee can do?", "Give them a role. In Role set you can add a role and tick exactly which pages and actions it allows.", FaqLink.EMPLOYEES),
                Q("An employee forgot their password. What do I do?", "Open their card in Employee list and tap Reset password. Tell them the new password in person.", FaqLink.EMPLOYEES),
                Q("How do I ban an employee?", "Open their card and change the status. Banned employees cannot sign in; use the filter to see only banned employees.", FaqLink.EMPLOYEES),
            ),
            FaqType.SUGGESTIONS to listOf(
                Q("Why are my messages to users waiting?", "In Users ↔ Company and the Petition box every message is checked by the Administration Department first. It is delivered once approved.", FaqLink.SUGGESTIONS),
                Q("How do I see new messages?", "Messages do not arrive in real time. Pull down at the top of the list, or pull up at the bottom of a chat, to check for new messages.", FaqLink.SUGGESTIONS),
                Q("Can I reopen a completed conversation?", "No. Completed conversations are closed. Start a new conversation with the phone button instead.", FaqLink.SUGGESTIONS),
            ),
            FaqType.ACCOUNT to listOf(
                Q("How do I change my password?", "Go to Settings → Account and choose Change password. You need your current password.", FaqLink.SETTINGS),
                Q("Why was I signed out?", "For safety you are signed out after a long time without use, or when your account is used on another phone.", FaqLink.SETTINGS),
                Q("How do I change the shop's contact number?", "Go to Management Information Settings → Contact number. The number is shown to customers on the order page.", FaqLink.MANAGEMENT_INFO),
            ),
        )
    }
}
