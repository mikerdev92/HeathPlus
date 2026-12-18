package com.healthplus.shop.staff

import com.healthplus.common.api.PageResult
import com.healthplus.shop.change.queued
import com.healthplus.common.error.ApiException
import com.healthplus.common.validation.Patterns
import com.healthplus.shop.domain.BuiltinRole
import com.healthplus.shop.domain.JoinDevice
import com.healthplus.shop.domain.ShopRole
import com.healthplus.shop.domain.ShopRoleRepository
import com.healthplus.shop.domain.Staff
import com.healthplus.shop.domain.StaffKind
import com.healthplus.shop.domain.StaffRepository
import com.healthplus.shop.domain.StaffStatus
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Queries
import com.healthplus.shop.support.SortBy
import com.healthplus.shop.support.Where
import com.healthplus.shop.support.containsAny
import com.healthplus.shop.support.pageRequest
import com.healthplus.shop.support.toResult
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import javax.persistence.criteria.Predicate
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Pattern
import javax.validation.constraints.Size

data class StaffView(
    val id: Long,
    val kind: StaffKind,
    val name: String,
    val username: String,
    val roleId: Long,
    val status: StaffStatus,
    val phones: List<String>,
    val device: String?,
    val joinDevice: JoinDevice?,
    val lastJoinedAt: Instant?,
    val deliveries: Int,
    val score: BigDecimal,
    val review: com.healthplus.shop.domain.MessageReview? = null,
    val pendingKind: String? = null,
    val pendingSummary: String? = null,
)

data class RoleView(
    val id: Long,
    val name: String,
    val builtIn: BuiltinRole?,
    val permissions: List<String>,
    val employees: Long,
    val review: com.healthplus.shop.domain.MessageReview? = null,
    val pendingKind: String? = null,
    val pendingSummary: String? = null,
)

data class StaffQuery(
    val kind: StaffKind,
    val q: String? = null,
    val role: Long? = null,
    val device: JoinDevice? = null,
    val bannedOnly: Boolean = false,
    val minScore: BigDecimal? = null,
)

private const val MOBILE_MESSAGE = "must be 11 digits starting with 199 or 197"

/** Add employee / Add deliverer modal. */
data class StaffCreateRequest(
    @field:NotNull val kind: StaffKind?,
    @field:NotBlank @field:Pattern(regexp = Patterns.NET_ID, message = "3–32 letters, numbers, . _ -") val username: String,
    @field:Size(max = 100) val name: String? = null,
    @field:NotNull val roleId: Long?,
    @field:NotBlank @field:Size(min = 8, max = 128) val password: String,
    @field:Size(min = 1, max = 5) val phones: List<String>,
)

/** Edit modal: role and phone numbers (up to 5). */
data class StaffUpdateRequest(
    @field:NotNull val roleId: Long?,
    @field:Size(min = 1, max = 5) val phones: List<String>,
    @field:Size(max = 100) val name: String? = null,
)

data class PasswordRequest(@field:NotBlank @field:Size(min = 8, max = 128) val password: String)

data class StatusRequest(@field:NotNull val status: StaffStatus?)

data class RoleRequest(
    @field:NotBlank @field:Size(max = 60) val name: String,
    @field:Size(min = 1) val permissions: Set<String>,
)

@Service
class StaffService(
    private val staff: StaffRepository,
    private val roles: ShopRoleRepository,
    private val queries: Queries,
    private val encoder: PasswordEncoder,
    private val audit: Auditor,
    private val clock: Clock,
    @org.springframework.context.annotation.Lazy private val changes: com.healthplus.shop.change.ChangeRequestService,
) {
    @Transactional(readOnly = true)
    fun page(shopId: Long, query: StaffQuery, page: Int, size: Int): PageResult<StaffView> {
        val where: Where<Staff> = { r, cq, cb ->
            val p = mutableListOf<Predicate>(cb.equal(r.get<Long>("shopId"), shopId), cb.equal(r.get<StaffKind>("kind"), query.kind))
            query.q?.takeIf { it.isNotBlank() }?.let {
                p += if (query.kind == StaffKind.DELIVERER) cb.containsAny(r, it, "name", "username", "phones") else cb.containsAny(r, it, "name", "username")
            }
            query.role?.let { p += cb.equal(r.get<Long>("roleNo"), it) }
            query.device?.let { p += cb.equal(r.get<JoinDevice>("joinDevice"), it) }
            if (query.bannedOnly) p += cb.equal(r.get<StaffStatus>("status"), StaffStatus.DISABLED)
            query.minScore?.let { p += cb.greaterThanOrEqualTo(r.get("score"), it) }
            p
        }
        val result = queries.page(Staff::class.java, where, listOf(SortBy("name", true), SortBy("id", true)), pageRequest(page, size))
        val pending = changes.pendingFor(shopId, "Staff", result.content.mapNotNull { it.id })
        return result.toResult { s -> pending[s.id]?.let { s.view().queued(it) } ?: s.view() }
    }

    @org.springframework.cache.annotation.CacheEvict(cacheNames = [StaffMemberships.CACHE], allEntries = true)
    @Transactional
    fun create(caller: Caller, shopId: Long, req: StaffCreateRequest, applyApproved: Boolean = false): StaffView {
        checkPhones(req.phones)
        role(shopId, req.roleId!!)
        val username = req.username.trim()
        if (staff.existsByUsernameIgnoreCase(username)) throw ApiException.conflict("USERNAME_TAKEN", "This user ID is already in use")
        if (changes.shouldQueue(applyApproved)) {
            val ack = changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.STAFF_CREATE, "Staff", null, "${req.kind} $username", req)
            return StaffView(0, req.kind!!, req.name?.trim()?.ifEmpty { null } ?: username, username, req.roleId, StaffStatus.INACTIVE, req.phones, null, null, null, 0, BigDecimal.ZERO).queued(ack)
        }
        val s = try {
            staff.saveAndFlush(
                Staff(
                    shopId = shopId, kind = req.kind!!, name = req.name?.trim()?.ifEmpty { null } ?: username, username = username,
                    roleNo = req.roleId, phones = req.phones.distinct().joinToString(","), passwordHash = encoder.encode(req.password),
                    status = StaffStatus.INACTIVE, createdAt = Instant.now(clock),
                ),
            )
        } catch (e: DataIntegrityViolationException) {
            throw ApiException.conflict("USERNAME_TAKEN", "This user ID is already in use") // lost a race on the unique index
        }
        audit.record(caller, "STAFF_CREATE", "Staff", s.id, shopId, "${s.kind} ${s.username}")
        return s.view()
    }

    @org.springframework.cache.annotation.CacheEvict(cacheNames = [StaffMemberships.CACHE], allEntries = true)
    @Transactional
    fun update(caller: Caller, shopId: Long, id: Long, req: StaffUpdateRequest, applyApproved: Boolean = false): StaffView {
        checkPhones(req.phones)
        val s = member(shopId, id)
        role(shopId, req.roleId!!)
        if (changes.shouldQueue(applyApproved)) {
            return s.view().queued(changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.STAFF_UPDATE, "Staff", id, s.username, req))
        }
        s.roleNo = req.roleId
        s.phoneList = req.phones.distinct()
        req.name?.trim()?.takeIf { it.isNotEmpty() }?.let { s.name = it }
        audit.record(caller, "STAFF_UPDATE", "Staff", id, shopId, "role=${s.roleNo}")
        return s.view()
    }

    @Transactional
    fun resetPassword(caller: Caller, shopId: Long, id: Long, password: String, applyApproved: Boolean = false): StaffView {
        val s = member(shopId, id)
        if (changes.shouldQueue(applyApproved)) {
            return s.view().queued(changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.STAFF_PASSWORD, "Staff", id, s.username, PasswordRequest(password)))
        }
        s.passwordHash = encoder.encode(password)
        audit.record(caller, "STAFF_PASSWORD", "Staff", id, shopId)
        return s.view()
    }

    /** Ban (DISABLED) or allow again. */
    @org.springframework.cache.annotation.CacheEvict(cacheNames = [StaffMemberships.CACHE], allEntries = true)
    @Transactional
    fun setStatus(caller: Caller, shopId: Long, id: Long, status: StaffStatus, applyApproved: Boolean = false): StaffView {
        val s = member(shopId, id)
        if (changes.shouldQueue(applyApproved)) {
            return s.view().queued(changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.STAFF_STATUS, "Staff", id, "${s.username} $status", StatusRequest(status)))
        }
        s.status = status
        audit.record(caller, "STAFF_STATUS", "Staff", id, shopId, status.name)
        return s.view()
    }

    @org.springframework.cache.annotation.CacheEvict(cacheNames = [StaffMemberships.CACHE], allEntries = true)
    @Transactional
    fun delete(caller: Caller, shopId: Long, id: Long, applyApproved: Boolean = false): StaffView {
        val s = member(shopId, id)
        if (changes.shouldQueue(applyApproved)) {
            return s.view().queued(changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.STAFF_DELETE, "Staff", id, s.username, null))
        }
        staff.delete(s)
        audit.record(caller, "STAFF_DELETE", "Staff", id, shopId, s.username)
        return s.view()
    }

    // ---- Roles ----

    @Transactional(readOnly = true)
    fun roles(shopId: Long): List<RoleView> {
        val counts = staff.countByRole(shopId).associate { it.key to it.count }
        return roles.findByShopIdOrderByRoleNo(shopId).map { RoleView(it.roleNo, it.name, it.builtin, it.permissionSet.sorted(), counts[it.roleNo] ?: 0) }
    }

    @Transactional
    fun createRole(caller: Caller, shopId: Long, req: RoleRequest, applyApproved: Boolean = false): RoleView {
        val name = req.name.trim()
        checkPermissions(req.permissions)
        if (roles.existsByShopIdAndNameIgnoreCase(shopId, name)) throw ApiException.conflict("ROLE_NAME_TAKEN", "A role with this name already exists")
        if (changes.shouldQueue(applyApproved)) {
            val ack = changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.ROLE_CREATE, "ShopRole", null, name, req)
            return RoleView(0, name, null, req.permissions.sorted(), 0).queued(ack)
        }
        val next = maxOf(CUSTOM_ROLE_START, (roles.findByShopIdOrderByRoleNo(shopId).maxOfOrNull { it.roleNo } ?: 0) + 1)
        val role = roles.save(ShopRole(shopId, next, null, name, req.permissions.sorted().joinToString(",")))
        audit.record(caller, "ROLE_CREATE", "ShopRole", role.roleNo, shopId, name)
        return RoleView(role.roleNo, role.name, null, role.permissionSet.sorted(), 0)
    }

    @org.springframework.cache.annotation.CacheEvict(cacheNames = [StaffMemberships.CACHE], allEntries = true)
    @Transactional
    fun updateRole(caller: Caller, shopId: Long, roleNo: Long, req: RoleRequest, applyApproved: Boolean = false): RoleView {
        val role = role(shopId, roleNo)
        val name = req.name.trim()
        checkPermissions(req.permissions)
        if (changes.shouldQueue(applyApproved)) {
            return RoleView(role.roleNo, role.name, role.builtin, role.permissionSet.sorted(), 0).queued(
                changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.ROLE_UPDATE, "ShopRole", roleNo, name, req),
            )
        }
        if (!role.name.equals(name, ignoreCase = true) && roles.existsByShopIdAndNameIgnoreCase(shopId, name)) {
            throw ApiException.conflict("ROLE_NAME_TAKEN", "A role with this name already exists")
        }
        role.name = name
        role.permissionSet = req.permissions
        audit.record(caller, "ROLE_UPDATE", "ShopRole", roleNo, shopId, name)
        return RoleView(role.roleNo, role.name, role.builtin, role.permissionSet.sorted(), staff.countByRole(shopId).firstOrNull { it.key == roleNo }?.count ?: 0)
    }

    /** A role still given to someone cannot be deleted. */
    @org.springframework.cache.annotation.CacheEvict(cacheNames = [StaffMemberships.CACHE], allEntries = true)
    @Transactional
    fun deleteRole(caller: Caller, shopId: Long, roleNo: Long, applyApproved: Boolean = false): RoleView {
        val role = role(shopId, roleNo)
        val inUse = staff.countByRole(shopId).firstOrNull { it.key == roleNo }?.count ?: 0
        if (inUse > 0) throw ApiException.conflict("ROLE_IN_USE", "$inUse staff members still have this role")
        if (changes.shouldQueue(applyApproved)) {
            return RoleView(role.roleNo, role.name, role.builtin, role.permissionSet.sorted(), inUse).queued(
                changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.ROLE_DELETE, "ShopRole", roleNo, role.name, null),
            )
        }
        roles.delete(role)
        audit.record(caller, "ROLE_DELETE", "ShopRole", roleNo, shopId, role.name)
        return RoleView(role.roleNo, role.name, role.builtin, role.permissionSet.sorted(), 0)
    }

    /** Kotlin does not emit type-use annotations, so list elements are checked here (11 digits, 199/197). */
    private fun checkPhones(phones: List<String>) {
        phones.firstOrNull { !MOBILE.matches(it) }?.let {
            throw ApiException.badRequest("VALIDATION_FAILED", "phones: '$it' $MOBILE_MESSAGE")
        }
    }

    private fun checkPermissions(permissions: Set<String>) {
        val unknown = permissions - Permissions.ALL
        if (unknown.isNotEmpty()) throw ApiException.badRequest("UNKNOWN_PERMISSION", "Unknown permissions: ${unknown.sorted().joinToString()}")
    }

    private fun role(shopId: Long, roleNo: Long): ShopRole =
        roles.findByShopIdAndRoleNo(shopId, roleNo) ?: throw ApiException.badRequest("UNKNOWN_ROLE", "Role $roleNo does not exist")

    private fun member(shopId: Long, id: Long): Staff = staff.findByIdAndShopId(id, shopId) ?: throw ApiException.notFound("Staff member")

    companion object {
        const val CUSTOM_ROLE_START = 100L
        private val MOBILE = Regex(Patterns.MOBILE)
    }
}

fun Staff.view() = StaffView(id!!, kind, name, username, roleNo, status, phoneList, device, joinDevice, lastJoinedAt, deliveries, score)
