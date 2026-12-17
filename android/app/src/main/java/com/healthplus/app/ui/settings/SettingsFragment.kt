package com.healthplus.app.ui.settings

import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import androidx.fragment.app.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.BuildConfig
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.repository.AuthRepository
import com.healthplus.app.domain.Validation
import com.healthplus.app.ui.components.languageSwitcher
import com.healthplus.app.ui.components.themeSwitcher
import com.healthplus.app.ui.kit.AppFonts
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.hScroll
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.setError
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.store.formDialog
import com.healthplus.app.ui.store.toast
import com.healthplus.app.ui.store.toastFailure
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ChangePasswordViewModel @Inject constructor(private val auth: AuthRepository) : ViewModel() {
    var busy = false
        private set

    fun change(current: String, next: String, confirm: String, done: (ApiResult<Unit>) -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            val r = auth.changePassword(current, next, confirm)
            busy = false
            done(r)
        }
    }
}

/** Settings (from the sidebar): change password; app language, theme (System / Light / Dark); app version. */
@AndroidEntryPoint
class SettingsFragment : MainPageFragment() {
    override val selectedItem get() = DrawerItem.SETTINGS
    private val passwords: ChangePasswordViewModel by viewModels()

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.settings_title)).view)
        frame.setBody(ctx.vertical {
            padDp(16)
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                padDp(14, 12)
                background = ctx.pressable(UiColors.White, 12, UiColors.Border)
                onClick { changePassword() }
                addView(ctx.icon(R.drawable.ic_tb_lock, UiColors.Blue, 20))
                addView(ctx.vertical {
                    addView(ctx.text(getString(R.string.pw_change), 15, UiColors.Title, bold = true, maxLines = 1))
                    addView(ctx.text(getString(R.string.pw_change_sub), 12, UiColors.Grey, maxLines = 2))
                }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(12) })
                addView(ctx.icon(R.drawable.ic_tb_chevron_right, UiColors.Grey, 16))
            }, lp(MATCH, WRAP).apply { bottomMargin = ctx.dp(16) })
            addView(ctx.languageSwitcher())
            addView(ctx.hScroll(ctx.themeSwitcher()), lp().apply { topMargin = ctx.dp(12) })
            addView(ctx.text("${getString(R.string.app_name)} ${BuildConfig.VERSION_NAME}", 12, UiColors.Grey),
                lp().apply { topMargin = ctx.dp(16) })
        })
    }

    /** Current password, new password, confirm. Other sign-ins of the account end; this phone stays signed in. */
    private fun changePassword() {
        val ctx = requireContext()
        fun field(hint: Int): EditText = ctx.plainField(getString(hint), 15).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            // A password input type switches to monospace: keep Poppins.
            typeface = AppFonts.regular(context)
            filters = arrayOf(InputFilter.LengthFilter(MAX))
        }
        val current = field(R.string.pw_current)
        val next = field(R.string.pw_new)
        val confirm = field(R.string.pw_confirm)
        val fields = listOf(current, next, confirm)
        val boxes = fields.map { ctx.inputBox(it, 44) }
        val error = ctx.text("", 12, UiColors.Price) { visibility = View.GONE }
        fun showError(box: Int?, message: String) {
            boxes.forEachIndexed { i, b -> b.setError(i == box) }
            error.text = message
            error.visibility = View.VISIBLE
        }
        val form = ctx.vertical {
            addView(ctx.text(getString(R.string.pw_change_hint), 12, UiColors.Grey))
            listOf(R.string.pw_current, R.string.pw_new, R.string.pw_confirm).forEachIndexed { i, label ->
                addView(ctx.text(getString(label), 13, UiColors.Title, bold = true), lp().apply { topMargin = ctx.dp(12) })
                addView(boxes[i], lp().apply { topMargin = ctx.dp(4) })
            }
            addView(ctx.text(getString(R.string.pw_rule, Validation.PASSWORD_MIN), 11, UiColors.Grey), lp().apply { topMargin = ctx.dp(6) })
            addView(error, lp().apply { topMargin = ctx.dp(8) })
        }
        ctx.formDialog(getString(R.string.pw_change), form, getString(R.string.pw_change_ok)) { dialog ->
            val (c, n, k) = fields.map { it.text.toString() }
            when {
                c.isEmpty() -> return@formDialog showError(0, getString(R.string.pw_current_empty))
                n.length < Validation.PASSWORD_MIN -> return@formDialog showError(1, getString(R.string.pw_rule, Validation.PASSWORD_MIN))
                n == c -> return@formDialog showError(1, getString(R.string.pw_same))
                n != k -> return@formDialog showError(2, getString(R.string.pw_mismatch))
            }
            passwords.change(c, n, k) { r ->
                when {
                    r is ApiResult.Success -> { dialog.dismiss(); ctx.toast(R.string.pw_changed) }
                    r is ApiResult.Failure && r.code == "WRONG_PASSWORD" -> showError(0, getString(R.string.pw_wrong))
                    r is ApiResult.Failure && r.code == "SAME_PASSWORD" -> showError(1, getString(R.string.pw_same))
                    else -> ctx.toastFailure(r)
                }
            }
        }
    }

    private companion object {
        const val MAX = 128
    }
}
