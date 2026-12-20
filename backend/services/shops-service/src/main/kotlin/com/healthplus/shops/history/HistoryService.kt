package com.healthplus.shops.history

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.shops.domain.ShopRepository
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.io.Serializable
import java.math.BigDecimal
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * History (app sidebar): one list per HISTORY_* permission. [path] is the URL segment (/history/{path}).
 * Score history has its own page (/score), so it is not here.
 */
enum class HistoryType(val permission: String) {
    ACCOUNT("HISTORY_ACCOUNT"),
    COMPANY("HISTORY_COMPANY"),
    PRODUCT("HISTORY_PRODUCT"),
    INVENTORY("HISTORY_INVENTORY"),
    ORDER_ITEM("HISTORY_ORDER_ITEM"),
    SHIPPING("HISTORY_SHIPPING"),
    DELIVERER("HISTORY_DELIVERER"),
    REVIEW("HISTORY_REVIEW"),
    COMMENT("HISTORY_COMMENT"),
    FILE("HISTORY_FILE"),
    CONSIGNOR("HISTORY_CONSIGNOR"),
    CLASSIFICATION("HISTORY_CLASSIFICATION"),
    FINANCIAL("HISTORY_FINANCIAL"),
    DISCOUNT("HISTORY_DISCOUNT"),
    WASTE("HISTORY_WASTE");

    val path: String get() = name.lowercase().replace('_', '-')

    companion object {
        fun ofPath(p: String): HistoryType = entries.firstOrNull { it.path == p } ?: throw ApiException.notFound("History")
    }
}

/**
 * One history entry, the same shape for every type; the app labels [kind] (an audit action, an order event, a bill
 * kind…) and shows the rest as given:
 * - [subject]: what it is about, by name (product, staff member, contact, deliverer, file).
 * - [ref]: its code (product No., order No., bill No.).
 * - [detail]: free text (the change, a note, a review, a reason).
 * - [extra]: a small value whose meaning depends on the type: a status, "before>after" stock, "quantity/returned".
 * - [actor]: who did it (owner or staff name; "@platform" for HealthPlus staff; a buyer's name for reviews).
 * - [amount]: money, or a rating (reviews) or a size in bytes (files).
 */
data class HistoryEntryView(
    val id: String, val at: Instant, val kind: String, val subject: String?, val ref: String?, val detail: String?, val extra: String?,
    val actor: String?, val amount: BigDecimal?,
) : Serializable

@Service
@Transactional(readOnly = true)
class HistoryService(
    private val jdbc: JdbcTemplate,
    private val shops: ShopRepository,
    private val staff: com.healthplus.shops.staff.StaffDirectory,
    private val notifications: com.healthplus.shops.notify.NotificationClient,
) {

    /** A query whose rows have the columns h_id, h_at, h_kind, h_subject, h_ref, h_detail, h_extra, h_actor, h_amount (+ h_actor_id, h_roles). */
    private class Source(val prefix: String, val sql: String, val args: List<Any>)

    fun list(shopId: Long, type: HistoryType, from: LocalDate?, to: LocalDate?, tz: String?, q: String?, page: Int, size: Int): PageResult<HistoryEntryView> {
        val zone = runCatching { ZoneId.of(tz ?: "Asia/Shanghai") }.getOrElse { ZoneId.of("Asia/Shanghai") }
        val end = to ?: LocalDate.now(zone)
        val start = from ?: end.minusDays(29)
        if (start.isAfter(end)) throw ApiException.badRequest("END_BEFORE_START", "The start date is after the end date")
        // TIMESTAMP columns hold UTC wall time (hibernate.jdbc.time_zone: UTC), whatever the JVM's zone.
        val lo = com.healthplus.shops.admin.utc(start.atStartOfDay(zone).toInstant())
        val hi = com.healthplus.shops.admin.utc(end.plusDays(1).atStartOfDay(zone).toInstant())
        val sz = size.coerceIn(1, 100)
        val pg = page.coerceIn(1, MAX_PAGE)
        val needle = q?.trim()?.lowercase()?.take(100)?.ifEmpty { null }?.let { "%" + it.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%" }
        if (type == HistoryType.COMMENT) return comments(shopId, lo.toInstant(), hi.toInstant(), q?.trim()?.take(100)?.ifEmpty { null }, pg, sz)
        val sources = sources(shopId, type)

        fun where(s: Source): Pair<String, List<Any>> {
            val sql = StringBuilder("FROM (").append(s.sql).append(") h WHERE h.h_at >= ? AND h.h_at < ?")
            val args = s.args.toMutableList<Any>().apply { add(lo); add(hi) }
            if (needle != null) {
                sql.append(" AND LOWER(NVL(h.h_subject, ' ') || ' ' || NVL(h.h_ref, ' ') || ' ' || NVL(h.h_detail, ' ') || ' ' || NVL(h.h_actor, ' ') || ' ' || h.h_kind) LIKE ? ESCAPE '\\'")
                args += needle
            }
            return sql.toString() to args
        }

        var total = 0L
        val rows = ArrayList<HistoryEntryView>()
        // One source: page in SQL. Several (Financial): the first page × size rows of each, merged by time.
        val offset = if (sources.size == 1) (pg - 1) * sz else 0
        val limit = if (sources.size == 1) sz else pg * sz
        val owner = shops.findById(shopId).orElse(null)
        // Staff live in staff-service: their names for Account history, fetched only when a page shows a staff change.
        val staffNames by lazy { runCatching { staff.ofShop(shopId).associate { it.id.toString() to it.name } }.getOrDefault(emptyMap()) }
        for (s in sources) {
            val (body, args) = where(s)
            total += jdbc.queryForObject("SELECT COUNT(*) $body", Long::class.java, *args.toTypedArray()) ?: 0L
            rows += jdbc.query("SELECT h.* $body ORDER BY h.h_at DESC, h.h_id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY", { rs, _ ->
                row(s.prefix, rs, owner?.ownerUserId, owner?.ownerName) { staffNames[it] }
            }, *(args + offset + limit).toTypedArray())
        }
        val items = if (sources.size == 1) rows else rows.sortedWith(compareByDescending<HistoryEntryView> { it.at }.thenByDescending { it.id }).drop((pg - 1) * sz).take(sz)
        return PageResult(items, total, pg, sz)
    }

    /** Comment: the shop's product questions, kept by notification-service (503 when it cannot be asked). */
    private fun comments(shopId: Long, from: Instant, to: Instant, q: String?, page: Int, size: Int): PageResult<HistoryEntryView> {
        val found = try {
            notifications.questionHistory(shopId, from, to, q, page, size)
        } catch (e: Exception) {
            throw ApiException(503, "NOTIFICATION_SERVICE_UNAVAILABLE", "Product questions cannot be read right now; try again")
        }
        return PageResult(found.items().map { HistoryEntryView("c${it.id}", it.askedAt, "QUESTION", it.productName, null, it.content, it.status, it.userName, null) }, found.total(), found.page(), found.size())
    }

    private fun row(prefix: String, rs: ResultSet, ownerUserId: Long?, ownerName: String?, staffName: (String) -> String?): HistoryEntryView {
        val cols = (1..rs.metaData.columnCount).map { rs.metaData.getColumnLabel(it).lowercase() }.toSet()
        var actor = rs.getString("h_actor")
        if (actor == null && "h_actor_id" in cols) {
            val uid = rs.getLong("h_actor_id").takeUnless { rs.wasNull() }
            val roles = rs.getString("h_roles").orEmpty()
            actor = when {
                "ADMIN" in roles || "OPERATOR" in roles -> PLATFORM
                uid != null && uid == ownerUserId -> ownerName
                else -> null
            }
        }
        return HistoryEntryView(
            prefix + (if (prefix == "f") rs.getString("h_ref") else rs.getLong("h_id").toString()), rs.getTimestamp("h_at").toLocalDateTime().toInstant(java.time.ZoneOffset.UTC), rs.getString("h_kind"),
            (if ("h_staff_id" in cols) rs.getString("h_staff_id")?.let(staffName) else null) ?: rs.getString("h_subject"), rs.getString("h_ref"), rs.getString("h_detail"), rs.getString("h_extra"), actor, rs.getBigDecimal("h_amount"),
        )
    }

    private fun sources(shopId: Long, type: HistoryType): List<Source> = when (type) {
        HistoryType.ACCOUNT -> audit(shopId, types = listOf("Staff", "ShopRole"))
        HistoryType.COMPANY -> audit(shopId, types = listOf("Shop", "Settings", "ManagementInfo", "DeliverySettings", "DeliveryRegion", "FaqItem"))
        HistoryType.PRODUCT -> audit(shopId, types = listOf("Product"), notActions = listOf("CONSIGN_ASSIGN", "LISTING_TRASH_CLASS", "LISTING_INVENTORY"))
        HistoryType.CONSIGNOR -> audit(shopId, types = listOf("Consignor", "ConsignRequest"), actions = listOf("CONSIGN_ASSIGN"))
        HistoryType.CLASSIFICATION -> audit(shopId, types = listOf("Classification", "ClassificationProduct", "Ad"))
        HistoryType.DISCOUNT -> audit(shopId, types = listOf("Preferential", "PriceReduction", "Bundle"))
        HistoryType.WASTE -> audit(shopId, types = listOf("TrashClass"), actions = listOf("LISTING_TRASH_CLASS"))
        HistoryType.INVENTORY -> listOf(Source("i", """
            SELECT c.id h_id, c.created_at h_at, c.reason h_kind, p.name h_subject, p.product_no h_ref, c.note h_detail,
                   NVL(CAST(c.before_qty AS VARCHAR(12)), '') || '>' || CAST(c.after_qty AS VARCHAR(12)) h_extra, NULL h_actor, NULL h_amount
            FROM inventory_changes c JOIN products p ON p.id = c.product_id WHERE c.shop_id = ?""", listOf(shopId)))
        HistoryType.ORDER_ITEM -> listOf(Source("o", """
            SELECT i.id h_id, o.created_at h_at, o.status h_kind, i.product_name h_subject, o.order_no h_ref, i.product_no h_detail,
                   CAST(i.quantity AS VARCHAR(12)) || '/' || CAST(i.returned_quantity AS VARCHAR(12)) h_extra, o.client_name h_actor,
                   i.unit_price * i.quantity h_amount
            FROM order_items i JOIN orders o ON o.id = i.order_id WHERE o.shop_id = ?""", listOf(shopId)))
        HistoryType.SHIPPING -> listOf(Source("s", """
            SELECT e.id h_id, e.created_at h_at, e.event_type h_kind, o.contact_name h_subject, o.order_no h_ref, e.note h_detail,
                   o.shipment_no h_extra, o.deliverer_name h_actor, NULL h_amount
            FROM order_events e JOIN orders o ON o.id = e.order_id
            WHERE o.shop_id = ? AND e.event_type IN ($SHIPPING_EVENTS)""", listOf(shopId)))
        HistoryType.DELIVERER -> listOf(Source("d", """
            SELECT o.id h_id, NVL(o.arrived_at, NVL(o.canceled_at, o.updated_at)) h_at,
                   CASE WHEN o.arrived_at IS NOT NULL THEN 'DELIVERED' WHEN o.canceled_at IS NOT NULL THEN 'CANCELED' ELSE 'DELIVERING' END h_kind,
                   o.deliverer_name h_subject, o.order_no h_ref, o.address h_detail, o.region h_extra, NULL h_actor, o.delivery_fee h_amount
            FROM orders o WHERE o.deliverer_id IS NOT NULL AND o.shop_id = ?""", listOf(shopId)))
        HistoryType.REVIEW -> listOf(Source("r", """
            SELECT f.id h_id, f.created_at h_at, f.source h_kind, f.product_name h_subject, f.order_no h_ref, f.content h_detail,
                   f.status h_extra, f.user_name h_actor, f.rating h_amount
            FROM feedback f WHERE f.shop_id = ?""", listOf(shopId)))
        // Product questions are notification-service's: [comments].
        HistoryType.COMMENT -> emptyList()
        // Uploads are media-service's FILE_ADD audit entries, detail "<bytes> <content type> <name>".
        HistoryType.FILE -> listOf(Source("f", """
            SELECT a.id h_id, a.created_at h_at, 'UPLOAD' h_kind,
                   SUBSTR(a.detail, INSTR(a.detail, ' ', INSTR(a.detail, ' ') + 1) + 1) h_subject, a.entity_id h_ref, NULL h_detail,
                   SUBSTR(a.detail, INSTR(a.detail, ' ') + 1, INSTR(a.detail, ' ', INSTR(a.detail, ' ') + 1) - INSTR(a.detail, ' ') - 1) h_extra,
                   a.actor_name h_actor, CAST(SUBSTR(a.detail, 1, INSTR(a.detail, ' ') - 1) AS NUMBER(19)) h_amount,
                   a.actor_id h_actor_id, a.actor_roles h_roles
            FROM audit_log a WHERE a.shop_id = ? AND a.entity_type = 'File' AND a.action = 'FILE_ADD'""", listOf(shopId)),
        ) + audit(shopId, types = listOf("File"), notActions = listOf("FILE_ADD", "FILE_UPLOAD", "FILE_APPROVE", "FILE_REJECT"))
        HistoryType.FINANCIAL -> listOf(
            Source("b", """
                SELECT b.id h_id, b.issued_at h_at, 'BILL_' || b.kind h_kind, NULL h_subject, b.bill_no h_ref, b.pay_method h_detail,
                       b.status h_extra, NULL h_actor, b.amount h_amount
                FROM bills b WHERE b.shop_id = ?""", listOf(shopId)),
            Source("w", """
                SELECT w.id h_id, w.requested_at h_at, 'DEPOSIT' h_kind, NULL h_subject, NULL h_ref, w.method h_detail,
                       w.status h_extra, NULL h_actor, w.amount h_amount
                FROM wallet_deposits w WHERE w.shop_id = ?""", listOf(shopId)),
            Source("r", """
                SELECT r.id h_id, r.created_at h_at, 'REFUND' h_kind, r.items h_subject, r.order_no h_ref, r.reason h_detail,
                       NULL h_extra, r.created_by h_actor, r.amount h_amount
                FROM order_refunds r WHERE r.shop_id = ?""", listOf(shopId)),
        )
    }

    /** Audit trail entries of these entity [types] or [actions] (not [notActions]), with the product, staff member or order they are about. */
    private fun audit(shopId: Long, types: List<String>, actions: List<String> = emptyList(), notActions: List<String> = emptyList()): List<Source> {
        fun list(v: List<String>) = v.joinToString(", ") { "'" + it.replace("'", "") + "'" }
        val match = buildString {
            append("(a.entity_type IN (").append(list(types)).append(")")
            if (actions.isNotEmpty()) append(" OR a.action IN (").append(list(actions)).append(")")
            append(")")
            if (notActions.isNotEmpty()) append(" AND a.action NOT IN (").append(list(notActions)).append(")")
        }
        return listOf(Source("a", """
            SELECT a.id h_id, a.created_at h_at, a.action h_kind, NVL(p.name, CASE WHEN a.entity_type = 'Staff' THEN a.detail END) h_subject, NVL(p.product_no, o.order_no) h_ref,
                   a.detail h_detail, NULL h_extra, a.actor_name h_actor, NULL h_amount, a.actor_id h_actor_id, a.actor_roles h_roles,
                   CASE WHEN a.entity_type = 'Staff' THEN a.entity_id END h_staff_id
            FROM audit_log a
            LEFT JOIN products p ON a.entity_type = 'Product' AND CAST(p.id AS VARCHAR(40)) = a.entity_id
            LEFT JOIN orders o ON a.entity_type = 'Order' AND CAST(o.id AS VARCHAR(40)) = a.entity_id
            WHERE a.shop_id = ? AND $match""", listOf(shopId)))
    }

    companion object {
        const val PLATFORM = "@platform"
        /** Deeper pages are not served; narrow the dates or search instead. */
        const val MAX_PAGE = 100
        private const val SHIPPING_EVENTS = "'ACCEPTED', 'AWAITING_SERVICE', 'PRINTED', 'PACKED', 'SHIPMENT', 'DELIVERY_CHANGED', 'DELIVERY_INFO_EDITED', 'DELIVERER', 'ARRIVED', 'CANCELED', 'RETURNED'"
    }
}
