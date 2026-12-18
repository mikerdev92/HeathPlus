package com.healthplus.app.ui.kit

import android.content.Context
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import com.healthplus.app.R
import com.healthplus.app.ui.messageRes

/** Centered message with a Retry button, for a section or page that could not load and has nothing saved. */
fun Context.loadFailedBox(message: String = getString(R.string.load_failed), onRetry: () -> Unit): View = vertical {
    gravity = Gravity.CENTER
    padDp(16)
    addView(text(message, 14, UiColors.Grey) { gravity = Gravity.CENTER }, lp(MATCH, WRAP))
    addView(outlineButton(getString(R.string.retry), UiColors.Blue, heightDp = 36, sizeSp = 14, onClick = onRetry),
        lp(WRAP, WRAP).apply { topMargin = dp(12) })
}

/** Thin amber strip: "Offline — showing data saved 5 minutes ago". Tapping it retries. */
fun Context.offlineStrip(onRetry: () -> Unit): android.widget.TextView = text("", 12, tone(0xFF8A5A00.toInt()), maxLines = 2) {
    setBackgroundColor(tone(0xFFFFF4D6.toInt()))
    padDp(12, 6, 12, 6)
    visibility = View.GONE
    onClick { onRetry() }
}

/** Shows [strip] with the saved time, or hides it when [savedAt] is null. */
fun android.widget.TextView.showOffline(savedAt: Long?) {
    visibility = if (savedAt == null) View.GONE else View.VISIBLE
    if (savedAt != null) {
        val ago = DateUtils.getRelativeTimeSpanString(savedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
        text = context.getString(R.string.offline_cached, ago)
    }
}

/**
 * Status bar for a screen backed by a [com.healthplus.app.data.remote.Synced] area: the offline strip over saved
 * data, or a "could not load" box with Retry when nothing was ever loaded. Add it above the page's content.
 */
fun androidx.fragment.app.Fragment.syncStatusView(
    status: kotlinx.coroutines.flow.Flow<com.healthplus.app.data.remote.SyncStatus>,
    onRetry: () -> Unit,
): View {
    val ctx = requireContext()
    val strip = ctx.offlineStrip(onRetry)
    val failed = ctx.vertical { visibility = View.GONE }
    val box = ctx.vertical {
        addView(strip, lp(MATCH, WRAP))
        addView(failed, lp(MATCH, WRAP))
    }
    collect(status) { s ->
        val f = s.failure
        strip.showOffline(if (f != null && s.hasData) (s.savedAt ?: System.currentTimeMillis()) else null)
        failed.removeAllViews()
        failed.visibility = if (f != null && !s.hasData && !s.loading) View.VISIBLE else View.GONE
        if (f != null && !s.hasData) failed.addView(ctx.loadFailedBox(ctx.getString(f.messageRes()), onRetry), lp(MATCH, WRAP))
    }
    return box
}

/** True when the server queued the write for Administration Department approval. */
fun Any?.isPendingChange(): Boolean {
    fun reviewOf(v: Any?): String? = when (v) {
        null -> null
        is List<*> -> v.firstNotNullOfOrNull { reviewOf(it) }
        is kotlinx.serialization.json.JsonObject -> v["review"]?.let { el ->
            (el as? kotlinx.serialization.json.JsonPrimitive)?.content ?: el.toString().trim('"')
        }
        is Map<*, *> -> v["review"]?.toString()
        else -> runCatching {
            v.javaClass.methods.firstOrNull { it.name == "getReview" && it.parameterCount == 0 }?.invoke(v) as? String
        }.getOrNull()
    }
    return reviewOf(this) == "PENDING"
}

/** Shows a failed write's reason, "sent for approval" when queued, or [ok] (when given) on success. */
fun android.content.Context.toastResult(r: com.healthplus.app.core.ApiResult<*>, @androidx.annotation.StringRes ok: Int? = null) {
    val res = when (r) {
        is com.healthplus.app.core.ApiResult.Failure -> r.messageRes()
        is com.healthplus.app.core.ApiResult.Success -> if (r.data.isPendingChange()) com.healthplus.app.R.string.change_sent else ok ?: return
        else -> return
    }
    android.widget.Toast.makeText(this, res, android.widget.Toast.LENGTH_SHORT).show()
}
