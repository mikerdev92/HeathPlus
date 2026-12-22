package com.healthplus.app.ui.kit

import android.content.Context

import android.graphics.drawable.Drawable
import android.widget.ImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.FitCenter
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.Target
import com.healthplus.app.BuildConfig

/**
 * Display size for a picture from `/api/shop/media/{key}`. The backend serves a real smaller JPEG/PNG
 * for [SMALL] and [MEDIUM]; [LARGE] is the original file (no query).
 */
enum class PhotoSize(val token: String?) {
    SMALL("s"),
    MEDIUM("m"),
    LARGE(null),
}

/** How the bitmap is fitted into the view. */
enum class PhotoScale { FIT, CROP, FILL }

/**
 * Resolves an API path (`/api/shop/media/…`) or a full URL. [size] appends `?size=s|m` only on our
 * media paths so existing URLs stay valid.
 */
fun mediaUrl(url: String?, size: PhotoSize = PhotoSize.LARGE): String? {
    if (url.isNullOrBlank()) return null
    val resolved = if (url.startsWith("/")) BuildConfig.API_BASE_URL.trimEnd('/') + url else url
    return sizedMediaUrl(resolved, size)
}

/** Appends the size query on shop media URLs; leaves other hosts and [PhotoSize.LARGE] unchanged. */
fun sizedMediaUrl(resolved: String, size: PhotoSize): String {
    if (size.token == null || !resolved.contains("/api/shop/media/")) return resolved
    val sep = if ('?' in resolved) '&' else '?'
    return "$resolved${sep}size=${size.token}"
}

/**
 * Progressive load: the small thumbnail is shown at once (stretched to the view), then the
 * medium/large file crossfades in. Lists pass [PhotoSize.SMALL] so only the thumbnail is fetched.
 * A failed high-res request leaves the thumbnail in place.
 * [onShown] runs once, when the first picture (thumbnail or full) is on the view, e.g. to stop a shimmer.
 */
fun ImageView.loadPhoto(
    url: String?,
    size: PhotoSize = PhotoSize.SMALL,
    radiusDp: Int = 0,
    scale: PhotoScale = PhotoScale.FIT,
    onShown: (() -> Unit)? = null,
) {
    val full = mediaUrl(url, size)
    if (full == null) {
        Glide.with(this).clear(this)
        setImageDrawable(null)
        return
    }
    scaleType = when (scale) {
        PhotoScale.FIT -> ImageView.ScaleType.FIT_CENTER
        PhotoScale.CROP -> ImageView.ScaleType.CENTER_CROP
        PhotoScale.FILL -> ImageView.ScaleType.FIT_XY
    }
    val options = photoOptions(dp(radiusDp), scale)
    val glide = Glide.with(this)
    val thumbUrl = mediaUrl(url, PhotoSize.SMALL)
    val shown = onShown?.let { ShownOnce(it) }
    if (size == PhotoSize.SMALL || thumbUrl == null || thumbUrl == full) {
        glide.load(full).apply(options).transition(DrawableTransitionOptions.withCrossFade(120)).listener(shown).into(this)
        return
    }
    val thumb = glide.load(thumbUrl).apply(options).diskCacheStrategy(DiskCacheStrategy.AUTOMATIC).listener(shown)
    glide.load(full)
        .thumbnail(thumb)
        .apply(options)
        .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
        .transition(DrawableTransitionOptions.withCrossFade(280))
        .listener(if (shown == null) KeepThumbnailOnError else KeepThumbnailAndTell(shown))
        .into(this)
}

/** Fetches [url] at [size] into Glide's cache ahead of time (e.g. a slideshow's next picture), so it shows at once. */
fun Context.preloadPhoto(url: String?, size: PhotoSize) {
    val full = mediaUrl(url, size) ?: return
    Glide.with(this).load(full).diskCacheStrategy(DiskCacheStrategy.AUTOMATIC).preload()
}

/** Calls [block] the first time a picture is ready (or every load failed), on the main thread. */
private class ShownOnce(private val block: () -> Unit) : RequestListener<Drawable> {
    private var done = false
    fun fire() { if (!done) { done = true; block() } }
    override fun onLoadFailed(e: GlideException?, model: Any?, target: Target<Drawable>, isFirstResource: Boolean): Boolean {
        fire(); return false
    }
    override fun onResourceReady(
        resource: Drawable, model: Any, target: Target<Drawable>, dataSource: DataSource, isFirstResource: Boolean,
    ): Boolean { fire(); return false }
}

private class KeepThumbnailAndTell(private val shown: ShownOnce) : RequestListener<Drawable> {
    override fun onLoadFailed(e: GlideException?, model: Any?, target: Target<Drawable>, isFirstResource: Boolean): Boolean {
        shown.fire(); return !isFirstResource
    }
    override fun onResourceReady(
        resource: Drawable, model: Any, target: Target<Drawable>, dataSource: DataSource, isFirstResource: Boolean,
    ): Boolean { shown.fire(); return false }
}

private fun photoOptions(radiusPx: Int, scale: PhotoScale): RequestOptions {
    val fit = when (scale) {
        PhotoScale.CROP -> CenterCrop()
        else -> FitCenter()
    }
    val opts = RequestOptions().diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
    return if (radiusPx > 0) opts.transform(fit, RoundedCorners(radiusPx)) else opts.transform(fit)
}

/** Swallow a failed high-res load so Glide does not wipe the thumbnail already on the view. */
private object KeepThumbnailOnError : RequestListener<Drawable> {
    override fun onLoadFailed(e: GlideException?, model: Any?, target: Target<Drawable>, isFirstResource: Boolean): Boolean =
        !isFirstResource

    override fun onResourceReady(
        resource: Drawable, model: Any, target: Target<Drawable>, dataSource: DataSource, isFirstResource: Boolean,
    ): Boolean = false
}
