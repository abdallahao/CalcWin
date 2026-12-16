package calcwin.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import org.scilab.forge.jlatexmath.TeXConstants
import org.scilab.forge.jlatexmath.TeXFormula
import org.slf4j.LoggerFactory
import java.awt.Color as AwtColor
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/** Result of rendering one LaTeX formula. */
sealed interface LatexRender {
    /**
     * Rendered formula in physical pixels; [fontPx] and [density] allow the UI
     * to convert [widthPx]/[heightPx] back to device-independent size.
     */
    data class Bitmap(
        val image: ImageBitmap,
        val widthPx: Int,
        val heightPx: Int,
        val fontPx: Float,
        val density: Float,
    ) : LatexRender

    /** Plain-text fallback when JLaTeXMath rejects the formula (or rendering fails). */
    data class Fallback(val text: String) : LatexRender
}

/**
 * Offscreen JLaTeXMath renderer with an LRU [ImageBitmap] cache.
 *
 * JLaTeXMath paints through AWT `Graphics2D` into a `BufferedImage` (no window
 * involved). The resulting PNG is decoded by Skia into a Compose [ImageBitmap].
 * Rendering runs on a background dispatcher, never on the composition thread.
 *
 * HiDPI: callers pass the Compose density; the formula is rasterized at
 * `fontSizeSp * density` physical pixels and the UI displays it at
 * `widthPx / density` dp.
 *
 * Headless: tests and `--headless-check` run with `java.awt.headless=true`; the
 * GUI window needs AWT's window layer, so the desktop app itself does not force
 * headless mode (rendering is still fully offscreen).
 */
class LatexRenderer(
    private val maxEntries: Int = 128,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private data class CacheKey(
        val latex: String,
        val fontPx: Float,
        val argb: Int,
        val density: Float,
    )

    private val log = LoggerFactory.getLogger(LatexRenderer::class.java)
    private val lock = Any()
    private val cache = object : LinkedHashMap<CacheKey, LatexRender>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, LatexRender>?): Boolean =
            size > maxEntries
    }

    var cacheHits: Int = 0
        private set

    var cacheMisses: Int = 0
        private set

    val cacheSize: Int
        get() = synchronized(lock) { cache.size }

    fun clearCache() {
        synchronized(lock) {
            cache.clear()
            cacheHits = 0
            cacheMisses = 0
        }
    }

    fun renderSync(
        latex: String,
        fontSizeSp: Float,
        argb: Int,
        density: Float = 1f,
        fallbackText: String = "",
    ): LatexRender {
        val safeDensity = if (density.isFinite() && density > 0f) density else 1f
        val fontPx = quantize((fontSizeSp * safeDensity).coerceIn(8f, 160f))
        val key = CacheKey(latex, fontPx, argb, safeDensity)
        synchronized(lock) {
            cache[key]?.let {
                cacheHits++
                return it
            }
            cacheMisses++
        }
        val result = renderUncached(latex, fontPx, argb, safeDensity, fallbackText)
        synchronized(lock) {
            cache[key] = result
        }
        return result
    }

    suspend fun render(
        latex: String,
        fontSizeSp: Float,
        argb: Int,
        density: Float = 1f,
        fallbackText: String = "",
    ): LatexRender = withContext(dispatcher) { renderSync(latex, fontSizeSp, argb, density, fallbackText) }

    private fun renderUncached(
        latex: String,
        fontPx: Float,
        argb: Int,
        density: Float,
        fallbackText: String,
    ): LatexRender {
        if (latex.isBlank()) return LatexRender.Fallback(fallbackText)
        return try {
            val formula = TeXFormula(latex)
            val icon = formula.createTeXIcon(TeXConstants.STYLE_DISPLAY, fontPx)
            icon.setForeground(AwtColor(argb, true))
            val pad = maxOf(2, (fontPx * 0.15f).toInt())
            val width = icon.iconWidth + pad * 2
            val height = icon.iconHeight + pad * 2
            if (width <= 0 || height <= 0 || width > MAX_WIDTH_PX || height > MAX_HEIGHT_PX) {
                log.warn("LaTeX formula too large to render ({}x{}): {}", width, height, latex.take(120))
                return LatexRender.Fallback(fallbackText)
            }
            val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
            val g2d = image.createGraphics()
            try {
                g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
                g2d.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
                g2d.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
                g2d.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
                icon.paintIcon(null, g2d, pad, pad)
            } finally {
                g2d.dispose()
            }
            val bytes = ByteArrayOutputStream().use { out ->
                if (!ImageIO.write(image, "png", out)) {
                    return LatexRender.Fallback(fallbackText)
                }
                out.toByteArray()
            }
            val bitmap = SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
            LatexRender.Bitmap(bitmap, width, height, fontPx, density)
        } catch (t: Throwable) {
            log.debug("JLaTeXMath render failed for '{}': {}", latex.take(120), t.toString())
            LatexRender.Fallback(fallbackText.ifEmpty { latex })
        }
    }

    private fun quantize(value: Float): Float = kotlin.math.round(value * 4f) / 4f

    companion object {
        private const val MAX_WIDTH_PX = 8000
        private const val MAX_HEIGHT_PX = 4000
    }
}
