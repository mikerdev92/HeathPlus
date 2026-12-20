package com.healthplus.app.ui.employee

import com.healthplus.app.ui.kit.mobileInput
import android.app.Dialog
import android.text.InputFilter
import android.text.InputType
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.data.employee.EmployeeRepository
import com.healthplus.app.domain.Deliverer
import com.healthplus.app.domain.DelivererFilter
import com.healthplus.app.domain.Employee
import com.healthplus.app.domain.EmployeeFilter
import com.healthplus.app.domain.EmployeeRole
import com.healthplus.app.domain.EmployeeStatus
import com.healthplus.app.domain.JoinDevice
import com.healthplus.app.ui.kit.AppFonts
import androidx.appcompat.widget.AppCompatCheckBox
import com.healthplus.app.domain.Permission
import com.healthplus.app.domain.PermissionGroup
import com.healthplus.app.domain.ShopRole
import com.healthplus.app.domain.Validation
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.common.endSheet
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.isPendingChange
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.selectableBorderless
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.messageRes
import com.healthplus.app.ui.kit.loadFailedBox
import com.healthplus.app.ui.kit.offlineStrip
import com.healthplus.app.ui.kit.showOffline
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject
import com.healthplus.app.ui.kit.tone

/** What the shared Reset password / Edit forms need from an employee or a deliverer. */
private data class Person(val id: Long, val name: String, val username: String, val roleId: Long, val phones: List<String>)

private fun Employee.person() = Person(id, name, username, roleId, phones)
private fun Deliverer.person() = Person(id, name, username, roleId, phones)

/** Most phone numbers one employee can have. */
private const val MAX_PHONES = 5

/** Employee management tabs. */
enum class EmployeeTab(@StringRes val label: Int) {
    EMPLOYEES(R.string.emp_tab_employees),
    DELIVERERS(R.string.emp_tab_deliverers),
    ROLES(R.string.emp_tab_roles),
}

/**
 * Sidebar → Employee management: white header (sidebar button, page name), then the nav bar Employee list /
 * Deliverer list / Role set.
 * - Employee list and Deliverer list: a strip with the count and the **Filter** button (right side panel), then one
 *   card per person with **Edit** and **Delete** at the bottom right (Delete asks first).
 *   - Employee: "Name (username)" and the role; Last joined; Join device; the status badge at the top right.
 *   - Deliverer: "Name (username)", role and status badge; Phone (every number), Delivery counts, Feedback score, Join device.
 *   Both lists: Reset password, Edit (modal) and the + Add modal work the same way; the filter panel has search, role,
 *   joining device, "only banned" (Deliverer list also Feedback score).
 * - Role set: a note that employees only reach what their role allows, **Add role** (opens the Add role page),
 *   then one card per role (built-in roles first) with its employee count and the areas it can access.
 * - Employee list cards also have **Reset password** (modal: whose password, Password, Confirm) and Edit opens a modal
 *   (Role select → bottom sheet of all roles; Phone numbers, more added with + in the field).
 * - The round **+** button at the bottom right: Employee list → Add employee modal (User ID, Role, Password, Confirm,
 *   Phone numbers); Deliverer list: the same as Add deliverer.
 * From shops-service, saved for offline viewing.
 */
@AndroidEntryPoint
class EmployeeManagementFragment : MainPageFragment() {
    companion object {
        /** Nav argument: the tab to open on ([EmployeeTab] name). */
        const val ARG_TAB = "tab"
    }

    private val vm: EmployeeManagementViewModel by viewModels()
    override val selectedItem get() = DrawerItem.EMPLOYEES
    private lateinit var tabsBox: LinearLayout
    private lateinit var toolBox: LinearLayout
    private lateinit var toolDivider: View
    private lateinit var content: FrameLayout
    private lateinit var lazy: LazyList
    private lateinit var fab: View
    private var lastKey: Any? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.menu_employees)).view)
        tabsBox = ctx.horizontal { setBackgroundColor(UiColors.White) }
        toolBox = ctx.horizontal {
            setBackgroundColor(UiColors.White)
            gravity = Gravity.CENTER_VERTICAL
            padDp(16, 8, 12, 8)
        }
        toolDivider = ctx.divider()
        lazy = LazyList(ctx, dividers = false)
        lazy.view.clipToPadding = false
        // Room at the bottom so the + button never covers the last card's Edit / Delete.
        lazy.view.setPadding(ctx.dp(12), 0, ctx.dp(12), ctx.dp(88))
        content = ctx.frame { setBackgroundColor(UiColors.PageGrey) }
        frame.setBody(ctx.vertical {
            addView(tabsBox, lp(MATCH, WRAP))
            addView(ctx.divider())
            addView(toolBox, lp(MATCH, WRAP))
            addView(toolDivider)
            addView(ctx.frame {
                addView(content, flp(MATCH, MATCH))
                // Blue round + button, bottom right (Employee list and Deliverer list).
                fab = ctx.frame {
                    background = ctx.pressable(UiColors.Blue, 28)
                    androidx.core.view.ViewCompat.setElevation(this, ctx.dp(6).toFloat())
                    isClickable = true
                    isFocusable = true
                    contentDescription = getString(R.string.mg_role_add_button)
                    onClick {
                        showPersonForm(null, deliverer = vm.state.value.tab == EmployeeTab.DELIVERERS)
                    }
                    addView(ctx.icon(R.drawable.ic_tb_plus, UiColors.OnColor, 28), flp(ctx.dp(28), ctx.dp(28), Gravity.CENTER))
                }
                addView(fab, flp(ctx.dp(56), ctx.dp(56), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, ctx.dp(20), ctx.dp(20)) })
            }, lp(MATCH, 0, 1f))
        })
        frame.hideNavWhileScrolling(lazy.view)
        collect(vm.state) { render(it) }
        if (vm.panelOpen) showFilterPanel()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        lastKey = null
    }

    /** Success: [ok] as a toast; failure: the reason (e.g. a role still in use). */
    private fun toastResult(f: com.healthplus.app.core.ApiResult.Failure?, ok: Int) {
        val ctx = context ?: return
        val msg = when {
            f == null -> getString(ok)
            f.code == "PENDING_CHANGE" -> getString(R.string.change_sent)
            f.code == "ROLE_IN_USE" -> getString(R.string.mg_role_in_use)
            else -> getString(f.messageRes())
        }
        Toast.makeText(ctx, msg, if (f == null) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
    }

    private fun render(s: EmployeeManagementViewModel.State) {
        val ctx = requireContext()
        tabsBox.removeAllViews()
        EmployeeTab.entries.forEach { t ->
            val on = t == s.tab
            tabsBox.addView(ctx.vertical {
                background = selectable(ctx)
                onClick { vm.setTab(t) }
                addView(ctx.text(getString(t.label), 14, if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 2) {
                    gravity = Gravity.CENTER
                    padDp(4, 13)
                }, lp(MATCH, WRAP))
                addView(View(ctx).apply { setBackgroundColor(if (on) UiColors.Blue else 0) }, lp(MATCH, ctx.dp(2)))
            }, lp(0, WRAP, 1f))
        }
        content.removeAllViews()
        // Nothing loaded and nothing saved: the reason and Retry. Saved data while offline: a strip above the list.
        val failure = s.failure
        if (failure != null && s.employees.isEmpty() && s.deliverers.isEmpty() && s.roles.isEmpty()) {
            content.addView(ctx.loadFailedBox(getString(failure.messageRes())) { vm.reload() }, flp(MATCH, WRAP, Gravity.CENTER))
            return
        }
        s.offlineSince?.let { saved ->
            content.addView(ctx.offlineStrip(vm::reload).apply { showOffline(saved) }, flp(MATCH, WRAP, Gravity.TOP))
        }
        content.addView(lazy.view, 0, flp(MATCH, MATCH))
        if (s.tab == EmployeeTab.ROLES) {
            toolBox.visibility = View.GONE
            toolDivider.visibility = View.GONE
            fab.visibility = View.GONE
            val key = s.tab
            val same = key == lastKey
            lastKey = key
            lazy.submit(listOf({ rolesHead() }), s.roles.map { r -> { roleCard(r) } }, emptyList(), same)
            return
        }
        fab.visibility = if (com.healthplus.app.data.store.RoleAccess.addStaff) View.VISIBLE else View.GONE
        toolBox.visibility = View.VISIBLE
        toolDivider.visibility = View.VISIBLE
        val employees = s.tab == EmployeeTab.EMPLOYEES
        val count = if (employees) s.employees.size else s.deliverers.size
        renderTools(
            if (employees) resources.getQuantityString(R.plurals.mg_emp_count, count, count)
            else resources.getQuantityString(R.plurals.mg_dlv_count, count, count),
            if (employees) s.employeeFilter.active else s.delivererFilter.active,
        )
        // Keep the scroll position when the same list is shown again (e.g. after a delete).
        val key = listOf(s.tab, s.employeeFilter, s.delivererFilter)
        val same = key == lastKey
        lastKey = key
        val items: List<() -> View> =
            if (employees) s.employees.map { e -> { employeeCard(e, s.roles) } } else s.deliverers.map { d -> { delivererCard(d, s.roles) } }
        val tail = if (count == 0) listOf<() -> View>({
            ctx.text(getString(if (employees) R.string.mg_emp_empty else R.string.mg_dlv_empty), 14, UiColors.Grey) {
                gravity = Gravity.CENTER; padDp(0, 40)
            }
        }) else emptyList()
        lazy.submit(emptyList(), items, tail, same)
    }

    /** The count on the left, the Filter button on the right (blue, with a dot, while a filter is in use). */
    private fun renderTools(countText: String, filtered: Boolean) {
        val ctx = requireContext()
        toolBox.removeAllViews()
        toolBox.addView(ctx.text(countText, 14, UiColors.Grey, maxLines = 1), lp(0, WRAP, 1f))
        val fg = if (filtered) UiColors.Blue else UiColors.Title
        toolBox.addView(ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(12, 0)
            contentDescription = getString(R.string.filter)
            background = ctx.pressable(if (filtered) UiColors.SoftBlue else UiColors.White, 8, if (filtered) UiColors.Blue else UiColors.Border)
            onClick { showFilterPanel() }
            addView(ctx.icon(R.drawable.ic_tb_filter, fg, 18), lp(ctx.dp(18), ctx.dp(18)))
            addView(ctx.text(getString(R.string.filter), 14, fg, bold = true, maxLines = 1), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(4) })
            if (filtered) addView(View(ctx).apply { background = circle(UiColors.Price) },
                lp(ctx.dp(7), ctx.dp(7)).apply { leftMargin = ctx.dp(4) })
        }, lp(WRAP, ctx.dp(36)).apply { leftMargin = ctx.dp(8) })
    }

    /** White card with the person's lines, then Edit / Delete at the bottom right. */
    private fun card(body: LinearLayout.() -> Unit, onEdit: () -> Unit, onDelete: () -> Unit, onReset: (() -> Unit)? = null,
                     banned: Boolean = false, onBan: (() -> Unit)? = null): View {
        val ctx = requireContext()
        return ctx.frame { padDp(0, 10, 0, 0) }.apply {
            addView(ctx.vertical {
                background = ctx.roundedDp(UiColors.White, 14)
                padDp(14, 12, 14, 6)
                body()
                addView(ctx.horizontal {
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    // Only what the staff member's role allows (an owner sees all).
                    // Staff approval status: Ban / Allow again.
                    if (onBan != null && com.healthplus.app.data.store.RoleAccess.approveStaff) addView(textButton(
                        if (banned) R.string.mg_emp_allow else R.string.mg_emp_ban, if (banned) UiColors.Green else UiColors.Amber, onBan),
                        lp(WRAP, WRAP).apply { rightMargin = ctx.dp(4) })
                    if (onReset != null && com.healthplus.app.data.store.RoleAccess.staffPasswords) addView(textButton(R.string.mg_emp_reset_password, UiColors.Title, onReset),
                        lp(WRAP, WRAP).apply { rightMargin = ctx.dp(4) })
                    if (com.healthplus.app.data.store.RoleAccess.editStaff) {
                        addView(textButton(R.string.mg_emp_edit, UiColors.Blue, onEdit))
                        addView(textButton(R.string.mg_emp_delete, UiColors.Price, onDelete), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(4) })
                    }
                }, lp().apply { topMargin = ctx.dp(4) })
            }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    /** Ban (the member can no longer open the shop) or allow again; asks first. */
    private fun confirmBan(id: Long, name: String, banned: Boolean) {
        track(requireContext().confirmPopup(
            icon = if (banned) R.drawable.ic_tb_shield_check else R.drawable.ic_tb_alert_circle,
            message = getString(if (banned) R.string.mg_emp_allow_confirm else R.string.mg_emp_ban_confirm, name),
            detail = getString(if (banned) R.string.mg_emp_allow_detail else R.string.mg_emp_ban_detail),
            confirmLabel = getString(if (banned) R.string.mg_emp_allow else R.string.mg_emp_ban),
            cancelLabel = getString(R.string.cancel),
            accent = if (banned) UiColors.Blue else UiColors.Price,
            onConfirm = { vm.setBanned(id, !banned) { f -> toastResult(f, if (banned) R.string.mg_emp_allowed else R.string.mg_emp_banned) } },
        ))
    }

    private fun textButton(@StringRes label: Int, color: Int, onTap: () -> Unit): View {
        val ctx = requireContext()
        return ctx.text(getString(label), 14, color, bold = true, maxLines = 1) {
            gravity = Gravity.CENTER
            minHeight = ctx.dp(36)
            padDp(10, 6)
            background = selectableBorderless(ctx)
            onClick(onTap)
        }
    }

    /** Grey label on the left, the value on the right. */
    private fun line(@StringRes label: Int, value: CharSequence, color: Int = UiColors.Title, bold: Boolean = false): View {
        val ctx = requireContext()
        return ctx.horizontal {
            padDp(0, 3)
            addView(ctx.text(getString(label), 13, UiColors.Grey, maxLines = 1), lp(0, WRAP, 1f))
            addView(ctx.text(value, 13, color, bold = bold, maxLines = 1))
        }
    }

    /** A role's name as shown: the built-in label or the name the shop gave it. */
    private fun ShopRole.displayName(): String = builtIn?.let { getString(it.label()) } ?: name

    private fun roleName(id: Long, roles: List<ShopRole>): String =
        roles.firstOrNull { it.id == id }?.displayName() ?: EmployeeRole.byId(id)?.let { getString(it.label()) } ?: getString(R.string.mg_emp_no_role)

    /** "Name (username)", the role, and the status badge at the top right. */
    private fun personHead(name: String, username: String, role: String, status: EmployeeStatus, pending: Boolean = false): View {
        val ctx = requireContext()
        val (fg, bg) = when (status) {
            EmployeeStatus.ACTIVE -> tone(0xFF1E8E3E.toInt()) to tone(0xFFE6F4EA.toInt())
            EmployeeStatus.INACTIVE -> UiColors.Grey to UiColors.PageGrey
            EmployeeStatus.DISABLED -> UiColors.Price to tone(0xFFFDECEC.toInt())
        }
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.text(getString(R.string.mg_emp_name_username, name, username), 15, UiColors.Title, bold = true,
                maxLines = 1), lp(0, WRAP, 1f))
            if (pending) addView(ctx.text(getString(R.string.change_pending), 11, UiColors.Amber, bold = true, maxLines = 1) {
                background = ctx.roundedDp(tone(0xFFFFF4E5.toInt()), 4)
                padDp(6, 2)
            }, lp(WRAP, WRAP).apply { leftMargin = ctx.dp(6) })
            addView(ctx.text(role, 12, UiColors.Blue, bold = true, maxLines = 1) {
                background = ctx.roundedDp(UiColors.SoftBlue, 4)
                padDp(6, 2)
            }, lp(WRAP, WRAP).apply { leftMargin = ctx.dp(6) })
            addView(ctx.text(getString(status.label()), 12, fg, bold = true, maxLines = 1) {
                background = ctx.roundedDp(bg, 4)
                padDp(6, 2)
            }, lp(WRAP, WRAP).apply { leftMargin = ctx.dp(6) })
        }
    }

    private fun employeeCard(e: Employee, roles: List<ShopRole>): View {
        val ctx = requireContext()
        return card({
            addView(personHead(e.name, e.username, roleName(e.roleId, roles), e.status, e.pending))
            addView(ctx.divider(verticalMarginDp = 8))
            addView(line(R.string.mg_emp_last_joined, e.lastJoinedAt))
            addView(line(R.string.mg_emp_device, e.joinDevice?.let { getString(it.label()) } ?: e.device))
            if (e.joinDevice != null) addView(ctx.text(e.device, 12, UiColors.Grey, maxLines = 1) { gravity = Gravity.END }, lp(MATCH, WRAP))
        }, banned = e.status == EmployeeStatus.DISABLED, onBan = { confirmBan(e.id, e.name, e.status == EmployeeStatus.DISABLED) },
            onEdit = { showPersonForm(e.person(), deliverer = false) }, onReset = { showResetPassword(e.person(), deliverer = false) }, onDelete = {
            confirmDelete(getString(R.string.mg_emp_delete_confirm, e.name)) {
                vm.deleteEmployee(e.id) { f -> toastResult(f, R.string.mg_emp_deleted) }
            }
        })
    }

    private fun delivererCard(d: Deliverer, roles: List<ShopRole>): View {
        val ctx = requireContext()
        return card({
            addView(personHead(d.name, d.username, roleName(d.roleId, roles), d.status, d.pending))
            addView(ctx.divider(verticalMarginDp = 8))
            // Every number, one per line.
            d.phones.forEachIndexed { i, ph ->
                if (i == 0) addView(line(R.string.mg_dlv_phone, ph))
                else addView(ctx.text(ph, 13, UiColors.Title, maxLines = 1) { gravity = Gravity.END; padDp(0, 0, 0, 3) }, lp(MATCH, WRAP))
            }
            addView(line(R.string.mg_dlv_deliveries, String.format(Locale.US, "%,d", d.deliveries)))
            addView(ctx.horizontal {
                padDp(0, 3)
                addView(ctx.text(getString(R.string.mg_dlv_score), 13, UiColors.Grey, maxLines = 1), lp(0, WRAP, 1f))
                addView(ctx.icon(R.drawable.ic_tb_star_filled, UiColors.Amber, 14), lp(ctx.dp(14), ctx.dp(14)))
                addView(ctx.text(String.format(Locale.US, "%.1f", d.score), 13, UiColors.Title, bold = true, maxLines = 1),
                    lp(WRAP, WRAP).apply { leftMargin = ctx.dp(4) })
            })
            addView(line(R.string.mg_emp_device, d.joinDevice?.let { getString(it.label()) } ?: EmployeeRepository.NEVER))
        }, banned = d.status == EmployeeStatus.DISABLED, onBan = { confirmBan(d.id, d.name, d.status == EmployeeStatus.DISABLED) },
            onEdit = { showPersonForm(d.person(), deliverer = true) }, onReset = { showResetPassword(d.person(), deliverer = true) }, onDelete = {
            confirmDelete(getString(R.string.mg_dlv_delete_confirm, d.name)) {
                vm.deleteDeliverer(d.id) { f -> toastResult(f, R.string.mg_dlv_deleted) }
            }
        })
    }

    /** Role set top: the access note, then Add role at the right. */
    private fun rolesHead(): View {
        val ctx = requireContext()
        return ctx.vertical {
            padDp(0, 12, 0, 0)
            addView(ctx.horizontal {
                background = ctx.roundedDp(UiColors.SoftBlue, 10)
                padDp(12, 12)
                addView(ctx.icon(R.drawable.ic_tb_shield_check, UiColors.Blue, 22), lp(ctx.dp(22), ctx.dp(22)))
                addView(ctx.vertical {
                    addView(ctx.text(getString(R.string.mg_role_access_title), 14, UiColors.Title, bold = true))
                    addView(ctx.text(getString(R.string.mg_role_access_note), 13, UiColors.Grey), lp().apply { topMargin = ctx.dp(2) })
                }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(10) })
            })
            if (com.healthplus.app.data.store.RoleAccess.manageRoles) addView(ctx.horizontal {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = ctx.dp(40)
                    padDp(8, 0)
                    background = selectableBorderless(ctx)
                    onClick { nav.openAddRole() }
                    addView(ctx.icon(R.drawable.ic_tb_plus, UiColors.Blue, 18), lp(ctx.dp(18), ctx.dp(18)))
                    addView(ctx.text(getString(R.string.mg_role_add), 14, UiColors.Blue, bold = true, maxLines = 1),
                        lp(WRAP, WRAP).apply { leftMargin = ctx.dp(4) })
                })
            }, lp().apply { topMargin = ctx.dp(2) })
        }
    }

    /** One role: name (with Default for built-in roles) and its employee count; then the areas it can access. */
    private fun roleCard(r: ShopRole): View {
        val ctx = requireContext()
        val areas = PermissionGroup.entries.filter { g -> Permission.of(g).any { it in r.permissions } }
        val all = r.permissions.size == Permission.entries.size
        return ctx.frame { padDp(0, 0, 0, 10) }.apply {
            addView(ctx.vertical {
                background = ctx.roundedDp(UiColors.White, 14)
                padDp(14, 12, 14, 4)
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ctx.text(r.builtIn?.let { getString(it.label()) } ?: r.name, 15, UiColors.Title, bold = true, maxLines = 1),
                        lp(0, WRAP, 1f))
                    if (r.builtIn != null) addView(ctx.text(getString(R.string.mg_role_builtin), 12, UiColors.Grey, bold = true, maxLines = 1) {
                        background = ctx.roundedDp(UiColors.PageGrey, 4)
                        padDp(6, 2)
                    }, lp(WRAP, WRAP).apply { leftMargin = ctx.dp(6) })
                })
                addView(ctx.text(resources.getQuantityString(R.plurals.mg_role_employees, r.employees, r.employees), 13, UiColors.Grey,
                    maxLines = 1), lp().apply { topMargin = ctx.dp(2) })
                addView(ctx.divider(verticalMarginDp = 8))
                addView(ctx.horizontal {
                    addView(ctx.text(getString(R.string.mg_role_permissions), 13, UiColors.Grey, maxLines = 1), lp(0, WRAP, 1f))
                    addView(ctx.text(if (all) getString(R.string.mg_role_access_all)
                        else resources.getQuantityString(R.plurals.mg_role_areas, areas.size, areas.size), 13, UiColors.Blue, bold = true, maxLines = 1))
                })
                if (!all && areas.isNotEmpty()) addView(ctx.text(areas.joinToString(" · ") { getString(it.label()) }, 13, UiColors.Title,
                    maxLines = 3), lp().apply { topMargin = ctx.dp(4) })
                // Delete at the bottom right (asks first).
                if (com.healthplus.app.data.store.RoleAccess.manageRoles) addView(ctx.horizontal {
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    addView(textButton(R.string.mg_emp_delete, UiColors.Price) {
                        val roleName = r.builtIn?.let { getString(it.label()) } ?: r.name
                        track(ctx.confirmPopup(
                            icon = R.drawable.ic_tb_trash,
                            message = getString(R.string.mg_role_delete_confirm, roleName),
                            detail = if (r.employees > 0) resources.getQuantityString(R.plurals.mg_role_delete_in_use, r.employees, r.employees)
                                else getString(R.string.mg_emp_delete_detail),
                            confirmLabel = getString(R.string.delete),
                            cancelLabel = getString(R.string.cancel),
                            onConfirm = {
                                vm.deleteRole(r.id) { f -> toastResult(f, R.string.mg_role_deleted) }
                            },
                        ))
                    })
                }, lp().apply { topMargin = ctx.dp(4) })
            }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    /**
     * Reset password modal: whose password is being changed at the top, then Password and Confirm.
     * At least [Validation.PASSWORD_MIN] characters, and both must match.
     */
    private fun showResetPassword(e: Person, deliverer: Boolean) {
        val ctx = requireContext()
        val pass = passwordField(R.string.mg_emp_password_hint)
        val confirm = passwordField(R.string.mg_emp_confirm_hint)
        formModal(getString(R.string.mg_emp_reset_password), getString(R.string.mg_emp_reset_for, e.name, e.username),
            getString(R.string.save), fields = {
                addView(field(R.string.mg_emp_password, ctx.inputBox(pass, 44)))
                addView(field(R.string.mg_emp_confirm, ctx.inputBox(confirm, 44)))
            }) { showError ->
            val error = passwordError(pass.text.toString(), confirm.text.toString())
            if (error != null) { showError(error); return@formModal }
            vm.resetPassword(deliverer, e.id, pass.text.toString()) { f ->
                if (view == null) return@resetPassword
                if (f != null) { showError(getString(f.messageRes())); return@resetPassword }
                closeForm()
                Toast.makeText(ctx, getString(R.string.mg_emp_password_reset, e.name), Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * [e] null: Add employee / Add deliverer modal (+ button) — User ID, Role, Password, Confirm, Phone numbers.
     * Otherwise the Edit modal — Role, then Phone numbers. More numbers are added with the + in the first field.
     */
    private fun showPersonForm(e: Person?, deliverer: Boolean) {
        val ctx = requireContext()
        val adding = e == null
        var roleId: Long? = e?.roleId
        val roleValue = ctx.text("", 15, UiColors.Title, maxLines = 1)
        fun refreshRole() {
            roleValue.text = roleId?.let { roleName(it, vm.state.value.roles) } ?: getString(R.string.mg_emp_select_role)
            roleValue.setTextColor(if (roleId == null) UiColors.Grey else UiColors.Title)
        }
        refreshRole()
        val userId = ctx.plainField(getString(R.string.mg_emp_user_id_hint), 15).apply { filters = arrayOf(InputFilter.LengthFilter(32)) }
        val pass = passwordField(R.string.mg_emp_password_hint)
        val confirm = passwordField(R.string.mg_emp_confirm_hint)
        val phones = phoneList(e?.phones.orEmpty())
        val role = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ctx.dp(44)
            padDp(12, 0)
            background = ctx.pressable(UiColors.White, 12, UiColors.Border)
            onClick { view?.hideKeyboard(); roleSheet(roleId) { roleId = it; refreshRole() } }
            addView(roleValue, lp(0, WRAP, 1f))
            addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18), lp(ctx.dp(18), ctx.dp(18)))
        }
        val title = getString(when {
            deliverer && adding -> R.string.mg_dlv_add_title
            deliverer -> R.string.mg_dlv_edit_title
            adding -> R.string.mg_emp_add_title
            else -> R.string.mg_emp_edit_title
        })
        val subtitle = e?.let { getString(R.string.mg_emp_name_username, it.name, it.username) }
        formModal(title, subtitle, getString(if (adding) R.string.mg_role_add_button else R.string.save), fields = {
            if (adding) addView(field(R.string.mg_emp_user_id, ctx.inputBox(userId, 44)))
            addView(field(R.string.mg_emp_role, role))
            if (adding) {
                addView(field(R.string.mg_emp_password, ctx.inputBox(pass, 44)))
                addView(field(R.string.mg_emp_confirm, ctx.inputBox(confirm, 44)))
            }
            addView(field(R.string.mg_emp_phone, phones.view))
        }) { showError ->
            val id = userId.text.toString().trim()
            val numbers = phones.values()
            val error = when {
                adding && id.isEmpty() -> getString(R.string.mg_emp_user_id_empty)
                adding && !Validation.NET_ID.matches(id) -> getString(R.string.mg_emp_user_id_format)
                roleId == null -> getString(R.string.mg_emp_role_empty)
                adding -> passwordError(pass.text.toString(), confirm.text.toString())
                else -> null
            } ?: when {
                numbers.isEmpty() -> getString(R.string.mg_emp_phone_empty)
                numbers.any { !Validation.MOBILE.matches(it) } -> getString(R.string.mg_emp_phone_format)
                else -> null
            }
            if (error != null) { showError(error); return@formModal }
            val r = roleId ?: return@formModal
            if (e != null) {
                vm.updatePerson(deliverer, e.id, r, numbers) { f ->
                    if (view == null) return@updatePerson
                    if (f != null) { showError(getString(f.messageRes())); return@updatePerson }
                    closeForm()
                    Toast.makeText(ctx, if (deliverer) R.string.mg_dlv_saved else R.string.mg_emp_saved, Toast.LENGTH_SHORT).show()
                }
            } else vm.addPerson(deliverer, id, r, numbers, pass.text.toString()) { f ->
                if (view == null) return@addPerson
                if (f?.code == "USERNAME_TAKEN") { showError(getString(R.string.mg_emp_user_id_taken)); return@addPerson }
                if (f != null) { showError(getString(f.messageRes())); return@addPerson }
                closeForm()
                Toast.makeText(ctx, if (deliverer) R.string.mg_dlv_added else R.string.mg_emp_added, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun passwordError(pass: String, confirm: String): String? = when {
        pass.isEmpty() -> getString(R.string.mg_emp_password_empty)
        pass.length < Validation.PASSWORD_MIN -> getString(R.string.mg_emp_password_short, Validation.PASSWORD_MIN)
        pass != confirm -> getString(R.string.mg_emp_password_mismatch)
        else -> null
    }

    private fun passwordField(@StringRes hint: Int): EditText = requireContext().plainField(getString(hint), 15).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        // A password input type switches to monospace: keep Poppins.
        typeface = AppFonts.regular(context)
        filters = arrayOf(InputFilter.LengthFilter(32))
    }

    /** Grey label above [body]. */
    private fun field(@StringRes label: Int, body: View): View {
        val ctx = requireContext()
        return ctx.vertical {
            padDp(0, 6)
            addView(ctx.text(getString(label), 13, UiColors.Grey) { padDp(0, 0, 0, 6) })
            addView(body, lp(MATCH, WRAP))
        }
    }

    /** Phone number fields: the first has a + at its right that adds another field (up to [MAX_PHONES]); added ones have ×. */
    private inner class PhoneList(initial: List<String>) {
        private val ctx = requireContext()
        private val fields = mutableListOf<EditText>()
        val view: LinearLayout = ctx.vertical()

        init {
            (initial.ifEmpty { listOf("") }).forEach { add(it) }
        }

        fun values(): List<String> = fields.map { it.text.toString().filter { c -> c.isDigit() } }.filter { it.isNotEmpty() }.distinct()

        private fun add(value: String) {
            val first = fields.isEmpty()
            val f = ctx.plainField(getString(R.string.mg_emp_phone_hint), 15).apply {
                inputType = InputType.TYPE_CLASS_PHONE
                filters = arrayOf(InputFilter.LengthFilter(11))
                setText(value)
            }.mobileInput()
            fields += f
            lateinit var row: View
            row = ctx.inputBox(f, 44) { gravity = Gravity.CENTER_VERTICAL; padDp(10, 0, 2, 0) }
            (row as LinearLayout).addView(if (first) ctx.iconButton(R.drawable.ic_tb_plus, UiColors.Blue, getString(R.string.mg_emp_phone_add), 20) {
                    if (fields.size >= MAX_PHONES) {
                        Toast.makeText(ctx, getString(R.string.mg_emp_phone_max, MAX_PHONES), Toast.LENGTH_SHORT).show()
                    } else { add(""); fields.last().requestFocus() }
                } else ctx.iconButton(R.drawable.ic_tb_x, UiColors.Grey, getString(R.string.mg_emp_phone_remove), 18) {
                    fields -= f
                    view.removeView(row)
                }, lp(ctx.dp(40), ctx.dp(40)))
            view.addView(row, lp().apply { if (!first) topMargin = ctx.dp(8) })
        }
    }

    private fun phoneList(initial: List<String>) = PhoneList(initial)

    /** Bottom sheet with every role: name (Default for built-in), employees, what it can access; the chosen one has a check. */
    private fun roleSheet(selected: Long?, onPick: (Long) -> Unit) {
        val ctx = requireContext()
        lateinit var sheet: Dialog
        val roles = vm.state.value.roles
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(getString(R.string.mg_emp_role), 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            roles.forEach { r ->
                addView(ctx.divider())
                val on = r.id == selected
                val areas = PermissionGroup.entries.filter { g -> Permission.of(g).any { it in r.permissions } }
                val all = r.permissions.size == Permission.entries.size
                addView(ctx.horizontal {
                    padDp(16, 12)
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    onClick { onPick(r.id); sheet.dismiss() }
                    addView(ctx.vertical {
                        addView(ctx.horizontal {
                            gravity = Gravity.CENTER_VERTICAL
                            addView(ctx.text(r.displayName(), 15, if (on) UiColors.Blue else UiColors.Title, bold = true, maxLines = 1))
                            if (r.builtIn != null) addView(ctx.text(getString(R.string.mg_role_builtin), 11, UiColors.Grey, bold = true, maxLines = 1) {
                                background = ctx.roundedDp(UiColors.PageGrey, 4)
                                padDp(5, 1)
                            }, lp(WRAP, WRAP).apply { leftMargin = ctx.dp(6) })
                        })
                        addView(ctx.text(resources.getQuantityString(R.plurals.mg_role_employees, r.employees, r.employees) + " · " +
                            (if (all) getString(R.string.mg_role_access_all) else resources.getQuantityString(R.plurals.mg_role_areas, areas.size, areas.size)),
                            13, UiColors.Grey, maxLines = 1), lp().apply { topMargin = ctx.dp(2) })
                        if (!all && areas.isNotEmpty()) addView(ctx.text(areas.joinToString(" · ") { getString(it.label()) }, 12, UiColors.Title,
                            maxLines = 2), lp().apply { topMargin = ctx.dp(2) })
                    }, lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18), lp(ctx.dp(18), ctx.dp(18)).apply { leftMargin = ctx.dp(8) })
                })
            }
            if (roles.isEmpty()) addView(ctx.text(getString(R.string.mg_emp_no_roles), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(16, 24) })
        }
        sheet = track(ctx.bottomSheet(ctx.vScroll(content)))
    }

    /** Modal card: title and ×, an optional line about whom it is for, the fields, an error line, then Cancel / [okLabel]. */
    private fun formModal(title: String, subtitle: String?, okLabel: String, fields: LinearLayout.() -> Unit, onOk: (showError: (String) -> Unit) -> Unit) {
        val ctx = requireContext()
        val error = ctx.text("", 13, UiColors.Price) { visibility = View.GONE; padDp(0, 6, 0, 0) }
        val showError: (String) -> Unit = { error.text = it; error.visibility = View.VISIBLE }
        val (footer, _) = ctx.footerButtons(getString(R.string.cancel), okLabel, onCancel = { closeForm() }, onOk = {
            view?.hideKeyboard()
            error.visibility = View.GONE
            onOk(showError)
        })
        showModal(ctx.vScroll(ctx.vertical {
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                padDp(16, 4, 4, 4)
                addView(ctx.text(title, 18, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f))
                addView(ctx.iconButton(R.drawable.ic_tb_x, UiColors.Grey, getString(R.string.close)) { closeForm() })
            })
            addView(ctx.divider())
            addView(ctx.vertical {
                padDp(16, 10, 16, 4)
                if (subtitle != null) addView(ctx.text(subtitle, 14, UiColors.Title) {
                    background = ctx.roundedDp(UiColors.SoftBlue, 8)
                    padDp(12, 10)
                }, lp().apply { bottomMargin = ctx.dp(6) })
                fields()
                addView(error)
            })
            addView(footer)
        })) { view?.hideKeyboard() }
    }

    private fun closeForm() {
        view?.hideKeyboard()
        closeModals()
    }


    private fun confirmDelete(message: String, onConfirm: () -> Unit) {
        val ctx = requireContext()
        track(ctx.confirmPopup(
            icon = R.drawable.ic_tb_trash,
            message = message,
            detail = getString(R.string.mg_emp_delete_detail),
            confirmLabel = getString(R.string.delete),
            cancelLabel = getString(R.string.cancel),
            onConfirm = onConfirm,
        ))
    }

    /**
     * Right side panel for the tab shown. Employee list: Staff search (name or username), Staff role, Joining device
     * (Fixed network / Mobile network / Phone browser), "Show only banned employees" checkbox. Deliverer list:
     * Search (name or phone), Feedback score. Selects choose in a bottom sheet; Reset clears, Filter applies.
     */
    private fun showFilterPanel() {
        val ctx = requireContext()
        val tab = vm.state.value.tab
        if (tab == EmployeeTab.ROLES) { vm.panelOpen = false; return }
        vm.panelOpen = true
        val employees = tab == EmployeeTab.EMPLOYEES
        val ef = vm.state.value.employeeFilter
        val df = vm.state.value.delivererFilter
        var role = if (employees) ef.role else df.role
        var device = if (employees) ef.device else df.device
        var bannedOnly = if (employees) ef.bannedOnly else df.bannedOnly
        var minScore = df.minScore
        val roleValue = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val deviceValue = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val bannedBox = AppCompatCheckBox(ctx).apply { isClickable = false; isFocusable = false }
        val scoreValue = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val queryField = ctx.plainField(getString(if (employees) R.string.mg_emp_search_hint else R.string.mg_dlv_search_hint), 14)
            .apply { setText(if (employees) ef.query else df.query) }
        fun refresh() {
            roleValue.text = role?.let { roleName(it, vm.state.value.roles) } ?: getString(R.string.mg_emp_all_roles)
            deviceValue.text = device?.let { getString(it.label()) } ?: getString(R.string.mg_emp_all_devices)
            bannedBox.isChecked = bannedOnly
            scoreValue.text = minScore?.let { getString(R.string.mg_dlv_score_at_least, String.format(Locale.US, "%.1f", it)) }
                ?: getString(R.string.mg_dlv_all_scores)
        }
        fun section(@StringRes title: Int, body: View) = ctx.vertical {
            padDp(16, 10)
            addView(ctx.text(getString(title), 14, UiColors.Title, bold = true))
            addView(body, lp().apply { topMargin = ctx.dp(6) })
        }
        fun searchBox(field: EditText) = ctx.inputBox(field, 44) {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.icon(R.drawable.ic_tb_search, UiColors.Grey, 18), 0, lp(ctx.dp(18), ctx.dp(18)).apply { rightMargin = ctx.dp(8) })
        }
        fun select(value: TextView, onTap: () -> Unit) = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ctx.dp(44)
            padDp(12, 0)
            background = ctx.pressable(UiColors.White, 12, UiColors.Border)
            onClick(onTap)
            addView(value, lp(0, WRAP, 1f))
            addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18), lp(ctx.dp(18), ctx.dp(18)))
        }
        lateinit var dialog: Dialog
        val (footer, _) = ctx.footerButtons(getString(R.string.reset), getString(R.string.filter),
            onCancel = { role = null; device = null; bannedOnly = false; minScore = null; queryField.setText(""); refresh() },
            onOk = {
                val q = queryField.text.toString().trim()
                if (employees) vm.applyEmployeeFilter(EmployeeFilter(q, role, device, bannedOnly))
                else vm.applyDelivererFilter(DelivererFilter(q, role, device, bannedOnly, minScore))
                dialog.dismiss()
            })
        val body = ctx.vertical {
            addView(ctx.horizontal {
                padDp(16, 4, 4, 4)
                addView(ctx.text(getString(R.string.filter), 18, UiColors.Title, bold = true), lp(0, WRAP, 1f))
                addView(ctx.iconButton(R.drawable.ic_tb_x, UiColors.Grey, getString(R.string.close)) { dialog.dismiss() })
            })
            addView(ctx.divider())
            addView(ctx.vScroll(ctx.vertical {
                padDp(0, 6)
                addView(section(if (employees) R.string.mg_emp_staff_search else R.string.mg_dlv_search, searchBox(queryField)))
                addView(section(if (employees) R.string.mg_emp_staff_role else R.string.mg_dlv_role, select(roleValue) {
                    val roles = vm.state.value.roles
                    val options = listOf<Long?>(null) + roles.map { it.id }
                    choiceSheet(getString(R.string.mg_emp_role), options.map { it?.let { r -> roleName(r, roles) } ?: getString(R.string.mg_emp_all_roles) },
                        options.indexOf(role)) { role = options[it]; refresh() }
                }))
                addView(section(R.string.mg_emp_join_device, select(deviceValue) {
                    val options = listOf<JoinDevice?>(null) + JoinDevice.entries
                    choiceSheet(getString(R.string.mg_emp_join_device), options.map { it?.let { d -> getString(d.label()) } ?: getString(R.string.mg_emp_all_devices) },
                        options.indexOf(device)) { device = options[it]; refresh() }
                }))
                if (!employees) addView(section(R.string.mg_dlv_score, select(scoreValue) {
                    val options = listOf<Double?>(null, 4.5, 4.0, 3.5)
                    choiceSheet(getString(R.string.mg_dlv_score), options.map {
                        it?.let { v -> getString(R.string.mg_dlv_score_at_least, String.format(Locale.US, "%.1f", v)) }
                            ?: getString(R.string.mg_dlv_all_scores)
                    }, options.indexOf(minScore)) { minScore = options[it]; refresh() }
                }))
                // Only banned people.
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = ctx.dp(48)
                    padDp(8, 4, 16, 4)
                    background = selectable(ctx)
                    onClick { bannedOnly = !bannedOnly; refresh() }
                    addView(bannedBox)
                    addView(ctx.text(getString(if (employees) R.string.mg_emp_banned_only else R.string.mg_dlv_banned_only), 15, UiColors.Title),
                        lp(0, WRAP, 1f))
                })
            }), lp(MATCH, 0, 1f))
            addView(ctx.divider())
            addView(footer)
        }
        refresh()
        dialog = track(ctx.endSheet(body, widthFraction = 0.85f) { vm.panelOpen = false })
    }

    /** Bottom sheet with a title and one choice per row; the current one is blue with a check. */
    private fun choiceSheet(title: String, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val ctx = requireContext()
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(title, 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            labels.forEachIndexed { i, label ->
                addView(ctx.divider())
                val on = i == selected
                addView(ctx.horizontal {
                    padDp(16, 14)
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    onClick { onPick(i); sheet.dismiss() }
                    addView(ctx.text(label, 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
        }
        sheet = track(ctx.bottomSheet(ctx.vScroll(content)))
    }

    @StringRes
    private fun EmployeeRole.label(): Int = when (this) {
        EmployeeRole.MANAGER -> R.string.mg_emp_role_manager
        EmployeeRole.PHARMACIST -> R.string.mg_emp_role_pharmacist
        EmployeeRole.CASHIER -> R.string.mg_emp_role_cashier
        EmployeeRole.WAREHOUSE -> R.string.mg_emp_role_warehouse
        EmployeeRole.CUSTOMER_SERVICE -> R.string.mg_emp_role_service
        EmployeeRole.DELIVERER -> R.string.mg_emp_role_deliverer
    }

    @StringRes
    private fun JoinDevice.label(): Int = when (this) {
        JoinDevice.FIXED_NETWORK -> R.string.mg_emp_device_fixed
        JoinDevice.MOBILE_NETWORK -> R.string.mg_emp_device_mobile
        JoinDevice.PHONE_BROWSER -> R.string.mg_emp_device_browser
    }

    @StringRes
    private fun EmployeeStatus.label(): Int = when (this) {
        EmployeeStatus.ACTIVE -> R.string.mg_emp_status_active
        EmployeeStatus.INACTIVE -> R.string.mg_emp_status_inactive
        EmployeeStatus.DISABLED -> R.string.mg_emp_status_disabled
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class EmployeeManagementViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: EmployeeRepository,
) : ViewModel() {
    data class State(
        val tab: EmployeeTab,
        val employeeFilter: EmployeeFilter,
        val delivererFilter: DelivererFilter,
        val employees: List<Employee>,
        val deliverers: List<Deliverer>,
        val roles: List<ShopRole>,
        /** Set when a list could not be loaded and nothing was saved. */
        val failure: com.healthplus.app.core.ApiResult.Failure? = null,
        /** When showing saved data (offline): when it was saved. */
        val offlineSince: Long? = null,
    )

    private val tabName: StateFlow<String> = saved.getStateFlow(KEY_TAB, EmployeeTab.EMPLOYEES.name)
    private val employeeFilter = MutableStateFlow(EmployeeFilter(
        saved[KEY_E_QUERY] ?: "",
        saved.get<Long>(KEY_E_ROLE),
        saved.get<String>(KEY_E_DEVICE)?.let { runCatching { JoinDevice.valueOf(it) }.getOrNull() },
        saved[KEY_E_BANNED] ?: false,
    ))
    private val delivererFilter = MutableStateFlow(DelivererFilter(
        saved[KEY_D_QUERY] ?: "",
        saved.get<Long>(KEY_D_ROLE),
        saved.get<String>(KEY_D_DEVICE)?.let { runCatching { JoinDevice.valueOf(it) }.getOrNull() },
        saved[KEY_D_BANNED] ?: false,
        saved.get<Double>(KEY_D_SCORE),
    ))

    private fun tabOf(name: String) = runCatching { EmployeeTab.valueOf(name) }.getOrDefault(EmployeeTab.EMPLOYEES)

    /** The tab and both lists, loaded on a worker thread; the first value has empty lists until they load. */
    private val reloads = MutableStateFlow(0)

    val state: StateFlow<State> = combine(tabName, employeeFilter, delivererFilter, repo.changes, reloads) { t, ef, df, _, _ -> Triple(t, ef, df) }
        .mapLatest { (t, ef, df) ->
            val e = repo.employees(ef)
            val d = repo.deliverers(df)
            val r = repo.roles()
            val loads = listOf(e, d, r)
            State(
                tabOf(t), ef, df, e.data.orEmpty(), d.data.orEmpty(), r.data.orEmpty(),
                failure = loads.firstOrNull { it.data == null }?.failure,
                offlineSince = loads.filter { it.fromCache }.minOfOrNull { it.savedAt },
            )
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly,
            State(tabOf(tabName.value), employeeFilter.value, delivererFilter.value, emptyList(), emptyList(), emptyList()))

    fun setTab(t: EmployeeTab) { saved[KEY_TAB] = t.name }

    fun applyEmployeeFilter(f: EmployeeFilter) {
        saved[KEY_E_QUERY] = f.query
        saved[KEY_E_ROLE] = f.role
        saved[KEY_E_DEVICE] = f.device?.name
        saved[KEY_E_BANNED] = f.bannedOnly
        employeeFilter.value = f
    }

    fun applyDelivererFilter(f: DelivererFilter) {
        saved[KEY_D_QUERY] = f.query
        saved[KEY_D_ROLE] = f.role
        saved[KEY_D_DEVICE] = f.device?.name
        saved[KEY_D_BANNED] = f.bannedOnly
        saved[KEY_D_SCORE] = f.minScore
        delivererFilter.value = f
    }

    fun reload() { reloads.value++ }

    /** Runs a change on the server; [done] gets null on success, else the failure (on the main thread). */
    private fun run(done: (com.healthplus.app.core.ApiResult.Failure?) -> Unit, call: suspend () -> com.healthplus.app.core.ApiResult<*>) {
        viewModelScope.launch {
            when (val r = call()) {
                is com.healthplus.app.core.ApiResult.Failure -> done(r)
                is com.healthplus.app.core.ApiResult.Success -> done(
                    if (r.data.isPendingChange())
                        com.healthplus.app.core.ApiResult.Failure(com.healthplus.app.core.ApiResult.Kind.UNKNOWN, "PENDING_CHANGE")
                    else null,
                )
            }
        }
    }

    fun deleteEmployee(id: Long, done: (com.healthplus.app.core.ApiResult.Failure?) -> Unit) = run(done) { repo.deleteStaff(id) }
    fun setBanned(id: Long, banned: Boolean, done: (com.healthplus.app.core.ApiResult.Failure?) -> Unit) = run(done) { repo.setBanned(id, banned) }
    fun deleteDeliverer(id: Long, done: (com.healthplus.app.core.ApiResult.Failure?) -> Unit) = run(done) { repo.deleteStaff(id) }

    /** Adds an employee or a [deliverer]; a taken user ID comes back as code USERNAME_TAKEN. */
    fun addPerson(deliverer: Boolean, username: String, roleId: Long, phones: List<String>, password: String,
                  done: (com.healthplus.app.core.ApiResult.Failure?) -> Unit) = run(done) {
        if (deliverer) repo.addDeliverer(username, roleId, phones, password) else repo.addEmployee(username, roleId, phones, password)
    }

    @Suppress("UNUSED_PARAMETER")
    fun updatePerson(deliverer: Boolean, id: Long, roleId: Long, phones: List<String>, done: (com.healthplus.app.core.ApiResult.Failure?) -> Unit) =
        run(done) { repo.updateStaff(id, roleId, phones) }

    /** Deliverers and employees share one staff account system: the same reset call. */
    @Suppress("UNUSED_PARAMETER")
    fun resetPassword(deliverer: Boolean, id: Long, password: String, done: (com.healthplus.app.core.ApiResult.Failure?) -> Unit) =
        run(done) { repo.resetPassword(id, password) }

    fun deleteRole(id: Long, done: (com.healthplus.app.core.ApiResult.Failure?) -> Unit) = run(done) { repo.deleteRole(id) }

    /** Filter panel open (kept so it reopens after a rotation). */
    var panelOpen: Boolean
        get() = saved[KEY_PANEL] ?: false
        set(v) { saved[KEY_PANEL] = v }

    private companion object {
        const val KEY_TAB = EmployeeManagementFragment.ARG_TAB
        const val KEY_E_QUERY = "e_query"
        const val KEY_E_ROLE = "e_role"
        const val KEY_E_DEVICE = "e_device"
        const val KEY_E_BANNED = "e_banned"
        const val KEY_D_QUERY = "d_query"
        const val KEY_D_SCORE = "d_score"
        const val KEY_D_ROLE = "d_role"
        const val KEY_D_DEVICE = "d_device"
        const val KEY_D_BANNED = "d_banned"
        const val KEY_PANEL = "filter_panel"
    }
}
