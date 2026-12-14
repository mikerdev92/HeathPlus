package com.healthplus.app.domain

/** FAQ types (sidebar → FAQ list); each opens its own FAQ page. */
enum class FaqType { ORDERS, DELIVERY, PRODUCTS, STORAGE, PAYMENTS, ADVERTISING, EMPLOYEES, SUGGESTIONS, ACCOUNT }

/** The app page a question is about; its FAQ answer has a button that opens it. */
enum class FaqLink {
    ORDERS, NEW_PRODUCT, PRODUCTS, UNDER_REVIEW, LOWEST_PRICE, TRASH, DELIVERY_METHOD, DELIVERY_REGION, WALLET, BILLS,
    AD_CLASSIFICATION, EMPLOYEES, SUGGESTIONS, MANAGEMENT_INFO, SETTINGS,
}

/** One question and its answer, and the page it is about ([link]). */
data class FaqItem(val id: Long, val type: FaqType, val question: String, val answer: String, val link: FaqLink)
