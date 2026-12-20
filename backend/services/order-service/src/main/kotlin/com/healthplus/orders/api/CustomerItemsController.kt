package com.healthplus.orders.api

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.time.ZoneOffset

/** A product a customer ordered from a shop: how many in all, in how many orders, and when last. */
data class CustomerItemView(val productId: Long?, val productNo: String, val name: String, val quantity: Int, val lastOrderedAt: Instant, val orders: Int)

/** For notification-service's Suggestion Box ("Show more items" of a Users conversation). Not routed by the gateway. */
@RestController
@RequestMapping("/internal/orders")
class CustomerItemsController(private val jdbc: JdbcTemplate) {
    /** By the customer's name, as orders carry it; canceled orders left out; the 30 most recent products. */
    @GetMapping("/customer-items")
    @Transactional(readOnly = true)
    fun customerItems(@RequestParam shopId: Long, @RequestParam clientName: String): List<CustomerItemView> = jdbc.query(
        "SELECT i.product_id, i.product_no, i.product_name, SUM(i.quantity), MAX(o.created_at), COUNT(DISTINCT o.id) " +
            "FROM order_items i JOIN orders o ON o.id = i.order_id WHERE o.shop_id = ? AND o.client_name = ? AND o.status <> 'CANCELED' " +
            "GROUP BY i.product_id, i.product_no, i.product_name ORDER BY MAX(o.created_at) DESC FETCH FIRST 30 ROWS ONLY",
        { rs, _ ->
            CustomerItemView(
                rs.getLong(1).takeIf { !rs.wasNull() }, rs.getString(2), rs.getString(3), rs.getInt(4),
                rs.getTimestamp(5).toLocalDateTime().toInstant(ZoneOffset.UTC), rs.getInt(6),
            )
        },
        shopId, clientName,
    )
}
