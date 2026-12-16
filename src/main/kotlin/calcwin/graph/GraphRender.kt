package calcwin.graph

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/** Graph palette for light/dark graph themes (ARGB). Shared by the Compose canvas and the PNG exporter. */
data class GraphTheme(
    val dark: Boolean,
    val background: Int,
    val plotBackground: Int,
    val grid: Int,
    val gridMinor: Int,
    val axis: Int,
    val tickText: Int,
    val labelText: Int,
    val legendBackground: Int,
    val legendBorder: Int,
    val markerRoot: Int,
    val markerExtremum: Int,
    val markerIntersection: Int,
    val markerInflection: Int,
    val markerOutline: Int,
    val errorText: Int,
    val traceColor: Int,
    val derivativeAlpha: Int,
) {
    fun colorOf(kind: MarkerKind): Int = when (kind) {
        MarkerKind.ROOT -> markerRoot
        MarkerKind.MAX, MarkerKind.MIN -> markerExtremum
        MarkerKind.INTERSECTION -> markerIntersection
        MarkerKind.INFLECTION -> markerInflection
    }
}

val GRAPH_THEME_DARK: GraphTheme = GraphTheme(
    dark = true,
    background = 0xFF0C1218.toInt(),
    plotBackground = 0xFF0F1720.toInt(),
    grid = 0xFF1E2B37.toInt(),
    gridMinor = 0xFF16212B.toInt(),
    axis = 0xFF93A7B8.toInt(),
    tickText = 0xFF9FB0BF.toInt(),
    labelText = 0xFFE3EAF0.toInt(),
    legendBackground = 0xE6141E28.toInt(),
    legendBorder = 0xFF2B3B49.toInt(),
    markerRoot = 0xFFFFD54F.toInt(),
    markerExtremum = 0xFF7ED88A.toInt(),
    markerIntersection = 0xFFFF7FB0.toInt(),
    markerInflection = 0xFFC08BE8.toInt(),
    markerOutline = 0xFF0C1218.toInt(),
    errorText = 0xFFFF8A80.toInt(),
    traceColor = 0xFFE8F1F8.toInt(),
    derivativeAlpha = 205,
)

val GRAPH_THEME_LIGHT: GraphTheme = GraphTheme(
    dark = false,
    background = 0xFFF4F8FB.toInt(),
    plotBackground = 0xFFFFFFFF.toInt(),
    grid = 0xFFDDE6EE.toInt(),
    gridMinor = 0xFFEEF3F7.toInt(),
    axis = 0xFF566673.toInt(),
    tickText = 0xFF4A5966.toInt(),
    labelText = 0xFF14202A.toInt(),
    legendBackground = 0xF2FFFFFF.toInt(),
    legendBorder = 0xFFC5D2DC.toInt(),
    markerRoot = 0xFFD99400.toInt(),
    markerExtremum = 0xFF2E7D32.toInt(),
    markerIntersection = 0xFFC2185B.toInt(),
    markerInflection = 0xFF7B1FA2.toInt(),
    markerOutline = 0xFFFFFFFF.toInt(),
    errorText = 0xFFB3261E.toInt(),
    traceColor = 0xFF17232D.toInt(),
    derivativeAlpha = 200,
)

fun graphTheme(dark: Boolean): GraphTheme = if (dark) GRAPH_THEME_DARK else GRAPH_THEME_LIGHT

/** Tick generation, axis-number formatting and coordinate formatting shared by UI and PNG. */
object GraphTicks {
    private val NICE = doubleArrayOf(1.0, 2.0, 2.5, 5.0, 10.0)

    /** A "nice" axis step (1, 2, 2.5, 5 × 10^k) targeting roughly [targetCount] intervals. */
    fun niceStep(range: Double, targetCount: Int): Double {
        val safeRange = if (range.isFinite() && range > 0.0) range else 1.0
        val raw = safeRange / max(1, targetCount)
        val exponent = floor(log10(raw))
        val magnitude = 10.0.pow(exponent)
        val normalized = raw / magnitude
        val chosen = NICE.firstOrNull { normalized <= it + 1e-9 } ?: 10.0
        return chosen * magnitude
    }

    /** Tick values within [min, max] (inclusive), rounded so labels do not show float dust. */
    fun ticks(min: Double, max: Double, targetCount: Int = 8): List<Double> {
        if (!min.isFinite() || !max.isFinite() || max <= min) return emptyList()
        val step = niceStep(max - min, targetCount)
        if (!step.isFinite() || step <= 0.0) return emptyList()
        val first = ceil(min / step - 1e-9).toLong()
        val last = floor(max / step + 1e-9).toLong()
        if (last - first > 200) return emptyList()
        val out = ArrayList<Double>()
        var k = first
        while (k <= last) {
            var v = k * step
            // Snap float dust: round to 10 significant decimals relative to the step.
            v = BigDecimal.valueOf(v).setScale(10, RoundingMode.HALF_UP).stripTrailingZeros().toDouble()
            if (v == 0.0) v = 0.0 // normalise -0.0
            out += v
            k++
        }
        return out
    }

    /** Formats a tick value with just enough decimals for the axis step. */
    fun formatTick(value: Double, step: Double): String {
        if (!value.isFinite()) return ""
        if (abs(value) < abs(step) * 1e-6) return "0"
        val av = abs(value)
        if (av >= 1e7 || (av > 0.0 && av < 1e-4)) {
            return String.format(Locale.US, "%.1e", value)
        }
        val decimals = decimalsFor(step)
        val text = BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        return if (text == "-0") "0" else text
    }

    fun decimalsFor(step: Double): Int {
        if (!step.isFinite() || step <= 0.0) return 2
        val exponent = floor(log10(step))
        val normalized = step / 10.0.pow(exponent)
        var decimals = max(0, -exponent.toInt())
        if (abs(normalized - 2.5) < 1e-6) decimals += 1
        return decimals.coerceIn(0, 10)
    }

    /** Formats a coordinate for trace readouts and marker labels (up to 3 decimals, no trailing zeros). */
    fun formatCoord(value: Double): String {
        if (!value.isFinite()) return if (value.isNaN()) "undefined" else (if (value > 0) "∞" else "-∞")
        if (abs(value) < 0.0005) return "0"
        val rounded = BigDecimal.valueOf(value).setScale(3, RoundingMode.HALF_UP).stripTrailingZeros()
        if (rounded.compareTo(BigDecimal.ZERO) == 0) return "0"
        if (abs(rounded.toDouble()) >= 1e6) return String.format(Locale.US, "%.3g", rounded.toDouble())
        return rounded.toPlainString()
    }

    /** Full-precision round-trippable number for XML attributes. */
    fun formatNumber(value: Double): String {
        if (!value.isFinite()) return "0"
        if (value == 0.0) return "0"
        if (value == Math.rint(value) && abs(value) < 1e15) return Math.rint(value).toLong().toString()
        val text = value.toString()
        return if (text.endsWith(".0")) text.dropLast(2) else text
    }

    /** Human-friendly readout with 4 significant-ish decimals. */
    fun formatReadout(value: Double): String {
        if (!value.isFinite()) return if (value.isNaN()) "undefined" else (if (value > 0) "∞" else "-∞")
        if (abs(value) < 1e-9) return "0"
        if (abs(value) >= 1e6 || abs(value) < 1e-4) return String.format(Locale.US, "%.4e", value)
        val rounded = BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (rounded.compareTo(BigDecimal.ZERO) == 0) "0" else rounded.toPlainString()
    }
}

/** Legend entry derived from a drawable item (and its derivative). */
data class LegendEntry(
    val itemId: String,
    val label: String,
    val color: Int,
    val dashed: Boolean = false,
    val kind: GraphItemKind = GraphItemKind.CARTESIAN,
)

/** Builds the legend from a workspace's active drawable items. */
object GraphLegend {
    fun entries(workspace: GraphWorkspace): List<LegendEntry> {
        val out = ArrayList<LegendEntry>()
        for (item in workspace.items) {
            if (!item.isDrawable || !item.active) continue
            val label = item.legendLabel()
            if (label.isNotBlank()) out += LegendEntry(item.id, label, item.color, dashed = false, kind = item.kind)
            if (item.kind == GraphItemKind.CARTESIAN && item.showDerivative) {
                val deriv = item.derivativeExpression?.takeIf { it.isNotBlank() } ?: "d/dx"
                val base = item.name.ifBlank { "y" }
                out += LegendEntry(item.id, "$base derivative: $deriv", item.color, dashed = true, kind = item.kind)
            }
        }
        return out
    }
}

/** Layout constants shared by canvas and PNG (in dp / px at 1x). */
object GraphLayout {
    const val MARGIN_LEFT = 58f
    const val MARGIN_RIGHT = 18f
    const val MARGIN_TOP = 16f
    const val MARGIN_BOTTOM = 40f
    const val LEGEND_PADDING = 8f
    const val LEGEND_ROW = 18f
    const val LEGEND_SWATCH = 18f
    const val LEGEND_GAP = 7f

    data class PlotRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top
    }

    /** Plot area inside a canvas of [width]×[height] (px or dp). */
    fun plotRect(width: Float, height: Float, scale: Float = 1f): PlotRect {
        val left = MARGIN_LEFT * scale
        val right = width - MARGIN_RIGHT * scale
        val top = MARGIN_TOP * scale
        val bottom = height - MARGIN_BOTTOM * scale
        return PlotRect(left, top, max(left + 10f, right), max(top + 10f, bottom))
    }
}

/** Maps world coordinates to a plot-local pixel rect and back. */
data class GraphTransform(
    val viewport: GraphViewport,
    val width: Float,
    val height: Float,
) {
    fun xToPx(x: Double): Float = ((x - viewport.minX) / viewport.width * width).toFloat()

    fun yToPx(y: Double): Float = height - ((y - viewport.minY) / viewport.height * height).toFloat()

    fun pxToX(px: Float): Double = viewport.minX + px.toDouble() / width * viewport.width

    fun pxToY(py: Float): Double = viewport.minY + (height - py).toDouble() / height * viewport.height

    fun worldToScreen(x: Double, y: Double): ScreenPoint = ScreenPoint(xToPx(x), yToPx(y))

    fun screenToWorld(x: Float, y: Float): WorldPoint = WorldPoint(pxToX(x), pxToY(y))

    /** True when a world point is inside the viewport (with a small tolerance). */
    fun visible(x: Double, y: Double, marginFraction: Double = 0.0): Boolean {
        val mx = viewport.width * marginFraction
        val my = viewport.height * marginFraction
        return x >= viewport.minX - mx && x <= viewport.maxX + mx && y >= viewport.minY - my && y <= viewport.maxY + my
    }

    companion object {
        fun of(viewport: GraphViewport, width: Float, height: Float): GraphTransform =
            GraphTransform(viewport.sanitized(), max(1f, width), max(1f, height))
    }
}

data class ScreenPoint(val x: Float, val y: Float)
data class WorldPoint(val x: Double, val y: Double)

/** Viewport maths: pan, cursor-anchored zoom, fit-to-bounds and reset. */
object GraphViewportMath {
    /** Pans the viewport by a screen-space drag delta (dx right, dy down). */
    fun pan(viewport: GraphViewport, dxPx: Float, dyPx: Float, width: Float, height: Float): GraphViewport {
        if (width <= 0f || height <= 0f) return viewport
        val v = viewport.sanitized()
        val dxWorld = dxPx.toDouble() / width * v.width
        val dyWorld = dyPx.toDouble() / height * v.height
        // Dragging right moves the content right (window shifts left); dragging down moves the
        // content down (screen y grows downward, so the window shifts up in world coordinates).
        return v.copy(
            minX = v.minX - dxWorld,
            maxX = v.maxX - dxWorld,
            minY = v.minY + dyWorld,
            maxY = v.maxY + dyWorld,
        )
    }

    /**
     * Zooms by [factor] (> 1 zooms in, < 1 zooms out) keeping the world point
     * under ([anchorPxX], [anchorPxY]) fixed. When [independentZoom] is off the Y
     * range is derived from the X range and the plot aspect ratio.
     */
    fun zoomAt(
        viewport: GraphViewport,
        factor: Double,
        anchorPxX: Float,
        anchorPxY: Float,
        width: Float,
        height: Float,
    ): GraphViewport {
        if (!factor.isFinite() || factor <= 0.0 || width <= 0f || height <= 0f) return viewport
        val v = viewport.sanitized()
        val f = factor.coerceIn(0.02, 50.0)
        val anchorX = v.minX + anchorPxX.toDouble() / width * v.width
        val anchorY = v.minY + (height - anchorPxY).toDouble() / height * v.height
        val newXSpan = (v.width / f).coerceIn(1e-9, 1e12)
        val newYSpan = if (v.independentZoom) {
            (v.height / f).coerceIn(1e-9, 1e12)
        } else {
            (newXSpan * (height.toDouble() / width.toDouble())).coerceIn(1e-9, 1e12)
        }
        val fx = newXSpan / v.width
        val fy = newYSpan / v.height
        return v.copy(
            minX = anchorX - (anchorX - v.minX) * fx,
            maxX = anchorX + (v.maxX - anchorX) * fx,
            minY = anchorY - (anchorY - v.minY) * fy,
            maxY = anchorY + (v.maxY - anchorY) * fy,
        )
    }

    /** Resets the window to the default [-10, 10] × [-6, 6] view, keeping appearance/parameter settings. */
    fun reset(viewport: GraphViewport): GraphViewport = viewport.copy(minX = -10.0, maxX = 10.0, minY = -6.0, maxY = 6.0)

    /**
     * Expands [bounds] by [paddingFraction] and enforces the plot aspect ratio
     * (width / height). The result always contains the original bounds.
     */
    fun fitBounds(bounds: WorldBounds, aspect: Float = 20f / 12f, paddingFraction: Double = 0.12): WorldBounds {
        val safeAspect = if (aspect.isFinite() && aspect > 0.05f) aspect.toDouble() else 20.0 / 12.0
        var minX = bounds.minX
        var maxX = bounds.maxX
        var minY = bounds.minY
        var maxY = bounds.maxY
        if (!minX.isFinite() || !maxX.isFinite()) { minX = -10.0; maxX = 10.0 }
        if (!minY.isFinite() || !maxY.isFinite()) { minY = -6.0; maxY = 6.0 }
        if (maxX - minX < 1e-6) { minX -= 1.0; maxX += 1.0 }
        if (maxY - minY < 1e-6) { minY -= 1.0; maxY += 1.0 }
        var w = (maxX - minX)
        var h = (maxY - minY)
        val pad = paddingFraction.coerceIn(0.0, 0.5)
        w *= (1.0 + 2.0 * pad)
        h *= (1.0 + 2.0 * pad)
        val cx = (minX + maxX) / 2.0
        val cy = (minY + maxY) / 2.0
        // Enforce aspect: y span = x span / aspect.
        if (w / h < safeAspect) {
            w = h * safeAspect
        } else {
            h = w / safeAspect
        }
        return WorldBounds(cx - w / 2.0, cx + w / 2.0, cy - h / 2.0, cy + h / 2.0)
    }
}

/** Axis-aligned world bounds. */
data class WorldBounds(val minX: Double, val maxX: Double, val minY: Double, val maxY: Double) {
    val width: Double get() = maxX - minX
    val height: Double get() = maxY - minY

    fun expandedToInclude(x: Double, y: Double): WorldBounds {
        if (!x.isFinite() || !y.isFinite()) return this
        return WorldBounds(kotlin.math.min(minX, x), kotlin.math.max(maxX, x), kotlin.math.min(minY, y), kotlin.math.max(maxY, y))
    }

    fun merged(other: WorldBounds?): WorldBounds {
        if (other == null) return this
        return WorldBounds(
            kotlin.math.min(minX, other.minX), kotlin.math.max(maxX, other.maxX),
            kotlin.math.min(minY, other.minY), kotlin.math.max(maxY, other.maxY),
        )
    }

    companion object {
        fun ofPoints(points: Iterable<WorldPoint>): WorldBounds? {
            var minX = Double.POSITIVE_INFINITY
            var maxX = Double.NEGATIVE_INFINITY
            var minY = Double.POSITIVE_INFINITY
            var maxY = Double.NEGATIVE_INFINITY
            for (p in points) {
                if (!p.x.isFinite() || !p.y.isFinite()) continue
                if (p.x < minX) minX = p.x
                if (p.x > maxX) maxX = p.x
                if (p.y < minY) minY = p.y
                if (p.y > maxY) maxY = p.y
            }
            if (!minX.isFinite() || !maxX.isFinite() || !minY.isFinite() || !maxY.isFinite()) return null
            return WorldBounds(minX, maxX, minY, maxY)
        }
    }
}
