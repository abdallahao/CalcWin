package calcwin.graph

import calcwin.input.Parser
import calcwin.math.AngleMode
import calcwin.math.AstLowering
import calcwin.math.CalcType
import calcwin.math.EvalConfig
import calcwin.math.OutputFormat
import calcwin.math.SymjaEngine
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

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
    engine: SymjaEngine,
    config: EvalConfig = EvalConfig(
        angleMode = AngleMode.RAD,
        calcType = CalcType.DECIMAL,
        outputFormat = OutputFormat.NORMAL,
    ),
    userFunctions: Set<String> = emptySet(),
) : GraphSamplingRuntime(engine, config, userFunctions) {
    private val implicitSampler = GraphImplicitSampler(engine, config, userFunctions)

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

        val markers = if (computeAnalysis) GraphViewportAnalysis.buildMarkers(norm, vp, curves) else emptyList()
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
    ): ImplicitPlot = implicitSampler.sample(item, viewport, gridX, gridY)

    // ------------------------------------------------------------ discrete plots

    fun samplePoint(item: GraphItem): PointPlot = GraphDataSampler.samplePoint(item)

    fun samplePoints(item: GraphItem): ScatterPlot = GraphDataSampler.samplePoints(item)

    fun sampleLine(item: GraphItem, viewport: GraphViewport): LinePlot = GraphDataSampler.sampleLine(item, viewport)

    fun sampleHistogram(item: GraphItem): HistogramPlot = GraphDataSampler.sampleHistogram(item)

    fun sampleBoxplot(item: GraphItem): BoxPlotPlot = GraphDataSampler.sampleBoxplot(item)

    companion object {
        const val DEFAULT_SAMPLES: Int = 400
        const val POLAR_SAMPLES: Int = 600
        const val PARAMETRIC_SAMPLES: Int = 600
        const val IMPLICIT_GRID_X: Int = 140
        const val IMPLICIT_GRID_Y: Int = 110
        const val DEFAULT_ASPECT: Float = 20f / 12f
        const val MAX_EXPANDED_DATA: Int = 20_000
        private const val SINGLE_TIMEOUT_MS: Long = 5_000L
    }
}
