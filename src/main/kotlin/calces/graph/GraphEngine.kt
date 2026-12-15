package calces.graph

import calces.input.ParseException
import calces.input.Parser
import calces.math.AngleMode
import calces.math.AstLowering
import calces.math.CalcType
import calces.math.EvalConfig
import calces.math.OutputFormat
import calces.math.SymjaEngine
import org.matheclipse.core.interfaces.IExpr
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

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

// ---------------------------------------------------------------- engine

/**
 * Graph sampling engine.
 *
 * Expressions are parsed with the calculator [Parser], lowered with
 * [AstLowering] in RADIANS/DECIMAL mode (so trig conventions are consistent)
 * and evaluated through [SymjaEngine.evaluateRaw] in batches:
 *  - series use `N[Table[expr, {x, {v0, v1, …}}]]` (one Symja call per curve)
 *  - implicit grids use a nested `Table` (with a row-by-row fallback)
 *  - analysis refinement uses single-point `ReplaceAll` evaluations
 *
 * The optional parameter (default `a`) is substituted at lowering time from
 * [GraphViewport.parameterValue]. `Ans`/`PreAns` are never touched.
 */
class GraphEngine(
    private val engine: SymjaEngine,
    private val config: EvalConfig = EvalConfig(
        angleMode = AngleMode.RAD,
        calcType = CalcType.DECIMAL,
        outputFormat = OutputFormat.NORMAL,
    ),
    private val userFunctions: Set<String> = emptySet(),
) {
    private sealed interface Lowered {
        data class Ok(val body: String) : Lowered
        data class Err(val message: String) : Lowered
    }

    private data class Prepared(val body: String, val variable: String)

    // ------------------------------------------------------------ public API

    /** Samples every active item of [workspace] and runs analysis overlays when requested. */
    fun sampleWorkspace(
        workspace: GraphWorkspace,
        samples: Int = DEFAULT_SAMPLES,
        computeAnalysis: Boolean = true,
    ): GraphScene {
        val vp = workspace.view.sanitized()
        val norm = workspace.normalized()
        val n = samples.coerceIn(16, 4000)
        val curves = ArrayList<CartesianPlot>()
        val polar = ArrayList<PolarPlot>()
        val parametric = ArrayList<ParametricPlot>()
        val implicit = ArrayList<ImplicitPlot>()
        val points = ArrayList<PointPlot>()
        val scatter = ArrayList<ScatterPlot>()
        val lines = ArrayList<LinePlot>()
        val histograms = ArrayList<HistogramPlot>()
        val boxplots = ArrayList<BoxPlotPlot>()
        val errors = ArrayList<String>()

        for (item in norm.items) {
            if (!item.isDrawable || !item.active) continue
            val label = item.displayName()
            when (item.kind) {
                GraphItemKind.CARTESIAN -> {
                    val p = sampleCartesian(item, vp, n)
                    curves += p
                    p.error?.let { errors += "$label: $it" }
                }
                GraphItemKind.POLAR -> {
                    val p = samplePolar(item, vp, max(n, POLAR_SAMPLES))
                    polar += p
                    p.error?.let { errors += "$label: $it" }
                }
                GraphItemKind.PARAMETRIC -> {
                    val p = sampleParametric(item, vp, max(n, PARAMETRIC_SAMPLES))
                    parametric += p
                    p.error?.let { errors += "$label: $it" }
                }
                GraphItemKind.IMPLICIT -> {
                    val p = sampleImplicit(item, vp)
                    implicit += p
                    p.error?.let { errors += "$label: $it" }
                }
                GraphItemKind.POINT -> {
                    val p = samplePoint(item)
                    points += p
                    p.error?.let { errors += "$label: $it" }
                }
                GraphItemKind.POINTS -> {
                    val p = samplePoints(item)
                    scatter += p
                    p.error?.let { errors += "$label: $it" }
                }
                GraphItemKind.LINE -> {
                    val p = sampleLine(item, vp)
                    lines += p
                    p.error?.let { errors += "$label: $it" }
                }
                GraphItemKind.HISTOGRAM -> {
                    val p = sampleHistogram(item)
                    histograms += p
                    p.error?.let { errors += "$label: $it" }
                }
                GraphItemKind.BOXPLOT -> {
                    val p = sampleBoxplot(item)
                    boxplots += p
                    p.error?.let { errors += "$label: $it" }
                }
                GraphItemKind.SETTINGS -> Unit
            }
        }

        val markers = if (computeAnalysis) buildMarkers(norm, vp, curves) else emptyList()
        return GraphScene(
            viewport = vp,
            analysis = norm.analysis,
            curves = curves,
            polar = polar,
            parametric = parametric,
            implicit = implicit,
            points = points,
            scatter = scatter,
            lines = lines,
            histograms = histograms,
            boxplots = boxplots,
            markers = markers,
            legend = GraphLegend.entries(norm),
            errors = errors,
            sampleCount = n,
        )
    }

    /** Fits the viewport to the workspace content, preserving appearance/parameter settings. */
    fun fitViewport(
        workspace: GraphWorkspace,
        aspect: Float = DEFAULT_ASPECT,
        samples: Int = DEFAULT_SAMPLES,
    ): GraphViewport {
        val current = workspace.view.sanitized()
        val scene = sampleWorkspace(workspace, samples = samples, computeAnalysis = false)
        val bounds = scene.contentBounds() ?: return current
        val fit = GraphViewportMath.fitBounds(bounds, aspect)
        return current.copy(minX = fit.minX, maxX = fit.maxX, minY = fit.minY, maxY = fit.maxY)
    }

    /** Evaluates a calculator expression at a single value of [variable] (used for trace/analysis). */
    fun evaluateAt(
        expression: String,
        variable: String = "x",
        value: Double,
        parameterName: String = "a",
        parameterValue: Double = 1.0,
    ): Double? {
        val source = normalizeCartesian(expression)
        val lowered = lowerExpression(source, listOf(variable), parameterName, parameterValue) as? Lowered.Ok ?: return null
        return evalSingle(Prepared(lowered.body, variable), value)
    }

    /** Evaluates an f(x, y) expression at one grid point. */
    fun evaluateXY(
        expression: String,
        x: Double,
        y: Double,
        parameterName: String = "a",
        parameterValue: Double = 1.0,
    ): Double? {
        val body = normalizeImplicit(expression)
        val lowered = lowerExpression(body, listOf("x", "y"), parameterName, parameterValue) as? Lowered.Ok ?: return null
        val raw = "N[(${lowered.body}) /. x -> (${GraphTicks.formatNumber(x)}) /. y -> (${GraphTicks.formatNumber(y)})]"
        val out = engine.evaluateRaw(raw, SINGLE_TIMEOUT_MS)
        if (!out.ok) return null
        val d = toDouble(out.expr)
        return if (d.isFinite()) d else null
    }

    // ------------------------------------------------------------ cartesian

    fun sampleCartesian(item: GraphItem, viewport: GraphViewport, samples: Int = DEFAULT_SAMPLES): CartesianPlot {
        val vp = viewport.sanitized()
        val x0 = item.min ?: vp.minX
        val x1 = item.max ?: vp.maxX
        val lo = min(x0, x1)
        val hi = max(x0, x1)
        if (!lo.isFinite() || !hi.isFinite() || hi - lo < 1e-12) {
            return CartesianPlot(item.id, item.displayName(), item.color, item.expression, error = "Trace range is empty (min ≥ max)")
        }
        val expr = normalizeCartesian(item.expression)
        if (expr.isBlank()) return CartesianPlot(item.id, item.displayName(), item.color, item.expression, error = "Enter an expression")
        val lowered = lowerExpression(expr, listOf("x"), vp.parameterName, vp.parameterValue)
        if (lowered is Lowered.Err) return CartesianPlot(item.id, item.displayName(), item.color, item.expression, error = lowered.message)
        val prep = Prepared((lowered as Lowered.Ok).body, "x")
        val n = samples.coerceIn(16, 4000)

        // Plan the derivative first so f and f' can share one batched Table call.
        var derivativeBody: Prepared? = null
        var derivativeExpression: String? = null
        if (item.showDerivative) {
            val explicit = item.derivativeExpression?.trim()?.takeIf { it.isNotEmpty() }
            if (explicit != null) {
                derivativeExpression = explicit
                val dLowered = lowerExpression(explicit, listOf("x"), vp.parameterName, vp.parameterValue)
                if (dLowered is Lowered.Ok) derivativeBody = Prepared(dLowered.body, "x")
            } else {
                val analytic = analyticDerivative(prep)
                if (analytic != null) {
                    derivativeBody = Prepared(analytic, "x")
                    derivativeExpression = prettify(analytic)
                }
            }
        }

        var xs: DoubleArray
        var ys: DoubleArray
        var dys: DoubleArray? = null
        val pair = if (derivativeBody != null) evalRangePair(prep, derivativeBody!!, lo, hi, n) else null
        if (pair != null) {
            xs = pair.xs
            ys = pair.ys
            dys = pair.ys2
        } else {
            val single = evalRange(prep, lo, hi, n)
                ?: return CartesianPlot(item.id, item.displayName(), item.color, item.expression, error = "Could not evaluate the expression")
            xs = single.xs
            ys = single.ys
            derivativeExpression = if (item.showDerivative) "numeric d/dx" else null
        }
        val segments = splitSegments(xs, ys, vp.height)

        var derivativeSegments: List<List<PlotPoint>> = emptyList()
        if (item.showDerivative) {
            val source = dys
            if (source != null && source.count { it.isFinite() } > 0) {
                derivativeSegments = splitSegments(xs, source, vp.height)
            } else {
                // Numeric fallback from the already-sampled f values (no extra Symja calls).
                derivativeSegments = splitSegments(xs, numericDerivativeSamples(xs, ys), vp.height)
                derivativeExpression = "numeric d/dx"
            }
        }
        val xLo = xs.firstOrNull() ?: lo
        val xHi = xs.lastOrNull() ?: hi
        return CartesianPlot(
            itemId = item.id,
            name = item.displayName(),
            color = item.color,
            expression = item.expression.trim(),
            segments = segments,
            derivativeSegments = derivativeSegments,
            derivativeExpression = derivativeExpression,
            sampleMinX = xLo,
            sampleMaxX = xHi,
        )
    }

    // ------------------------------------------------------------ polar / parametric

    fun samplePolar(item: GraphItem, viewport: GraphViewport, samples: Int = POLAR_SAMPLES): PolarPlot {
        val vp = viewport.sanitized()
        val expr = normalizePolar(item.expression)
        if (expr.isBlank()) return PolarPlot(item.id, item.displayName(), item.color, item.expression, error = "Enter an expression")
        var t0 = item.startPolar
        var t1 = item.endPolar
        if (!t0.isFinite() || !t1.isFinite() || t1 <= t0) { t0 = 0.0; t1 = 2.0 * PI }
        val lowered = lowerExpression(expr, listOf("t"), vp.parameterName, vp.parameterValue)
        if (lowered is Lowered.Err) return PolarPlot(item.id, item.displayName(), item.color, item.expression, error = lowered.message)
        val prep = Prepared((lowered as Lowered.Ok).body, "t")
        val n = samples.coerceIn(32, 8000)
        val sampled = evalRange(prep, t0, t1, n)
            ?: return PolarPlot(item.id, item.displayName(), item.color, item.expression, error = "Could not evaluate the expression")
        val ts = sampled.xs
        val rs = sampled.ys
        val segments = ArrayList<List<PlotPoint>>()
        var cur = ArrayList<PlotPoint>()
        for (i in ts.indices) {
            val r = rs[i]
            if (!r.isFinite() || abs(r) > 1e9) {
                if (cur.size >= 2) segments += cur
                cur = ArrayList()
                continue
            }
            cur += PlotPoint(r * cos(ts[i]), r * sin(ts[i]))
        }
        if (cur.size >= 2) segments += cur
        return PolarPlot(item.id, item.displayName(), item.color, item.expression.trim(), segments)
    }

    fun sampleParametric(item: GraphItem, viewport: GraphViewport, samples: Int = PARAMETRIC_SAMPLES): ParametricPlot {
        val vp = viewport.sanitized()
        val ex = normalizeParamX(item.expression)
        val ey = normalizeParamY(item.expression2)
        val variable = item.variable.trim().ifBlank { "t" }
        if (ex.isBlank() || ey.isBlank()) {
            return ParametricPlot(item.id, item.displayName(), item.color, item.expression, item.expression2, error = "Enter x(t) and y(t)")
        }
        var t0 = item.startT
        var t1 = item.endT
        if (!t0.isFinite() || !t1.isFinite() || t1 <= t0) { t0 = 0.0; t1 = 2.0 * PI }
        val lx = lowerExpression(ex, listOf(variable, "t"), vp.parameterName, vp.parameterValue)
        if (lx is Lowered.Err) return ParametricPlot(item.id, item.displayName(), item.color, item.expression, item.expression2, error = "x(t): ${lx.message}")
        val ly = lowerExpression(ey, listOf(variable, "t"), vp.parameterName, vp.parameterValue)
        if (ly is Lowered.Err) return ParametricPlot(item.id, item.displayName(), item.color, item.expression, item.expression2, error = "y(t): ${ly.message}")
        val n = samples.coerceIn(32, 8000)
        val sampled = evalRangePair(
            Prepared((lx as Lowered.Ok).body, variable),
            Prepared((ly as Lowered.Ok).body, variable),
            t0, t1, n,
        ) ?: return ParametricPlot(
            item.id, item.displayName(), item.color, item.expression, item.expression2,
            error = "Could not evaluate x(t), y(t)",
        )
        val ts = sampled.xs
        val px = sampled.ys
        val py = sampled.ys2
        val segments = ArrayList<List<PlotPoint>>()
        var cur = ArrayList<PlotPoint>()
        for (i in ts.indices) {
            val x = px[i]
            val y = py[i]
            if (!x.isFinite() || !y.isFinite() || abs(x) > 1e9 || abs(y) > 1e9) {
                if (cur.size >= 2) segments += cur
                cur = ArrayList()
                continue
            }
            cur += PlotPoint(x, y)
        }
        if (cur.size >= 2) segments += cur
        return ParametricPlot(item.id, item.displayName(), item.color, item.expression.trim(), item.expression2.trim(), segments)
    }

    // ------------------------------------------------------------ implicit

    fun sampleImplicit(
        item: GraphItem,
        viewport: GraphViewport,
        gridX: Int = IMPLICIT_GRID_X,
        gridY: Int = IMPLICIT_GRID_Y,
    ): ImplicitPlot {
        val vp = viewport.sanitized()
        val expr = normalizeImplicit(item.expression)
        if (expr.isBlank()) return ImplicitPlot(item.id, item.displayName(), item.color, item.expression, error = "Enter f(x, y)")
        val lowered = lowerExpression(expr, listOf("x", "y"), vp.parameterName, vp.parameterValue)
        if (lowered is Lowered.Err) return ImplicitPlot(item.id, item.displayName(), item.color, item.expression, error = lowered.message)
        val prep = Prepared((lowered as Lowered.Ok).body, "x")
        val nx = gridX.coerceIn(24, 240)
        val ny = gridY.coerceIn(24, 240)
        val xLo = round6(vp.minX)
        val xHi = round6(vp.maxX).let { if (it > xLo) it else xLo + 1e-6 }
        val yLo = round6(vp.minY)
        val yHi = round6(vp.maxY).let { if (it > yLo) it else yLo + 1e-6 }
        val xs = linspace(xLo, xHi, nx)
        val ys = linspace(yLo, yHi, ny)
        val grid = evalGrid(prep, xs, ys)
            ?: return ImplicitPlot(item.id, item.displayName(), item.color, item.expression, error = "Could not evaluate f(x, y)")
        val segments = marchingSquares(xs, ys, grid)
        return ImplicitPlot(item.id, item.displayName(), item.color, item.expression.trim(), segments)
    }

    // ------------------------------------------------------------ discrete plots

    fun samplePoint(item: GraphItem): PointPlot {
        if (!item.x.isFinite() || !item.y.isFinite()) {
            return PointPlot(item.id, item.displayName(), item.color, item.x, item.y, error = "Point coordinates must be numbers")
        }
        return PointPlot(item.id, item.displayName(), item.color, item.x, item.y)
    }

    fun samplePoints(item: GraphItem): ScatterPlot {
        val n = max(item.xValues.size, item.yValues.size)
        if (n == 0) return ScatterPlot(item.id, item.displayName(), item.color, error = "Enter x and y values separated by ';'")
        val pts = ArrayList<PlotPoint>(n)
        for (i in 0 until n) {
            val x = item.xValues.getOrElse(i) { i.toDouble() }
            val y = item.yValues.getOrElse(i) { 0.0 }
            if (x.isFinite() && y.isFinite()) pts += PlotPoint(x, y)
        }
        if (pts.isEmpty()) return ScatterPlot(item.id, item.displayName(), item.color, error = "No numeric data points")
        return ScatterPlot(
            itemId = item.id,
            name = item.displayName(),
            color = item.color,
            points = pts,
            connected = item.connected,
            showPoints = item.showPoints,
            xPrefix = item.xPrefix,
            yPrefix = item.yPrefix,
            plotStart = item.plotStart,
            plotStep = item.plotStep,
        )
    }

    fun sampleLine(item: GraphItem, viewport: GraphViewport): LinePlot {
        if (!item.slope.isFinite() || !item.yIntersect.isFinite()) {
            return LinePlot(item.id, item.displayName(), item.color, item.slope, item.yIntersect, error = "Slope and intercept must be numbers")
        }
        return LinePlot(item.id, item.displayName(), item.color, item.slope, item.yIntersect)
    }

    fun sampleHistogram(item: GraphItem): HistogramPlot {
        val data = expandData(item.values, item.freqs)
        if (data.isEmpty()) return HistogramPlot(item.id, item.displayName(), item.color, error = "Enter values separated by ';'")
        val scale = if (item.scale.isFinite() && item.scale > 0.0) item.scale else 1.0
        val bars = buildHistogram(data, scale)
        return HistogramPlot(item.id, item.displayName(), item.color, bars, scale)
    }

    fun sampleBoxplot(item: GraphItem): BoxPlotPlot {
        val data = expandData(item.values, item.freqs)
        if (data.isEmpty()) return BoxPlotPlot(item.id, item.displayName(), item.color, error = "Enter values separated by ';'")
        val stats = boxStats(data) ?: return BoxPlotPlot(item.id, item.displayName(), item.color, error = "Could not compute box plot statistics")
        var bottom = item.bottomY ?: -0.9
        var top = item.topY ?: 0.9
        if (!bottom.isFinite() || !top.isFinite()) { bottom = -0.9; top = 0.9 }
        if (top <= bottom) {
            val c = (top + bottom) / 2.0
            bottom = c - 0.45
            top = c + 0.45
        }
        return BoxPlotPlot(item.id, item.displayName(), item.color, stats, bottom, top)
    }

    // ------------------------------------------------------------ expression handling

    private fun lowerExpression(source: String, variables: List<String>, paramName: String, paramValue: Double): Lowered {
        val trimmed = source.trim()
        if (trimmed.isEmpty()) return Lowered.Err("Enter an expression")
        val params = if (paramName.isBlank()) emptyList() else listOf(paramName)
        return try {
            val ast = Parser.parse(trimmed, userFunctions = userFunctions, variables = (variables + params).toSet())
            val body = AstLowering.lower(ast, config, variables = mapOf(paramName to GraphTicks.formatNumber(paramValue)))
            Lowered.Ok(body)
        } catch (e: ParseException) {
            Lowered.Err(e.message ?: "Invalid expression")
        } catch (e: IllegalArgumentException) {
            Lowered.Err(e.message ?: "Invalid expression")
        } catch (e: Exception) {
            Lowered.Err(e.message ?: "Invalid expression")
        }
    }

    private fun normalizeCartesian(raw: String): String {
        var s = raw.trim()
        CARTESIAN_PREFIX.find(s)?.let { s = s.substring(it.range.last + 1).trim() }
        s = s.replace("==", "=")
        // `y = x^2` handled above; tolerate a stray `x^2 = y` only when the RHS is exactly y.
        return s
    }

    private fun normalizePolar(raw: String): String {
        var s = raw.trim()
        POLAR_PREFIX.find(s)?.let { s = s.substring(it.range.last + 1).trim() }
        return s
    }

    private fun normalizeParamX(raw: String): String {
        var s = raw.trim()
        PARAM_X_PREFIX.find(s)?.let { s = s.substring(it.range.last + 1).trim() }
        return s
    }

    private fun normalizeParamY(raw: String): String {
        var s = raw.trim()
        PARAM_Y_PREFIX.find(s)?.let { s = s.substring(it.range.last + 1).trim() }
        return s
    }

    private fun normalizeImplicit(raw: String): String {
        var s = raw.trim()
        IMPLICIT_PREFIX.find(s)?.let { s = s.substring(it.range.last + 1).trim() }
        s = s.replace("==", "=")
        var idx = -1
        for (i in s.indices) {
            if (s[i] == '=' && (i == 0 || s[i - 1] !in charArrayOf('<', '>', '!', '='))) {
                idx = i
                break
            }
        }
        if (idx >= 0) {
            val lhs = s.substring(0, idx).trim()
            val rhs = s.substring(idx + 1).trim().ifEmpty { "0" }
            if (lhs.isNotEmpty()) return "($lhs) - ($rhs)"
        }
        return s
    }

    // ------------------------------------------------------------ Symja evaluation

    private data class RangeSamples(val xs: DoubleArray, val ys: DoubleArray)

    private data class PairSamples(val xs: DoubleArray, val ys: DoubleArray, val ys2: DoubleArray)

    private fun evalSingle(prep: Prepared, x: Double): Double? {
        val raw = "N[(${prep.body}) /. ${prep.variable} -> (${GraphTicks.formatNumber(x)})]"
        val outcome = engine.evaluateRaw(raw, SINGLE_TIMEOUT_MS)
        if (!outcome.ok) return null
        val d = toDouble(outcome.expr)
        return if (d.isFinite()) d else null
    }

    /**
     * Evaluates one expression over [lo, hi] with [n] samples using a rational
     * range `Table` (`{x, lo, hi, (hi - lo)/(n - 1)}`).
     *
     * This is dramatically faster and more predictable than list iterators,
     * decimal steps or per-point `ReplaceAll` in Symja (measured: ~15–200 ms for
     * 400 points vs. timeouts for list/decimal forms). Bounds are rounded to 6
     * decimals so the step is an exact rational and the sample count is exact.
     */
    private fun evalRange(prep: Prepared, lo: Double, hi: Double, n: Int): RangeSamples? {
        if (n < 2) return null
        val loQ = round6(lo)
        val hiQ = round6(hi).let { if (it > loQ) it else loQ + 1e-6 }
        val loR = rational(loQ)
        val hiR = rational(hiQ)
        val raw = "N[Table[(${prep.body}), {${prep.variable}, $loR, $hiR, (($hiR - $loR)/${n - 1})}]]"
        val outcome = engine.evaluateRaw(raw, BATCH_TIMEOUT_MS)
        if (!outcome.ok) return null
        val expr = outcome.expr ?: return null
        if (!expr.isList()) return null
        val m = expr.argSize()
        if (m < 2) return null
        val ys = DoubleArray(m) { i -> toDouble(expr.get(i + 1)) }
        val xs = DoubleArray(m) { i -> loQ + (hiQ - loQ) * i.toDouble() / (n - 1).toDouble() }.let { arr ->
            // If Symja returned a different count (should not happen for exact steps), space over the actual span.
            if (m == n) linspace(loQ, hiQ, n) else arr
        }
        return RangeSamples(xs, ys)
    }

    /** Evaluates two expressions over [lo, hi] in one `Table[{f, g}, …]` call. */
    private fun evalRangePair(prep1: Prepared, prep2: Prepared, lo: Double, hi: Double, n: Int): PairSamples? {
        if (n < 2) return null
        val v1 = prep1.variable
        val v2 = prep2.variable
        if (v1 != v2) {
            val a = evalRange(prep1, lo, hi, n) ?: return null
            val b = evalRange(prep2, lo, hi, n) ?: return null
            val m = minOf(a.xs.size, b.xs.size)
            return PairSamples(a.xs.copyOf(m), a.ys.copyOf(m), b.ys.copyOf(m))
        }
        val loQ = round6(lo)
        val hiQ = round6(hi).let { if (it > loQ) it else loQ + 1e-6 }
        val loR = rational(loQ)
        val hiR = rational(hiQ)
        val raw = "N[Table[{(${prep1.body}), (${prep2.body})}, {$v1, $loR, $hiR, (($hiR - $loR)/${n - 1})}]]"
        val outcome = engine.evaluateRaw(raw, BATCH_TIMEOUT_MS)
        if (!outcome.ok) return null
        val expr = outcome.expr ?: return null
        if (!expr.isList()) return null
        val m = expr.argSize()
        if (m < 2) return null
        val ys = DoubleArray(m)
        val ys2 = DoubleArray(m)
        for (i in 0 until m) {
            val pair = expr.get(i + 1)
            if (!pair.isList() || pair.argSize() != 2) return null
            ys[i] = toDouble(pair.get(1))
            ys2[i] = toDouble(pair.get(2))
        }
        val xs = if (m == n) linspace(loQ, hiQ, n) else DoubleArray(m) { i -> loQ + (hiQ - loQ) * i.toDouble() / (n - 1).toDouble() }
        return PairSamples(xs, ys, ys2)
    }

    /**
     * Evaluates f(x, y) on the grid row by row: for each x a rational-range
     * `Table` over y. 140×110 takes roughly 1–3 s under load; this avoids the
     * iteration-limit blow-ups of a single 15k-point nested `Table`.
     * Returns rows indexed by x, each row indexed by y (NaN for failed rows).
     */
    private fun evalGrid(prep: Prepared, xs: DoubleArray, ys: DoubleArray): Array<DoubleArray>? {
        val nx = xs.size
        val ny = ys.size
        if (nx < 2 || ny < 2) return null
        val yLoR = rational(ys.first())
        val yHiR = rational(ys.last()).let { if (it != yLoR) it else rational(ys.last() + 1e-6) }
        val yStep = "(($yHiR - $yLoR)/${ny - 1})"
        val rows = Array(nx) { DoubleArray(ny) { Double.NaN } }
        var anyOk = false
        for (i in 0 until nx) {
            val rowBody = substituteVariable(prep.body, "x", rational(xs[i]))
            val raw = "N[Table[($rowBody), {y, $yLoR, $yHiR, $yStep}]]"
            val out = engine.evaluateRaw(raw, ROW_TIMEOUT_MS)
            val e = out.expr
            if (out.ok && e != null && e.isList() && e.argSize() == ny) {
                anyOk = true
                for (j in 0 until ny) rows[i][j] = toDouble(e.get(j + 1))
            }
        }
        return if (anyOk) rows else null
    }

    /** Analytic derivative via Symja `D[...]`; null when the result is not numerically usable. */
    private fun analyticDerivative(prep: Prepared): String? {
        val out = engine.evaluateRaw("D[(${prep.body}), ${prep.variable}]", BATCH_TIMEOUT_MS)
        if (!out.ok) return null
        val expr = out.expr ?: return null
        val text = expr.toString()
        if (text.isBlank()) return null
        val unusable = text.contains("'") || text.contains("Derivative") || text.contains("D[") ||
            text.contains("Integrate") || text.contains("RootSum") || text.contains("DifferenceRoot") ||
            text.contains("Piecewise") || text.contains("ConditionalExpression") || text.length > 4000
        if (unusable) return null
        return text
    }

    /** Substitutes a bare variable symbol in a lowered Symja expression (word-boundary safe). */
    private fun substituteVariable(body: String, variable: String, replacement: String): String {
        if (variable.isBlank()) return body
        val regex = Regex("(?<![A-Za-z0-9_])" + Regex.escape(variable) + "(?![A-Za-z0-9_])")
        return regex.replace(body, "($replacement)")
    }

    private fun round6(value: Double): Double = if (value.isFinite()) Math.round(value * 1_000_000.0) / 1_000_000.0 else 0.0

    /** Formats a double as an exact rational expression (6-decimal precision) for Symja. */
    private fun rational(value: Double): String {
        val scaled = Math.round(value * 1_000_000.0)
        if (scaled == 0L) return "0"
        if (scaled % 1_000_000L == 0L) return (scaled / 1_000_000L).toString()
        var num = scaled
        var den = 1_000_000L
        val g = gcd(abs(num), den)
        num /= g
        den /= g
        return if (den == 1L) num.toString() else "($num/$den)"
    }

    private fun gcd(a: Long, b: Long): Long {
        var x = a
        var y = b
        while (y != 0L) {
            val t = x % y
            x = y
            y = t
        }
        return if (x == 0L) 1L else x
    }

    private fun numericDerivativeSamples(xs: DoubleArray, ys: DoubleArray): DoubleArray {
        val n = xs.size
        val out = DoubleArray(n) { Double.NaN }
        if (n < 2) return out
        for (i in 0 until n) {
            val h = if (i == 0) xs[1] - xs[0] else if (i == n - 1) xs[n - 1] - xs[n - 2] else xs[i + 1] - xs[i - 1]
            if (!h.isFinite() || h == 0.0) continue
            val dy = when (i) {
                0 -> ys[1] - ys[0]
                n - 1 -> ys[n - 1] - ys[n - 2]
                else -> ys[i + 1] - ys[i - 1]
            }
            out[i] = dy / h
        }
        return out
    }

    private fun toDouble(expr: IExpr?): Double {
        if (expr == null) return Double.NaN
        if (expr.isList()) return Double.NaN
        if (expr.isNaN() || expr.isIndeterminate() || expr.isInfinity() || expr.isComplexInfinity() ||
            expr.isComplex() || expr.isComplexNumeric() || expr.isDirectedInfinity()
        ) return Double.NaN
        val d = runCatching { expr.evalDouble() }.getOrNull() ?: return Double.NaN
        return if (d.isFinite()) d else Double.NaN
    }

    /** Removes obvious Symja-isms from a derivative expression for the legend. */
    private fun prettify(expr: String): String {
        var s = expr.trim()
        val replacements = listOf(
            "ArcSin" to "asin", "ArcCos" to "acos", "ArcTan" to "atan", "ArcCot" to "acot",
            "ArcSec" to "asec", "ArcCsc" to "acsc", "ArcSinh" to "asinh", "ArcCosh" to "acosh", "ArcTanh" to "atanh",
            "Sinh" to "sinh", "Cosh" to "cosh", "Tanh" to "tanh", "Sin" to "sin", "Cos" to "cos", "Tan" to "tan",
            "Cot" to "cot", "Sec" to "sec", "Csc" to "csc", "Exp" to "exp", "Log" to "ln", "Abs" to "abs",
            "Sqrt" to "sqrt", "Floor" to "floor", "Ceiling" to "ceil", "Sign" to "sign",
        )
        for ((from, to) in replacements) s = s.replace("$from(", "$to(")
        s = s.replace(" ", "")
        return s
    }

    // ------------------------------------------------------------ segment splitting

    /**
     * Splits a sampled series into drawable segments. Breaks on non-finite values,
     * on large vertical jumps, and at asymptote signatures (a sign change where
     * both sides grow in magnitude away from the gap, e.g. 1/x at x = 0).
     */
    private fun splitSegments(xs: DoubleArray, ys: DoubleArray, viewHeight: Double): List<List<PlotPoint>> {
        val out = ArrayList<List<PlotPoint>>()
        var cur = ArrayList<PlotPoint>()
        val h = if (viewHeight.isFinite() && viewHeight > 0) viewHeight else 10.0
        val bigJump = max(1e-9, h * 3.0)
        var prevY = Double.NaN
        var hasPrev = false
        fun flush() {
            if (cur.size >= 2) out += cur
            cur = ArrayList()
        }
        for (i in xs.indices) {
            val x = xs[i]
            val y = ys[i]
            if (!y.isFinite()) {
                flush()
                hasPrev = false
                continue
            }
            if (hasPrev && cur.isNotEmpty()) {
                val jump = abs(y - prevY)
                val signChange = (y > 0.0) != (prevY > 0.0) && y != 0.0 && prevY != 0.0
                val leftOut = if (i >= 2) ys[i - 2] else Double.NaN
                val rightOut = if (i + 1 < xs.size) ys[i + 1] else Double.NaN
                val leftGrows = !leftOut.isFinite() || abs(prevY) >= abs(leftOut)
                val rightGrows = !rightOut.isFinite() || abs(y) >= abs(rightOut)
                val asymptote = signChange && leftGrows && rightGrows
                if (jump > bigJump || asymptote) {
                    flush()
                }
            }
            cur += PlotPoint(x, y)
            prevY = y
            hasPrev = true
        }
        flush()
        return out
    }

    // ------------------------------------------------------------ marching squares

    /**
     * Marching squares over the sampled grid; returns chained contour polylines.
     * Exact zeros are perturbed to a tiny positive value so contours that run
     * through grid corners/edges (e.g. y = x or y = 0) still produce segments.
     */
    private fun marchingSquares(xs: DoubleArray, ys: DoubleArray, grid: Array<DoubleArray>): List<List<PlotPoint>> {
        val nx = xs.size
        val ny = ys.size
        if (nx < 2 || ny < 2) return emptyList()
        fun v(i: Int, j: Int): Double {
            val d = grid[i][j]
            return if (d == 0.0) 1e-12 else d
        }
        val points = HashMap<Long, PlotPoint>()
        fun hEdge(i: Int, j: Int): Long {
            val key = (i.toLong() * ny + j) * 2L
            if (key !in points) {
                val a = v(i, j)
                val b = v(i + 1, j)
                val t = if (a == b) 0.5 else a / (a - b)
                points[key] = PlotPoint(xs[i] + t * (xs[i + 1] - xs[i]), ys[j])
            }
            return key
        }
        fun vEdge(i: Int, j: Int): Long {
            val key = (i.toLong() * ny + j) * 2L + 1L
            if (key !in points) {
                val a = v(i, j)
                val b = v(i, j + 1)
                val t = if (a == b) 0.5 else a / (a - b)
                points[key] = PlotPoint(xs[i], ys[j] + t * (ys[j + 1] - ys[j]))
            }
            return key
        }
        val segments = ArrayList<LongArray>()
        for (i in 0 until nx - 1) {
            for (j in 0 until ny - 1) {
                val a = v(i, j)
                val b = v(i + 1, j)
                val c = v(i + 1, j + 1)
                val d = v(i, j + 1)
                if (!a.isFinite() || !b.isFinite() || !c.isFinite() || !d.isFinite()) continue
                val pa = a > 0.0
                val pb = b > 0.0
                val pc = c > 0.0
                val pd = d > 0.0
                val edges = ArrayList<Long>(4)
                if (pa != pb) edges += hEdge(i, j)          // bottom
                if (pb != pc) edges += vEdge(i + 1, j)      // right
                if (pc != pd) edges += hEdge(i, j + 1)      // top
                if (pd != pa) edges += vEdge(i, j)          // left
                when (edges.size) {
                    2 -> segments += longArrayOf(edges[0], edges[1])
                    4 -> {
                        // Saddle: pair the crossings around the positive corners.
                        if (pa) {
                            segments += longArrayOf(edges[0], edges[3])
                            segments += longArrayOf(edges[1], edges[2])
                        } else {
                            segments += longArrayOf(edges[0], edges[1])
                            segments += longArrayOf(edges[2], edges[3])
                        }
                    }
                    else -> Unit
                }
            }
        }
        if (segments.isEmpty()) return emptyList()

        val adjacency = HashMap<Long, ArrayList<Long>>()
        for (seg in segments) {
            if (seg[0] == seg[1]) continue
            adjacency.getOrPut(seg[0]) { ArrayList() } += seg[1]
            adjacency.getOrPut(seg[1]) { ArrayList() } += seg[0]
        }
        val visited = HashSet<Long>()
        val polylines = ArrayList<List<PlotPoint>>()
        fun walk(start: Long): List<PlotPoint> {
            val pts = ArrayList<PlotPoint>()
            var prev = -1L
            var cur = start
            while (visited.add(cur)) {
                points[cur]?.let { pts += it }
                val nexts = adjacency[cur]?.filter { it != prev && it !in visited } ?: emptyList()
                if (nexts.isEmpty()) break
                prev = cur
                cur = nexts[0]
            }
            return pts
        }
        // Open contours first (start at degree-1 endpoints), then closed loops.
        for ((key, list) in adjacency) {
            if (list.size == 1 && key !in visited) {
                val pts = walk(key)
                if (pts.size >= 2) polylines += pts
            }
        }
        for (key in adjacency.keys) {
            if (key !in visited) {
                val pts = walk(key)
                if (pts.size >= 2) polylines += pts
            }
        }
        return polylines
    }

    // ------------------------------------------------------------ analysis markers

    /**
     * Builds analysis markers from the already-sampled Cartesian curves using
     * [GraphSampleAnalysis] (local cubic refinement). No per-point Symja calls:
     * a Graph1 scene gets its roots/extrema/intersections in a few milliseconds
     * on top of sampling.
     */
    private fun buildMarkers(workspace: GraphWorkspace, vp: GraphViewport, curves: List<CartesianPlot>): List<AnalysisMarker> {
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

    // ------------------------------------------------------------ data helpers

    private fun expandData(values: List<Double>, freqs: List<Double>): List<Double> {
        val out = ArrayList<Double>()
        if (values.isEmpty()) return out
        if (freqs.isEmpty()) {
            for (v in values) if (v.isFinite()) out += v
            return out
        }
        for (i in values.indices) {
            val v = values[i]
            if (!v.isFinite()) continue
            val f = freqs.getOrElse(i) { 1.0 }
            val count = if (f.isFinite()) f.roundToInt().coerceIn(0, 5000) else 1
            repeat(count) {
                if (out.size < MAX_EXPANDED_DATA) out += v
            }
            if (out.size >= MAX_EXPANDED_DATA) break
        }
        return out
    }

    private fun buildHistogram(data: List<Double>, scale: Double): List<HistogramBar> {
        val n = data.size
        var lo = data.minOrNull() ?: return emptyList()
        var hi = data.maxOrNull() ?: return emptyList()
        if (lo == hi) {
            lo -= 0.5
            hi += 0.5
        }
        val binCount = ceil(sqrt(n.toDouble())).toInt().coerceIn(1, 12)
        val width = (hi - lo) / binCount
        val counts = IntArray(binCount)
        for (v in data) {
            val idx = floor((v - lo) / width).toInt().coerceIn(0, binCount - 1)
            counts[idx]++
        }
        val bars = ArrayList<HistogramBar>(binCount)
        for (i in 0 until binCount) {
            val x0 = lo + i * width
            val x1 = x0 + width
            bars += HistogramBar(x0, x1, 0.0, counts[i] * scale, counts[i].toDouble())
        }
        return bars
    }

    private fun boxStats(data: List<Double>): BoxPlotStats? {
        if (data.isEmpty()) return null
        val sorted = data.sorted()
        val n = sorted.size
        fun median(list: List<Double>): Double {
            if (list.isEmpty()) return Double.NaN
            val m = list.size
            return if (m % 2 == 1) list[m / 2] else (list[m / 2 - 1] + list[m / 2]) / 2.0
        }
        val median = median(sorted)
        val lowerHalf = sorted.subList(0, n / 2)
        val upperStart = if (n % 2 == 1) n / 2 + 1 else n / 2
        val upperHalf = sorted.subList(upperStart, n)
        val q1 = median(lowerHalf)
        val q3 = median(upperHalf)
        val iqr = q3 - q1
        val minV = sorted.first()
        val maxV = sorted.last()
        val whiskerLow: Double
        val whiskerHigh: Double
        val outliers: List<Double>
        if (iqr <= 1e-12) {
            whiskerLow = minV
            whiskerHigh = maxV
            outliers = emptyList()
        } else {
            val lowFence = q1 - 1.5 * iqr
            val highFence = q3 + 1.5 * iqr
            whiskerLow = sorted.firstOrNull { it >= lowFence } ?: minV
            whiskerHigh = sorted.lastOrNull { it <= highFence } ?: maxV
            outliers = sorted.filter { it < lowFence - 1e-12 || it > highFence + 1e-12 }
        }
        return BoxPlotStats(
            count = n,
            min = minV,
            q1 = q1,
            median = median,
            q3 = q3,
            max = maxV,
            whiskerLow = whiskerLow,
            whiskerHigh = whiskerHigh,
            outliers = outliers,
            mean = sorted.sum() / n,
            iqr = iqr,
        )
    }

    private fun linspace(a: Double, b: Double, n: Int): DoubleArray =
        DoubleArray(n) { i -> a + (b - a) * i.toDouble() / (n - 1).toDouble() }

    companion object {
        const val DEFAULT_SAMPLES: Int = 400
        const val POLAR_SAMPLES: Int = 600
        const val PARAMETRIC_SAMPLES: Int = 600
        const val IMPLICIT_GRID_X: Int = 140
        const val IMPLICIT_GRID_Y: Int = 110
        const val DEFAULT_ASPECT: Float = 20f / 12f
        const val MAX_EXPANDED_DATA: Int = 20_000
        private const val SINGLE_TIMEOUT_MS: Long = 5_000L
        private const val BATCH_TIMEOUT_MS: Long = 20_000L
        private const val ROW_TIMEOUT_MS: Long = 8_000L

        private val CARTESIAN_PREFIX = Regex("""^\s*(?:y|f\s*\(\s*x\s*\))\s*=\s*""", RegexOption.IGNORE_CASE)
        private val POLAR_PREFIX = Regex("""^\s*(?:r(?:\s*\(\s*t\s*\))?)\s*=\s*""", RegexOption.IGNORE_CASE)
        private val PARAM_X_PREFIX = Regex("""^\s*x\s*\(\s*t\s*\)\s*=\s*""", RegexOption.IGNORE_CASE)
        private val PARAM_Y_PREFIX = Regex("""^\s*y\s*\(\s*t\s*\)\s*=\s*""", RegexOption.IGNORE_CASE)
        private val IMPLICIT_PREFIX = Regex("""^\s*f\s*\(\s*x\s*,\s*y\s*\)\s*=\s*""", RegexOption.IGNORE_CASE)
    }
}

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
