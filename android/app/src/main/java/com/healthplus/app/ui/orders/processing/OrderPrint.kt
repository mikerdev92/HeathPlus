package com.healthplus.app.ui.orders.processing

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.print.PrintAttributes
import android.print.PrintJob
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import com.healthplus.app.R
import com.healthplus.app.data.remote.shop.OrderDto
import com.healthplus.app.data.remote.shop.ProcessingSummaryDto
import com.healthplus.app.data.shop.IsoTime
import com.healthplus.app.ui.orders.label
import java.util.Locale

/**
 * The printed order document (delivery note and packing list): shop header, order number and times, who receives it
 * and where, payment, the products with a tick box each, totals and notes. One page per order. Printed through the
 * phone's print service (Wi-Fi / cloud printers or Save as PDF), which works from Android 4.4.
 */
object OrderPrint {
    /** The document of [orders]; Poppins from the app's own fonts. */
    fun html(ctx: Context, shop: ProcessingSummaryDto, orders: List<OrderDto>): String {
        fun s(id: Int, vararg args: Any) = esc(ctx.getString(id, *args))
        val pages = orders.joinToString("") { o ->
            val rows = o.items.joinToString("") { i ->
                val left = i.quantity - i.returnedQuantity
                "<tr><td class=box>&#9744;</td><td>${esc(i.name)}<div class=sub>${esc(i.productNo)} · ${esc(i.inventoryId)}</div></td>" +
                    "<td class=num>$left</td><td class=num>${money(i.unitPrice)}</td><td class=num>${money(i.unitPrice * left)}</td></tr>"
            }
            val address = listOfNotNull(o.address, o.building).joinToString(" ")
            """
            <section>
              <header>
                <div><div class=shop>${esc(shop.shopName)}</div><div class=sub>${esc(listOfNotNull(shop.shopPhone, shop.shopAddress).joinToString(" · "))}</div></div>
                <div class=right><div class=title>${s(R.string.op_doc_title)}</div><div class=no>${esc(o.number)}</div></div>
              </header>
              ${o.shipmentNo?.let { "<div class=ship>${s(R.string.op_doc_shipment, it)}</div>" } ?: ""}
              <table class=info>
                <tr><th>${s(R.string.op_doc_contact)}</th><td>${esc(o.contactName)} · ${esc(o.contactPhone)}${o.contactPhone2?.let { " / " + esc(it) } ?: ""}</td></tr>
                <tr><th>${s(R.string.op_doc_address)}</th><td>${esc(address)}</td></tr>
                <tr><th>${s(R.string.op_doc_created)}</th><td>${esc(IsoTime.localMinute(o.createdAt))}</td></tr>
                <tr><th>${s(R.string.op_doc_delivery)}</th><td>${esc(IsoTime.localMinute(o.deliveryRequestAt))}</td></tr>
                <tr><th>${s(R.string.op_doc_payment)}</th><td>${esc(payment(ctx, o.paymentMethod))} · ${s(if (o.paid) R.string.op_doc_paid else R.string.op_doc_unpaid)}</td></tr>
              </table>
              <table class=items>
                <tr><th></th><th>${s(R.string.op_doc_product)}</th><th class=num>${s(R.string.op_doc_qty)}</th><th class=num>${s(R.string.op_doc_unit)}</th><th class=num>${s(R.string.op_doc_amount)}</th></tr>
                $rows
              </table>
              <table class=totals>
                <tr><th>${s(R.string.order_sales_price)}</th><td>${money(o.salesPrice)}</td></tr>
                <tr><th>${s(R.string.order_delivery_fee)}</th><td>${money(o.deliveryFee)}</td></tr>
                <tr class=total><th>${s(R.string.order_total_price)}</th><td>${money(o.price)}</td></tr>
              </table>
              ${o.additionalInfo?.let { "<p><b>${s(R.string.order_additional_info)}:</b> ${esc(it)}</p>" } ?: ""}
              ${o.adminInfo?.let { "<p><b>${s(R.string.order_admin_info)}:</b> ${esc(it)}</p>" } ?: ""}
              <footer><span>${s(R.string.op_doc_packed_by)} ____________</span><span>${s(R.string.op_doc_received_by)} ____________</span></footer>
            </section>
            """
        }
        return """<!DOCTYPE html><html><head><meta charset="utf-8"><style>
            @font-face { font-family: Poppins; src: url('file:///android_res/font/poppins_regular.ttf'); }
            @font-face { font-family: Poppins; font-weight: bold; src: url('file:///android_res/font/poppins_bold.ttf'); }
            body { font-family: Poppins, sans-serif; font-size: 11pt; color: #111; margin: 0; }
            section { page-break-after: always; padding: 8mm; }
            section:last-child { page-break-after: auto; }
            header { display: flex; justify-content: space-between; border-bottom: 2px solid #111; padding-bottom: 6px; }
            .shop { font-size: 16pt; font-weight: bold; } .title { font-weight: bold; } .no { font-size: 14pt; font-weight: bold; }
            .right { text-align: right; } .sub { color: #555; font-size: 9pt; }
            .ship { margin-top: 6px; padding: 4px 8px; border: 1px dashed #111; display: inline-block; }
            table { width: 100%; border-collapse: collapse; margin-top: 8px; }
            .info th { text-align: left; width: 28%; color: #555; font-weight: normal; padding: 2px 0; vertical-align: top; }
            .items th { text-align: left; border-bottom: 1px solid #111; padding: 4px; }
            .items td { border-bottom: 1px solid #ddd; padding: 4px; vertical-align: top; }
            .num { text-align: right; white-space: nowrap; } .box { width: 18px; font-size: 14pt; }
            .totals { width: 50%; margin-left: 50%; } .totals th { text-align: left; font-weight: normal; } .totals td { text-align: right; }
            .total th, .total td { font-weight: bold; border-top: 1px solid #111; padding-top: 4px; }
            footer { display: flex; justify-content: space-between; margin-top: 18px; color: #555; }
            </style></head><body>$pages</body></html>"""
    }

    /**
     * Opens the print dialog for [html]. The WebView must live until the job is spooled, so it is kept in [holder]
     * by the caller. Returns the job (null when the phone has no print service or no print screen).
     */
    @SuppressLint("SetJavaScriptEnabled")
    fun print(ctx: Context, jobName: String, html: String, holder: (WebView?) -> Unit, onJob: (PrintJob?) -> Unit) {
        val web = WebView(ctx)
        holder(web)
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                val manager = ctx.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                if (manager == null) { onJob(null); return }
                @Suppress("DEPRECATION")
                val adapter = if (Build.VERSION.SDK_INT >= 21) view.createPrintDocumentAdapter(jobName) else view.createPrintDocumentAdapter()
                val attributes = PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build()
                // A device without the system print screen (some emulators and stripped-down phones) throws here
                // instead of returning: tell the caller there is no print service rather than closing the app.
                val job = try {
                    manager.print(jobName, adapter, attributes)
                } catch (_: android.content.ActivityNotFoundException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
                onJob(job)
            }
        }
        // file:///android_res/ lets the page use the bundled Poppins font.
        web.loadDataWithBaseURL("file:///android_res/", html, "text/html", "UTF-8", null)
    }

    private fun payment(ctx: Context, method: String): String =
        runCatching { ctx.getString(com.healthplus.app.domain.PaymentMethod.valueOf(method).label()) }.getOrDefault(method)

    private fun money(v: Double) = "¥" + String.format(Locale.US, "%,.2f", v)

    private fun esc(v: String) = v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
