package com.healthplus.shop.domain

/** Mirrors the android domain package; the names are the API contract. */

enum class ShopStatus { ACTIVE, SUSPENDED, CLOSED }

enum class ProductKind { VITAMIN, DEVICE, MASK, CARE, MEDICINE }

/** Product before approval (Under review page). */
enum class ReviewStatus { DRAFT, UPDATING, REVIEWING, REJECTED, TRASH }

/** Approved product (Approved listings page). */
enum class ListingStatus { SELLING, BANNED, TRASH }

enum class Currency { RMB, USD }

enum class PriceKind { PRICE, MIN_PRICE }

enum class HistoryReason { REQUEST, PRODUCT_ADD, CANCEL, INVENTORY_UPGRADE, SUMMATION, ERROR }

enum class OrderStatus { NOT_PROCESSED, PAID, ACCEPTED, PROGRESSING, REQUEST, CANCELED }

enum class OrderBadge { EXCEPTION, URGENT, OVERDUE, CASH_ON_DELIVERY, FIRST_ORDER, CANCEL_REQUEST, RETURN_REQUEST }

enum class PaymentMethod { WECHAT, ALIPAY, CARD, CASH_ON_DELIVERY }

enum class DeliveryMethod { EXPRESS, SAME_DAY, PICKUP }

enum class OrderEventType {
    CREATED, PAID, ACCEPTED, AWAITING_SERVICE, REQUESTED, MESSAGE, DELIVERY_CHANGED, ORDER_EDITED,
    DELIVERY_INFO_EDITED, PRODUCTS_EDITED, ARRIVED, CANCELED, PRINTED, PACKED, SHIPMENT, RETURNED, DELIVERER,
    RETURN_REQUESTED, RETURN_REJECTED, RETURN_WITHDRAWN,
}

enum class FeedbackSource { PRODUCT, COMPANY }

enum class FeedbackStatus { APPROVED, UNDER_REVIEW, REJECTED }

enum class QuestionStatus { PENDING, ACCEPTED, DISCUSSING, RESOLVED }

enum class StaffKind { EMPLOYEE, DELIVERER }

enum class StaffStatus { ACTIVE, INACTIVE, DISABLED }

enum class JoinDevice { FIXED_NETWORK, MOBILE_NETWORK, PHONE_BROWSER }

/** The app's built-in roles; role_no = ordinal + 1 (android EmployeeRole.id). Shop roles start at 100. */
enum class BuiltinRole { MANAGER, PHARMACIST, CASHIER, WAREHOUSE, CUSTOMER_SERVICE, DELIVERER;

    val roleNo: Long get() = ordinal + 1L
}

enum class ThreadChannel { USERS, ADMIN, PETITION;

    /** Messages wait for the Administration Department's approval (all but ADMIN). */
    val reviewed: Boolean get() = this != ADMIN
}

enum class ThreadStatus { WAITING, DISCUSSING, MEASURES, SOLVED, COMPLETED }

enum class MessageSender { SHOP, OTHER }

enum class MessageReview { PENDING, APPROVED, REJECTED }

/** Date ranges of the Home charts. */
enum class DateRange { TODAY, YESTERDAY, LAST_7_DAYS, THIS_WEEK, THIS_MONTH, LAST_30_DAYS, LAST_90_DAYS, THIS_YEAR, LAST_YEAR, CUSTOM }

/** Period filter of the History pages. */
enum class HistoryPeriod { ALL, TODAY, THIS_WEEK, THIS_MONTH, LAST_30_DAYS }

// ---- Shop features (android domain: Finance, NoticeNews, ClassificationService, Preferential, ...) ----

enum class DelivererAffiliation { SHOP, SF_EXPRESS, JD_LOGISTICS, DADA, MEITUAN }

enum class BillStatus { WAITING_PAYMENT, WAITING_CONFIRM, COMPLETED }

enum class BillKind { NOTICE_NEWS, IMAGE_AD, LOWEST_SERVICE, COMMISSION, DELIVERY }

enum class BillPayMethod { SHOP_WALLET, ALIPAY, WECHAT_PAY, BANK_TRANSFER }

enum class DepositMethod(val currencies: Set<Currency>) {
    BANK_TRANSFER(setOf(Currency.USD, Currency.RMB)), ALIPAY(setOf(Currency.RMB)), WECHAT_PAY(setOf(Currency.RMB)), PAYPAL(setOf(Currency.USD)),
}

enum class DepositStatus { PENDING, COMPLETED, FAILED }

/** Lowest service position; the price is per day, charged once per request (price × days). */
enum class LowestPosition(val perDay: java.math.BigDecimal) {
    CHOICE_1(java.math.BigDecimal("1.80")), CHOICE_2(java.math.BigDecimal("18.00")),
}

enum class PriceRequestStatus { SUBMITTED, REJECTED }

enum class PhotoStatus { SUBMITTED, ACCEPTED, PROGRESSING }

/** Shop-uploaded pictures: DRAFT until the shop submits, then PENDING until an admin approves them for products and ads. */
enum class MediaReviewStatus { DRAFT, PENDING, APPROVED, REJECTED }

enum class AdKind(val isImage: Boolean, val censorship: Boolean) {
    NEWS(false, false), IMAGE(true, false), CENSOR_NEWS(false, true), CENSOR_IMAGE(true, true),
}

enum class AdStatus { PAY_CONFIRM, WAITING_DISPLAY, DISPLAYING, REJECTED, SUBMITTED, UNDER_REVIEW, APPROVED }

/** Ad classification: one charge per request, whatever the number of days. */
enum class AdClassification(val choice: Int, val price: java.math.BigDecimal) {
    CHOICE_1_30(1, java.math.BigDecimal("30.00")), CHOICE_1_300(1, java.math.BigDecimal("300.00")),
    CHOICE_2_15(2, java.math.BigDecimal("15.00")), CHOICE_2_120(2, java.math.BigDecimal("120.00")),
}

enum class AdSort { REQUEST, DISPLAY, VISITORS, PAID }

enum class ClassProductStatus { APPROVED, SUBMITTED, REJECTED }

enum class PreferentialType { RATE, POINTS }

enum class PreferentialReview { PENDING, APPROVED, REJECTED }

/** What the app shows: PENDING = Waiting request; APPROVED splits by date into Waiting display / Active / Ended. */
enum class PreferentialStatus { ACTIVE, WAITING_DISPLAY, WAITING_REQUEST, REJECTED, ENDED }

enum class ScoreReason { ORDER, REVIEW, RETURN, CANCEL }

enum class DeliveryTime { SAME_DAY, NEXT_DAY, DAYS_2, DAYS_3, DAYS_5, DAYS_7 }

enum class FreeShipping { ALWAYS, CONDITIONAL }

enum class CurrencySetting { RMB_ONLY, USD_ONLY, RMB_AND_USD }

enum class ShopOrderStatus { SUBMITTED, ACCEPTED, AWAITING_PACKAGING, DELIVERING, COMPLETED, CANCELED }

enum class ShopPayMethod { PAYPAL, PAYONEER, WECHAT, ALIPAY, BANK_CARD, CASH_ON_DELIVERY }

enum class FaqType { ORDERS, DELIVERY, PRODUCTS, STORAGE, PAYMENTS, ADVERTISING, EMPLOYEES, SUGGESTIONS, ACCOUNT }

enum class FaqLink {
    ORDERS, NEW_PRODUCT, PRODUCTS, UNDER_REVIEW, LOWEST_PRICE, TRASH, DELIVERY_METHOD, DELIVERY_REGION, WALLET, BILLS,
    AD_CLASSIFICATION, EMPLOYEES, SUGGESTIONS, MANAGEMENT_INFO, SETTINGS,
}

/** Analyze ranges (android SummaryRange). */
enum class SummaryRange { TODAY, YESTERDAY, THIS_WEEK, THIS_MONTH, LAST_7_DAYS, LAST_30_DAYS }

enum class CountUnit { BY_DAY, BY_WEEK }

enum class VisitorNetwork { FIXED, MOBILE }
