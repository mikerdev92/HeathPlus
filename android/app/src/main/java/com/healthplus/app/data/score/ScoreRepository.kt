package com.healthplus.app.data.score

import com.healthplus.app.domain.ScoreEntry
import com.healthplus.app.domain.ScoreQuery
import com.healthplus.app.domain.ScoreReason
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/** Score history: in-memory example data (works offline) until the score API exists. */
@Singleton
class ScoreRepository @Inject constructor() {
    private val entries: List<ScoreEntry> = build()

    /** Changes in [q]'s date range matching its search, newest first. Call off the main thread. */
    fun history(q: ScoreQuery): List<ScoreEntry> {
        val s = q.query.trim()
        return entries.filter {
            val day = it.at.take(10)
            day >= q.from && day <= q.to &&
                (s.isEmpty() || it.product.contains(s, true) || it.orderNo.contains(s, true))
        }
    }

    private companion object {
        const val START_SCORE = 1000

        val PRODUCTS = listOf(
            "Vitamin C 500 mg tablets" to 36.0, "Blood pressure monitor" to 268.0, "Medical masks (50)" to 25.5,
            "Ibuprofen 200 mg" to 18.8, "Hand sanitiser 500 ml" to 22.0, "Fish oil capsules" to 89.0,
            "Digital thermometer" to 45.0, "Calcium + D3 tablets" to 58.0, "Cough syrup 120 ml" to 26.5,
            "Glucose test strips (50)" to 128.0,
        )

        /** 140 changes over the last 90 days, oldest first when counting, returned newest first. */
        fun build(): List<ScoreEntry> {
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
            val day = SimpleDateFormat("yyyyMMdd", Locale.US)
            var total = START_SCORE
            val list = (139 downTo 0).map { i ->
                val k = i * 31 + 7
                val (product, unit) = PRODUCTS[k % PRODUCTS.size]
                val qty = 1 + k % 3
                val price = unit * qty
                val at = Calendar.getInstance().apply {
                    add(Calendar.MINUTE, -(i * 920 + k % 300))
                }
                val reason = when {
                    k % 13 == 0 -> ScoreReason.CANCEL
                    k % 7 == 0 -> ScoreReason.RETURN
                    k % 5 == 0 -> ScoreReason.REVIEW
                    else -> ScoreReason.ORDER
                }
                val change = when (reason) {
                    ScoreReason.ORDER -> maxOf(1, (price / 10).roundToInt())
                    ScoreReason.REVIEW -> 2
                    ScoreReason.RETURN -> -maxOf(1, (price / 10).roundToInt())
                    ScoreReason.CANCEL -> -5
                }
                total += change
                ScoreEntry(
                    id = (140 - i).toLong(),
                    reason = reason,
                    product = if (qty > 1) "$product ×$qty" else product,
                    orderNo = day.format(at.time) + String.format(Locale.US, "%04d", 1000 + k % 9000),
                    amount = if (reason == ScoreReason.RETURN) -price else price,
                    change = change,
                    total = total,
                    at = fmt.format(at.time),
                )
            }
            return list.reversed()
        }
    }
}
