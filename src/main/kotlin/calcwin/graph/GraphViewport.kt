package calcwin.graph

import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Viewport + appearance + parameter state. */
@Serializable
data class GraphViewport(
    val minX: Double = -10.0,
    val maxX: Double = 10.0,
    val minY: Double = -6.0,
    val maxY: Double = 6.0,
    val independentZoom: Boolean = true,
    val showGrid: Boolean = true,
    val showAxes: Boolean = true,
    val showTicks: Boolean = true,
    val showLegend: Boolean = true,
    val showTrace: Boolean = true,
    val darkTheme: Boolean = true,
    val parameterValue: Double = 1.0,
    val parameterName: String = "a",
) {
    val width: Double get() = maxX - minX
    val height: Double get() = maxY - minY

    /** Repairs inverted/degenerate ranges and non-finite values. */
    fun sanitized(): GraphViewport {
        fun cleanRange(lo: Double, hi: Double, fallbackLo: Double, fallbackHi: Double): Pair<Double, Double> {
            if (!lo.isFinite() || !hi.isFinite() || hi - lo < 1e-9) return fallbackLo to fallbackHi
            return lo to hi
        }
        val (x0, x1) = cleanRange(minX, maxX, -10.0, 10.0)
        val (y0, y1) = cleanRange(minY, maxY, -6.0, 6.0)
        val param = if (parameterValue.isFinite()) parameterValue else 1.0
        return copy(
            minX = x0, maxX = x1, minY = y0, maxY = y1, parameterValue = param,
            parameterName = parameterName.trim().ifBlank { "a" },
        )
    }

    companion object {
        val DEFAULT = GraphViewport()
    }
}


// ---------------------------------------------------------------- scene models

data class PlotPoint(val x: Double, val y: Double)

data class CartesianPlot(
    val itemId: String,
    val name: String,
    val color: Int,
    val expression: String,
    val segments: List<List<PlotPoint>> = emptyList(),
    val derivativeSegments: List<List<PlotPoint>> = emptyList(),
    val derivativeExpression: String? = null,
    val sampleMinX: Double = 0.0,
    val sampleMaxX: Double = 0.0,
    val error: String? = null,
)

data class PolarPlot(
    val itemId: String,
    val name: String,
    val color: Int,
    val expression: String,
    val segments: List<List<PlotPoint>> = emptyList(),
    val error: String? = null,
)

data class ParametricPlot(
    val itemId: String,
    val name: String,
    val color: Int,
    val expressionX: String,
    val expressionY: String,
    val segments: List<List<PlotPoint>> = emptyList(),
    val error: String? = null,
)

data class ImplicitPlot(
    val itemId: String,
    val name: String,
    val color: Int,
    val expression: String,
    val segments: List<List<PlotPoint>> = emptyList(),
    val error: String? = null,
)

data class PointPlot(
    val itemId: String,
    val name: String,
    val color: Int,
    val x: Double,
    val y: Double,
    val error: String? = null,
)

data class ScatterPlot(
    val itemId: String,
    val name: String,
    val color: Int,
    val points: List<PlotPoint> = emptyList(),
    val connected: Boolean = false,
    val showPoints: Boolean = true,
    val xPrefix: String = "",
    val yPrefix: String = "",
    val plotStart: Double = 0.0,
    val plotStep: Double = 1.0,
    val error: String? = null,
)

data class LinePlot(
    val itemId: String,
    val name: String,
    val color: Int,
    val slope: Double,
    val yIntercept: Double,
    val error: String? = null,
)

/** One histogram bar; [y0] is the baseline (0) and [y1] the scaled count. */
data class HistogramBar(val x0: Double, val x1: Double, val y0: Double, val y1: Double, val count: Double)

data class HistogramPlot(
    val itemId: String,
    val name: String,
    val color: Int,
    val bars: List<HistogramBar> = emptyList(),
    val scale: Double = 1.0,
    val error: String? = null,
)

data class BoxPlotStats(
    val count: Int,
    val min: Double,
    val q1: Double,
    val median: Double,
    val q3: Double,
    val max: Double,
    val whiskerLow: Double,
    val whiskerHigh: Double,
    val outliers: List<Double>,
    val mean: Double,
    val iqr: Double,
)

data class BoxPlotPlot(
    val itemId: String,
    val name: String,
    val color: Int,
    val stats: BoxPlotStats? = null,
    val bottomY: Double = -0.9,
    val topY: Double = 0.9,
    val error: String? = null,
)

/** Everything the Canvas/PNG renderer needs, in world coordinates. */
data class GraphScene(
    val viewport: GraphViewport = GraphViewport(),
    val analysis: GraphAnalysisSettings = GraphAnalysisSettings(),
    val curves: List<CartesianPlot> = emptyList(),
    val polar: List<PolarPlot> = emptyList(),
    val parametric: List<ParametricPlot> = emptyList(),
    val implicit: List<ImplicitPlot> = emptyList(),
    val points: List<PointPlot> = emptyList(),
    val scatter: List<ScatterPlot> = emptyList(),
    val lines: List<LinePlot> = emptyList(),
    val histograms: List<HistogramPlot> = emptyList(),
    val boxplots: List<BoxPlotPlot> = emptyList(),
    val markers: List<AnalysisMarker> = emptyList(),
    val legend: List<LegendEntry> = emptyList(),
    val errors: List<String> = emptyList(),
    val sampleCount: Int = 0,
) {
    val isEmpty: Boolean
        get() = curves.isEmpty() && polar.isEmpty() && parametric.isEmpty() && implicit.isEmpty() &&
            points.isEmpty() && scatter.isEmpty() && lines.isEmpty() && histograms.isEmpty() && boxplots.isEmpty()

    /**
     * Bounds of the plotted content, used for "fit to objects". Curve values far
     * outside the current view are clamped so a pole does not blow up the fit.
     */
    fun contentBounds(): WorldBounds? {
        val vp = viewport.sanitized()
        var bounds: WorldBounds? = null
        fun add(x: Double, y: Double, clampY: Boolean = false) {
            if (!x.isFinite() || !y.isFinite()) return
            // Curve values far off-screen (e.g. x^2 at x=10 or a pole) are clamped to the
            // visible y-range so fit-to-objects frames what the user can actually see.
            val yy = if (clampY) y.coerceIn(vp.minY, vp.maxY) else y
            val b = WorldBounds(x, x, yy, yy)
            bounds = bounds?.merged(b) ?: b
        }
        for (c in curves) {
            for (seg in c.segments) for (p in seg) add(p.x, p.y, clampY = true)
        }
        for (p in polar) for (seg in p.segments) for (q in seg) add(q.x, q.y, clampY = true)
        for (p in parametric) for (seg in p.segments) for (q in seg) add(q.x, q.y, clampY = true)
        for (p in implicit) {
            val b = WorldBounds(vp.minX, vp.maxX, vp.minY, vp.maxY)
            bounds = bounds?.merged(b) ?: b
        }
        for (p in points) if (p.error == null) add(p.x, p.y)
        for (s in scatter) for (q in s.points) add(q.x, q.y)
        for (l in lines) {
            if (l.error != null) continue
            add(vp.minX, l.slope * vp.minX + l.yIntercept, clampY = true)
            add(vp.maxX, l.slope * vp.maxX + l.yIntercept, clampY = true)
        }
        for (h in histograms) for (bar in h.bars) {
            add(bar.x0, 0.0)
            add(bar.x1, 0.0)
            add(bar.x0, bar.y1)
            add(bar.x1, bar.y1)
        }
        for (b in boxplots) {
            val s = b.stats ?: continue
            add(s.whiskerLow, b.bottomY)
            add(s.whiskerHigh, b.topY)
        }
        return bounds
    }
}

/** A hover/trace hit on the closest plotted object. */
data class TraceHit(
    val itemId: String,
    val name: String,
    val color: Int,
    val kind: GraphItemKind,
    val x: Double,
    val y: Double,
    val expression: String,
    val distancePx: Float = 0f,
)

/**
 * Trace lookup: nearest plotted object to the cursor.
 *  - Cartesian curves interpolate y at the cursor x (so the trace follows the curve).
 *  - Polar/parametric/implicit/scatter use the nearest sampled point.
 *  - Lines evaluate y = slope·x + b at the cursor x; points are exact hits.
 */
object GraphTrace {
    fun find(
        scene: GraphScene,
        worldX: Double,
        worldY: Double,
        transform: GraphTransform,
        maxDistancePx: Float = 36f,
    ): TraceHit? {
        var best: TraceHit? = null
        var bestDist = maxDistancePx.toDouble()
        val cursorPx = transform.xToPx(worldX)
        val cursorPy = transform.yToPx(worldY)
        fun consider(itemId: String, name: String, color: Int, kind: GraphItemKind, expression: String, x: Double, y: Double) {
            if (!x.isFinite() || !y.isFinite()) return
            val dx = transform.xToPx(x) - cursorPx
            val dy = transform.yToPx(y) - cursorPy
            val d = sqrt(dx * dx + dy * dy).toDouble()
            if (d < bestDist) {
                bestDist = d
                best = TraceHit(itemId, name, color, kind, x, y, expression, d.toFloat())
            }
        }
        // Cartesian: interpolate at the cursor x.
        for (curve in scene.curves) {
            for (seg in curve.segments) {
                for (i in 0 until seg.size - 1) {
                    val a = seg[i]
                    val b = seg[i + 1]
                    val lo = min(a.x, b.x)
                    val hi = max(a.x, b.x)
                    if (worldX < lo - 1e-12 || worldX > hi + 1e-12) continue
                    val t = if (b.x != a.x) ((worldX - a.x) / (b.x - a.x)).coerceIn(0.0, 1.0) else 0.0
                    val y = a.y + t * (b.y - a.y)
                    consider(curve.itemId, curve.name, curve.color, GraphItemKind.CARTESIAN, "y = ${curve.expression}", worldX, y)
                }
            }
        }
        for (p in scene.polar) for (seg in p.segments) for (pt in seg) {
            consider(p.itemId, p.name, p.color, GraphItemKind.POLAR, "r = ${p.expression}", pt.x, pt.y)
        }
        for (p in scene.parametric) for (seg in p.segments) for (pt in seg) {
            consider(p.itemId, p.name, p.color, GraphItemKind.PARAMETRIC, "(${p.expressionX}, ${p.expressionY})", pt.x, pt.y)
        }
        for (p in scene.implicit) for (seg in p.segments) for (pt in seg) {
            consider(p.itemId, p.name, p.color, GraphItemKind.IMPLICIT, "${p.expression} = 0", pt.x, pt.y)
        }
        for (s in scene.scatter) for (pt in s.points) {
            consider(s.itemId, s.name, s.color, GraphItemKind.POINTS, s.name, pt.x, pt.y)
        }
        for (pt in scene.points) {
            if (pt.error != null) continue
            consider(pt.itemId, pt.name, pt.color, GraphItemKind.POINT, "(${GraphTicks.formatCoord(pt.x)}, ${GraphTicks.formatCoord(pt.y)})", pt.x, pt.y)
        }
        for (l in scene.lines) {
            if (l.error != null) continue
            val y = l.slope * worldX + l.yIntercept
            consider(l.itemId, l.name, l.color, GraphItemKind.LINE, "y = ${GraphTicks.formatCoord(l.slope)}*x + ${GraphTicks.formatCoord(l.yIntercept)}", worldX, y)
        }
        return best
    }
}

/** Builds viewport-visible analysis overlays for sampled Cartesian curves. */
internal object GraphViewportAnalysis {

    /**
     * Builds analysis markers from the already-sampled Cartesian curves using
     * [GraphSampleAnalysis] (local cubic refinement). No per-point Symja calls:
     * a Graph1 scene gets its roots/extrema/intersections in a few milliseconds
     * on top of sampling.
     */
    fun buildMarkers(workspace: GraphWorkspace, vp: GraphViewport, curves: List<CartesianPlot>): List<AnalysisMarker> {
        val settings = workspace.analysis
        if (!settings.showIntersect && !settings.showRoot && !settings.showExtrema && !settings.showInflection) return emptyList()
        val byId = workspace.items.associateBy { it.id }
        val cart = ArrayList<Pair<GraphItem, CartesianPlot>>()
        for (curve in curves) {
            if (curve.error != null) continue
            val item = byId[curve.itemId] ?: continue
            if (!item.active) continue
            cart += item to curve
        }
        if (cart.isEmpty()) return emptyList()
        val out = ArrayList<AnalysisMarker>()
        for ((item, curve) in cart) {
            val wantRoots = settings.showRoot && item.showRoot
            val wantExtrema = settings.showExtrema && item.showExtrema
            val wantInflections = settings.showInflection && item.showInflection
            if (!wantRoots && !wantExtrema && !wantInflections) continue
            val summary = GraphSampleAnalysis.analyze(
                curve.segments,
                findRoots = wantRoots,
                findExtrema = wantExtrema,
                findInflections = wantInflections,
            )
            if (wantRoots) {
                for (r in summary.roots) {
                    if (!inView(vp, r, 0.0)) continue
                    out += AnalysisMarker(
                        kind = MarkerKind.ROOT, x = r, y = 0.0,
                        label = "x = ${GraphTicks.formatCoord(r)}",
                        itemId = item.id, itemIds = listOf(item.id), color = item.color, expression = item.expression.trim(),
                    )
                }
            }
            if (wantExtrema) {
                for (e in summary.extrema) {
                    if (!inView(vp, e.x, e.y)) continue
                    val word = if (e.kind == MarkerKind.MAX) "max" else "min"
                    out += AnalysisMarker(
                        kind = e.kind, x = e.x, y = e.y,
                        label = "$word (${GraphTicks.formatCoord(e.x)}, ${GraphTicks.formatCoord(e.y)})",
                        itemId = item.id, itemIds = listOf(item.id), color = item.color, expression = item.expression.trim(),
                    )
                }
            }
            if (wantInflections) {
                for (x in summary.inflections) {
                    val y = GraphSampleAnalysis.valueAt(curve.segments, x) ?: 0.0
                    if (!inView(vp, x, y)) continue
                    out += AnalysisMarker(
                        kind = MarkerKind.INFLECTION, x = x, y = y,
                        label = "x = ${GraphTicks.formatCoord(x)}",
                        itemId = item.id, itemIds = listOf(item.id), color = item.color, expression = item.expression.trim(),
                    )
                }
            }
        }
        if (settings.showIntersect) {
            val eligible = cart.filter { it.first.showIntersections }
            for (i in eligible.indices) {
                for (j in i + 1 until eligible.size) {
                    val (a, curveA) = eligible[i]
                    val (b, curveB) = eligible[j]
                    for ((r, y) in GraphSampleAnalysis.intersections(curveA, curveB)) {
                        if (!inView(vp, r, y)) continue
                        out += AnalysisMarker(
                            kind = MarkerKind.INTERSECTION, x = r, y = y,
                            label = "(${GraphTicks.formatCoord(r)}, ${GraphTicks.formatCoord(y)})",
                            itemId = a.id, itemIds = listOf(a.id, b.id), color = a.color,
                            expression = "${a.expression.trim()} = ${b.expression.trim()}",
                        )
                    }
                }
            }
        }
        // Stable order + dedupe of coincident markers of the same kind.
        val seen = HashSet<String>()
        val ordered = out.sortedWith(compareBy<AnalysisMarker> { it.x }.thenBy { it.kind.ordinal })
        val result = ArrayList<AnalysisMarker>()
        for (m in ordered) {
            val key = "${m.kind}:${Math.round(m.x * 1e4)}:${Math.round(m.y * 1e4)}"
            if (seen.add(key)) result += m
        }
        return result
    }

    private fun inView(vp: GraphViewport, x: Double, y: Double): Boolean {
        val epsX = vp.width * 1e-9
        val epsY = vp.height * 1e-9
        return x >= vp.minX - epsX && x <= vp.maxX + epsX && y >= vp.minY - epsY && y <= vp.maxY + epsY
    }

}
