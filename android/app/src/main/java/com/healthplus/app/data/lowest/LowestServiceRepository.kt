package com.healthplus.app.data.lowest

import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.ListingStatus
import com.healthplus.app.domain.LowestPosition
import com.healthplus.app.domain.LowestRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Lowest service requests: kept in memory (works offline) until the API exists. */
@Singleton
class LowestServiceRepository @Inject constructor() {
    private val requests = mutableListOf<LowestRequest>()
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes.asStateFlow()

    fun requests(): List<LowestRequest> = requests.sortedByDescending { it.id }

    fun request(position: LowestPosition, days: Int, start: String, numbers: List<String>) {
        requests += LowestRequest((requests.maxOfOrNull { it.id } ?: 0L) + 1, position, days, start, endOf(start, days), numbers,
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date()))
        _changes.value++
    }

    companion object {
        const val MIN_DAYS = 10
        const val MAX_DAYS = 365
        private val DAY = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        /** Product numbers of the shop's products on sale (upper case). */
        private val ON_SALE: Set<String> by lazy {
            ShopRepository.LISTINGS.filter { it.status == ListingStatus.SELLING }.map { it.product.number.uppercase(Locale.US) }.toSet()
        }

        fun today(): String = DAY.format(Date())

        /** Last day of a [days]-day period starting on [start]. */
        fun endOf(start: String, days: Int): String =
            DAY.format(Calendar.getInstance().apply { time = DAY.parse(start)!!; add(Calendar.DAY_OF_MONTH, days - 1) }.time)

        /** The numbers typed, split on commas (English or Chinese), trimmed, upper case, without repeats. */
        fun parseNumbers(text: String): List<String> =
            text.split(',', '，').map { it.trim().uppercase(Locale.US) }.filter { it.isNotEmpty() }.distinct()

        /** Typed numbers that are not products on sale in this shop. */
        fun unknown(numbers: List<String>): List<String> = numbers.filter { it !in ON_SALE }
    }
}
