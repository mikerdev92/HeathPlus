package com.healthplus.app.ui.orders

import com.healthplus.app.ui.kit.mobileInput
import android.os.Bundle
import android.view.Gravity
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.annotation.StringRes
import com.healthplus.app.R
import com.healthplus.app.data.store.RoleAccess
import com.healthplus.app.data.order.OrderRepository
import com.healthplus.app.domain.DeliveryInfo
import com.healthplus.app.domain.DeliveryMethod
import com.healthplus.app.domain.Order
import com.healthplus.app.domain.PaymentMethod
import com.healthplus.app.domain.OrderEventType
import com.healthplus.app.domain.OrderStatus
import com.healthplus.app.data.shop.ShootRegions
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.common.locationLabel
import com.healthplus.app.ui.common.locationPicker
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.toastResult
import com.healthplus.app.ui.kit.isPendingChange
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.setError
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.outlineButton
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.shimmer
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteHeader
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.products.productImage
import androidx.lifecycle.lifecycleScope
import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.kit.loadFailedBox
import com.healthplus.app.ui.messageRes
import kotlinx.coroutines.launch
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Order details: back button, product and order number, and Previous / Next (‹ ›) in the header; no bottom
 * navigation bar. Below: the order's details, its history, its products; Cancel order and Awaiting Service at
 * the bottom.
 */
@AndroidEntryPoint
class OrderDetailFragment : PageFragment() {
    @Inject lateinit var repo: OrderRepository
    override val withDrawer get() = false
    override val showBottomArea get() = false

    private val orderId get() = requireArguments().getLong(ARG_ID)
    /** Order history: all steps shown (Read more) instead of the newest few. */
    private var historyOpen = false
    private var scroll: android.widget.ScrollView? = null
    private val query get() = requireArguments().getString(ARG_QUERY).orEmpty()

    /** Previous / next order in the list it was opened from. */
    private var neighbours: Pair<Long?, Long?> = null to null
    /** Set when the order could not be fetched and was never loaded before. */
    private var loadFailure: ApiResult.Failure? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        historyOpen = savedInstanceState?.getBoolean(KEY_HISTORY_OPEN) ?: false
        render()
        load()
    }

    /** Fetches the full order (with its history) and its neighbours, then shows them. */
    private fun load() {
        viewLifecycleOwner.lifecycleScope.launch {
            val loaded = repo.refresh(orderId)
            loadFailure = loaded.failure?.takeIf { loaded.data == null }
            if (loaded.data != null) neighbours = repo.neighbours(orderId, query)
            if (view != null) keepScroll { render() }
        }
    }

    /** Runs a change on the server; on success [onDone], otherwise the error as a toast. */
    private fun change(call: suspend () -> ApiResult<*>, onDone: () -> Unit) {
        viewLifecycleOwner.lifecycleScope.launch {
            when (val r = call()) {
                is ApiResult.Success -> if (view != null) {
                    if (r.data.isPendingChange()) context?.toastResult(r)
                    else onDone()
                }
                is ApiResult.Failure -> context?.let { Toast.makeText(it, r.messageRes(), Toast.LENGTH_LONG).show() }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_HISTORY_OPEN, historyOpen)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        scroll = null
    }

    private fun render() {
        val ctx = requireContext()
        val o = repo.order(orderId)
        if (o == null) {
            frame.setHeader(ctx.whiteHeader(getString(R.string.order_details), onMenu = {}, onBack = { nav.back() }).view)
            val failure = loadFailure
            frame.setBody(when {
                failure?.code == "NOT_FOUND" -> ctx.text(getString(R.string.order_gone), 14, UiColors.Grey) { gravity = Gravity.CENTER }
                failure != null -> ctx.loadFailedBox(getString(failure.messageRes())) { loadFailure = null; render(); load() }
                else -> ctx.shimmer(com.healthplus.app.ui.kit.ShimmerKind.ORDER, 4)
            })
            return
        }
        val (prevId, nextId) = neighbours
        fun arrow(left: Boolean, id: Long?) = ctx.iconButton(
            if (left) R.drawable.ic_tb_chevron_left else R.drawable.ic_tb_chevron_right, UiColors.Title,
            getString(if (left) R.string.order_previous else R.string.order_next),
        ) { id?.let { nav.openOrder(it, query) } }.apply { isEnabled = id != null; alpha = if (id != null) 1f else 0.3f }
        val header = ctx.whiteHeader("", onMenu = {}, onBack = { nav.back() }, actions = listOf(arrow(true, prevId), arrow(false, nextId)))
        // Two lines in place of the title: the product (cut with … when long), then the order number.
        header.title?.let { title ->
            val row = title.parent as ViewGroup
            val at = row.indexOfChild(title)
            val params = title.layoutParams
            row.removeView(title)
            row.addView(ctx.vertical {
                addView(ctx.text(productTitle(o), 16, UiColors.Title, bold = true, maxLines = 1))
                addView(ctx.text(getString(R.string.order_number, o.number), 12, UiColors.Grey, maxLines = 1))
            }, at, params)
        }
        frame.setHeader(header.view)

        val canAwait = o.status == OrderStatus.NOT_PROCESSED || o.status == OrderStatus.PAID || o.status == OrderStatus.ACCEPTED
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(ctx.vScroll(ctx.vertical {
                padDp(16, 16, 16, 8)
                addView(customerCard(o))
                addView(section(R.string.order_details) { detailsSection(o) }, lp().apply { topMargin = dp(12) })
                // The history only for roles with Order history (the server leaves it out otherwise).
                if (RoleAccess.orderHistory) addView(section(R.string.order_history) { historySection(o) }, lp().apply { topMargin = dp(12) })
                addView(section(R.string.order_products) { productsSection(o) }, lp().apply { topMargin = dp(12) })
                addView(priceCard(o), lp().apply { topMargin = dp(12) })
            }).also { scroll = it }, lp(MATCH, 0, 1f))
            // Bottom buttons, with no strip behind them.
            // The actions that fit the order now and that the role allows (an owner sees all); none → no bar.
            //   new / paid: Cancel · Accept · Awaiting service;  accepted: Cancel · Awaiting service;
            //   being delivered: Cancel · Complete delivery;  delivered: nothing (canceled orders leave the lists).
            val isNew = o.status == OrderStatus.NOT_PROCESSED || o.status == OrderStatus.PAID
            val delivering = o.status == OrderStatus.PROGRESSING && o.arrivedAt == null
            val actions = buildList<Triple<Int, Boolean, () -> Unit>> {
                if (RoleAccess.cancelOrders && o.arrivedAt == null) add(Triple(R.string.order_cancel, false) { confirmCancel(o) })
                if (RoleAccess.acceptOrders && isNew) add(Triple(R.string.order_accept, false) { confirmAccept(o) })
                if (RoleAccess.startDelivery && canAwait) add(Triple(R.string.order_awaiting_service, true) { confirmAwait(o) })
                if (RoleAccess.completeDelivery && delivering) add(Triple(R.string.order_complete, true) { confirmArrive(o) })
            }
            if (actions.isNotEmpty()) addView(ctx.horizontal {
                padDp(16, 8, 16, 12)
                val size = if (actions.size > 2) 13 else 15
                actions.forEachIndexed { i, (label, primary, onTap) ->
                    val cancel = label == R.string.order_cancel
                    val color = if (cancel) UiColors.Price else UiColors.Blue
                    addView(ctx.text(getString(label), size, if (primary) UiColors.OnColor else color, bold = true, maxLines = 2) {
                        gravity = Gravity.CENTER
                        padDp(4, 0)
                        background = if (primary) ctx.pressable(UiColors.Blue, 8) else ctx.pressable(UiColors.White, 8, color)
                        setOnClickListener { onTap() }
                    }, lp(0, dp(44), 1f).apply { if (i > 0) leftMargin = dp(8) })
                }
            })
        })
    }

    /**
     * Customer card at the top: avatar on the left; on the right the contact person, the order status (with its
     * badges) and Order edit. Below: phone (tap to call), address, additional info, Edit delivery info, creation
     * time, client, payment, delivery method and arrival time.
     */
    private fun customerCard(o: Order): View {
        val ctx = requireContext()
        val arrived = o.arrivedAt != null
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 14)
            padDp(16, 14)
            addView(ctx.horizontal {
                gravity = Gravity.TOP
                addView(ctx.text(o.contactName.firstOrNull()?.uppercase() ?: "?", 20, UiColors.OnColor, bold = true) {
                    gravity = Gravity.CENTER
                    background = circle(UiColors.Blue)
                }, lp(dp(52), dp(52)))
                addView(ctx.vertical {
                    addView(ctx.text(getString(R.string.order_contact_person, o.contactName), 16, UiColors.Title, bold = true, maxLines = 2))
                    // Status and badges: three a line, so many of them wrap.
                    (listOf(ctx.statusChip(o.status)) + o.badges.map { ctx.badgeChip(it) }).chunked(3).forEach { row ->
                        addView(ctx.horizontal {
                            row.forEachIndexed { i, c -> addView(c, lp(WRAP, WRAP).apply { if (i > 0) leftMargin = dp(4) }) }
                        }, lp().apply { topMargin = dp(6) })
                    }
                    if (RoleAccess.editOrderItems) addView(textButton(getString(R.string.order_edit)) { nav.openOrderEdit(o.id) }, lp(WRAP, WRAP).apply { topMargin = dp(8) })
                }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
            })
            addView(ctx.divider(), lp(MATCH, 1).apply { topMargin = dp(14); bottomMargin = dp(8) })
            addView(line(R.string.order_contact_phone, o.contactPhone, UiColors.Blue).apply {
                // Tap to call (opens the dialer; no call permission needed).
                setOnClickListener { dial(o.contactPhone) }
            })
            o.contactPhone2?.let { p2 -> addView(line(R.string.order_phone2, p2, UiColors.Blue).apply { setOnClickListener { dial(p2) } }) }
            addView(line(R.string.order_address, listOfNotNull(listOfNotNull(o.province, o.city, o.district).joinToString(" / ").ifEmpty { null }, o.address).joinToString(", "), maxLines = Int.MAX_VALUE))
            o.building?.let { addView(line(R.string.order_building, it, maxLines = Int.MAX_VALUE)) }
            addView(line(R.string.order_additional_info, o.additionalInfo ?: "—", maxLines = Int.MAX_VALUE))
            o.adminInfo?.let { addView(line(R.string.order_admin_info, it, UiColors.Amber, maxLines = Int.MAX_VALUE)) }
            if (arrived) addView(ctx.text(getString(R.string.order_delivery_arrived_locked), 13, UiColors.Grey), lp(WRAP, WRAP).apply { topMargin = dp(8); bottomMargin = dp(6) })
            else if (RoleAccess.editDeliveryInfo) addView(textButton(getString(R.string.order_edit_delivery)) { showDeliveryEdit(o) },
                lp(WRAP, WRAP).apply { topMargin = dp(8); bottomMargin = dp(6) })
            addView(line(R.string.order_created, o.createdAt))
            addView(line(R.string.order_client, o.clientName))
            addView(line(R.string.order_payment, paymentText(o), if (o.payment.paid) UiColors.Title else UiColors.Amber, maxLines = 2))
            addView(line(R.string.order_delivery_method, getString(o.deliveryMethod.label())))
            // Arrival with the delivery time Edit on the right (until the delivery has arrived).
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(line(R.string.order_arrived, o.arrivedAt ?: getString(R.string.order_not_arrived),
                    if (arrived) UiColors.Title else UiColors.Grey), lp(0, WRAP, 1f))
                if (!arrived && RoleAccess.editDeliveryTime) {
                    addView(textButton(getString(R.string.order_edit_time)) { pickDeliveryTime(o) }, lp(WRAP, WRAP).apply { leftMargin = dp(8) })
                }
            }, lp().apply { topMargin = dp(4) })
        }
    }

    /** "WeChat Pay · Paid ¥18.50" or "Cash on delivery · Unpaid ¥18.50". */
    private fun paymentText(o: Order): String =
        getString(o.payment.method.label()) + " · " +
            getString(if (o.payment.paid) R.string.order_paid_amount else R.string.order_unpaid_amount, money(o.price))

    private fun dial(phone: String) {
        try {
            startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:$phone")))
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(requireContext(), R.string.order_no_dialer, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Edit delivery info: Contact (name), Address, Special building, Phone number 1, Phone number 2 and Admin
     * additional info. Contact, address and phone 1 are required; phone 2, when given, must be a mobile number too.
     */
    private fun showDeliveryEdit(o: Order) {
        val ctx = requireContext()
        val text = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        val multi = text or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        fun field(hint: Int, value: String?, type: Int, max: Int) =
            ctx.plainField(getString(hint), 15, type, singleLine = type and InputType.TYPE_TEXT_FLAG_MULTI_LINE == 0).apply {
                filters = arrayOf(InputFilter.LengthFilter(max))
                setText(value.orEmpty())
            }
        val name = field(R.string.order_contact_hint, o.contactName, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS, NAME_MAX)
        val address = field(R.string.order_address_hint, o.address, multi, ADDRESS_MAX)
        val building = field(R.string.order_building_hint, o.building, multi, ADDRESS_MAX)
        val phone = field(R.string.order_phone_hint, o.contactPhone, InputType.TYPE_CLASS_PHONE, 11).mobileInput()
        val phone2 = field(R.string.order_phone2_hint, o.contactPhone2, InputType.TYPE_CLASS_PHONE, 11).mobileInput()
        val admin = field(R.string.order_admin_hint, o.adminInfo, multi, INFO_MAX)
        var location = ShootRegions.find(o.province, o.city, o.district)
        val locationValue = ctx.text(if (location.size == 3) location.locationLabel(ctx) else getString(R.string.address_select), 15, if (location.size == 3) UiColors.Title else UiColors.Grey)
        val locationBox = ctx.inputBox(locationValue, 40)
        locationBox.onClick {
            track(ctx.locationPicker(location) { picked ->
                location = picked
                locationValue.text = picked.locationLabel(ctx)
                locationValue.setTextColor(UiColors.Title)
            })
        }
        val fields = listOf(name, address, building, phone, phone2, admin)
        val boxes = fields.map { f -> ctx.inputBox(f, if (f === address || f === building || f === admin) 64 else 40) }
        val labels = listOf(R.string.order_contact_label, R.string.order_address, R.string.order_building,
            R.string.order_phone1, R.string.order_phone2, R.string.order_admin_info)
        val required = setOf(0, 1, 3)
        val error = ctx.text("", 12, UiColors.Price) { visibility = View.GONE }
        val (footer, _) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.save),
            onCancel = { view?.hideKeyboard(); closeModals() },
            onOk = {
                val v = fields.map { it.text.toString().trim() }
                // The first problem, top to bottom; its box turns red.
                val problems = listOf(
                    if (v[0].isEmpty()) R.string.order_contact_required else null,
                    if (v[1].isEmpty()) R.string.order_address_required else null,
                    null,
                    if (!com.healthplus.app.domain.Validation.MOBILE.matches(v[3])) R.string.order_phone_invalid else null,
                    if (v[4].isNotEmpty() && !com.healthplus.app.domain.Validation.MOBILE.matches(v[4])) R.string.order_phone2_invalid
                    else if (v[4].isNotEmpty() && v[4] == v[3]) R.string.order_phone2_same else null,
                    null,
                )
                boxes.zip(problems).forEach { (box, p) -> box.setError(p != null) }
                val locBad = location.size != 3
                locationBox.setError(locBad)
                val msg = if (locBad) R.string.addr_required else problems.firstOrNull { it != null }
                error.visibility = if (msg != null) View.VISIBLE else View.GONE
                if (msg != null) { error.setText(msg); return@footerButtons }
                view?.hideKeyboard()
                change({ repo.editDelivery(o.id, DeliveryInfo(v[0], v[1], v[2], v[3], v[4], v[5], country = "China", province = location[0].en, city = location[1].en, district = location[2].en)) }) {
                    closeModals()
                    Toast.makeText(ctx, R.string.order_saved, Toast.LENGTH_SHORT).show()
                    keepScroll { render() }
                }
            })
        showModal(editModal(R.string.order_edit_delivery, o) {
            labels.forEachIndexed { i, label ->
                // Required fields carry a red *.
                addView(fieldLabel(label, required = i in required), lp().apply { if (i > 0) topMargin = dp(10) })
                addView(boxes[i])
                if (i == 0) {
                    addView(fieldLabel(R.string.address_select, required = true), lp().apply { topMargin = dp(10) })
                    addView(locationBox)
                }
            }
            addView(error, lp().apply { topMargin = dp(8) })
        }.apply { addView(ctx.divider()); addView(footer) }, dismissOnBackdrop = false) {}
    }

    /**
     * Delivery time edit: a bottom sheet with three scroll wheels: date (today and the next [DAYS_AHEAD] days),
     * hour and minute (5-minute steps). Confirm refuses a time that is not later than now.
     */
    private fun pickDeliveryTime(o: Order) {
        val ctx = requireContext()
        val format = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
        val dayLabel = java.text.SimpleDateFormat("MM-dd EEE", java.util.Locale.getDefault())
        val today = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }
        val days = (0..DAYS_AHEAD).map { d -> (today.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_MONTH, d) } }
        // Start at the current delivery time when it is still ahead, otherwise an hour from now.
        val start = java.util.Calendar.getInstance().apply {
            val current = runCatching { format.parse(o.deliveryRequestAt) }.getOrNull()
            if (current != null && current.time > System.currentTimeMillis()) time = current else add(java.util.Calendar.HOUR_OF_DAY, 1)
        }
        fun wheel(labels: List<String>, value: Int, wrap: Boolean) = android.widget.NumberPicker(ctx).apply {
            minValue = 0
            maxValue = labels.lastIndex
            displayedValues = labels.toTypedArray()
            this.value = value.coerceIn(0, labels.lastIndex)
            wrapSelectorWheel = wrap
            // Scroll only: no keyboard for typing a value.
            descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        val dayIndex = days.indexOfFirst {
            it.get(java.util.Calendar.YEAR) == start.get(java.util.Calendar.YEAR) &&
                it.get(java.util.Calendar.DAY_OF_YEAR) == start.get(java.util.Calendar.DAY_OF_YEAR)
        }.coerceAtLeast(0)
        val date = wheel(days.mapIndexed { k, c -> if (k == 0) getString(R.string.order_today) else dayLabel.format(c.time) }, dayIndex, wrap = false)
        val hour = wheel((0..23).map { "%02d".format(it) }, start.get(java.util.Calendar.HOUR_OF_DAY), wrap = true)
        val minute = wheel((0 until 60 step 5).map { "%02d".format(it) }, (start.get(java.util.Calendar.MINUTE) + 4) / 5 % 12, wrap = true)
        val error = ctx.text(getString(R.string.order_time_past), 13, UiColors.Price) { gravity = Gravity.CENTER; visibility = View.GONE }
        lateinit var sheet: android.app.Dialog
        fun chosen() = (days[date.value].clone() as java.util.Calendar).apply {
            set(java.util.Calendar.HOUR_OF_DAY, hour.value)
            set(java.util.Calendar.MINUTE, minute.value * 5)
        }
        listOf(date, hour, minute).forEach { w -> w.setOnValueChangedListener { _, _, _ -> error.visibility = View.GONE } }
        val (footer, _) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.confirm),
            onCancel = { sheet.dismiss() },
            onOk = {
                val c = chosen()
                if (c.timeInMillis <= System.currentTimeMillis()) {
                    error.visibility = View.VISIBLE
                    return@footerButtons
                }
                change({ repo.editDeliveryTime(o.id, format.format(c.time)) }) {
                    sheet.dismiss()
                    Toast.makeText(ctx, R.string.order_saved, Toast.LENGTH_SHORT).show()
                    keepScroll { render() }
                }
            })
        val content = ctx.vertical {
            padDp(0, 16, 0, 8)
            addView(ctx.text(getString(R.string.order_time_title), 17, UiColors.Title, bold = true) { gravity = Gravity.CENTER }, lp())
            addView(ctx.horizontal {
                gravity = Gravity.CENTER
                padDp(16, 8)
                addView(date, lp(0, WRAP, 1.6f))
                addView(hour, lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
                addView(ctx.text(":", 20, UiColors.Title, bold = true), lp(WRAP, WRAP).apply { leftMargin = dp(4); rightMargin = dp(4) })
                addView(minute, lp(0, WRAP, 1f))
            })
            addView(error, lp().apply { bottomMargin = dp(8) })
            addView(footer)
        }
        sheet = track(ctx.bottomSheet(content))
    }

    /** Plain blue text button: no border, no box; a ripple when pressed. */
    private fun textButton(label: String, onClick: () -> Unit): View {
        val ctx = requireContext()
        return ctx.text(label, 14, UiColors.Blue, bold = true, maxLines = 1) {
            background = com.healthplus.app.ui.kit.selectableBorderless(ctx)
            setOnClickListener { onClick() }
        }
    }

    /** Modal body: title, the order number, then [content] (scrolls when the keyboard leaves little room). */
    private fun editModal(@StringRes title: Int, o: Order, content: LinearLayout.() -> Unit): LinearLayout {
        val ctx = requireContext()
        return ctx.vertical {
            addView(ctx.vertical {
                gravity = Gravity.CENTER_HORIZONTAL
                padDp(16, 16, 16, 8)
                addView(ctx.text(getString(title), 18, UiColors.Title, bold = true), lp(WRAP, WRAP))
                addView(ctx.text(getString(R.string.order_number, o.number), 13, UiColors.Grey), lp(WRAP, WRAP).apply { topMargin = dp(2) })
            })
            addView(ctx.vScroll(ctx.vertical { padDp(16, 4, 16, 14); content() }), lp(MATCH, WRAP, 1f))
        }
    }

    private fun fieldLabel(@StringRes label: Int, required: Boolean = false): View {
        val text = android.text.SpannableStringBuilder(getString(label))
        if (required) {
            val start = text.length
            text.append(" *")
            text.setSpan(android.text.style.ForegroundColorSpan(UiColors.Price), start, text.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return requireContext().text("", 13, UiColors.Grey) { padDp(0, 0, 0, 4); setText(text) }
    }

    /** Rebuild the page without jumping back to the top. */
    private fun keepScroll(rebuild: () -> Unit) {
        val y = scroll?.scrollY ?: 0
        rebuild()
        scroll?.post { scroll?.scrollTo(0, y) }
    }

    /** "Vitamin C 1000mg (60 tablets)" or, for several products, "… +2". */
    private fun productTitle(o: Order): String {
        val first = o.items.firstOrNull()?.name ?: getString(R.string.order_details)
        return if (o.items.size > 1) getString(R.string.order_product_more, first, o.items.size - 1) else first
    }

    /** White card with a bold title. */
    private fun section(@StringRes title: Int, content: LinearLayout.() -> Unit): View {
        val ctx = requireContext()
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 14)
            padDp(16, 14)
            addView(ctx.text(getString(title), 16, UiColors.Title, bold = true), lp().apply { bottomMargin = dp(8) })
            content()
        }
    }

    private fun LinearLayout.detailsSection(o: Order) {
        val ctx = requireContext()
        // Status and creation time are in the customer card above.
        addView(line(R.string.order_number_label, o.number))
        addView(line(R.string.order_accepted, o.acceptedAt ?: getString(R.string.order_not_accepted),
            if (o.acceptedAt == null) UiColors.Amber else UiColors.Title))
        addView(line(R.string.order_price, money(o.price), UiColors.Price, bold = true))
        addView(line(R.string.order_delivery_request, o.deliveryRequestAt))
        addView(line(R.string.order_reason, o.reason ?: "—", maxLines = Int.MAX_VALUE))
        // Order processing: printed, packed, shipped together, refunded (only what applies).
        o.printedAt?.let { addView(line(R.string.op_printed_line, if (o.printCount > 1) getString(R.string.op_printed_times, it, o.printCount) else it)) }
        o.packedAt?.let { addView(line(R.string.op_packed_line, o.packedBy?.let { by -> "$it · $by" } ?: it)) }
        o.shipmentNo?.let { addView(line(R.string.op_shipment_line, it, UiColors.Blue)) }
        delivererRow(o)
        if (o.refundedAmount > 0) addView(line(R.string.op_refunded_line, money(o.refundedAmount), UiColors.Price, bold = true))
    }

    /**
     * Newest first: a dot, what happened, when, and its note (a request's reason, a message). Long histories show
     * the newest [HISTORY_SHOWN] with Read more (the rest) / Show less below.
     */
    private fun LinearLayout.historySection(o: Order) {
        val ctx = requireContext()
        val events = o.history.reversed()
        val shown = if (historyOpen || events.size <= HISTORY_SHOWN) events else events.take(HISTORY_SHOWN)
        shown.forEachIndexed { i, e ->
            val newest = i == 0
            val last = i == shown.lastIndex
            addView(ctx.horizontal {
                gravity = Gravity.TOP
                addView(ctx.vertical {
                    gravity = Gravity.CENTER_HORIZONTAL
                    addView(View(ctx).apply { background = circle(if (newest) UiColors.Blue else UiColors.Border) },
                        lp(dp(10), dp(10)).apply { topMargin = dp(4) })
                    if (!last) addView(View(ctx).apply { setBackgroundColor(UiColors.Divider) }, lp(dp(2), 0, 1f))
                }, lp(dp(16), MATCH))
                addView(ctx.vertical {
                    padDp(0, 0, 0, if (last) 0 else 12)
                    // The date on top, then what happened in short ("Customer message: …").
                    addView(ctx.text(e.at, 14, if (newest) UiColors.Blue else UiColors.Title, bold = true))
                    val note = if (e.type == OrderEventType.DELIVERY_CHANGED) e.note?.let { getString(R.string.order_event_delivery_to, it) } else e.note
                    val summary = getString(e.type.label()) + (note?.let { ": $it" } ?: "")
                    addView(ctx.text(summary, 13, UiColors.Grey, maxLines = 3), lp().apply { topMargin = dp(2) })
                }, lp(0, WRAP, 1f).apply { leftMargin = dp(10) })
            })
        }
        if (events.size > HISTORY_SHOWN) {
            val label = if (historyOpen) getString(R.string.order_history_less)
            else getString(R.string.order_history_more, events.size - HISTORY_SHOWN)
            addView(ctx.horizontal {
                gravity = Gravity.CENTER
                background = ctx.pressable(UiColors.White, 12, UiColors.Border)
                addView(ctx.text(label, 13, UiColors.Blue, bold = true))
                addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Blue, 16).apply {
                    rotation = if (historyOpen) 180f else 0f
                }, lp(dp(16), dp(16)).apply { leftMargin = dp(4) })
                setOnClickListener {
                    historyOpen = !historyOpen
                    keepScroll { render() }
                }
            }, lp(MATCH, dp(36)).apply { topMargin = dp(12) })
        }
    }

    /** Each product: image on the left; name, product number, inventory ID, amount, unit price and price on the right. */
    private fun LinearLayout.productsSection(o: Order) {
        val ctx = requireContext()
        o.items.forEachIndexed { i, item ->
            if (i > 0) addView(ctx.divider(), lp(MATCH, 1).apply { topMargin = dp(12); bottomMargin = dp(12) })
            addView(ctx.horizontal {
                gravity = Gravity.TOP
                addView(ctx.productImage(item.product, 72), lp(dp(72), dp(72)))
                addView(ctx.vertical {
                    addView(ctx.text(item.name, 15, UiColors.Title, bold = true, maxLines = 2))
                    addView(line(R.string.order_item_number, item.product.number, labelDp = 84))
                    addView(line(R.string.order_item_inventory_id, item.inventoryId, labelDp = 84))
                    addView(line(R.string.order_item_amount, item.quantity.toString(), labelDp = 84))
                    if (item.returnedQuantity > 0) addView(line(R.string.op_returned_line, item.returnedQuantity.toString(), UiColors.Price, labelDp = 84))
                    addView(line(R.string.order_item_unit_price, money(item.unitPrice), labelDp = 84))
                    addView(line(R.string.order_item_price, money(item.price), UiColors.Price, bold = true, labelDp = 84))
                }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
            })
        }
    }

    /** Bottom card: sales price, delivery fee and the total, each with its amount on the right. */
    private fun priceCard(o: Order): View {
        val ctx = requireContext()
        fun row(@StringRes label: Int, value: String, total: Boolean = false) = ctx.horizontal {
            addView(ctx.text(getString(label), if (total) 15 else 14, if (total) UiColors.Title else UiColors.Grey, bold = total), lp(0, WRAP, 1f))
            addView(ctx.text(value, if (total) 18 else 14, if (total) UiColors.Price else UiColors.Title, bold = true))
        }
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 14)
            padDp(16, 14)
            addView(row(R.string.order_sales_price, money(o.salesPrice)))
            addView(row(R.string.order_delivery_fee, if (o.deliveryFee == 0.0) getString(R.string.order_fee_free) else money(o.deliveryFee)),
                lp().apply { topMargin = dp(8) })
            addView(ctx.divider(), lp(MATCH, 1).apply { topMargin = dp(12); bottomMargin = dp(12) })
            addView(row(R.string.order_total_price, money(o.price), total = true))
        }
    }

    /**
     * Deliverer: the name (or "Not assigned") with Assign / Change at the end. Before delivery Assign delivery allows it,
     * during delivery Change deliverer; once delivered the name stays and nothing can change it.
     */
    private fun LinearLayout.delivererRow(o: Order) {
        val ctx = requireContext()
        val delivering = o.status == OrderStatus.PROGRESSING && o.arrivedAt == null
        val editable = o.arrivedAt == null && (if (delivering) RoleAccess.changeDeliverer else RoleAccess.assignDeliverer)
        if (o.delivererName == null && !editable) return
        addView(ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.text(getString(R.string.order_deliverer), 13, UiColors.Grey), lp(ctx.dp(112), WRAP))
            addView(ctx.text(o.delivererName ?: getString(R.string.order_deliverer_none), 13,
                if (o.delivererName == null) UiColors.Amber else UiColors.Title, maxLines = 1), lp(0, WRAP, 1f))
            if (editable) addView(ctx.text(getString(if (o.delivererName == null) R.string.order_deliverer_assign else R.string.order_deliverer_change),
                13, UiColors.Blue, bold = true, maxLines = 1) {
                padDp(8, 4)
                background = com.healthplus.app.ui.kit.selectableBorderless(ctx)
                setOnClickListener { pickDeliverer(o) }
            })
            layoutParams = lp().apply { topMargin = ctx.dp(2) }
        })
    }

    /** Sheet of the shop's deliverers (with how many orders each is delivering now); the current one is ticked. */
    private fun pickDeliverer(o: Order) {
        viewLifecycleOwner.lifecycleScope.launch {
            val r = repo.delivererOptions()
            val ctx = context ?: return@launch
            if (view == null) return@launch
            val list = when (r) {
                is ApiResult.Failure -> { Toast.makeText(ctx, r.messageRes(), Toast.LENGTH_LONG).show(); return@launch }
                is ApiResult.Success -> r.data
            }
            var sheet: android.app.Dialog? = null
            val content = ctx.vertical {
                padDp(0, 12, 0, 16)
                addView(ctx.text(getString(R.string.order_deliverer_pick), 17, UiColors.Title, bold = true) { padDp(16, 4, 16, 8) })
                if (list.isEmpty()) addView(ctx.text(getString(R.string.order_deliverer_empty), 14, UiColors.Grey, maxLines = 4) { padDp(16, 8) })
                list.forEach { d ->
                    val current = d.id == o.delivererId
                    addView(ctx.horizontal {
                        gravity = Gravity.CENTER_VERTICAL
                        padDp(16, 10)
                        background = com.healthplus.app.ui.kit.selectable(ctx)
                        addView(ctx.vertical {
                            addView(ctx.text("${d.name} (${d.username})", 15, UiColors.Title, bold = current, maxLines = 1))
                            addView(ctx.text(listOfNotNull(d.phone, resources.getQuantityString(R.plurals.order_deliverer_busy, d.delivering, d.delivering))
                                .joinToString(" · "), 12, UiColors.Grey, maxLines = 1))
                        }, lp(0, WRAP, 1f))
                        if (current) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 20), lp(ctx.dp(20), ctx.dp(20)))
                        setOnClickListener {
                            sheet?.dismiss()
                            if (!current) change({ repo.setDeliverer(o.id, d.id) }) {
                                Toast.makeText(requireContext(), getString(R.string.order_deliverer_done, d.name), Toast.LENGTH_SHORT).show()
                                render()
                            }
                        }
                    })
                }
                // Take the assignment away (before delivery only: an order on its way needs someone).
                if (o.delivererId != null && o.status != OrderStatus.PROGRESSING) addView(ctx.text(getString(R.string.order_deliverer_remove), 14, UiColors.Price, bold = true) {
                    padDp(16, 12)
                    background = com.healthplus.app.ui.kit.selectable(ctx)
                    setOnClickListener {
                        sheet?.dismiss()
                        change({ repo.setDeliverer(o.id, null) }) { render() }
                    }
                })
            }
            sheet = track(ctx.bottomSheet(content))
        }
    }

    private fun line(@StringRes label: Int, value: String, color: Int = UiColors.Title, bold: Boolean = false, maxLines: Int = 1,
                     labelDp: Int = 112): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.TOP
            addView(ctx.text(getString(label), 13, UiColors.Grey), lp(ctx.dp(labelDp), WRAP))
            addView(ctx.text(value, 13, color, bold = bold, maxLines = maxLines), lp(0, WRAP, 1f))
            layoutParams = lp().apply { topMargin = ctx.dp(4) }
        }
    }

    private fun confirmCancel(o: Order) {
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_alert_circle,
            message = getString(R.string.order_cancel_confirm),
            detail = getString(R.string.order_number, o.number),
            confirmLabel = getString(R.string.order_cancel),
            cancelLabel = getString(R.string.cancel),
            onConfirm = {
                change({ repo.cancel(o.id) }) {
                    Toast.makeText(requireContext(), R.string.order_cancelled, Toast.LENGTH_SHORT).show()
                    nav.back()
                }
            },
        ))
    }

    private fun confirmAccept(o: Order) {
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_circle_check,
            message = getString(R.string.order_accept_confirm),
            detail = getString(R.string.order_number, o.number),
            confirmLabel = getString(R.string.order_accept),
            cancelLabel = getString(R.string.cancel),
            accent = UiColors.Blue,
            onConfirm = {
                change({ repo.accept(o.id) }) {
                    Toast.makeText(requireContext(), R.string.order_accept_done, Toast.LENGTH_SHORT).show()
                    render()
                }
            },
        ))
    }

    /** Delivery completed; orders shipped together complete together (the server does it, the note says so). */
    private fun confirmArrive(o: Order) {
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_circle_check,
            message = getString(R.string.order_complete_confirm),
            detail = getString(R.string.order_number, o.number) + (o.shipmentNo?.let { "\n" + getString(R.string.order_complete_shipment, it) } ?: "") +
                (if (!o.payment.paid) "\n" + getString(R.string.order_complete_cash) else ""),
            confirmLabel = getString(R.string.order_complete),
            cancelLabel = getString(R.string.cancel),
            accent = UiColors.Blue,
            onConfirm = {
                change({ repo.arrive(o.id) }) {
                    Toast.makeText(requireContext(), R.string.order_complete_done, Toast.LENGTH_SHORT).show()
                    render()
                }
            },
        ))
    }

    private fun confirmAwait(o: Order) {
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_clock,
            message = getString(R.string.order_await_confirm),
            detail = getString(R.string.order_number, o.number),
            confirmLabel = getString(R.string.order_awaiting_service),
            cancelLabel = getString(R.string.cancel),
            accent = UiColors.Blue,
            onConfirm = {
                change({ repo.awaitService(o.id) }) {
                    Toast.makeText(requireContext(), R.string.order_awaiting_done, Toast.LENGTH_SHORT).show()
                    render()
                }
            },
        ))
    }

    companion object {
        const val ARG_ID = "id"
        const val ARG_QUERY = "query"
        private const val KEY_HISTORY_OPEN = "history_open"
        private const val HISTORY_SHOWN = 3
        /** How far ahead a delivery time can be picked. */
        private const val DAYS_AHEAD = 30
        private const val INFO_MAX = 200
        private const val NAME_MAX = 20
        private const val ADDRESS_MAX = 120
        /** Mainland mobile number: 11 digits starting with 1. */
    }
}

private fun money(v: Double) = "¥%.2f".format(v)

@StringRes
private fun OrderEventType.label(): Int = when (this) {
    OrderEventType.CREATED -> R.string.order_event_created
    OrderEventType.PAID -> R.string.order_event_paid
    OrderEventType.ACCEPTED -> R.string.order_event_accepted
    OrderEventType.AWAITING_SERVICE -> R.string.order_event_awaiting
    OrderEventType.REQUESTED -> R.string.order_event_requested
    OrderEventType.MESSAGE -> R.string.order_event_message
    OrderEventType.DELIVERY_CHANGED -> R.string.order_event_delivery_changed
    OrderEventType.ORDER_EDITED -> R.string.order_event_edited
    OrderEventType.DELIVERY_INFO_EDITED -> R.string.order_event_delivery_info
    OrderEventType.PRODUCTS_EDITED -> R.string.order_event_products
    OrderEventType.ARRIVED -> R.string.order_event_arrived
    OrderEventType.CANCELED -> R.string.order_event_canceled
    OrderEventType.PRINTED -> R.string.order_event_printed
    OrderEventType.PACKED -> R.string.order_event_packed
    OrderEventType.SHIPMENT -> R.string.order_event_shipment
    OrderEventType.RETURNED -> R.string.order_event_returned
    OrderEventType.DELIVERER -> R.string.order_event_deliverer
    OrderEventType.RETURN_REQUESTED -> R.string.ev_return_requested
    OrderEventType.RETURN_REJECTED -> R.string.ev_return_rejected
    OrderEventType.RETURN_WITHDRAWN -> R.string.ev_return_withdrawn
}

@StringRes
internal fun PaymentMethod.label(): Int = when (this) {
    PaymentMethod.WECHAT -> R.string.pay_wechat
    PaymentMethod.ALIPAY -> R.string.pay_alipay
    PaymentMethod.CARD -> R.string.pay_card
    PaymentMethod.CASH_ON_DELIVERY -> R.string.pay_cod
}

@StringRes
internal fun DeliveryMethod.label(): Int = when (this) {
    DeliveryMethod.EXPRESS -> R.string.delivery_express
    DeliveryMethod.SAME_DAY -> R.string.delivery_same_day
    DeliveryMethod.PICKUP -> R.string.delivery_pickup
}
