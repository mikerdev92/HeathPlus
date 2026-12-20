package com.healthplus.media.files

import org.springframework.stereotype.Component
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.ImageIO
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Serves small / medium JPEGs or PNGs from the original bytes in [media_files]. The original URL
 * (no `size`) is unchanged; `?size=s` and `?size=m` are extra, cached on disk.
 */
@Component
class MediaVariants {
    private val dir: Path = Files.createDirectories(Path.of(System.getProperty("java.io.tmpdir"), "healthplus-media"))
    private val locks = ConcurrentHashMap<String, Any>()

    fun bytes(key: String, contentType: String, original: ByteArray, size: String?): ByteArray {
        val max = edge(size) ?: return original
        val cache = dir.resolve("${key.replace(Regex("[^A-Za-z0-9._-]"), "_")}-$max")
        val lock = locks.computeIfAbsent("$key-$max") { Any() }
        synchronized(lock) {
            if (Files.isRegularFile(cache)) return Files.readAllBytes(cache)
            val scaled = scale(original, contentType, max) ?: return original
            Files.write(cache, scaled)
            return scaled
        }
    }

    fun tag(key: String, size: String?): String = edge(size)?.let { "\"$key-$it\"" } ?: "\"$key\""

    companion object {
        const val SMALL = 320
        const val MEDIUM = 960

        fun edge(size: String?): Int? = when (size?.lowercase()) {
            "s" -> SMALL
            "m" -> MEDIUM
            else -> null
        }
    }
}

private fun scale(original: ByteArray, contentType: String, maxEdge: Int): ByteArray? {
    val src = runCatching { ImageIO.read(ByteArrayInputStream(original)) }.getOrNull() ?: return null
    val long = max(src.width, src.height)
    if (long <= maxEdge) return original
    val ratio = maxEdge.toDouble() / long
    val w = (src.width * ratio).roundToInt().coerceAtLeast(1)
    val h = (src.height * ratio).roundToInt().coerceAtLeast(1)
    val png = contentType.contains("png", ignoreCase = true)
    val dest = BufferedImage(w, h, if (png && src.colorModel.hasAlpha()) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
    val g = dest.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
    if (!png) {
        g.color = java.awt.Color.WHITE
        g.fillRect(0, 0, w, h)
    }
    g.drawImage(src, 0, 0, w, h, null)
    g.dispose()
    val out = ByteArrayOutputStream()
    if (!ImageIO.write(dest, if (png) "png" else "jpg", out)) return null
    val bytes = out.toByteArray()
    return if (bytes.isEmpty()) null else bytes
}
