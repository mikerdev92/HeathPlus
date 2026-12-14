package com.healthplus.app.data.employee

import com.healthplus.app.domain.Deliverer
import com.healthplus.app.domain.DelivererFilter
import com.healthplus.app.domain.Employee
import com.healthplus.app.domain.EmployeeFilter
import com.healthplus.app.domain.EmployeeRole
import com.healthplus.app.domain.EmployeeStatus
import com.healthplus.app.domain.JoinDevice
import com.healthplus.app.domain.Permission
import com.healthplus.app.domain.PermissionGroup
import com.healthplus.app.domain.ShopRole
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Employee management: in-memory example employees and deliverers (works offline) until the staff API exists. */
@Singleton
class EmployeeRepository @Inject constructor() {
    private val employees: MutableList<Employee> = buildEmployees().toMutableList()
    private val deliverers: MutableList<Deliverer> = buildDeliverers().toMutableList()
    /** Roles the shop added (Role set → Add role), after the built-in ones. */
    private val customRoles = mutableListOf<ShopRole>()
    private var nextRoleId = 100L
    /** Built-in roles the shop deleted from Role set. */
    private val deletedBuiltIn = mutableSetOf<EmployeeRole>()
    private val _changes = MutableStateFlow(0)
    /** Bumped when an employee, deliverer or role changes: lists reload. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /** Employees matching [f], the latest sign-in first. Call off the main thread. */
    fun employees(f: EmployeeFilter): List<Employee> = synchronized(this) {
        val q = f.query.trim()
        employees.filter {
            (q.isEmpty() || it.name.contains(q, true) || it.username.contains(q, true)) &&
                (f.role == null || it.roleId == f.role) && (f.device == null || it.joinDevice == f.device) &&
                (!f.bannedOnly || it.status == EmployeeStatus.DISABLED)
        }.sortedByDescending { it.lastJoinedAt }
    }

    /** Deliverers matching [f], the most deliveries first. Call off the main thread. */
    fun deliverers(f: DelivererFilter): List<Deliverer> = synchronized(this) {
        val q = f.query.trim()
        val digits = q.filter { it.isDigit() }
        deliverers.filter {
            (q.isEmpty() || it.name.contains(q, true) || it.username.contains(q, true) ||
                (digits.isNotEmpty() && it.phones.any { p -> p.contains(digits) })) &&
                (f.role == null || it.roleId == f.role) && (f.device == null || it.joinDevice == f.device) &&
                (!f.bannedOnly || it.status == EmployeeStatus.DISABLED) &&
                (f.minScore == null || it.score >= f.minScore)
        }.sortedByDescending { it.deliveries }
    }

    /** Built-in roles (with their default access), then the roles the shop added. Call off the main thread. */
    fun roles(): List<ShopRole> = synchronized(this) {
        EmployeeRole.entries.mapNotNull { r ->
            if (r in deletedBuiltIn) null
            else ShopRole(r.id, "", r, DEFAULT_ACCESS.getValue(r), people(r.id))
        } + customRoles.map { c -> c.copy(employees = people(c.id)) }
    }

    /** Employees and deliverers with this role. */
    private fun people(roleId: Long): Int = employees.count { it.roleId == roleId } + deliverers.count { it.roleId == roleId }

    /** True when a role the shop added already has this name (case ignored). */
    fun roleNameTaken(name: String): Boolean = synchronized(this) { customRoles.any { it.name.equals(name.trim(), true) } }

    /** Adds a role named [name] with [permissions]. */
    fun addRole(name: String, permissions: Set<Permission>) = synchronized(this) {
        customRoles += ShopRole(nextRoleId++, name.trim(), null, permissions, 0)
        _changes.value++
    }

    /** Removes the role with [id] from Role set. */
    fun deleteRole(id: Long) = synchronized(this) {
        val builtIn = EmployeeRole.byId(id)
        if (builtIn != null) deletedBuiltIn += builtIn else customRoles.removeAll { it.id == id }
        _changes.value++
    }

    /** True when an employee or deliverer already uses this user ID (case ignored). */
    fun usernameTaken(username: String): Boolean = synchronized(this) {
        val u = username.trim()
        employees.any { it.username.equals(u, true) } || deliverers.any { it.username.equals(u, true) }
    }

    /** Adds a deliverer who has not signed in yet (name = user ID). The password goes to the staff API once it exists. */
    fun addDeliverer(username: String, roleId: Long, phones: List<String>, @Suppress("UNUSED_PARAMETER") password: String) =
        synchronized(this) {
            val u = username.trim()
            deliverers += Deliverer((deliverers.maxOfOrNull { it.id } ?: 0) + 1, u, u, roleId, phones, 0, 0.0, EmployeeStatus.ACTIVE)
            _changes.value++
        }

    /** Changes a deliverer's role and phone numbers. */
    fun updateDeliverer(id: Long, roleId: Long, phones: List<String>) = synchronized(this) {
        val i = deliverers.indexOfFirst { it.id == id }
        if (i >= 0) {
            deliverers[i] = deliverers[i].copy(roleId = roleId, phones = phones)
            _changes.value++
        }
    }

    /**
     * Adds an employee who has not signed in yet; their name is the user ID until they fill in a profile.
     * The password goes to the staff API once it exists; nothing is kept on the device.
     */
    fun addEmployee(username: String, roleId: Long, phones: List<String>, @Suppress("UNUSED_PARAMETER") password: String) =
        synchronized(this) {
            val u = username.trim()
            employees += Employee((employees.maxOfOrNull { it.id } ?: 0) + 1, u, u, roleId, NEVER, NEVER, EmployeeStatus.ACTIVE, phones)
            _changes.value++
        }

    /** Changes an employee's role and phone numbers. */
    fun updateEmployee(id: Long, roleId: Long, phones: List<String>) = synchronized(this) {
        val i = employees.indexOfFirst { it.id == id }
        if (i >= 0) {
            employees[i] = employees[i].copy(roleId = roleId, phones = phones)
            _changes.value++
        }
    }

    /** Sets a new password for the employee. Sent to the staff API once it exists; nothing is kept on the device. */
    @Suppress("UNUSED_PARAMETER")
    fun resetPassword(id: Long, password: String) = Unit

    fun deleteEmployee(id: Long) = synchronized(this) { if (employees.removeAll { it.id == id }) _changes.value++ }
    fun deleteDeliverer(id: Long) = synchronized(this) { if (deliverers.removeAll { it.id == id }) _changes.value++ }

    companion object {
        /** Last joined / Join device of an employee who has not signed in yet. */
        const val NEVER = "—"

        private fun groups(vararg g: PermissionGroup) = g.flatMap { Permission.of(it) }.toSet()

        /** What each built-in role can do. */
        private val DEFAULT_ACCESS: Map<EmployeeRole, Set<Permission>> = mapOf(
            EmployeeRole.MANAGER to Permission.entries.toSet(),
            EmployeeRole.PHARMACIST to groups(PermissionGroup.PRODUCTS, PermissionGroup.STORAGE, PermissionGroup.SERVICE) +
                setOf(Permission.ORDER_PROGRESS, Permission.ORDER_DETAILS, Permission.ORDER_ACCEPT, Permission.ORDER_PACKING),
            EmployeeRole.CASHIER to groups(PermissionGroup.ORDER) + setOf(Permission.FINANCE_WALLET, Permission.FINANCE_INVOICES,
                Permission.PRODUCT_INQUIRY),
            EmployeeRole.WAREHOUSE to groups(PermissionGroup.STORAGE, PermissionGroup.CONSIGNMENT) +
                setOf(Permission.PRODUCT_INQUIRY, Permission.PRODUCT_INVENTORY, Permission.PRODUCT_INVENTORY_DOWNLOAD, Permission.HISTORY_INVENTORY,
                    Permission.DELIVERY_ORDER_SHIPPING),
            EmployeeRole.CUSTOMER_SERVICE to groups(PermissionGroup.SERVICE) + setOf(Permission.ORDER_PROGRESS, Permission.ORDER_DETAILS,
                Permission.ORDER_HISTORY, Permission.ORDER_CANCEL, Permission.ORDER_RETURNS,
                Permission.HISTORY_REVIEW, Permission.HISTORY_COMMENT, Permission.HISTORY_ORDER_ITEM),
            EmployeeRole.DELIVERER to setOf(Permission.ORDER_PROGRESS, Permission.ORDER_DETAILS, Permission.ORDER_START_DELIVERY,
                Permission.ORDER_COMPLETE, Permission.DELIVERY_ORDER_SHIPPING, Permission.HISTORY_SHIPPING),
        )

        /** Roles given to the example employees after the manager. */
        private val STAFF_ROLES = listOf(EmployeeRole.PHARMACIST, EmployeeRole.CASHIER, EmployeeRole.WAREHOUSE, EmployeeRole.CUSTOMER_SERVICE)

        private val SURNAMES = listOf("Li", "Wang", "Zhang", "Liu", "Chen", "Yang", "Zhao", "Huang", "Zhou", "Wu", "Xu", "Sun", "Ma", "Zhu")
        private val GIVEN = listOf("Na", "Wei", "Min", "Jie", "Yang", "Lei", "Fang", "Qiang", "Hui", "Jing", "Hao", "Li", "Tao", "Xin",
            "Ping", "Lin", "Yun", "Bo")
        private val DEVICES = listOf(
            "Android · Xiaomi 13" to JoinDevice.MOBILE_NETWORK,
            "iPhone 14" to JoinDevice.MOBILE_NETWORK,
            "Windows PC (Web)" to JoinDevice.FIXED_NETWORK,
            "iPhone 13 · Safari" to JoinDevice.PHONE_BROWSER,
            "Android · Huawei P50" to JoinDevice.MOBILE_NETWORK,
            "Mac (Web)" to JoinDevice.FIXED_NETWORK,
            "Android · Chrome" to JoinDevice.PHONE_BROWSER,
        )

        private fun name(i: Int, salt: Int) = "${SURNAMES[(i * 3 + salt) % SURNAMES.size]} ${GIVEN[(i * 7 + salt * 5) % GIVEN.size]}"

        private fun buildEmployees(): List<Employee> {
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
            return (0 until 26).map { i ->
                val k = i * 31 + 7
                val n = name(i, 1)
                val at = Calendar.getInstance().apply {
                    add(Calendar.HOUR_OF_DAY, -(i * i * 3 + k % 5))
                    set(Calendar.MINUTE, k % 60)
                }
                // One manager; the rest spread over the other roles. Long unused accounts are inactive, a few are switched off.
                val role = if (i == 0) EmployeeRole.MANAGER else STAFF_ROLES[k % STAFF_ROLES.size]
                val status = when {
                    k % 9 == 0 -> EmployeeStatus.DISABLED
                    i > 18 -> EmployeeStatus.INACTIVE
                    else -> EmployeeStatus.ACTIVE
                }
                // One or two mobile numbers (199 / 197 + 8 digits).
                val phones = listOf("199%08d".format((k * 7919L % 100_000_000).toInt())) +
                    if (i % 3 == 0) listOf("197%08d".format((k * 104729L % 100_000_000).toInt())) else emptyList()
                Employee((i + 1).toLong(), n, n.lowercase().replace(" ", "") + "%02d".format(1 + k % 90), role.id,
                    fmt.format(at.time), DEVICES[k % DEVICES.size].first, status, phones, DEVICES[k % DEVICES.size].second)
            }
        }

        private fun buildDeliverers(): List<Deliverer> = (0 until 18).map { i ->
            val k = i * 23 + 11
            val n = name(i, 4)
            val phones = listOf("197%08d".format((k * 7907L % 100_000_000).toInt())) +
                if (i % 4 == 1) listOf("199%08d".format((k * 65537L % 100_000_000).toInt())) else emptyList()
            val status = when {
                k % 7 == 0 -> EmployeeStatus.DISABLED
                i > 14 -> EmployeeStatus.INACTIVE
                else -> EmployeeStatus.ACTIVE
            }
            Deliverer((i + 1).toLong(), n, n.lowercase().replace(" ", "") + "%02d".format(1 + k % 90), EmployeeRole.DELIVERER.id,
                phones, 40 + (k * 13) % 560, 3.2 + (k % 19) / 10.0, status,
                if (k % 3 == 0) JoinDevice.PHONE_BROWSER else JoinDevice.MOBILE_NETWORK)
        }
    }
}
