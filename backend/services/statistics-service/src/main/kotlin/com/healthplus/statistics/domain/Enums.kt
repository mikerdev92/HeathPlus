package com.healthplus.statistics.domain

// The same values as the services that own them (shop-, products- and order-service).

enum class ShopStatus { ACTIVE, SUSPENDED, CLOSED }

enum class ProductKind { VITAMIN, DEVICE, MASK, CARE, MEDICINE }

enum class ReviewStatus { DRAFT, UPDATING, REVIEWING, REJECTED, TRASH }

enum class ListingStatus { SELLING, BANNED, TRASH }

enum class Currency { RMB, USD }

enum class OrderStatus { NOT_PROCESSED, PAID, ACCEPTED, PROGRESSING, REQUEST, CANCELED }

/** Periods of the Home and admin dashboard charts. */
enum class DateRange { TODAY, YESTERDAY, LAST_7_DAYS, THIS_WEEK, THIS_MONTH, LAST_30_DAYS, LAST_90_DAYS, THIS_YEAR, LAST_YEAR, CUSTOM }

enum class DelivererAffiliation { SHOP, SF_EXPRESS, JD_LOGISTICS, DADA, MEITUAN }

/** Periods of the Analyze pages. */
enum class SummaryRange { TODAY, YESTERDAY, THIS_WEEK, THIS_MONTH, LAST_7_DAYS, LAST_30_DAYS }

enum class CountUnit { BY_DAY, BY_WEEK }

enum class VisitorNetwork { FIXED, MOBILE }

fun String?.csv(): List<String> = this.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
