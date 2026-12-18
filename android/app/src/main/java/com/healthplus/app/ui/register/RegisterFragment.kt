package com.healthplus.app.ui.register

import android.app.DatePickerDialog
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import com.google.android.material.chip.Chip
import com.healthplus.app.R
import com.healthplus.app.ui.main.circleArrowButton
import com.healthplus.app.domain.Field
import com.healthplus.app.domain.Gender
import com.healthplus.app.domain.SimpleDate
import com.healthplus.app.ui.components.FormField
import com.healthplus.app.ui.components.authBackground
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.primaryBackground
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.messageRes
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint
import java.util.Calendar

/** Registration: CID, mobile, name, gender, birthday, job, Net ID, password (twice). */
@AndroidEntryPoint
class RegisterFragment : Fragment() {
    private val vm: RegisterViewModel by viewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        val fields = linkedMapOf(
            Field.CID to FormField(ctx, getString(R.string.cid), getString(R.string.cid_hint), onChange = vm::onCid),
            Field.MOBILE to FormField(ctx, getString(R.string.mobile), getString(R.string.mobile_hint),
                inputType = InputType.TYPE_CLASS_PHONE, onChange = vm::onMobile),
            Field.NAME to FormField(ctx, getString(R.string.name), onChange = vm::onName),
        )
        val birthday = FormField(ctx, getString(R.string.birthday)) {}.apply {
            edit.isFocusable = false
            edit.isCursorVisible = false
            layout.endIconMode = com.google.android.material.textfield.TextInputLayout.END_ICON_CUSTOM
            layout.setEndIconDrawable(R.drawable.ic_tb_calendar)
            val pick = { pickBirthday() }
            edit.setOnClickListener { pick() }
            layout.setEndIconOnClickListener { pick() }
        }
        val after = linkedMapOf(
            Field.JOB to FormField(ctx, getString(R.string.job), onChange = vm::onJob),
            Field.NET_ID to FormField(ctx, getString(R.string.net_id), getString(R.string.net_id_hint), onChange = vm::onNetId),
            Field.PASSWORD to FormField(ctx, getString(R.string.password), getString(R.string.password_hint),
                password = true, onChange = vm::onPassword),
            Field.PASSWORD_CONFIRM to FormField(ctx, getString(R.string.password_confirm), password = true, last = true,
                onChange = vm::onPasswordConfirm),
        )
        val genderChips = Gender.entries.associateWith { g ->
            Chip(ctx).apply {
                text = getString(if (g == Gender.MALE) R.string.gender_male else R.string.gender_female)
                isCheckable = true
                setOnClickListener { vm.onGender(g) }
            }
        }
        val genderError = ctx.text("", 12, UiColors.Price).apply { visibility = View.GONE }
        val serverError = ctx.text("", 14, UiColors.Price).apply { visibility = View.GONE }
        val label = ctx.text(getString(R.string.register), 15, UiColors.OnColor, bold = true) { gravity = Gravity.CENTER }
        val spinner = ProgressBar(ctx).apply { visibility = View.GONE }
        val button = ctx.frame {
            background = primaryBackground(ctx, 20)
            addView(label, flp(MATCH, MATCH))
            addView(spinner, flp(ctx.dp(20), ctx.dp(20), Gravity.CENTER))
            onClick {
                hideKeyboard()
                vm.submit()
            }
        }

        val form = ctx.vertical {
            padDp(24, 0, 24, 24)
            fields.values.forEach { addView(it.layout, lp().apply { topMargin = ctx.dp(4) }) }
            addView(ctx.text(getString(R.string.gender), 14), lp().apply { topMargin = ctx.dp(8) })
            addView(ctx.horizontal { genderChips.values.forEach { addView(it, lp(WRAP, WRAP).apply { rightMargin = ctx.dp(8) }) } })
            addView(genderError)
            addView(birthday.layout, lp().apply { topMargin = ctx.dp(4) })
            after.values.forEach { addView(it.layout, lp().apply { topMargin = ctx.dp(4) }) }
            addView(serverError, lp().apply { topMargin = ctx.dp(8) })
            addView(button, lp(MATCH, ctx.dp(40)).apply { topMargin = ctx.dp(8) })
        }
        val page = ctx.vertical {
            // Transparent top bar: back arrow and title.
            addView(ctx.horizontal {
                padDp(4, 0, 16, 0)
                addView(ctx.circleArrowButton(left = true, getString(R.string.back), UiColors.Title) { nav.back() })
                addView(ctx.text(getString(R.string.register_title), 22, UiColors.Title), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(8) })
            }, lp(MATCH, ctx.dp(64)))
            addView(ctx.vScroll(form), lp(MATCH, 0, 1f))
        }

        collect(vm.state) { s ->
            val all = fields + after
            all.forEach { (f, field) -> field.setError(s.errors[f]?.let { getString(it.messageRes()) }) }
            fields[Field.CID]?.setValue(s.form.cid)
            fields[Field.MOBILE]?.setValue(s.form.mobile)
            birthday.setValue(s.form.birthday?.toIso().orEmpty())
            birthday.setError(s.errors[Field.BIRTHDAY]?.let { getString(it.messageRes()) })
            genderChips.forEach { (g, chip) -> chip.isChecked = s.form.gender == g }
            genderError.visibility = if (s.errors[Field.GENDER] != null) View.VISIBLE else View.GONE
            s.errors[Field.GENDER]?.let { genderError.text = getString(it.messageRes()) }
            serverError.visibility = if (s.serverError != null) View.VISIBLE else View.GONE
            s.serverError?.let { serverError.text = getString(it) }
            button.isEnabled = !s.loading
            label.visibility = if (s.loading) View.INVISIBLE else View.VISIBLE
            spinner.visibility = if (s.loading) View.VISIBLE else View.GONE
        }
        return ctx.authBackground(page)
    }

    /** Date picker limited to days before today. */
    private fun pickBirthday() {
        val today = SimpleDate.today()
        val current = vm.state.value.form.birthday ?: SimpleDate(today.year - 30, 1, 1)
        DatePickerDialog(requireContext(), { _, y, m, d -> vm.onBirthday(SimpleDate(y, m + 1, d)) },
            current.year, current.month - 1, current.day).apply {
            datePicker.maxDate = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, -1) }.timeInMillis
            datePicker.minDate = Calendar.getInstance().apply { set(1900, 0, 1) }.timeInMillis
        }.show()
    }
}
