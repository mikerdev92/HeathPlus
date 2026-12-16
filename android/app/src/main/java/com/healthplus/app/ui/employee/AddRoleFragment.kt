package com.healthplus.app.ui.employee

import android.os.Bundle
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.data.employee.EmployeeRepository
import com.healthplus.app.domain.Permission
import com.healthplus.app.domain.PermissionGroup
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.blackButton
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onBack
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteHeader
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.messageRes
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import com.healthplus.app.ui.kit.tone

/**
 * Employee management → Role set → Add role. Header with Back (no sidebar, no bottom navigation bar).
 * - Role name at the top.
 * - Then one row per area (Regarding Order … Regarding History). Tapping a row opens it: Select all, then a checkbox
 *   per permission. The row shows how many of its permissions are ticked.
 * - Once at least one permission is ticked, the **Add** button shows at the bottom of the screen.
 * Back with unsaved input asks before discarding. Name, ticks and open rows survive rotation.
 */
@AndroidEntryPoint
class AddRoleFragment : PageFragment() {
    private val vm: AddRoleViewModel by viewModels()
    override val withDrawer get() = false
    override val showBottomArea get() = false
    /** Set when the page is closing on purpose (added or discarded): Back then skips the discard question. */
    private var leaving = false
    private lateinit var groupsBox: LinearLayout
    private lateinit var selectedText: TextView
    private lateinit var error: TextView
    private lateinit var addBar: View

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(ctx.whiteHeader(getString(R.string.mg_role_add), onMenu = {}, onBack = { leave() }).view)
        onBack({ vm.changed() && !leaving }) { leave() }
        // Before the name field: setting its text runs onChange, which hides this.
        error = ctx.text("", 13, UiColors.Price) { visibility = View.GONE; padDp(0, 6, 0, 0) }
        val name = ctx.plainField(getString(R.string.mg_role_name_hint), 16, onChange = { vm.name = it; hideError() }).apply {
            filters = arrayOf(InputFilter.LengthFilter(20))
            setText(vm.name)
        }
        selectedText = ctx.text("", 13, UiColors.Grey, maxLines = 1)
        groupsBox = ctx.vertical { background = ctx.roundedDp(UiColors.White, 14) }
        addBar = ctx.vertical {
            setBackgroundColor(UiColors.White)
            addView(ctx.divider())
            addView(ctx.blackButton(getString(R.string.mg_role_add_button)) { add() },
                lp(MATCH, ctx.dp(48)).apply { setMargins(ctx.dp(16), ctx.dp(10), ctx.dp(16), ctx.dp(12)) })
        }
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(ctx.vScroll(ctx.vertical {
                padDp(12, 12, 12, 16)
                // Role name
                addView(ctx.vertical {
                    background = ctx.roundedDp(UiColors.White, 14)
                    padDp(14, 12)
                    addView(ctx.text(getString(R.string.mg_role_name), 13, UiColors.Grey) { padDp(0, 0, 0, 6) })
                    addView(ctx.inputBox(name, 44))
                    addView(error)
                })
                // Permissions title and how many are ticked.
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    padDp(4, 16, 4, 8)
                    addView(ctx.text(getString(R.string.mg_role_permissions), 15, UiColors.Title, bold = true), lp(0, WRAP, 1f))
                    addView(selectedText)
                })
                addView(groupsBox)
            }), lp(MATCH, 0, 1f))
            addView(addBar)
        })
        render()
    }

    private fun render() {
        val ctx = requireContext()
        val picked = vm.selected
        selectedText.text = resources.getQuantityString(R.plurals.mg_role_selected, picked.size, picked.size)
        addBar.visibility = if (picked.isEmpty()) View.GONE else View.VISIBLE
        groupsBox.removeAllViews()
        PermissionGroup.entries.forEachIndexed { i, g ->
            if (i > 0) groupsBox.addView(ctx.divider())
            val perms = Permission.of(g)
            val on = perms.count { it in picked }
            val open = g in vm.expanded
            // Area row: name, "x of y" ticked, chevron.
            groupsBox.addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = ctx.dp(52)
                padDp(14, 0, 12, 0)
                background = selectable(ctx)
                onClick { vm.toggleOpen(g); render() }
                addView(ctx.text(getString(g.label()), 15, UiColors.Title, bold = open || on > 0, maxLines = 2), lp(0, WRAP, 1f))
                addView(ctx.text(getString(R.string.mg_role_group_count_fmt, on, perms.size), 13,
                    if (on > 0) UiColors.Blue else UiColors.Grey, bold = on > 0, maxLines = 1), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(8) })
                addView(ctx.icon(if (open) R.drawable.ic_tb_chevron_up else R.drawable.ic_tb_chevron_down, UiColors.Grey, 18),
                    lp(ctx.dp(18), ctx.dp(18)).apply { leftMargin = ctx.dp(6) })
            })
            if (open) groupsBox.addView(ctx.vertical {
                setBackgroundColor(tone(0xFFF8F9FB.toInt()))
                padDp(0, 4)
                addView(checkRow(getString(R.string.mg_role_select_all), on == perms.size, bold = true) { vm.toggleAll(g); render() })
                perms.forEach { p ->
                    addView(checkRow(getString(p.label()), p in picked, indent = true) { vm.toggle(p); render() })
                }
            })
        }
    }

    private fun checkRow(label: String, checked: Boolean, bold: Boolean = false, indent: Boolean = false, onTap: () -> Unit): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ctx.dp(44)
            padDp(if (indent) 26 else 8, 0, 14, 0)
            background = selectable(ctx)
            onClick(onTap)
            addView(AppCompatCheckBox(ctx).apply { isChecked = checked; isClickable = false; isFocusable = false })
            addView(ctx.text(label, 14, UiColors.Title, bold = bold), lp(0, WRAP, 1f))
        }
    }

    private fun showError(text: String) {
        error.text = text
        error.visibility = View.VISIBLE
    }

    private fun hideError() { error.visibility = View.GONE }

    private fun add() {
        view?.hideKeyboard()
        vm.add { result ->
            if (!isAdded) return@add
            when (result) {
                AddRoleViewModel.Result.EMPTY_NAME -> showError(getString(R.string.mg_role_name_empty))
                AddRoleViewModel.Result.NAME_TAKEN -> showError(getString(R.string.mg_role_name_taken))
                AddRoleViewModel.Result.FAILED -> showError(getString(vm.failure?.messageRes() ?: R.string.error_unknown))
                AddRoleViewModel.Result.ADDED -> {
                    Toast.makeText(requireContext(), R.string.mg_role_added, Toast.LENGTH_SHORT).show()
                    exit()
                }
            }
        }
    }

    private fun exit() {
        leaving = true
        nav.back()
    }

    private fun leave() {
        view?.hideKeyboard()
        if (!vm.changed()) { exit(); return }
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_alert_circle,
            message = getString(R.string.order_edit_discard),
            confirmLabel = getString(R.string.order_edit_discard_ok),
            cancelLabel = getString(R.string.order_edit_keep),
            onConfirm = { exit() },
        ))
    }
}

@HiltViewModel
class AddRoleViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: EmployeeRepository,
) : ViewModel() {
    enum class Result { EMPTY_NAME, NAME_TAKEN, ADDED, FAILED }

    var name: String
        get() = saved[KEY_NAME] ?: ""
        set(v) { saved[KEY_NAME] = v }

    /** Ticked permissions. */
    val selected: Set<Permission>
        get() = names(KEY_SELECTED).mapNotNull { runCatching { Permission.valueOf(it) }.getOrNull() }.toSet()

    /** Areas opened to show their checkboxes. */
    val expanded: Set<PermissionGroup>
        get() = names(KEY_OPEN).mapNotNull { runCatching { PermissionGroup.valueOf(it) }.getOrNull() }.toSet()

    private var busy = false

    /** Why the last add failed (network, server…), for [Result.FAILED]. */
    var failure: com.healthplus.app.core.ApiResult.Failure? = null
        private set

    private fun names(key: String): List<String> = saved.get<ArrayList<String>>(key) ?: arrayListOf()

    private fun setSelected(s: Set<Permission>) { saved[KEY_SELECTED] = ArrayList(s.map { it.name }) }

    fun changed(): Boolean = name.isNotBlank() || selected.isNotEmpty()

    fun toggleOpen(g: PermissionGroup) {
        val now = expanded
        saved[KEY_OPEN] = ArrayList((if (g in now) now - g else now + g).map { it.name })
    }

    fun toggle(p: Permission) {
        val now = selected
        setSelected(if (p in now) now - p else now + p)
    }

    /** Ticks every permission of [g], or clears them all when all are already ticked. */
    fun toggleAll(g: PermissionGroup) {
        val now = selected
        val all = Permission.of(g)
        setSelected(if (now.containsAll(all)) now - all.toSet() else now + all)
    }

    /** Checks the name, then adds the role on a worker thread; [done] runs on the main thread. */
    fun add(done: (Result) -> Unit) {
        val n = name.trim()
        if (n.isEmpty()) { done(Result.EMPTY_NAME); return }
        if (busy) return
        busy = true
        val perms = selected
        viewModelScope.launch {
            val r = repo.addRole(n, perms)
            val result = when {
                r is com.healthplus.app.core.ApiResult.Success -> Result.ADDED
                (r as com.healthplus.app.core.ApiResult.Failure).code == "ROLE_NAME_TAKEN" -> Result.NAME_TAKEN
                else -> { failure = r; Result.FAILED }
            }
            busy = false
            done(result)
        }
    }

    private companion object {
        const val KEY_NAME = "name"
        const val KEY_SELECTED = "selected"
        const val KEY_OPEN = "open"
    }
}
