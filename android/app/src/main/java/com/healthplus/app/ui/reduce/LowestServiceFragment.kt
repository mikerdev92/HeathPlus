package com.healthplus.app.ui.reduce

import android.app.DatePickerDialog
import android.app.Dialog
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.ViewCompat
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.healthplus.app.R
import kotlinx.coroutines.launch
import androidx.lifecycle.viewModelScope
import com.healthplus.app.domain.LowestRequest
import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.messageRes
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.toastResult
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.data.lowest.LowestServiceRepository
import com.healthplus.app.domain.LowestPosition
import com.healthplus.app.domain.LowestReview
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.vScroll
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.blackButton
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.ReduceMenuItem
import dagger.hilt.android.AndroidEntryPoint

/**
 * Reduce service → Recommended service (named "Lowest service" in the code and API). Header: sidebar button, page name, then the circled ? (what this service is, in
 * a bottom sheet) and reload at the right. The blue + sits at the bottom right. The page's list is not specified
 * yet, so the body shows an empty state.
 */
@AndroidEntryPoint
class LowestServiceFragment : MainPageFragment() {
    private val vm: LowestServiceViewModel by viewModels()
    override val selectedItem get() = DrawerItem.REDUCE

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        val help = ctx.iconButton(R.drawable.ic_tb_help_circle, UiColors.Title, getString(R.string.lowest_help)) { showHelp() }
        val reload = ctx.iconButton(R.drawable.ic_tb_refresh, UiColors.Title, getString(R.string.reload)) { vm.reload() }
        frame.setHeader(whiteHeader(getString(ReduceMenuItem.LOWEST.label), actions = listOf(help, reload)).view)
        val empty = ctx.text(getString(R.string.lowest_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(32, 0) }
        val lazy = LazyList(ctx, dividers = false)
        lazy.view.clipToPadding = false
        lazy.view.setPadding(ctx.dp(12), 0, ctx.dp(12), ctx.dp(88))
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(syncStatusView(vm.sync) { vm.reload() })
            addView(ctx.frame {
                addView(lazy.view, FrameLayout.LayoutParams(MATCH, MATCH))
                addView(empty, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
                addView(addButton(), flp(dp(56), dp(56), Gravity.BOTTOM or Gravity.END) { rightMargin = dp(16); bottomMargin = dp(16) })
            }, lp(MATCH, 0, 1f))
        })
        frame.hideNavWhileScrolling(lazy.view)
        collect(vm.requests) { list ->
            empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            lazy.submit(emptyList(), list.map { r -> { requestRow(r) } }, emptyList(), false)
        }
        // The modal was open before a rotation / language switch: open it again with what was entered.
        if (vm.open) openRequest()
    }

    /** One request: position, period, product numbers, the amount charged, its bill and the platform's review. */
    private fun requestRow(r: LowestRequest): View {
        val ctx = requireContext()
        fun line(@StringRes label: Int, value: String, color: Int = UiColors.Title) = ctx.horizontal {
            padDp(0, 3)
            addView(ctx.text(getString(label), 13, UiColors.Grey), lp(dp(96), -2))
            addView(ctx.text(value, 13, color, maxLines = 3), lp(0, -2, 1f))
        }
        return ctx.frame { padDp(0, 10, 0, 0) }.apply {
            addView(ctx.vertical {
                background = ctx.roundedDp(UiColors.White, 14)
                padDp(14, 12)
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ctx.text(positionText(r.position), 15, UiColors.Title, bold = true, maxLines = 1), lp(0, -2, 1f))
                    addView(ctx.text(String.format(Locale.US, "¥%.2f", r.amount), 15, UiColors.Price, bold = true, maxLines = 1))
                })
                addView(ctx.divider(verticalMarginDp = 8))
                addView(line(R.string.reduce_period, getString(R.string.lowest_period_value, r.start, r.end, r.days)))
                addView(line(R.string.lowest_numbers, r.productNumbers.joinToString(", ")))
                addView(line(R.string.dh_time, r.requestedAt))
                r.billNumber?.let { addView(line(R.string.bill_number, it, UiColors.Blue)) }
                val (status, color) = when (r.review) {
                    LowestReview.PENDING -> R.string.lowest_review_pending to UiColors.Blue
                    LowestReview.APPROVED -> R.string.lowest_review_approved to UiColors.Green
                    LowestReview.REJECTED -> R.string.lowest_review_rejected to UiColors.Price
                }
                addView(line(R.string.lowest_review, getString(status), color))
                r.rejectReason?.takeIf { r.review == LowestReview.REJECTED }?.let { addView(line(R.string.lowest_reason, it, UiColors.Price)) }
            }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    /** Bottom sheet explaining the Lowest service, with OK. */
    private fun showHelp() {
        val ctx = requireContext()
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(16, 16, 16, 16)
            addView(ctx.text(getString(R.string.lowest_help_title), 17, UiColors.Title, bold = true))
            addView(ctx.text(getString(R.string.lowest_help_body), 14, UiColors.Title) { setLineSpacing(0f, 1.3f) },
                lp().apply { topMargin = dp(10) })
            addView(ctx.blackButton(getString(R.string.ok)) { sheet.dismiss() }, lp(MATCH, dp(44)).apply { topMargin = dp(18) })
        }
        sheet = track(ctx.bottomSheet(content))
    }

    /** Round blue + at the bottom right: the Request add modal. */
    private fun addButton(): View {
        val ctx = requireContext()
        return ctx.frame {
            background = circle(UiColors.Blue)
            contentDescription = getString(R.string.lowest_add)
            ViewCompat.setElevation(this, dp(6).toFloat())
            isClickable = true
            onClick { vm.start(); openRequest() }
            addView(ctx.text("+", 30, UiColors.OnColor) { gravity = Gravity.CENTER; includeFontPadding = false },
                FrameLayout.LayoutParams(MATCH, MATCH))
        }
    }

    // ---- Request add modal ----------------------------------------------------------------------------------

    /**
     * "Request add": Position (bottom sheet: Choice 1 / Choice 2 with their price per day), the note about the same
     * classification, Day counts (at least 10), Start date, the resulting Period, the product numbers typed with
     * commas between them, and the amount to pay. Cancel / Pay.
     */
    private fun openRequest() {
        val ctx = requireContext()
        val position = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val start = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val period = ctx.text("", 15, UiColors.Title, maxLines = 2) {
            background = ctx.roundedDp(UiColors.PageGrey, 6)
            padDp(10, 11)
        }
        val numbersInfo = ctx.text("", 12, UiColors.Grey) { padDp(0, 4, 0, 0) }
        val error = ctx.text("", 13, UiColors.Price) { visibility = View.GONE; padDp(0, 10, 0, 0) }
        val amount = ctx.text("", 13, UiColors.Grey)
        val total = ctx.text("", 18, UiColors.Price, bold = true, maxLines = 1)
        fun refresh() {
            val pos = vm.position
            position.text = pos?.let(::positionText) ?: getString(R.string.lowest_select)
            position.setTextColor(if (pos == null) UiColors.Placeholder else UiColors.Title)
            start.text = vm.start
            val days = vm.days.toIntOrNull()
            period.text = if (days != null && days > 0) getString(R.string.lowest_period_value, vm.start,
                LowestServiceRepository.endOf(vm.start, days), days) else getString(R.string.lowest_period_none)
            val n = LowestServiceRepository.parseNumbers(vm.numbers).size
            numbersInfo.text = resources.getQuantityString(R.plurals.lowest_numbers_n, n, n) + " · " + getString(R.string.lowest_numbers_hint)
            val sum = vm.amount()
            amount.text = if (sum == null || pos == null) getString(R.string.lowest_amount_hint) else getString(R.string.lowest_amount_detail,
                String.format(Locale.US, "%.1f", pos.perDay), vm.days.toInt())
            total.text = if (sum == null) "¥0.00" else String.format(Locale.US, "¥%.2f", sum)
            error.visibility = View.GONE
        }
        val daysField = ctx.plainField("10", 15, InputType.TYPE_CLASS_NUMBER, onChange = { vm.days = it; refresh() }).apply {
            filters = arrayOf(InputFilter.LengthFilter(3))
            setText(vm.days)
        }
        val numbersField = ctx.plainField(getString(R.string.lowest_numbers_example), 15, onChange = { vm.numbers = it; refresh() }).apply {
            isSingleLine = false
            minLines = 3
            maxLines = 6
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            setText(vm.numbers)
        }
        refresh()
        val (buttons, _) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.lowest_pay), onCancel = { closeModals() }) {
            numbersField.hideKeyboard()
            val problem = vm.problem()
            if (problem != null) {
                error.text = getString(problem.first, problem.second)
                error.visibility = View.VISIBLE
                return@footerButtons
            }
            vm.submit { r ->
                if (r is ApiResult.Failure) {
                    val unknown = LowestServiceRepository.unknownIn(r)
                    error.text = if (unknown != null) getString(R.string.lowest_err_unknown, unknown) else getString(r.messageRes())
                    error.visibility = View.VISIBLE
                } else {
                    closeModals()
                    context?.toastResult(r, R.string.lowest_paid)
                }
            }
        }
        val content = ctx.vScroll(ctx.vertical {
            padDp(16, 18, 16, 8)
            addView(ctx.text(getString(R.string.lowest_request_title), 18, UiColors.Title, bold = true) { gravity = Gravity.CENTER })
            addView(label(R.string.lowest_position))
            addView(selectBox(position, R.drawable.ic_tb_chevron_down) {
                choiceSheet(LowestPosition.entries.indexOf(vm.position)) { vm.position = it; refresh() }
            })
            addView(ctx.text(getString(R.string.lowest_same_note), 12, UiColors.Grey) { padDp(0, 6, 0, 0) })
            addView(label(R.string.lowest_days))
            // The unit goes after the number ("10 days").
            addView(ctx.inputBox(daysField, 44) { gravity = Gravity.CENTER_VERTICAL }.apply {
                addView(ctx.text(getString(R.string.lowest_days_unit), 14, UiColors.Grey), lp().apply { width = -2; leftMargin = dp(6) })
            })
            addView(ctx.text(getString(R.string.lowest_days_min), 12, UiColors.Grey) { padDp(0, 6, 0, 0) })
            addView(label(R.string.ra_start))
            addView(selectBox(start, R.drawable.ic_tb_calendar) { pickDate { vm.start = it; refresh() } })
            addView(label(R.string.reduce_period))
            addView(period)
            addView(label(R.string.lowest_numbers))
            addView(ctx.inputBox(numbersField, 88))
            addView(numbersInfo)
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                background = ctx.roundedDp(UiColors.PageGrey, 8)
                padDp(12, 10)
                addView(ctx.vertical {
                    addView(ctx.text(getString(R.string.lowest_amount), 14, UiColors.Title, bold = true))
                    addView(amount)
                }, lp(0, -2, 1f))
                addView(total)
            }, lp().apply { topMargin = dp(16) })
            addView(error)
            addView(buttons, lp().apply { topMargin = dp(12); leftMargin = -dp(12); rightMargin = -dp(12) })
        })
        showModal(content, dismissOnBackdrop = false) { vm.open = false }
    }

    private fun positionText(p: LowestPosition): String =
        getString(R.string.lowest_choice, p.ordinal + 1, String.format(Locale.US, "%.1f", p.perDay))

    private fun label(@StringRes res: Int): View = requireContext().text(getString(res), 13, UiColors.Grey) { padDp(0, 14, 0, 6) }

    /** Bordered box showing [value] and an icon; tapping it opens a choice. */
    private fun selectBox(value: TextView, @DrawableRes icon: Int, onClick: () -> Unit): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44)
            padDp(10, 0)
            background = ctx.roundedDp(UiColors.White, 12, UiColors.Border)
            onClick(onClick)
            addView(value, lp(0, -2, 1f))
            addView(ctx.icon(icon, UiColors.Grey, 18))
        }
    }

    /** Bottom sheet with the positions; the current one is blue with a check. */
    private fun choiceSheet(selected: Int, onPick: (LowestPosition) -> Unit) {
        val ctx = requireContext()
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(getString(R.string.lowest_position), 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            LowestPosition.entries.forEachIndexed { i, p ->
                addView(ctx.divider())
                val on = i == selected
                addView(ctx.horizontal {
                    padDp(16, 14)
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    onClick { onPick(p); sheet.dismiss() }
                    addView(ctx.text(positionText(p), 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, -2, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
        }
        sheet = track(ctx.bottomSheet(content))
    }

    /** Date picker from today on. */
    private fun pickDate(onPick: (String) -> Unit) {
        val c = Calendar.getInstance()
        vm.start.split("-").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 3 }?.let { (y, m, d) -> c.set(y, m - 1, d) }
        track(DatePickerDialog(requireContext(), { _, y, m, d -> onPick("%04d-%02d-%02d".format(Locale.US, y, m + 1, d)) },
            c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).apply {
            datePicker.minDate = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            show()
        })
    }
}

/** The Request add modal's values, kept in the saved state (they survive a rotation). */
@HiltViewModel
class LowestServiceViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: LowestServiceRepository,
) : ViewModel() {
    var open: Boolean
        get() = saved[KEY_OPEN] ?: false
        set(v) { saved[KEY_OPEN] = v }
    var position: LowestPosition?
        get() = saved.get<String>(KEY_POSITION)?.let(LowestPosition::valueOf)
        set(v) { saved[KEY_POSITION] = v?.name }
    var days: String
        get() = saved[KEY_DAYS] ?: ""
        set(v) { saved[KEY_DAYS] = v }
    var start: String
        get() = saved[KEY_START] ?: LowestServiceRepository.today()
        set(v) { saved[KEY_START] = v }
    var numbers: String
        get() = saved[KEY_NUMBERS] ?: ""
        set(v) { saved[KEY_NUMBERS] = v }

    /** Opens the modal: no position, 10 days from today, no products. */
    fun start() {
        open = true
        position = null
        days = LowestServiceRepository.MIN_DAYS.toString()
        start = LowestServiceRepository.today()
        numbers = ""
    }

    /** The first problem, top to bottom: its message and, for unknown numbers, the numbers. Null = ready to pay. */
    fun problem(): Pair<Int, String?>? {
        val d = days.toIntOrNull()
        val numbers = LowestServiceRepository.parseNumbers(numbers)
        return when {
            position == null -> R.string.lowest_err_position to null
            d == null || d < LowestServiceRepository.MIN_DAYS || d > LowestServiceRepository.MAX_DAYS -> R.string.lowest_err_days to null
            start < LowestServiceRepository.today() -> R.string.pref_err_past to null
            numbers.isEmpty() -> R.string.lowest_err_numbers to null
            else -> null
        }
    }

    /** Amount to pay, once per request: price per day × days (null until both are known). */
    fun amount(): Double? {
        val p = position ?: return null
        val d = days.toIntOrNull()?.takeIf { it > 0 } ?: return null
        return p.perDay * d
    }

    val requests = repo.sync.value
    val sync = repo.sync.status

    init { repo.sync.ensure() }

    fun reload() { repo.sync.refresh() }

    /** Sends the request (the server checks the numbers and issues the bill); [done] runs on the main thread. */
    fun submit(done: (ApiResult<*>) -> Unit) {
        val p = position ?: return
        val d = days.toIntOrNull() ?: return
        viewModelScope.launch {
            val r = repo.request(p, d, start, LowestServiceRepository.parseNumbers(numbers))
            if (r is ApiResult.Success) open = false
            done(r)
        }
    }

    private companion object {
        const val KEY_OPEN = "open"
        const val KEY_POSITION = "position"
        const val KEY_DAYS = "days"
        const val KEY_START = "start"
        const val KEY_NUMBERS = "numbers"
    }
}
