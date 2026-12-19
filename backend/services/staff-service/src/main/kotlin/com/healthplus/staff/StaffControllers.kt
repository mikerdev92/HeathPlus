package com.healthplus.staff

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.kit.ActingShop
import com.healthplus.kit.Caller
import com.healthplus.staff.access.ActorNames
import com.healthplus.staff.access.MembershipView
import com.healthplus.kit.access.Permissions
import com.healthplus.staff.access.ShopAccessService
import com.healthplus.staff.access.ShopAccessView
import com.healthplus.staff.access.ShopLookup
import com.healthplus.staff.access.StaffMemberships
import com.healthplus.staff.domain.JoinDevice
import com.healthplus.staff.domain.StaffKind
import com.healthplus.staff.domain.StaffRepository
import com.healthplus.staff.domain.StaffStatus
import com.healthplus.staff.outbox.Outbox
import io.swagger.v3.oas.annotations.Operation
import org.slf4j.LoggerFactory
import org.springframework.cache.annotation.CacheEvict
import org.springframework.cache.annotation.Caching
import org.springframework.http.HttpStatus
import org.springframework.transaction.annotation.Transactional
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import javax.validation.constraints.NotBlank
import javax.validation.constraints.Size

/** Employee management of the acting shop (the gateway resolved the shop and checked the role's permissions). */
@RestController
@RequestMapping("/api/shop")
@Validated
class ShopStaffController(private val staff: StaffService) {

    @GetMapping("/employees")
    fun employees(
        caller: Caller, @RequestParam(required = false) q: String?, @RequestParam(required = false) role: Long?,
        @RequestParam(required = false) device: JoinDevice?, @RequestParam(defaultValue = "false") bannedOnly: Boolean,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<StaffView>> =
        ApiResponse.ok(staff.page(ActingShop.require().id, StaffQuery(StaffKind.EMPLOYEE, q, role, device, bannedOnly), page, size))

    @GetMapping("/deliverers")
    fun deliverers(
        caller: Caller, @RequestParam(required = false) q: String?, @RequestParam(required = false) role: Long?,
        @RequestParam(required = false) device: JoinDevice?, @RequestParam(defaultValue = "false") bannedOnly: Boolean,
        @RequestParam(required = false) minScore: BigDecimal?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<StaffView>> =
        ApiResponse.ok(staff.page(ActingShop.require().id, StaffQuery(StaffKind.DELIVERER, q, role, device, bannedOnly, minScore), page, size))

    @PostMapping("/staff")
    @ResponseStatus(HttpStatus.CREATED)
    fun addStaff(caller: Caller, @Valid @RequestBody req: StaffCreateRequest): ApiResponse<StaffView> =
        ApiResponse.ok(staff.create(caller, writable(), req))

    @PutMapping("/staff/{id:\\d+}")
    fun editStaff(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: StaffUpdateRequest): ApiResponse<StaffView> =
        ApiResponse.ok(staff.update(caller, writable(), id, req))

    @PostMapping("/staff/{id:\\d+}/password")
    fun resetPassword(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: PasswordRequest): ApiResponse<StaffView> =
        ApiResponse.ok(staff.resetPassword(caller, writable(), id, req.password))

    @PatchMapping("/staff/{id:\\d+}/status")
    fun staffStatus(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: StatusRequest): ApiResponse<StaffView> =
        ApiResponse.ok(staff.setStatus(caller, writable(), id, req.status!!))

    @DeleteMapping("/staff/{id:\\d+}")
    fun deleteStaff(caller: Caller, @PathVariable id: Long): ApiResponse<StaffView> =
        ApiResponse.ok(staff.delete(caller, writable(), id))

    @GetMapping("/roles")
    fun roles(caller: Caller): ApiResponse<List<RoleView>> = ApiResponse.ok(staff.roles(ActingShop.require().id))

    @GetMapping("/permissions")
    @Operation(summary = "Permission areas and their permissions (Add role page)")
    fun permissions(): ApiResponse<Map<String, List<String>>> = ApiResponse.ok(Permissions.GROUPS)

    @PostMapping("/roles")
    @ResponseStatus(HttpStatus.CREATED)
    fun addRole(caller: Caller, @Valid @RequestBody req: RoleRequest): ApiResponse<RoleView> =
        ApiResponse.ok(staff.createRole(caller, writable(), req))

    @PutMapping("/roles/{roleId}")
    fun editRole(caller: Caller, @PathVariable roleId: Long, @Valid @RequestBody req: RoleRequest): ApiResponse<RoleView> =
        ApiResponse.ok(staff.updateRole(caller, writable(), roleId, req))

    @DeleteMapping("/roles/{roleId}")
    fun deleteRole(caller: Caller, @PathVariable roleId: Long): ApiResponse<RoleView> =
        ApiResponse.ok(staff.deleteRole(caller, writable(), roleId))

    private fun writable(): Long = ActingShop.require().requireWritable().id
}

/** The signed-in user's own shop roles ("To my role page"); no acting shop is needed. */
@RestController
@RequestMapping("/api/shop/me")
class MembershipController(
    private val memberships: StaffMemberships,
    private val staff: StaffRepository,
    private val audit: Outbox,
    private val clock: Clock,
) {
    /** The shops the signed-in user works for, with role and permissions. */
    @GetMapping("/roles")
    fun roles(caller: Caller): ApiResponse<List<MembershipView>> = ApiResponse.ok(memberships.of(caller.requireUser()))

    /**
     * The user opened their role page in the app: Employee management then shows the join (last sign-in, device) and
     * an employee who had not signed in yet becomes Active.
     */
    @PostMapping("/roles/{shopId}/join")
    @CacheEvict(cacheNames = [StaffMemberships.CACHE], key = "#caller.requireUser()")
    @Transactional
    fun join(caller: Caller, @PathVariable shopId: Long): ApiResponse<MembershipView> {
        val m = memberships.of(caller.requireUser()).firstOrNull { it.shopId == shopId }
            ?: throw ApiException(403, "NOT_STAFF", "You do not work for this shop")
        val s = staff.findByIdAndShopId(m.staffId, shopId) ?: throw ApiException.notFound("Staff member")
        s.lastJoinedAt = Instant.now(clock)
        s.joinDevice = JoinDevice.MOBILE_NETWORK
        s.device = "Android app"
        if (s.status == StaffStatus.INACTIVE) s.status = StaffStatus.ACTIVE
        audit.audit(caller, "STAFF_JOIN", "Staff", s.id, shopId, s.username)
        return ApiResponse.ok(m)
    }
}

@RestController
@RequestMapping("/api/admin")
class AdminStaffController {
    @GetMapping("/permissions")
    @Operation(summary = "Shop permission areas (admin role editor)")
    fun permissions(caller: Caller): ApiResponse<Map<String, List<String>>> {
        caller.requireStaff()
        return ApiResponse.ok(Permissions.GROUPS)
    }
}

data class StaffNetIdChange(
    val userId: Long? = null,
    @field:NotBlank @field:Size(max = 32) val from: String,
    @field:NotBlank @field:Size(max = 32) val to: String,
)

/** A staff record as the admin Users page needs it (which shop an account works for). */
data class StaffLink(
    val staffId: Long, val shopId: Long, val username: String, val name: String, val kind: StaffKind, val status: StaffStatus,
    val roleId: Long, val roleName: String?, val builtIn: String?,
)

/** A shop action approved by the Administration Department: run it now, without queueing again. */
data class ApplyChange(
    val shopId: Long, val kind: String, val entityId: Long?, val payload: JsonNode?, val actorId: Long?, val actorRoles: String?,
)

data class ActorName(val name: String?)

data class RoleRef(val id: Long, val name: String, val builtIn: String?)

/** Internal API (other services; not routed by the gateway). */
@RestController
@RequestMapping("/internal")
class InternalStaffController(
    private val access: ShopAccessService,
    private val memberships: StaffMemberships,
    private val staffRepo: StaffRepository,
    private val staff: StaffService,
    private val names: ActorNames,
    private val shopRoles: com.healthplus.staff.access.ShopRoles,
    private val json: ObjectMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** The gateway's question for every /api/shop call: which shop, as whom, and is this allowed. */
    @GetMapping("/shop-access")
    fun shopAccess(
        @RequestParam userId: Long, @RequestParam(required = false) shopId: Long?,
        @RequestParam method: String, @RequestParam path: String,
    ): ShopAccessView = access.resolve(userId, shopId, method, path)

    @GetMapping("/memberships")
    fun memberships(@RequestParam userId: Long): List<MembershipView> = memberships.of(userId)

    @GetMapping("/staff/{id:\\d+}")
    fun member(@PathVariable id: Long, @RequestParam shopId: Long): StaffView =
        staffRepo.findByIdAndShopId(id, shopId)?.view() ?: throw ApiException.notFound("Staff member")

    /** A shop's staff of one kind (deliverer pickers), banned ones left out unless [all]. */
    @GetMapping("/staff")
    fun ofShop(@RequestParam shopId: Long, @RequestParam(required = false) kind: StaffKind?, @RequestParam(defaultValue = "false") all: Boolean): List<StaffView> =
        staffRepo.findByShopId(shopId)
            .filter { kind == null || it.kind == kind }
            .filter { all || it.status != StaffStatus.DISABLED }
            .sortedBy { it.name.lowercase() }
            .map { it.view() }

    @GetMapping("/staff/by-usernames")
    fun byUsernames(@RequestParam usernames: List<String>): List<StaffLink> =
        if (usernames.isEmpty()) emptyList()
        else staffRepo.findByUsernamesIgnoreCase(usernames.map { it.lowercase() }).map { s ->
            val role = shopRoles.of(s.shopId).firstOrNull { it.roleNo == s.roleNo }
            StaffLink(s.id!!, s.shopId, s.username, s.name, s.kind, s.status, s.roleNo, role?.name, role?.builtin?.name)
        }

    /** A shop's roles: number, name and built-in role (the admin Users page labels staff with them). */
    @GetMapping("/roles")
    fun roles(@RequestParam shopId: Long): List<RoleRef> = shopRoles.of(shopId).map { RoleRef(it.roleNo, it.name, it.builtin?.name) }

    /** How many staff records the given shops have (all shops when the body is null or absent). */
    @PostMapping("/staff/count")
    fun count(@RequestBody(required = false) shopIds: List<Long>?): Long =
        if (shopIds == null) staffRepo.count() else shopIds.distinct().chunked(900).sumOf { staffRepo.countByShopIdIn(it) }

    @GetMapping("/actor-name")
    fun actorName(@RequestParam userId: Long, @RequestParam shopId: Long): ActorName = ActorName(names.of(userId, shopId))

    /**
     * An admin changed a user's Net ID: staff records with the old one as username follow it, so the account keeps
     * its shop roles. Repeating the call is harmless. 409 when a staff record already uses the new Net ID.
     */
    @PutMapping("/staff/net-id")
    @Transactional
    @CacheEvict(cacheNames = [StaffMemberships.CACHE], allEntries = true)
    fun changeNetId(@Valid @RequestBody req: StaffNetIdChange) {
        val to = req.to.lowercase()
        if (to == req.from.lowercase()) return
        if (staffRepo.existsByUsernameIgnoreCase(to)) throw ApiException.conflict("NET_ID_TAKEN", "A shop staff record already uses this Net ID")
        val records = staffRepo.findByUsernameIgnoreCase(req.from)
        records.forEach { it.username = to }
        staffRepo.saveAll(records)
        staffRepo.flush()
        if (records.isNotEmpty()) log.info("Net ID change of user {}: {} staff record(s) renamed", req.userId, records.size)
    }

    /** shop-service changed a shop's name, owner or status: forget the cached copy. */
    @PostMapping("/shops/{shopId}/changed")
    @Caching(evict = [
        CacheEvict(cacheNames = [ShopLookup.CACHE], key = "#shopId"),
        CacheEvict(cacheNames = [ShopLookup.OWNED], allEntries = true),
        CacheEvict(cacheNames = [StaffMemberships.CACHE], allEntries = true),
    ])
    fun shopChanged(@PathVariable shopId: Long) = Unit

    @PostMapping("/changes/apply")
    fun applyChange(@RequestBody req: ApplyChange): Any? {
        val caller = Caller.of(req.actorId, req.actorRoles)
        val id = req.entityId
        return when (req.kind) {
            "STAFF_CREATE" -> staff.create(caller, req.shopId, body(req), true)
            "STAFF_UPDATE" -> staff.update(caller, req.shopId, id!!, body(req), true)
            "STAFF_DELETE" -> staff.delete(caller, req.shopId, id!!, true)
            "STAFF_PASSWORD" -> staff.resetPassword(caller, req.shopId, id!!, body<PasswordRequest>(req).password, true)
            "STAFF_STATUS" -> staff.setStatus(caller, req.shopId, id!!, body<StatusRequest>(req).status!!, true)
            "ROLE_CREATE" -> staff.createRole(caller, req.shopId, body(req), true)
            "ROLE_UPDATE" -> staff.updateRole(caller, req.shopId, id!!, body(req), true)
            "ROLE_DELETE" -> staff.deleteRole(caller, req.shopId, id!!, true)
            else -> throw ApiException.badRequest("UNKNOWN_CHANGE", "staff-service does not apply ${req.kind}")
        }
    }

    private inline fun <reified T> body(req: ApplyChange): T = json.treeToValue(req.payload ?: json.createObjectNode(), T::class.java)
}
