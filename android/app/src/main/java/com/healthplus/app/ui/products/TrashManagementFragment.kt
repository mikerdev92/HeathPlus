package com.healthplus.app.ui.products

import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.kit.toastResult
import com.healthplus.app.ui.kit.syncStatusView
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.viewModels
import com.healthplus.app.R
import com.healthplus.app.domain.TrashClass
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.chip
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.setError
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteHeader
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint
import com.healthplus.app.ui.kit.tone

/**
 * Trash management (Trash tab → button next to Filter). No navigation bar. Header: back, "Trash management".
 * Top: how classifications work (no inventory added within the period → hidden; added → shown again).
 * Then each classification: name, period in days, number of products; edit and delete. "Other" cannot be deleted.
 * Then Add classification, and the note on deleting (its products move to "Other") and the 10-character name limit.
 */
@AndroidEntryPoint
class TrashManagementFragment : PageFragment() {
    private val vm: TrashManagementViewModel by viewModels()
    override val withDrawer get() = false
    override val showBottomArea get() = false

    private lateinit var list: LinearLayout
    /** Classification whose edit modal is open: -1 none, 0+ its id, ADDING for a new one. */
    private var editing = -1L

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        editing = savedInstanceState?.getLong(KEY_EDITING, -1L) ?: -1L
        frame.setHeader(ctx.whiteHeader(getString(R.string.trash_management), onMenu = {}, onBack = { nav.back() }).view)
        list = ctx.vertical()
        val page = ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            padDp(12)
            // How it works.
            addView(ctx.horizontal {
                gravity = Gravity.TOP
                background = ctx.roundedDp(tone(0xFFF3F7FF.toInt()), 8, tone(0xFFD6E4FB.toInt()))
                padDp(12)
                addView(ctx.icon(R.drawable.ic_tb_alert_circle, UiColors.Blue, 18), lp(ctx.dp(18), ctx.dp(18)).apply { topMargin = ctx.dp(1) })
                addView(ctx.text(getString(R.string.trash_rule), 13, UiColors.Blue) { setLineSpacing(0f, 1.2f) },
                    lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(8) })
            })
            addView(ctx.vertical {
                background = ctx.roundedDp(UiColors.White, 16)
                addView(list)
                if (com.healthplus.app.data.store.RoleAccess.setTrashClass) addView(ctx.divider())
                if (com.healthplus.app.data.store.RoleAccess.setTrashClass) addView(ctx.horizontal {
                    gravity = Gravity.CENTER
                    padDp(16, 14)
                    background = com.healthplus.app.ui.kit.selectable(ctx)
                    onClick { openEditor(null) }
                    addView(ctx.icon(R.drawable.ic_tb_plus, UiColors.Blue, 18))
                    addView(ctx.text(getString(R.string.trash_add_class), 15, UiColors.Blue, bold = true), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(6) })
                })
            }, lp().apply { topMargin = ctx.dp(12) })
            // Rules for deleting and naming.
            addView(ctx.vertical {
                padDp(4, 12)
                listOf(R.string.trash_note_delete, R.string.trash_note_name).forEach { note ->
                    addView(ctx.horizontal {
                        gravity = Gravity.TOP
                        addView(ctx.text("•", 12, UiColors.Grey) { padDp(0, 0, 6, 0) })
                        addView(ctx.text(getString(note, TrashManagementViewModel.NAME_MAX), 12, UiColors.Grey), lp(0, WRAP, 1f))
                    }, lp().apply { bottomMargin = ctx.dp(4) })
                }
            })
        }
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(ctx.vScroll(page).apply { setBackgroundColor(UiColors.PageGrey) }, lp(MATCH, 0, 1f))
        })
        collect(vm.classes) { render(it) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(KEY_EDITING, editing)
    }

    private var reopened = false

    private fun render(classes: List<TrashClass>) {
        val ctx = requireContext()
        list.removeAllViews()
        classes.forEachIndexed { i, c ->
            if (i > 0) list.addView(ctx.divider())
            list.addView(ctx.horizontal {
                padDp(16, 12, 4, 12)
                addView(ctx.vertical {
                    addView(ctx.horizontal {
                        addView(ctx.text(c.name, 15, UiColors.Title, bold = true, maxLines = 1))
                        if (c.isOther) addView(ctx.chip(getString(R.string.trash_default), UiColors.Grey, UiColors.PageGrey),
                            lp(WRAP, WRAP).apply { leftMargin = ctx.dp(6) })
                    })
                    addView(ctx.text(resources.getQuantityString(R.plurals.trash_period_days, c.days, c.days) + " · " +
                        resources.getQuantityString(R.plurals.products_n, c.productCount, c.productCount), 13, UiColors.Grey),
                        lp().apply { topMargin = ctx.dp(2) })
                }, lp(0, WRAP, 1f))
                if (com.healthplus.app.data.store.RoleAccess.setTrashClass) addView(ctx.iconButton(R.drawable.ic_tb_pencil, UiColors.Title, getString(R.string.edit), sizeDp = 20) { openEditor(c) })
                if (!c.isOther && com.healthplus.app.data.store.RoleAccess.setTrashClass) addView(ctx.iconButton(R.drawable.ic_tb_trash, PriceColor, getString(R.string.delete), sizeDp = 20) { confirmDelete(c) })
            })
        }
        // Reopen an edit modal after rotation.
        if (!reopened && editing != -1L) {
            reopened = true
            if (editing == ADDING) openEditor(null) else classes.firstOrNull { it.id == editing }?.let { openEditor(it) }
        }
    }

    private fun confirmDelete(c: TrashClass) {
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_trash,
            message = getString(R.string.trash_delete_confirm),
            detail = if (c.productCount > 0) resources.getQuantityString(R.plurals.trash_delete_move, c.productCount, c.name, c.productCount) else c.name,
            confirmLabel = getString(R.string.delete),
            cancelLabel = getString(R.string.cancel),
            onConfirm = { vm.delete(c.id) { r -> context?.toastResult(r) } },
        ))
    }

    /** Add / edit modal: Name (at most 10 characters; fixed for "Other") and Period in days. */
    private fun openEditor(c: TrashClass?) {
        val ctx = requireContext()
        editing = c?.id ?: ADDING
        lateinit var ok: TextView
        lateinit var nameBox: LinearLayout
        val nameError = ctx.text("", 12, PriceColor) { visibility = View.GONE; padDp(0, 4, 0, 0) }
        val counter = ctx.text("", 12, UiColors.Grey) { padDp(6, 0, 0, 0) }
        lateinit var daysText: () -> String
        lateinit var nameText: () -> String
        fun check() {
            val days = daysText().trim().toIntOrNull()
            ok.isEnabled = nameText().isNotBlank() && days != null && days in 1..TrashManagementViewModel.DAYS_MAX
            counter.text = "${nameText().length}/${TrashManagementViewModel.NAME_MAX}"
            nameError.visibility = View.GONE
            nameBox.setError(false); nameBox.gravity = Gravity.CENTER_VERTICAL
        }
        val name = ctx.plainField(getString(R.string.trash_name_hint), 15) { check() }
        name.filters = arrayOf(InputFilter.LengthFilter(TrashManagementViewModel.NAME_MAX))
        name.isEnabled = c?.isOther != true
        nameText = { name.text.toString() }
        val days = ctx.plainField("30", 15, InputType.TYPE_CLASS_NUMBER) { check() }
        days.filters = arrayOf(InputFilter.LengthFilter(3))
        daysText = { days.text.toString() }
        nameBox = ctx.inputBox(name, 44) { gravity = Gravity.CENTER_VERTICAL }
        nameBox.addView(counter)
        val body = ctx.vertical {
            padDp(16)
            addView(ctx.text(getString(R.string.trash_name), 13, UiColors.Grey), lp().apply { bottomMargin = ctx.dp(4) })
            addView(nameBox)
            addView(nameError)
            addView(ctx.text(getString(R.string.trash_period), 13, UiColors.Grey), lp().apply { topMargin = ctx.dp(12); bottomMargin = ctx.dp(4) })
            addView(ctx.inputBox(days, 44) {
                gravity = Gravity.CENTER_VERTICAL
            }.apply { addView(ctx.text(getString(R.string.days_unit), 15, UiColors.Grey) { padDp(6, 0, 0, 0) }) })
            addView(ctx.text(getString(R.string.trash_period_hint), 12, UiColors.Grey), lp().apply { topMargin = ctx.dp(6) })
        }
        val (footer, okButton) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.save), onCancel = { closeModals() }) {
            val n = days.text.toString().trim().toIntOrNull() ?: return@footerButtons
            vm.save(c?.id, name.text.toString(), n) { r ->
                if (view == null) return@save
                when {
                    r is ApiResult.Success -> closeModals()
                    r is ApiResult.Failure && r.code == "TRASH_CLASS_NAME_TAKEN" -> {
                        nameError.text = getString(R.string.trash_name_taken)
                        nameError.visibility = View.VISIBLE
                        nameBox.setError(true); nameBox.gravity = Gravity.CENTER_VERTICAL
                    }
                    else -> requireContext().toastResult(r)
                }
            }
        }
        ok = okButton
        val content = ctx.vertical {
            addView(ctx.text(getString(if (c == null) R.string.trash_add_class else R.string.trash_edit_class), 18, UiColors.Title, bold = true) {
                gravity = Gravity.CENTER
                padDp(16, 18, 16, 6)
            })
            addView(body)
            addView(ctx.divider())
            addView(footer)
        }
        showModal(content, dismissOnBackdrop = false) { editing = -1L }
        name.setText(c?.name.orEmpty())
        days.setText(c?.days?.toString().orEmpty())
        check()
    }

    private companion object {
        const val KEY_EDITING = "editing"
        const val ADDING = -2L
    }
}

