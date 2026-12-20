package com.healthplus.app.data.employee

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.ApiEnvelope
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.safeApiCall
import com.healthplus.app.data.remote.shop.PageDto
import com.healthplus.app.data.remote.shop.PasswordDto
import com.healthplus.app.data.remote.shop.RoleCreateDto
import com.healthplus.app.data.remote.shop.RoleDto
import com.healthplus.app.data.remote.shop.ShopStaffApi
import com.healthplus.app.data.remote.shop.StaffCreateDto
import com.healthplus.app.data.remote.shop.StaffDto
import com.healthplus.app.data.remote.shop.StaffUpdateDto
import com.healthplus.app.data.shop.IsoTime
import com.healthplus.app.domain.Deliverer
import com.healthplus.app.domain.DelivererFilter
import com.healthplus.app.domain.Employee
import com.healthplus.app.domain.EmployeeFilter
import com.healthplus.app.domain.EmployeeRole
import com.healthplus.app.domain.EmployeeStatus
import com.healthplus.app.domain.JoinDevice
import com.healthplus.app.domain.Permission
import com.healthplus.app.domain.ShopRole
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Employee management from shops-service: employees, deliverers and roles. Lists are cached for offline viewing;
 * the server checks duplicates (USERNAME_TAKEN, ROLE_NAME_TAKEN) and roles still in use (ROLE_IN_USE).
 */
@Singleton
class EmployeeRepository @Inject constructor(
    private val api: ShopStaffApi,
    private val cached: CachedCall,
) {
    private val _changes = MutableStateFlow(0)

    /** Bumped after every successful change: lists reload. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    suspend fun employees(f: EmployeeFilter): Loaded<List<Employee>> =
        all("employees.${f.query}.${f.role}.${f.device}.${f.bannedOnly}") { page ->
            api.employees(f.query.trim().ifEmpty { null }, f.role, f.device?.name, f.bannedOnly, page, PAGE)
        }.let { l -> Loaded(l.data?.map { it.toEmployee() }, l.fromCache, l.savedAt, l.failure) }

    suspend fun deliverers(f: DelivererFilter): Loaded<List<Deliverer>> =
        all("deliverers.${f.query}.${f.role}.${f.device}.${f.bannedOnly}.${f.minScore}") { page ->
            api.deliverers(f.query.trim().ifEmpty { null }, f.role, f.device?.name, f.bannedOnly, f.minScore, page, PAGE)
        }.let { l -> Loaded(l.data?.map { it.toDeliverer() }, l.fromCache, l.savedAt, l.failure) }

    suspend fun roles(): Loaded<List<ShopRole>> =
        cached.get("roles", ListSerializer(RoleDto.serializer())) { api.roles() }
            .let { l -> Loaded(l.data?.map { it.toDomain() }, l.fromCache, l.savedAt, l.failure) }

    suspend fun addEmployee(username: String, roleId: Long, phones: List<String>, password: String) =
        change { api.create(StaffCreateDto("EMPLOYEE", username.trim(), roleId, password, phones)) }

    suspend fun addDeliverer(username: String, roleId: Long, phones: List<String>, password: String) =
        change { api.create(StaffCreateDto("DELIVERER", username.trim(), roleId, password, phones)) }

    /** Employees and deliverers are one staff account system: one update / reset / delete for both. */
    suspend fun updateStaff(id: Long, roleId: Long, phones: List<String>) = change { api.update(id, StaffUpdateDto(roleId, phones)) }

    suspend fun resetPassword(id: Long, password: String) = change { api.resetPassword(id, PasswordDto(password)) }

    suspend fun deleteStaff(id: Long) = change { api.delete(id) }

    /** Ban ([banned]) or allow again; a banned member cannot open the shop. */
    suspend fun setBanned(id: Long, banned: Boolean) =
        change { api.setStatus(id, com.healthplus.app.data.remote.shop.StaffStatusDto(if (banned) "DISABLED" else "ACTIVE")) }

    suspend fun addRole(name: String, permissions: Set<Permission>) =
        change { api.addRole(RoleCreateDto(name.trim(), permissions.map { it.name }.toSet())) }

    suspend fun deleteRole(id: Long) = change { api.deleteRole(id) }

    /** Every page of a staff list (the screen shows the whole list; capped at [MAX_PAGES] pages). */
    private suspend fun all(key: String, call: suspend (Int) -> ApiEnvelope<PageDto<StaffDto>>): Loaded<List<StaffDto>> {
        val out = mutableListOf<StaffDto>()
        var page = 1
        while (true) {
            val l = cached.get("$key.$page", PageDto.serializer(StaffDto.serializer())) { call(page) }
            val data = l.data ?: return Loaded(out.takeIf { page > 1 }, l.fromCache, l.savedAt, l.failure)
            out += data.items
            if (out.size >= data.total || data.items.isEmpty() || page >= MAX_PAGES) return Loaded(out, l.fromCache, l.savedAt, l.failure)
            page++
        }
    }

    private suspend fun <T> change(call: suspend () -> ApiEnvelope<T>): ApiResult<Any?> = when (val r = safeApiCall(call)) {
        is ApiResult.Success -> { _changes.value++; ApiResult.Success(r.data) }
        is ApiResult.Failure -> r
    }

    companion object {
        /** Shown for an employee who has never signed in. */
        const val NEVER = "—"
        private const val PAGE = 100
        private const val MAX_PAGES = 10
    }
}

private fun status(s: String) = when (s) {
    "DISABLED", "BANNED" -> EmployeeStatus.DISABLED
    "INACTIVE" -> EmployeeStatus.INACTIVE
    else -> EmployeeStatus.ACTIVE
}

private fun device(s: String?) = s?.let { runCatching { JoinDevice.valueOf(it) }.getOrNull() }

private fun StaffDto.toEmployee() = Employee(
    id = id, name = name, username = username, roleId = roleId,
    lastJoinedAt = lastJoinedAt?.let(IsoTime::localMinute) ?: EmployeeRepository.NEVER,
    device = device ?: EmployeeRepository.NEVER, status = status(status), phones = phones, joinDevice = device(joinDevice),
    pending = review == "PENDING",
)

private fun StaffDto.toDeliverer() = Deliverer(
    id = id, name = name, username = username, roleId = roleId, phones = phones, deliveries = deliveries, score = score,
    status = status(status), joinDevice = device(joinDevice), pending = review == "PENDING",
)

private fun RoleDto.toDomain() = ShopRole(
    id = id, name = name,
    builtIn = builtIn?.let { runCatching { EmployeeRole.valueOf(it) }.getOrNull() },
    permissions = permissions.mapNotNull { p -> runCatching { Permission.valueOf(p) }.getOrNull() }.toSet(),
    employees = employees.toInt(),
)
