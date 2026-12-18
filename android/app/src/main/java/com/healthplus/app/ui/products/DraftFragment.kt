package com.healthplus.app.ui.products

import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.fragment.app.viewModels
import com.healthplus.app.R
import com.healthplus.app.domain.Currency
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onBack
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.setError
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteHeader
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.messageRes
import com.healthplus.app.ui.kit.loadFailedBox
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.shimmer
import kotlinx.coroutines.flow.combine
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import dagger.hilt.android.AndroidEntryPoint

/**
 * Create draft (the "+ Create draft" button on Under review), or Edit draft for a draft made here. No navigation bar.
 * Header: back and the title. Sections: 1. product name, product type, description; 2. currency, price, inventory,
 * approval number. Cancel / Save draft at the bottom. Name and type are required; leaving with changes asks first.
 */
@AndroidEntryPoint
class DraftFragment : PageFragment() {
    private val vm: DraftViewModel by viewModels()
    override val withDrawer get() = false
    override val showBottomArea get() = false

    private lateinit var save: TextView
    private var leaving = false
    private val kindViews = mutableListOf<Pair<ProductKind, TextView>>()
    private val currencyViews = mutableListOf<Pair<Currency, TextView>>()
    private lateinit var pricePrefix: TextView
    private lateinit var priceBox: LinearLayout
    private lateinit var priceError: TextView

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        val back = { requireActivity().onBackPressedDispatcher.onBackPressed() }
        val title = if (vm.draftId == null) R.string.draft_create else R.string.draft_edit_title
        frame.setHeader(ctx.whiteHeader(getString(title), onMenu = {}, onBack = back).view)
        formBuilt = false
        // An edited draft not loaded yet (e.g. the app was restarted here): a spinner, or why it failed, then the form.
        collect(combine(vm.ready, vm.loadFailure) { r, f -> r to f }) { (ready, failure) ->
            when {
                ready -> if (!formBuilt) { formBuilt = true; buildForm(frame) }
                failure != null -> frame.setBody(ctx.frame {
                    addView(ctx.loadFailedBox(getString(failure.messageRes())) { vm.fetch() }, flp(MATCH, WRAP, Gravity.CENTER))
                })
                else -> frame.setBody(ctx.shimmer(ShimmerKind.FORM))
            }
        }
    }

    private var formBuilt = false

    private fun buildForm(frame: PageFrame) {
        val ctx = requireContext()
        val back = { requireActivity().onBackPressedDispatcher.onBackPressed() }
        val f = vm.form.value
        val page = ctx.vertical {
            padDp(12)
            // 1. Basic information.
            addView(card(R.string.draft_section_basic) {
                addView(label(R.string.draft_name, required = true))
                addView(field(f.name, getString(R.string.draft_name_hint), NAME_MAX) { vm.update { copy(name = it) } })
                addView(label(R.string.draft_kind, required = true))
                addView(kindSelector())
                addView(label(R.string.draft_description))
                val counter = ctx.text("", 11, UiColors.Grey) { gravity = Gravity.END }
                val desc = ctx.plainField(getString(R.string.draft_description_hint), 15,
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
                    singleLine = false) {
                    vm.update { copy(description = it) }
                    counter.text = "${it.length}/$DESC_MAX"
                }.limit(DESC_MAX)
                desc.minLines = 3
                desc.setText(f.description)
                counter.text = "${f.description.length}/$DESC_MAX"
                addView(ctx.inputBox(desc, 84) { padDp(10, 10) })
                addView(counter, lp().apply { topMargin = ctx.dp(4) })
                addView(ctx.text(getString(R.string.draft_required_note), 12, UiColors.Grey), lp().apply { topMargin = ctx.dp(4); bottomMargin = ctx.dp(6) })
            })
            // 2. Price and inventory (both optional for a draft).
            addView(card(R.string.draft_section_price) {
                addView(row(R.string.currency_type, currencySelector()))
                pricePrefix = ctx.text(f.currency.symbol, 15) { padDp(0, 0, 4, 0) }
                val price = ctx.plainField("0.00", 15, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL) {
                    vm.update { copy(price = it) }
                }.limit(10)
                price.setText(f.price)
                priceBox = ctx.inputBox(price, 44) { gravity = Gravity.CENTER_VERTICAL; addView(pricePrefix) }
                priceError = ctx.text(getString(R.string.dup_price_invalid), 12, PriceColor) { padDp(0, 4, 0, 0); visibility = View.GONE }
                addView(row(R.string.listing_price, ctx.vertical { addView(priceBox); addView(priceError) }))
                val inventory = ctx.plainField("0", 15, InputType.TYPE_CLASS_NUMBER) { vm.update { copy(inventory = it) } }.limit(7)
                inventory.setText(f.inventory)
                addView(row(R.string.listing_inventory, ctx.inputBox(inventory, 44) { gravity = Gravity.CENTER_VERTICAL }))
                val approval = ctx.plainField(getString(R.string.price_approval_number_hint), 15, InputType.TYPE_CLASS_TEXT) {
                    vm.update { copy(approvalNumber = it) }
                }.limit(40)
                approval.setText(f.approvalNumber)
                addView(row(R.string.price_approval_number, ctx.inputBox(approval, 44) { gravity = Gravity.CENTER_VERTICAL }))
                addView(ctx.text(getString(R.string.draft_inventory_note), 12, UiColors.Grey), lp().apply { topMargin = ctx.dp(4); bottomMargin = ctx.dp(6) })
            })
        }
        val (footer, ok) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.draft_save), onCancel = back, onOk = ::onSave)
        save = ok
        frame.setBody(ctx.vertical {
            addView(ctx.vScroll(page).apply { setBackgroundColor(UiColors.PageGrey) }, lp(MATCH, 0, 1f))
            // No strip behind the buttons: they sit on the page's own background.
            addView(footer.apply { setBackgroundColor(UiColors.PageGrey); padDp(16, 12, 16, 16) })
        })

        onBack({ vm.changed && !leaving }) { confirmDiscard() }
        collect(vm.form) { render(it) }
    }

    private fun render(f: DraftForm) {
        val ctx = requireContext()
        kindViews.forEach { (k, v) ->
            val on = k.name == f.kind
            v.setTextColor(if (on) UiColors.OnColor else UiColors.Title)
            v.background = ctx.pressable(if (on) UiColors.Blue else UiColors.White, 16, if (on) UiColors.Blue else UiColors.Border)
        }
        currencyViews.forEach { (c, v) ->
            val on = c == f.currency
            v.setTextColor(if (on) UiColors.OnColor else UiColors.Title)
            v.background = ctx.pressable(if (on) UiColors.Blue else UiColors.White, 6, if (on) UiColors.Blue else UiColors.Border)
        }
        pricePrefix.text = f.currency.symbol
        val l = priceBox.paddingLeft; val t = priceBox.paddingTop; val r = priceBox.paddingRight; val b = priceBox.paddingBottom
        priceBox.setError(!f.priceValid)
        priceBox.setPadding(l, t, r, b)
        priceError.visibility = if (f.priceValid) View.GONE else View.VISIBLE
        save.isEnabled = f.valid
    }

    private fun onSave() {
        view?.hideKeyboard()
        val started = vm.save { f ->
            if (view == null) return@save
            save.isEnabled = true
            if (f != null) { Toast.makeText(requireContext(), f.messageRes(), Toast.LENGTH_LONG).show(); return@save }
            Toast.makeText(requireContext(), R.string.draft_saved, Toast.LENGTH_SHORT).show()
            leaving = true
            nav.back()
        }
        if (started) save.isEnabled = false
    }

    private fun confirmDiscard() {
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_alert_circle,
            message = getString(R.string.discard_changes),
            confirmLabel = getString(R.string.discard),
            cancelLabel = getString(R.string.keep_editing),
            onConfirm = {
                leaving = true
                nav.back()
            },
        ))
    }

    /** White rounded card with a bold title. */
    private fun card(@StringRes title: Int, block: LinearLayout.() -> Unit): View {
        val ctx = requireContext()
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 16)
            padDp(16, 14, 16, 8)
            addView(ctx.text(getString(title), 16, UiColors.Title, bold = true), lp().apply { bottomMargin = ctx.dp(6) })
            block()
            layoutParams = lp().apply { bottomMargin = ctx.dp(12) }
        }
    }

    /** Field label above its field; required ones get a red star. */
    private fun label(@StringRes text: Int, required: Boolean = false): View {
        val ctx = requireContext()
        return ctx.horizontal {
            padDp(0, 10, 0, 6)
            addView(ctx.text(getString(text), 14, UiColors.Grey))
            if (required) addView(ctx.text(" *", 14, PriceColor))
        }
    }

    /** Label at the left (fixed width), field at the right. */
    private fun row(@StringRes label: Int, field: View): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.TOP
            padDp(0, 6)
            addView(ctx.text(getString(label), 14, UiColors.Grey) { minHeight = ctx.dp(44); gravity = Gravity.CENTER_VERTICAL },
                lp(ctx.dp(112), WRAP))
            addView(field, lp(0, WRAP, 1f))
        }
    }

    private fun field(value: String, hint: String, max: Int, onChange: (String) -> Unit): View {
        val ctx = requireContext()
        val f = ctx.plainField(hint, 15, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, onChange = onChange).limit(max)
        f.setText(value)
        return ctx.inputBox(f, 44) { gravity = Gravity.CENTER_VERTICAL }
    }

    /** Product types as pills that wrap onto two rows; the chosen one is blue. */
    private fun kindSelector(): View {
        val ctx = requireContext()
        kindViews.clear()
        val kinds = ProductKind.entries
        return ctx.vertical {
            kinds.chunked(3).forEachIndexed { r, rowKinds ->
                addView(ctx.horizontal {
                    rowKinds.forEachIndexed { i, k ->
                        val v = ctx.text(getString(k.label()), 13, UiColors.Title, maxLines = 1) {
                            gravity = Gravity.CENTER
                            padDp(8, 0)
                            onClick { vm.update { copy(kind = k.name) } }
                        }
                        kindViews += k to v
                        addView(v, lp(0, ctx.dp(34), 1f).apply { if (i > 0) leftMargin = ctx.dp(8) })
                    }
                    // Keep the pills the same width on a short last row.
                    repeat(3 - rowKinds.size) { addView(View(ctx), lp(0, ctx.dp(34), 1f).apply { leftMargin = ctx.dp(8) }) }
                }, lp().apply { if (r > 0) topMargin = ctx.dp(8) })
            }
        }
    }

    /** USD / RMB as two equal buttons; the chosen one is blue. */
    private fun currencySelector(): View {
        val ctx = requireContext()
        currencyViews.clear()
        return ctx.horizontal {
            listOf(Currency.USD to R.string.currency_usd, Currency.RMB to R.string.currency_rmb).forEachIndexed { i, (c, label) ->
                val v = ctx.text(getString(label), 14, UiColors.Title, maxLines = 1) {
                    gravity = Gravity.CENTER
                    onClick { vm.update { copy(currency = c) } }
                }
                currencyViews += c to v
                addView(v, lp(0, ctx.dp(40), 1f).apply { if (i > 0) leftMargin = ctx.dp(8); topMargin = ctx.dp(2); bottomMargin = ctx.dp(2) })
            }
        }
    }

    companion object {
        private const val NAME_MAX = 60
        private const val DESC_MAX = 300
    }
}

private fun EditText.limit(max: Int): EditText = apply { filters = arrayOf(InputFilter.LengthFilter(max)) }
