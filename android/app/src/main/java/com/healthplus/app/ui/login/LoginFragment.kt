package com.healthplus.app.ui.login

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import com.healthplus.app.R
import com.healthplus.app.ui.components.FormField
import com.healthplus.app.ui.components.authBackground
import com.healthplus.app.ui.components.languageSwitcher
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.primaryBackground
import com.healthplus.app.ui.kit.statusBar
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint

/** Sign in with CID + Net ID + password; link to Register; language switch. */
@AndroidEntryPoint
class LoginFragment : Fragment() {
    private val vm: LoginViewModel by viewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        val cid = FormField(ctx, getString(R.string.cid), hint = getString(R.string.cid_hint), onChange = vm::onCid)
        val netId = FormField(ctx, getString(R.string.net_id), onChange = vm::onNetId)
        val password = FormField(ctx, getString(R.string.password), password = true, last = true, onChange = vm::onPassword)
        val error = ctx.text("", 14, UiColors.Price).apply { visibility = View.GONE }
        val buttonLabel = ctx.text(getString(R.string.sign_in), 15, UiColors.OnColor, bold = true) { gravity = Gravity.CENTER }
        val spinner = ProgressBar(ctx).apply { visibility = View.GONE }
        val button = ctx.frame {
            background = primaryBackground(ctx, 20)
            addView(buttonLabel, flp(MATCH, MATCH))
            addView(spinner, flp(ctx.dp(20), ctx.dp(20), Gravity.CENTER))
            onClick {
                hideKeyboard()
                vm.submit()
            }
        }
        val content = ctx.vertical {
            padDp(24)
            addView(ImageView(ctx).apply { setImageResource(R.drawable.app_logo) }, lp(ctx.dp(88), ctx.dp(88)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            addView(ctx.text(getString(R.string.login_title), 28, UiColors.Title), lp().apply { topMargin = ctx.dp(12) })
            listOf(cid, netId, password).forEach { addView(it.layout, lp().apply { topMargin = ctx.dp(12) }) }
            addView(error, lp().apply { topMargin = ctx.dp(8) })
            addView(button, lp(MATCH, ctx.dp(40)).apply { topMargin = ctx.dp(12) })
            addView(ctx.text(getString(R.string.go_register), 14, UiColors.Blue) {
                padDp(12, 10)
                onClick { nav.openRegister() }
            }, lp(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = ctx.dp(8) })
            addView(ctx.languageSwitcher(), lp().apply { topMargin = ctx.dp(8) })
        }

        collect(vm.state) { s ->
            button.isEnabled = s.canSubmit
            button.alpha = if (s.canSubmit) 1f else 0.5f
            buttonLabel.visibility = if (s.loading) View.INVISIBLE else View.VISIBLE
            spinner.visibility = if (s.loading) View.VISIBLE else View.GONE
            error.visibility = if (s.error != null) View.VISIBLE else View.GONE
            s.error?.let { error.text = getString(it) }
        }
        return ctx.authBackground(ctx.vScroll(content))
    }

    override fun onResume() {
        super.onResume()
        statusBar(UiColors.White, lightIcons = false)
    }
}
