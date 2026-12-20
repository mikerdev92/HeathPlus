package com.healthplus.statistics.api

import com.healthplus.statistics.copy.AddressSyncBatch
import com.healthplus.statistics.copy.OrderSyncBatch
import com.healthplus.statistics.copy.ProductSyncBatch
import com.healthplus.statistics.copy.Replicas
import com.healthplus.statistics.copy.ShopSyncBatch
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate

data class VisitsView(val wired: Int, val mobile: Int)

/** Service-to-service API (not routed by the gateway): the owners' changes for the copies, and a shop's visitors. */
@RestController
@RequestMapping("/internal")
class InternalController(private val replicas: Replicas, private val jdbc: JdbcTemplate) {
    @PostMapping("/orders/sync")
    fun orders(@RequestBody batch: OrderSyncBatch) = replicas.orders(batch)

    @PostMapping("/products/sync")
    fun products(@RequestBody batch: ProductSyncBatch) = replicas.products(batch)

    @PostMapping("/shops/sync")
    fun shops(@RequestBody batch: ShopSyncBatch) = replicas.shops(batch)

    @PostMapping("/addresses/sync")
    fun addresses(@RequestBody batch: AddressSyncBatch) = replicas.addresses(batch)

    /** The shop's storefront visitors on [day] (Home header). */
    @GetMapping("/visits")
    fun visits(@RequestParam shopId: Long, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) day: LocalDate): VisitsView =
        jdbc.query(
            "SELECT wired, mobile FROM shop_daily_visits WHERE shop_id = ? AND day = ?",
            { rs, _ -> VisitsView(rs.getInt(1), rs.getInt(2)) }, shopId, java.sql.Date.valueOf(day),
        ).firstOrNull() ?: VisitsView(0, 0)
}
