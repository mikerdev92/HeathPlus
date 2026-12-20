package com.healthplus.shop

import com.healthplus.shop.catalog.StockLine
import com.healthplus.shop.catalog.StockMoveRequest
import com.healthplus.shop.domain.HistoryReason
import com.healthplus.shop.order.EffectItem
import com.healthplus.shop.order.OrderEffect
import com.healthplus.shop.order.OrderEffects
import com.healthplus.shop.order.OrderFacts
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

/**
 * order-service's order moves as shop-service receives them, for shop-service's tests: the read copy changes (as
 * ORDER_SYNC would write it), then the audit entry and the effects arrive, through the same code as
 * /internal/audit and /internal/order-effects. order-service's own tests cover deciding the moves.
 */
@Component
class OrderMoves(
    private val jdbc: JdbcTemplate,
    private val effects: OrderEffects,
    private val auditor: Auditor,
    private val products: FakeProducts,
) {
    fun accept(id: Long, actor: Long, roles: String = "USER") = move(id, actor, roles, "ORDER_ACCEPT", "ACCEPTED", "status = 'ACCEPTED', accepted_at = ?")

    fun awaitService(id: Long, actor: Long, roles: String = "USER") =
        move(id, actor, roles, "ORDER_AWAIT_SERVICE", "AWAITING_SERVICE", "status = 'PROGRESSING', accepted_at = COALESCE(accepted_at, ?)")

    fun arrive(id: Long, actor: Long, roles: String = "USER") {
        move(id, actor, roles, "ORDER_ARRIVED", "ARRIVED", "paid = 1, arrived_at = ?")
        val o = facts(id)
        effect("SCORE", o, reason = "ORDER")
        effect("CONSIGN_SALES", o)
    }

    /** Canceled: stock goes back, or waits in the warehouse when the shop manages returns. */
    fun cancel(id: Long, actor: Long, reason: String? = null, roles: String = "USER") {
        val accepted = jdbc.queryForObject("SELECT accepted_at FROM orders WHERE id = ?", Timestamp::class.java, id) != null
        move(id, actor, roles, "ORDER_CANCEL", "CANCELED", "status = 'CANCELED', canceled_at = ?", reason)
        val o = facts(id)
        if (accepted) effect("SCORE", o, reason = "CANCEL")
        val managed = jdbc.queryForList("SELECT returns_managed FROM management_info WHERE shop_id = ?", Int::class.java, o.shopId).firstOrNull() == 1
        if (managed) {
            effect("HOLD_RETURNS", o, o.items.associate { it.id to it.quantity }, reason)
        } else {
            products.move(StockMoveRequest(
                "order:${o.orderNo}:cancel", o.shopId, HistoryReason.CANCEL, "Order ${o.orderNo} canceled",
                o.items.mapNotNull { i -> i.productId?.let { StockLine(it, delta = i.quantity) } },
            ))
        }
        effect("CONSIGN_REFUNDS", o)
    }

    private fun move(id: Long, actor: Long, roles: String, action: String, event: String, set: String, note: String? = null) {
        val now = Timestamp.from(Instant.now())
        jdbc.update("UPDATE orders SET $set, updated_at = ?, version = version + 1 WHERE id = ?", now, now, id)
        jdbc.update("INSERT INTO order_events (order_id, event_type, note, created_at) VALUES (?, ?, ?, ?)", id, event, note, now)
        val shopId = jdbc.queryForObject("SELECT shop_id FROM orders WHERE id = ?", Long::class.java, id)
        val status = jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String::class.java, id)
        auditor.record(Caller(actor, roles.split(',').filter { it.isNotBlank() }.toSet()), action, "Order", id, shopId, status, UUID.randomUUID().toString())
    }

    private fun effect(kind: String, o: OrderFacts, lines: Map<Long, Int>? = null, reason: String? = null) =
        effects.apply(OrderEffect(UUID.randomUUID().toString(), kind, Instant.now(), o, lines, reason))

    private fun facts(id: Long): OrderFacts {
        val row = jdbc.queryForMap("SELECT shop_id, order_no, sales_price, buyer_user_id FROM orders WHERE id = ?", id)
        val items = jdbc.query(
            "SELECT id, product_id, product_no, product_name, kind, quantity, unit_price FROM order_items WHERE order_id = ? ORDER BY id",
            { rs, _ ->
                EffectItem(rs.getLong(1), rs.getObject(2)?.let { (it as Number).toLong() }, rs.getString(3), rs.getString(4), rs.getString(5), rs.getInt(6), rs.getBigDecimal(7))
            },
            id,
        )
        return OrderFacts(
            id, (row["SHOP_ID"] as Number).toLong(), row["ORDER_NO"] as String, row["SALES_PRICE"] as BigDecimal,
            (row["BUYER_USER_ID"] as Number?)?.toLong(), items,
        )
    }
}
