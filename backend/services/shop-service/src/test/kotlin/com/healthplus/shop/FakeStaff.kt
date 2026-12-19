package com.healthplus.shop

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.common.api.ApiResponse
import com.healthplus.common.error.ApiException
import com.healthplus.kit.ActingHeaders
import com.healthplus.kit.access.BuiltinRole
import com.healthplus.kit.access.Permissions
import com.healthplus.kit.access.StaffRules
import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.domain.ShopStatus
import com.healthplus.shop.settings.SettingsService
import com.healthplus.shop.shop.ShopContext
import com.healthplus.shop.shop.UserClient
import com.healthplus.shop.staff.ActorNameDto
import com.healthplus.shop.staff.ApplyChangeDto
import com.healthplus.shop.staff.MembershipView
import com.healthplus.shop.staff.RoleDto
import com.healthplus.shop.staff.StaffClient
import com.healthplus.shop.staff.StaffDto
import com.healthplus.shop.staff.StaffLinkDto
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import org.springframework.beans.factory.ObjectProvider
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.filter.OncePerRequestFilter
import java.math.BigDecimal
import java.sql.Timestamp
import java.time.Instant
import java.util.Collections
import java.util.Enumeration
import javax.servlet.FilterChain
import javax.servlet.http.HttpServletRequest
import javax.servlet.http.HttpServletRequestWrapper
import javax.servlet.http.HttpServletResponse

/*
 * staff-service and the gateway's shop check, as shop-service's tests see them. Staff and roles are kept in the old
 * staff / shop_roles tables of this schema (empty in production since the move), so tests can still look rows up
 * with SQL. The rules are the shared ones (com.healthplus.kit.access); staff-service's own tests cover the real
 * service.
 */

class FakeStaff(private val jdbc: JdbcTemplate, private val users: ObjectProvider<UserClient>, private val shops: ShopRepository) : StaffClient {

    fun ensureRoles(shopId: Long) {
        if (jdbc.queryForObject("SELECT COUNT(*) FROM shop_roles WHERE shop_id = ?", Long::class.java, shopId)!! > 0) return
        BuiltinRole.values().forEach {
            jdbc.update("INSERT INTO shop_roles (shop_id, role_no, builtin, name, permissions) VALUES (?, ?, ?, ?, ?)",
                shopId, it.roleNo, it.name, it.name, Permissions.defaultsFor(it).sorted().joinToString(","))
        }
    }

    fun roleRows(shopId: Long): List<Triple<Long, String, String?>> {
        ensureRoles(shopId)
        return jdbc.query("SELECT role_no, name, builtin FROM shop_roles WHERE shop_id = ? ORDER BY role_no", { rs, _ ->
            Triple(rs.getLong(1), rs.getString(2), rs.getString(3))
        }, shopId)
    }

    fun permissionsOf(shopId: Long, roleNo: Long): List<String> =
        jdbc.queryForList("SELECT permissions FROM shop_roles WHERE shop_id = ? AND role_no = ?", String::class.java, shopId, roleNo)
            .firstOrNull()?.split(',')?.filter { it.isNotBlank() }?.sorted().orEmpty()

    private fun staffRows(where: String, vararg args: Any): List<StaffDto> = jdbc.query(
        "SELECT id, kind, name, username, role_no, status, phones, deliveries, score, last_joined_at, affiliation, shop_id FROM staff WHERE $where ORDER BY name, id",
        { rs, _ ->
            StaffDto(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5), rs.getString(6),
                rs.getString(7).split(',').filter { it.isNotBlank() }, rs.getInt(8), rs.getBigDecimal(9) ?: BigDecimal.ZERO,
                rs.getTimestamp(10)?.toInstant(), rs.getString(11))
        }, *args,
    )

    private fun shopOf(staffId: Long): Long = jdbc.queryForObject("SELECT shop_id FROM staff WHERE id = ?", Long::class.java, staffId)!!

    override fun memberships(userId: Long): List<MembershipView> {
        val netId = users.getObject().get(userId).netId?.takeIf { it.isNotBlank() } ?: return emptyList()
        return staffRows("LOWER(username) = ? AND status <> 'DISABLED'", netId.lowercase()).mapNotNull { s ->
            val shopId = shopOf(s.id)
            val shop = shops.findById(shopId).orElse(null)?.takeIf { it.status != ShopStatus.CLOSED } ?: return@mapNotNull null
            val role = roleRows(shopId).firstOrNull { it.first == s.roleId } ?: return@mapNotNull null
            MembershipView(shopId, shop.name, shop.status.name, s.id, s.kind, role.first, role.second, role.third, permissionsOf(shopId, role.first))
        }
    }

    override fun member(id: Long, shopId: Long): StaffDto = staffRows("id = ? AND shop_id = ?", id, shopId).firstOrNull() ?: throw ApiException.notFound("Staff member")

    override fun ofShop(shopId: Long, kind: String?, all: Boolean): List<StaffDto> =
        staffRows("shop_id = ?", shopId).filter { kind == null || it.kind == kind }.filter { all || it.status != "DISABLED" }

    override fun byUsernames(usernames: List<String>): List<StaffLinkDto> = usernames.map { it.lowercase() }.distinct().flatMap { u ->
        staffRows("LOWER(username) = ?", u).map { s ->
            val shopId = shopOf(s.id)
            val role = roleRows(shopId).firstOrNull { it.first == s.roleId }
            StaffLinkDto(s.id, shopId, s.username, s.name, s.kind, s.status, s.roleId, role?.second, role?.third)
        }
    }

    override fun actorName(userId: Long, shopId: Long): ActorNameDto {
        val m = memberships(userId).firstOrNull { it.shopId == shopId } ?: return ActorNameDto(null)
        return ActorNameDto(staffRows("id = ?", m.staffId).firstOrNull()?.name)
    }

    override fun applyChange(req: ApplyChangeDto): JsonNode? = throw UnsupportedOperationException("the change gate is off in tests")

    override fun shopChanged(shopId: Long) = Unit

    override fun roles(shopId: Long): List<RoleDto> = roleRows(shopId).map { RoleDto(it.first, it.second, it.third) }

    override fun count(shopIds: List<Long>?): Long =
        if (shopIds == null) jdbc.queryForObject("SELECT COUNT(*) FROM staff", Long::class.java)!!
        else shopIds.sumOf { jdbc.queryForObject("SELECT COUNT(*) FROM staff WHERE shop_id = ?", Long::class.java, it)!! }
}

@Configuration
class FakeStaffConfig {
    @Bean
    @Primary
    fun fakeStaff(jdbc: JdbcTemplate, users: ObjectProvider<UserClient>, shops: ShopRepository): FakeStaff = FakeStaff(jdbc, users, shops)
}

/** The gateway's shop check (ShopAccessFilter + staff-service), in front of shop-service in tests. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 50)
class FakeGateway(
    private val staff: FakeStaff,
    private val shops: ShopRepository,
    private val settings: SettingsService,
    private val json: ObjectMapper,
) : OncePerRequestFilter() {

    /** What the gateway passes on for [method] /api/shop[path] by [userId] on [shopId] (the app's X-Shop-Id). */
    fun decide(userId: Long, shopId: Long?, method: String, path: String): Map<String, String>? {
        if (OPEN.any { path == it || path.startsWith("$it/") }) return null
        if (shopId == null) return null // the service acts on the caller's own shop
        val maintenance = settings.current().maintenanceMode.toString()
        shops.findById(shopId).orElse(null)?.takeIf { it.ownerUserId == userId }?.let { own ->
            if (own.status == ShopStatus.CLOSED) throw ApiException(403, "SHOP_CLOSED", "This shop has been closed")
            return mapOf(ActingHeaders.SHOP_ID to shopId.toString(), ActingHeaders.SHOP_STATUS to own.status.name, ActingHeaders.MAINTENANCE to maintenance)
        }
        val m = staff.memberships(userId).firstOrNull { it.shopId == shopId } ?: throw ApiException(403, "NOT_STAFF", "You do not work for this shop")
        if (!StaffRules.allows(method, path, m.permissions)) throw ApiException(403, "PERMISSION_DENIED", "Your role does not allow this")
        return mapOf(
            ActingHeaders.SHOP_ID to shopId.toString(), ActingHeaders.SHOP_STATUS to m.shopStatus,
            ActingHeaders.PERMISSIONS to m.permissions.joinToString(","), ActingHeaders.MAINTENANCE to maintenance,
        )
    }

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val path = request.requestURI.removePrefix(request.contextPath)
        val added = try {
            val user = request.getHeader("X-User-Id")?.toLongOrNull()
            if (!path.startsWith("/api/shop/") || user == null || request.method == "OPTIONS") null
            else decide(user, request.getHeader(ActingHeaders.SHOP_REQUEST)?.toLongOrNull(), request.method, path.removePrefix("/api/shop"))
        } catch (e: ApiException) {
            response.status = e.status
            response.contentType = "application/json"
            response.writer.write(json.writeValueAsString(ApiResponse.fail<Unit>(e.code, e.message ?: e.code)))
            return
        }
        chain.doFilter(Forwarded(request, added.orEmpty()), response)
    }

    /** The request with the client's X-Acting-* headers removed and the gateway's added. */
    private class Forwarded(request: HttpServletRequest, private val extra: Map<String, String>) : HttpServletRequestWrapper(request) {
        private fun acting(name: String) = ActingHeaders.ALL.any { it.equals(name, ignoreCase = true) }
        private fun extra(name: String) = extra.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

        override fun getHeader(name: String): String? = if (acting(name)) extra(name) else super.getHeader(name)

        override fun getHeaders(name: String): Enumeration<String> =
            if (acting(name)) Collections.enumeration(listOfNotNull(extra(name))) else super.getHeaders(name)

        override fun getHeaderNames(): Enumeration<String> =
            Collections.enumeration(super.getHeaderNames().toList().filterNot(::acting) + extra.keys)
    }

    companion object {
        private val OPEN = listOf("/store", "/notifications", "/me/roles", "/consignor", "/media")
    }
}

/**
 * staff-service's public staff endpoints, enough for the tests' set-up (hire staff, make roles, open the role page).
 * The access check has already run (FakeGateway); the shop is the acting one, or the caller's own.
 */
@RestController
class FakeStaffController(
    private val staff: FakeStaff,
    private val jdbc: JdbcTemplate,
    private val context: ShopContext,
    private val audit: Auditor,
) {
    data class StaffBody(
        val kind: String? = null, val username: String? = null, val name: String? = null, val roleId: Long? = null,
        val password: String? = null, val phones: List<String> = emptyList(),
    )

    data class RoleBody(val name: String = "", val permissions: Set<String> = emptySet())

    data class StatusBody(val status: String? = null)

    @PostMapping("/api/shop/staff")
    @ResponseStatus(HttpStatus.CREATED)
    fun hire(caller: Caller, @RequestBody b: StaffBody): ApiResponse<StaffDto> {
        val shopId = context.writable(caller).id
        staff.ensureRoles(shopId)
        if (staff.permissionsOf(shopId, b.roleId!!).isEmpty()) throw ApiException.badRequest("UNKNOWN_ROLE", "Role ${b.roleId} does not exist")
        val username = b.username!!.trim()
        if (jdbc.queryForObject("SELECT COUNT(*) FROM staff WHERE LOWER(username) = ?", Long::class.java, username.lowercase())!! > 0) {
            throw ApiException.conflict("USERNAME_TAKEN", "This user ID is already in use")
        }
        jdbc.update(
            "INSERT INTO staff (shop_id, kind, name, username, role_no, status, phones, password_hash, created_at) VALUES (?, ?, ?, ?, ?, 'INACTIVE', ?, 'x', ?)",
            shopId, b.kind, b.name?.trim()?.ifEmpty { null } ?: username, username, b.roleId, b.phones.joinToString(","), Timestamp.from(Instant.now()),
        )
        val id = jdbc.queryForObject("SELECT id FROM staff WHERE username = ?", Long::class.java, username)!!
        audit.record(caller, "STAFF_CREATE", "Staff", id, shopId, "${b.kind} $username")
        return ApiResponse.ok(staff.member(id, shopId))
    }

    @PutMapping("/api/shop/staff/{id}")
    fun edit(caller: Caller, @PathVariable id: Long, @RequestBody b: StaffBody): ApiResponse<StaffDto> {
        val shopId = context.writable(caller).id
        staff.member(id, shopId)
        jdbc.update("UPDATE staff SET role_no = ?, phones = ? WHERE id = ?", b.roleId, b.phones.joinToString(","), id)
        b.name?.trim()?.takeIf { it.isNotEmpty() }?.let { jdbc.update("UPDATE staff SET name = ? WHERE id = ?", it, id) }
        audit.record(caller, "STAFF_UPDATE", "Staff", id, shopId, "role=${b.roleId}")
        return ApiResponse.ok(staff.member(id, shopId))
    }

    @PatchMapping("/api/shop/staff/{id}/status")
    fun status(caller: Caller, @PathVariable id: Long, @RequestBody b: StatusBody): ApiResponse<StaffDto> {
        val shopId = context.writable(caller).id
        staff.member(id, shopId)
        jdbc.update("UPDATE staff SET status = ? WHERE id = ?", b.status, id)
        audit.record(caller, "STAFF_STATUS", "Staff", id, shopId, b.status)
        return ApiResponse.ok(staff.member(id, shopId))
    }

    @GetMapping("/api/shop/employees")
    fun employees(caller: Caller, @RequestParam(required = false) q: String?): ApiResponse<Map<String, Any>> {
        val items = staff.ofShop(context.of(caller).id, "EMPLOYEE", true)
            .filter { q == null || it.name.contains(q, true) || it.username.contains(q, true) }
        return ApiResponse.ok(mapOf("items" to items, "total" to items.size))
    }

    @PostMapping("/api/shop/roles")
    @ResponseStatus(HttpStatus.CREATED)
    fun addRole(caller: Caller, @RequestBody b: RoleBody): ApiResponse<RoleDto> {
        val shopId = context.writable(caller).id
        val next = maxOf(100L, (staff.roleRows(shopId).maxOfOrNull { it.first } ?: 0) + 1)
        jdbc.update("INSERT INTO shop_roles (shop_id, role_no, name, permissions) VALUES (?, ?, ?, ?)", shopId, next, b.name, b.permissions.sorted().joinToString(","))
        audit.record(caller, "ROLE_CREATE", "ShopRole", next, shopId, b.name)
        return ApiResponse.ok(RoleDto(next, b.name, null))
    }

    @PutMapping("/api/shop/roles/{roleId}")
    fun editRole(caller: Caller, @PathVariable roleId: Long, @RequestBody b: RoleBody): ApiResponse<RoleDto> {
        val shopId = context.writable(caller).id
        staff.ensureRoles(shopId)
        jdbc.update("UPDATE shop_roles SET name = ?, permissions = ? WHERE shop_id = ? AND role_no = ?", b.name, b.permissions.sorted().joinToString(","), shopId, roleId)
        audit.record(caller, "ROLE_UPDATE", "ShopRole", roleId, shopId, b.name)
        return ApiResponse.ok(RoleDto(roleId, b.name, null))
    }

    @GetMapping("/api/shop/me/roles")
    fun myRoles(caller: Caller): ApiResponse<List<MembershipView>> = ApiResponse.ok(staff.memberships(caller.requireUser()))

    @PostMapping("/api/shop/me/roles/{shopId}/join")
    fun join(caller: Caller, @PathVariable shopId: Long): ApiResponse<MembershipView> {
        val m = staff.memberships(caller.requireUser()).firstOrNull { it.shopId == shopId } ?: throw ApiException(403, "NOT_STAFF", "You do not work for this shop")
        jdbc.update("UPDATE staff SET status = CASE WHEN status = 'INACTIVE' THEN 'ACTIVE' ELSE status END, last_joined_at = ? WHERE id = ?",
            Timestamp.from(Instant.now()), m.staffId)
        return ApiResponse.ok(m)
    }
}

/** The gateway's answer for [method] /api/shop[path], as a request the tests can expect on (status and error code). */
@RestController
class FakeShopAccessController(private val gateway: FakeGateway) {
    @GetMapping("/test/shop-access")
    fun access(@RequestParam userId: Long, @RequestParam(required = false) shopId: Long?, @RequestParam method: String, @RequestParam path: String): Map<String, String> =
        gateway.decide(userId, shopId, method, path).orEmpty()
}
