package calcwin.tests

import calcwin.graph.CartesianPlot
import calcwin.graph.GraphAnalysisSettings
import calcwin.graph.GraphDefaults
import calcwin.graph.GraphEngine
import calcwin.graph.GraphItem
import calcwin.graph.GraphItemKind
import calcwin.graph.GraphTrace
import calcwin.graph.GraphTransform
import calcwin.graph.GraphViewport
import calcwin.graph.GraphViewportMath
import calcwin.graph.GraphWorkspace
import calcwin.graph.MarkerKind
import calcwin.graph.PlotPoint
import calcwin.graph.WorldBounds
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Graph sampling: Cartesian (derivative/asymptotes), polar, parametric, implicit, discrete plots, transforms, fit and trace. */
class GraphEngineTest {
    private val engine get() = TestSupport.engine
    private fun graph() = GraphEngine(engine)

    private fun ws(vararg items: GraphItem, view: GraphViewport = GraphViewport()): GraphWorkspace =
        GraphWorkspace(name = "test", view = view, items = items.toList()).normalized()

    private fun near(actual: Double, expected: Double, eps: Double, what: String = "") {
        assertTrue(abs(actual - expected) <= eps, "$what expected $expected but was $actual (tol $eps)")
    }

    private fun allPoints(plot: CartesianPlot): List<PlotPoint> = plot.segments.flatten()

    // ------------------------------------------------------------ Cartesian

    @Test
    fun `cartesian sampling shape, endpoints and values`() {
        val scene = graph().sampleWorkspace(ws(GraphItem(id = "p", kind = GraphItemKind.CARTESIAN, expression = "x^2")), samples = 200)
        assertEquals(1, scene.curves.size)
        val curve = scene.curves[0]
        assertNull(curve.error)
        assertEquals(1, curve.segments.size)
        val pts = allPoints(curve)
        assertEquals(200, pts.size, "sample count")
        near(pts.first().x, -10.0, 1e-9, "first x")
        near(pts.last().x, 10.0, 1e-9, "last x")
        near(pts.first().y, 100.0, 1e-6, "first y")
        near(pts.last().y, 100.0, 1e-6, "last y")
        for (p in pts) near(p.y, p.x * p.x, 1e-6, "y at x=${p.x}")
        // The midpoint sample sits near the origin (viewport [-10, 10], even sample count).
        val mid = pts[100]
        assertTrue(abs(mid.x) < 0.11 && abs(mid.y) < 0.02, "midpoint near origin: $mid")
        assertTrue(scene.errors.isEmpty())
    }

    @Test
    fun `cartesian accepts y and f(x) prefixes and a trace range`() {
        val ge = graph()
        for (expr in listOf("y = x^2", "y=x^2", "f(x) = x^2", "f(x)=x^2", "x^2")) {
            val scene = ge.sampleWorkspace(ws(GraphItem(id = "p", kind = GraphItemKind.CARTESIAN, expression = expr)), samples = 80)
            assertTrue(scene.errors.isEmpty(), "errors for '$expr': ${scene.errors}")
            val pts = allPoints(scene.curves[0])
            near(pts.first().x, -10.0, 1e-9, "range for '$expr'")
            for (p in pts.take(10)) near(p.y, p.x * p.x, 1e-6, "$expr at ${p.x}")
        }
        // item min/max restrict the sampling range
        val ranged = ge.sampleWorkspace(
            ws(GraphItem(id = "r", kind = GraphItemKind.CARTESIAN, expression = "x^2", min = -2.0, max = 2.0)),
            samples = 101,
        )
        val pts = allPoints(ranged.curves[0])
        assertEquals(101, pts.size)
        near(pts.first().x, -2.0, 1e-9)
        near(pts.last().x, 2.0, 1e-9)
        near(pts.maxOf { it.y }, 4.0, 1e-6, "max y on [-2,2]")
        near(pts[50].x, 0.0, 1e-9)
    }

    @Test
    fun `1 over x splits into two segments across the asymptote`() {
        val scene = graph().sampleWorkspace(ws(GraphItem(id = "inv", kind = GraphItemKind.CARTESIAN, expression = "1/x")), samples = 400)
        val curve = scene.curves[0]
        assertNull(curve.error)
        assertEquals(2, curve.segments.size, "1/x should split into two branches")
        val left = curve.segments[0]
        val right = curve.segments[1]
        assertTrue(left.all { it.x < 0.0 }, "left branch must stay left of 0")
        assertTrue(right.all { it.x > 0.0 }, "right branch must stay right of 0")
        assertTrue(left.last().x < 0.0 && right.first().x > 0.0)
        // No finite connecting point across x = 0: the branches are separated by at least one sample step.
        assertTrue(right.first().x - left.last().x > 0.02, "gap across asymptote: ${left.last().x} .. ${right.first().x}")
        // No huge jump *within* either branch.
        for (seg in curve.segments) {
            for (i in 0 until seg.size - 1) {
                assertTrue(abs(seg[i + 1].y - seg[i].y) < 40.0, "unexpected jump inside a branch: ${seg[i]} -> ${seg[i + 1]}")
            }
        }
        // Values follow 1/x.
        for (p in left.take(5)) near(p.y, 1.0 / p.x, 1e-6, "left branch")
        for (p in right.takeLast(5)) near(p.y, 1.0 / p.x, 1e-6, "right branch")
        assertTrue(curve.derivativeSegments.isEmpty(), "derivative not requested")
    }

    @Test
    fun `analytic derivative is plotted for x^2 and sin`() {
        val ge = graph()
        val parabola = ge.sampleWorkspace(ws(GraphItem(id = "p", kind = GraphItemKind.CARTESIAN, expression = "x^2", showDerivative = true)), samples = 200)
        val c = parabola.curves[0]
        assertEquals("2*x", c.derivativeExpression)
        assertEquals(1, c.derivativeSegments.size)
        val dpts = c.derivativeSegments.flatten()
        assertEquals(200, dpts.size)
        for (p in dpts) near(p.y, 2.0 * p.x, 1e-5, "d/dx x^2 at ${p.x}")
        near(dpts.first().y, -20.0, 1e-5)
        near(dpts.last().y, 20.0, 1e-5)

        val sine = ge.sampleWorkspace(ws(GraphItem(id = "s", kind = GraphItemKind.CARTESIAN, expression = "sin(x)", showDerivative = true)), samples = 200)
        val sc = sine.curves[0]
        assertNotNull(sc.derivativeExpression)
        assertTrue(sc.derivativeExpression!!.contains("cos"), "expected a cosine derivative, got ${sc.derivativeExpression}")
        val sd = sc.derivativeSegments.flatten()
        assertTrue(sd.size == 200)
        for (p in sd) near(p.y, cos(p.x), 2e-4, "d/dx sin at ${p.x}")
        // legend includes the dashed derivative entry
        assertTrue(sine.legend.any { it.dashed && it.label.contains("derivative") }, "legend: ${sine.legend.map { it.label }}")
    }

    @Test
    fun `derivative prefers a custom expression and falls back to numeric differences`() {
        val ge = graph()
        val custom = ge.sampleWorkspace(
            ws(GraphItem(id = "c", kind = GraphItemKind.CARTESIAN, expression = "x^3", showDerivative = true, derivativeExpression = "3*x^2")),
            samples = 80,
        )
        assertEquals("3*x^2", custom.curves[0].derivativeExpression)
        for (p in custom.curves[0].derivativeSegments.flatten()) near(p.y, 3.0 * p.x * p.x, 1e-5, "custom derivative at ${p.x}")

        // d/dx |x| is not numerically usable in Symja -> central-difference fallback.
        val absPlot = ge.sampleWorkspace(
            ws(GraphItem(id = "a", kind = GraphItemKind.CARTESIAN, expression = "abs(x)", showDerivative = true)),
            samples = 200,
        )
        val ac = absPlot.curves[0]
        assertEquals("numeric d/dx", ac.derivativeExpression)
        val dpts = ac.derivativeSegments.flatten()
        assertTrue(dpts.size >= 190, "numeric derivative points: ${dpts.size}")
        val farRight = dpts.filter { it.x > 2.0 }
        val farLeft = dpts.filter { it.x < -2.0 }
        assertTrue(farRight.isNotEmpty() && farRight.all { abs(it.y - 1.0) < 0.02 }, "d/dx |x| = +1 for x>0")
        assertTrue(farLeft.isNotEmpty() && farLeft.all { abs(it.y + 1.0) < 0.02 }, "d/dx |x| = -1 for x<0")
    }

    // ------------------------------------------------------------ polar / parametric

    @Test
    fun `polar r=1 is the unit circle and supports the r prefix`() {
        val ge = graph()
        for (expr in listOf("1", "r = 1", "r(t) = 1")) {
            val scene = ge.sampleWorkspace(
                ws(GraphItem(id = "c", kind = GraphItemKind.POLAR, expression = expr, startPolar = 0.0, endPolar = 2.0 * PI), view = GraphViewport(minX = -2.0, maxX = 2.0, minY = -2.0, maxY = 2.0)),
                samples = 100,
            )
            assertTrue(scene.errors.isEmpty(), "errors for '$expr': ${scene.errors}")
            val p = scene.polar[0]
            assertNull(p.error)
            val pts = p.segments.flatten()
            assertEquals(600, pts.size, "polar sample count")
            for (q in pts) near(hypot(q.x, q.y), 1.0, 1e-6, "radius of '$expr'")
            near(pts.first().x, 1.0, 1e-6)
            near(pts.first().y, 0.0, 1e-6)
            near(pts.last().x, 1.0, 1e-6)
            near(pts.last().y, 0.0, 1e-6)
        }
    }

    @Test
    fun `polar rose 2cos3t has three petals of radius 2`() {
        val scene = graph().sampleWorkspace(GraphDefaults.graph2())
        val rose = scene.polar[0]
        assertNull(rose.error)
        val pts = rose.segments.flatten()
        assertEquals(600, pts.size)
        near(pts.maxOf { hypot(it.x, it.y) }, 2.0, 0.01, "rose max radius")
        assertTrue(pts.minOf { hypot(it.x, it.y) } < 0.01, "rose passes through the origin")
        assertTrue(pts.any { it.x > 1.9 && abs(it.y) < 0.05 }, "petal along +x")
        // 2cos(3t) also draws a petal around angle 2pi/3 = (-1, sqrt(3)).
        assertTrue(pts.any { it.x < -0.9 && it.y > 1.6 }, "petal at 120 degrees")
        assertTrue(pts.any { it.x < -0.9 && it.y < -1.6 }, "petal at 240 degrees")
        // Every point lies on the rose: r = 2*cos(3*theta) for theta = atan2(y, x).
        for (p in pts.take(80)) {
            if (hypot(p.x, p.y) < 0.05) continue
            val theta = atan2(p.y, p.x)
            near(hypot(p.x, p.y), abs(2.0 * cos(3.0 * theta)), 0.02, "rose equation")
        }
    }

    @Test
    fun `parametric unit circle and ellipse with optional prefixes`() {
        val ge = graph()
        val vp = GraphViewport(minX = -2.0, maxX = 2.0, minY = -2.0, maxY = 2.0)
        val circle = ge.sampleWorkspace(
            ws(GraphItem(id = "c", kind = GraphItemKind.PARAMETRIC, expression = "cos(t)", expression2 = "sin(t)", variable = "t", startT = 0.0, endT = 2.0 * PI), view = vp),
            samples = 100,
        )
        assertTrue(circle.errors.isEmpty(), "errors: ${circle.errors}")
        val p = circle.parametric[0]
        assertNull(p.error)
        val pts = p.segments.flatten()
        assertEquals(600, pts.size)
        for (q in pts) near(q.x * q.x + q.y * q.y, 1.0, 1e-9, "unit circle")
        near(pts.first().x, 1.0, 1e-9)
        near(pts.first().y, 0.0, 1e-9)
        near(pts.last().x, 1.0, 1e-9)
        near(pts.last().y, 0.0, 1e-6)

        // `x = ...` / `y = ...` prefixes and an ellipse parameterisation.
        val ellipse = ge.sampleWorkspace(
            ws(
                GraphItem(
                    id = "e", kind = GraphItemKind.PARAMETRIC,
                    expression = "x = 2*cos(t)", expression2 = "y = 3*sin(t)", variable = "t",
                    startT = 0.0, endT = 2.0 * PI,
                ),
                view = GraphViewport(minX = -3.0, maxX = 3.0, minY = -4.0, maxY = 4.0),
            ),
            samples = 100,
        )
        assertTrue(ellipse.errors.isEmpty(), "ellipse errors: ${ellipse.errors}")
        for (q in ellipse.parametric[0].segments.flatten()) {
            near((q.x / 2.0) * (q.x / 2.0) + (q.y / 3.0) * (q.y / 3.0), 1.0, 1e-9, "ellipse")
        }
    }

    // ------------------------------------------------------------ implicit

    @Test
    fun `implicit circle x^2+y^2-4 gives a closed contour near radius 2`() {
        val ge = graph()
        val item = GraphItem(id = "c", kind = GraphItemKind.IMPLICIT, expression = "x^2+y^2-4")
        val plot = ge.sampleImplicit(item, GraphViewport(minX = -3.0, maxX = 3.0, minY = -3.0, maxY = 3.0), gridX = 90, gridY = 72)
        assertNull(plot.error)
        val pts = plot.segments.flatten()
        assertTrue(pts.size >= 60, "contour points: ${pts.size}")
        for (p in pts) near(hypot(p.x, p.y), 2.0, 0.06, "circle contour at (${p.x}, ${p.y})")
        assertTrue(pts.maxOf { it.x } > 1.9 && pts.minOf { it.x } < -1.9, "contour reaches both sides of the circle")
        assertTrue(pts.maxOf { it.y } > 1.9 && pts.minOf { it.y } < -1.9, "contour reaches top and bottom")
        // Circle is closed: one or more long polylines, not isolated specks.
        assertTrue(plot.segments.all { it.size >= 2 })
        assertTrue(plot.segments.maxOf { it.size } >= 40, "longest contour polyline: ${plot.segments.map { it.size }}")
    }

    @Test
    fun `implicit line, equation form and prefixes`() {
        val ge = graph()
        val vp = GraphViewport(minX = -3.0, maxX = 3.0, minY = -3.0, maxY = 3.0)
        // y = x as f(x,y) = 0 (no '=' in the attribute)
        val diag = ge.sampleImplicit(GraphItem(id = "d", kind = GraphItemKind.IMPLICIT, expression = "y - x"), vp, gridX = 90, gridY = 72)
        assertNull(diag.error)
        val dpts = diag.segments.flatten()
        assertTrue(dpts.size >= 20, "diagonal contour points: ${dpts.size}")
        for (p in dpts) near(p.y, p.x, 0.06, "y = x contour")
        assertTrue(dpts.maxOf { it.x } > 2.7 && dpts.minOf { it.x } < -2.7, "diagonal spans the viewport")

        // Equation form x^2+y^2=4 is equivalent to x^2+y^2-4.
        val eq = ge.sampleImplicit(GraphItem(id = "e", kind = GraphItemKind.IMPLICIT, expression = "x^2+y^2=4"), GraphViewport(minX = -3.0, maxX = 3.0, minY = -3.0, maxY = 3.0), gridX = 64, gridY = 52)
        assertNull(eq.error)
        assertTrue(eq.segments.flatten().size >= 40, "equation contour points")
        for (p in eq.segments.flatten()) near(hypot(p.x, p.y), 2.0, 0.08, "circle from equation")
        // f(x,y) = ... prefix
        val pref = ge.sampleImplicit(GraphItem(id = "f", kind = GraphItemKind.IMPLICIT, expression = "f(x,y) = x^2+y^2-4"), GraphViewport(minX = -3.0, maxX = 3.0, minY = -3.0, maxY = 3.0), gridX = 48, gridY = 40)
        assertNull(pref.error)
        assertTrue(pref.segments.flatten().size >= 20, "prefixed contour points")
        for (p in pref.segments.flatten()) near(hypot(p.x, p.y), 2.0, 0.12, "prefixed circle")

        // Horizontal line y = 0 (contour runs along a grid row in some viewports).
        val flat = ge.sampleImplicit(GraphItem(id = "h", kind = GraphItemKind.IMPLICIT, expression = "y = 0"), GraphViewport(minX = -3.0, maxX = 3.0, minY = -2.0, maxY = 2.0), gridX = 70, gridY = 56)
        assertNull(flat.error)
        val fpts = flat.segments.flatten()
        assertTrue(fpts.size >= 15, "horizontal contour points: ${fpts.size}")
        for (p in fpts) near(p.y, 0.0, 0.06, "y = 0 contour")
        assertTrue(fpts.maxOf { it.x } > 2.6 && fpts.minOf { it.x } < -2.6, "horizontal contour spans the viewport")
    }

    // ------------------------------------------------------------ discrete plots

    @Test
    fun `point points scatter and line items`() {
        val scene = graph().sampleWorkspace(
            ws(
                GraphItem(id = "pt", kind = GraphItemKind.POINT, x = 1.0, y = 2.0, name = "P"),
                GraphItem(
                    id = "sc", kind = GraphItemKind.POINTS,
                    xValues = listOf(1.0, 2.0, 3.0, 4.0), yValues = listOf(2.0, 3.5, 3.0, 5.0),
                    connected = true, showPoints = true, xPrefix = "X", yPrefix = "Y",
                ),
                GraphItem(id = "ln", kind = GraphItemKind.LINE, slope = 0.5, yIntersect = 1.0),
                view = GraphViewport(minX = -5.0, maxX = 5.0, minY = -4.0, maxY = 6.0),
            ),
            computeAnalysis = false,
        )
        assertTrue(scene.errors.isEmpty(), "errors: ${scene.errors}")
        assertEquals(1, scene.points.size)
        assertEquals(1.0, scene.points[0].x)
        assertEquals(2.0, scene.points[0].y)
        assertEquals(1, scene.scatter.size)
        val sc = scene.scatter[0]
        assertEquals(4, sc.points.size)
        assertEquals(listOf(2.0, 3.5, 3.0, 5.0), sc.points.map { it.y })
        assertTrue(sc.connected && sc.showPoints)
        assertEquals("X", sc.xPrefix)
        assertEquals("Y", sc.yPrefix)
        assertEquals(1, scene.lines.size)
        assertEquals(0.5, scene.lines[0].slope)
        assertEquals(1.0, scene.lines[0].yIntercept)
        assertNull(scene.lines[0].error)
        // broken data: a scatter item with mismatched lists still yields points and an error for empty data
        val empty = graph().sampleWorkspace(ws(GraphItem(id = "e", kind = GraphItemKind.POINTS, xValues = emptyList(), yValues = emptyList())), computeAnalysis = false)
        assertNotNull(empty.scatter[0].error)
        assertTrue(empty.errors.isNotEmpty())
    }

    @Test
    fun `histogram bins from values and frequencies with scale`() {
        val ge = graph()
        val values = listOf(1.0, 2.0, 2.0, 3.0, 4.0, 4.0, 4.0, 5.0)
        val scene = ge.sampleWorkspace(ws(GraphItem(id = "h", kind = GraphItemKind.HISTOGRAM, values = values, scale = 1.0)), computeAnalysis = false)
        assertNull(scene.histograms[0].error)
        val bars = scene.histograms[0].bars
        assertEquals(3, bars.size, "ceil(sqrt(8)) = 3 bins")
        assertEquals(listOf(3.0, 1.0, 4.0), bars.map { it.count })
        assertEquals(listOf(3.0, 1.0, 4.0), bars.map { it.y1 })
        assertEquals(8.0, bars.sumOf { it.count })
        near(bars.first().x0, 1.0, 1e-9, "first bin start")
        near(bars.last().x1, 5.0, 1e-9, "last bin end")
        for (i in 0 until bars.size - 1) near(bars[i].x1, bars[i + 1].x0, 1e-9, "contiguous bins")
        // scale multiplies bar heights
        val scaled = ge.sampleWorkspace(ws(GraphItem(id = "h", kind = GraphItemKind.HISTOGRAM, values = values, scale = 2.0)), computeAnalysis = false)
        assertEquals(listOf(6.0, 2.0, 8.0), scaled.histograms[0].bars.map { it.y1 })
        // frequencies expand the data: [1,1,2,3] -> 2 bins with counts [2, 2]
        val freq = ge.sampleWorkspace(
            ws(GraphItem(id = "hf", kind = GraphItemKind.HISTOGRAM, values = listOf(1.0, 2.0, 3.0), freqs = listOf(2.0, 1.0, 1.0))),
            computeAnalysis = false,
        )
        val fb = freq.histograms[0].bars
        assertEquals(2, fb.size)
        assertEquals(listOf(2.0, 2.0), fb.map { it.count })
        // empty data is reported, not crashed
        val empty = ge.sampleWorkspace(ws(GraphItem(id = "he", kind = GraphItemKind.HISTOGRAM, values = emptyList())), computeAnalysis = false)
        assertNotNull(empty.histograms[0].error)
    }

    @Test
    fun `boxplot quartiles whiskers outliers and frequencies`() {
        val ge = graph()
        val values = listOf(1.0, 2.0, 2.0, 3.0, 4.0, 4.0, 4.0, 5.0)
        val scene = ge.sampleWorkspace(ws(GraphItem(id = "b", kind = GraphItemKind.BOXPLOT, values = values)), computeAnalysis = false)
        val bp = scene.boxplots[0]
        assertNull(bp.error)
        val st = bp.stats ?: error("no box stats")
        assertEquals(8, st.count)
        assertEquals(1.0, st.min)
        assertEquals(2.0, st.q1)
        assertEquals(3.5, st.median)
        assertEquals(4.0, st.q3)
        assertEquals(5.0, st.max)
        assertEquals(2.0, st.iqr)
        assertEquals(1.0, st.whiskerLow)
        assertEquals(5.0, st.whiskerHigh)
        assertTrue(st.outliers.isEmpty())
        near(st.mean, 3.125, 1e-9, "mean")
        near(bp.bottomY, -0.9, 1e-9, "default bottomY")
        near(bp.topY, 0.9, 1e-9, "default topY")
        // Tukey outlier: 100 is beyond Q3 + 1.5*IQR = 9.5
        val outlierScene = ge.sampleWorkspace(ws(GraphItem(id = "o", kind = GraphItemKind.BOXPLOT, values = listOf(1.0, 2.0, 3.0, 4.0, 5.0, 100.0), topY = 2.0, bottomY = -2.0)), computeAnalysis = false)
        val os = outlierScene.boxplots[0].stats ?: error("no outlier stats")
        assertEquals(2.0, os.q1)
        assertEquals(3.5, os.median)
        assertEquals(5.0, os.q3)
        assertEquals(5.0, os.whiskerHigh)
        assertEquals(1.0, os.whiskerLow)
        assertEquals(listOf(100.0), os.outliers)
        assertEquals(2.0, outlierScene.boxplots[0].topY)
        assertEquals(-2.0, outlierScene.boxplots[0].bottomY)
        // frequencies: [1, 2, 3,3,3,3] -> n=6, median 3, q1 2, q3 3, mean 2.5
        // frequencies: [1, 2, 3, 3, 3, 3] -> n=6, median 3, q1 2, q3 3, mean 2.5
        val freqScene = ge.sampleWorkspace(ws(GraphItem(id = "f", kind = GraphItemKind.BOXPLOT, values = listOf(1.0, 2.0, 3.0), freqs = listOf(1.0, 1.0, 4.0))), computeAnalysis = false)
        val fs = freqScene.boxplots[0].stats ?: error("no freq stats")
        assertEquals(6, fs.count)
        assertEquals(2.0, fs.q1)
        assertEquals(3.0, fs.median)
        assertEquals(3.0, fs.q3)
        assertEquals(1.0, fs.whiskerLow)
        assertEquals(3.0, fs.whiskerHigh)
        assertTrue(fs.outliers.isEmpty())
        near(fs.mean, 2.5, 1e-9, "freq mean")
        // empty data reported
        val empty = ge.sampleWorkspace(ws(GraphItem(id = "be", kind = GraphItemKind.BOXPLOT, values = emptyList())), computeAnalysis = false)
        assertNotNull(empty.boxplots[0].error)
    }

    // ------------------------------------------------------------ analysis markers from the scene

    @Test
    fun `default Graph1 scene has roots extrema intersections and no false markers`() {
        val scene = graph().sampleWorkspace(GraphDefaults.graph1())
        assertTrue(scene.errors.isEmpty(), "errors: ${scene.errors}")
        assertEquals(2, scene.curves.size)
        assertEquals(3, scene.legend.size, "2 curves + dashed derivative: ${scene.legend.map { it.label }}")
        val roots = scene.markers.filter { it.kind == MarkerKind.ROOT }
        val extrema = scene.markers.filter { it.kind == MarkerKind.MIN || it.kind == MarkerKind.MAX }
        val intersections = scene.markers.filter { it.kind == MarkerKind.INTERSECTION }
        assertTrue(roots.isNotEmpty() && extrema.isNotEmpty() && intersections.isNotEmpty())
        assertTrue(scene.markers.none { it.kind == MarkerKind.INFLECTION }, "no inflection markers in Graph1")
        // x^2 has roots/extrema disabled per item: every root/extremum marker comes from the sine curve.
        assertTrue(roots.all { it.itemId == "g1-sine" }, "roots: ${roots.map { "${it.itemId}@${it.x}" }}")
        assertTrue(extrema.all { it.itemId == "g1-sine" }, "extrema: ${extrema.map { "${it.itemId}@${it.x}" }}")
        val expectedRoots = listOf(-3 * PI, -2 * PI, -PI, 0.0, PI, 2 * PI, 3 * PI)
        for (r in expectedRoots) {
            assertTrue(roots.any { abs(it.x - r) < 2e-2 }, "missing root $r in ${roots.map { it.x }}")
        }
        val expectedExtrema = listOf(-5 * PI / 2, -3 * PI / 2, -PI / 2, PI / 2, 3 * PI / 2, 5 * PI / 2)
        for (x in expectedExtrema) {
            assertTrue(extrema.any { abs(it.x - x) < 3e-2 }, "missing extremum $x in ${extrema.map { it.x }}")
        }
        assertEquals(listOf("g1-parabola", "g1-sine"), intersections.flatMap { it.itemIds }.distinct().sorted())
        assertTrue(intersections.any { abs(it.x) < 2e-2 }, "intersection at 0: ${intersections.map { it.x }}")
        assertTrue(intersections.any { abs(it.x - 1.4041) < 2e-2 }, "intersection near 1.404: ${intersections.map { it.x }}")
        assertTrue(intersections.none { abs(it.x - 1.895) < 0.05 }, "1.895 is not an intersection of x^2 and 2sin(x)")
        // extrema values: ±2 at the sampled sine peaks
        for (e in extrema) near(e.y, if (e.kind == MarkerKind.MAX) 2.0 else -2.0, 2e-2, "extremum ${e.label}")
        // dedupe: no two markers of the same kind at the same spot
        val keys = scene.markers.map { "${it.kind}:${Math.round(it.x * 100)}:${Math.round(it.y * 100)}" }
        assertEquals(keys.size, keys.distinct().size, "duplicate markers: $keys")
    }

    @Test
    fun `analysis flags can be disabled globally or per item`() {
        val ge = graph()
        val off = GraphDefaults.graph1().withAnalysis(GraphAnalysisSettings(showIntersect = false, showRoot = false, showExtrema = false, showInflection = false))
        val none = ge.sampleWorkspace(off)
        assertTrue(none.markers.isEmpty(), "global off: ${none.markers.map { it.label }}")
        assertEquals(2, none.curves.size, "curves still sampled when analysis is off")

        // x^3 with only inflections enabled: root at 0 suppressed, inflection at 0 shown.
        val cubic = ws(
            GraphItem(
                id = "c", kind = GraphItemKind.CARTESIAN, expression = "x^3",
                showRoot = false, showExtrema = false, showIntersections = false, showInflection = true,
            ),
        )
        val cub = ge.sampleWorkspace(cubic)
        assertTrue(cub.markers.isNotEmpty() && cub.markers.all { it.kind == MarkerKind.INFLECTION }, "cubic markers: ${cub.markers.map { "${it.kind}@${it.x}" }}")
        assertTrue(cub.markers.any { abs(it.x) < 1e-2 }, "x^3 inflection at 0: ${cub.markers.map { it.x }}")
        assertTrue(cub.markers.none { it.kind == MarkerKind.ROOT })

        // x^3-3x: extrema at ±1 and root at 0 (intersections disabled because there is only one curve).
        val turn = ge.sampleWorkspace(ws(GraphItem(id = "t", kind = GraphItemKind.CARTESIAN, expression = "x^3-3x")))
        val ext = turn.markers.filter { it.kind == MarkerKind.MIN || it.kind == MarkerKind.MAX }
        assertEquals(2, ext.size, "extrema: ${ext.map { it.label }}")
        assertTrue(ext.any { abs(it.x + 1.0) < 1e-2 && abs(it.y - 2.0) < 1e-2 }, "max at (-1, 2)")
        assertTrue(ext.any { abs(it.x - 1.0) < 1e-2 && abs(it.y + 2.0) < 1e-2 }, "min at (1, -2)")
        assertTrue(turn.markers.any { it.kind == MarkerKind.ROOT && abs(it.x) < 1e-2 }, "root at 0")
        // item-level flags: turning off extrema removes them
        val turnNoExt = ge.sampleWorkspace(ws(GraphItem(id = "t", kind = GraphItemKind.CARTESIAN, expression = "x^3-3x", showExtrema = false)))
        assertTrue(turnNoExt.markers.none { it.kind == MarkerKind.MAX || it.kind == MarkerKind.MIN })
    }

    // ------------------------------------------------------------ transforms, viewport maths, fit, trace

    @Test
    fun `transform maps world to screen and back`() {
        val vp = GraphViewport(minX = -10.0, maxX = 10.0, minY = -6.0, maxY = 6.0)
        val t = GraphTransform(vp, 800f, 600f)
        near(t.xToPx(-10.0).toDouble(), 0.0, 1e-4, "minX px")
        near(t.xToPx(10.0).toDouble(), 800.0, 1e-4, "maxX px")
        near(t.xToPx(0.0).toDouble(), 400.0, 1e-4, "origin px")
        near(t.yToPx(-6.0).toDouble(), 600.0, 1e-4, "minY py")
        near(t.yToPx(6.0).toDouble(), 0.0, 1e-4, "maxY py")
        near(t.yToPx(0.0).toDouble(), 300.0, 1e-4, "origin py")
        for ((x, y) in listOf(-7.5 to 2.25, 0.0 to 0.0, 3.3 to -4.4, 10.0 to 6.0)) {
            val s = t.worldToScreen(x, y)
            val w = t.screenToWorld(s.x, s.y)
            near(w.x, x, 1e-4, "inverse x")
            near(w.y, y, 1e-4, "inverse y")
        }
        assertTrue(t.visible(0.0, 0.0))
        assertFalse(t.visible(11.0, 0.0))
        assertTrue(t.visible(10.5, 0.0, marginFraction = 0.1))
    }

    @Test
    fun `pan zoom at cursor and reset`() {
        val base = GraphViewport()
        // pan right by 100 px on an 800 px wide / 600 px high plot shifts the window left by 2.5 units.
        val panned = GraphViewportMath.pan(base, 100f, 0f, 800f, 600f)
        near(panned.minX, -12.5, 1e-9)
        near(panned.maxX, 7.5, 1e-9)
        near(panned.minY, -6.0, 1e-9)
        near(panned.maxY, 6.0, 1e-9)
        // Pan down by 60 px -> window moves up by 1.2 units.
        val down = GraphViewportMath.pan(base, 0f, 60f, 800f, 600f)
        near(down.minY, -4.8, 1e-9)
        near(down.maxY, 7.2, 1e-9)

        // Independent zoom at the centre halves both ranges.
        val zoomed = GraphViewportMath.zoomAt(base, 2.0, 400f, 300f, 800f, 600f)
        near(zoomed.minX, -5.0, 1e-9)
        near(zoomed.maxX, 5.0, 1e-9)
        near(zoomed.minY, -3.0, 1e-9)
        near(zoomed.maxY, 3.0, 1e-9)
        val zt = GraphTransform(zoomed, 800f, 600f)
        near(zt.xToPx(0.0).toDouble(), 400.0, 1e-3, "centre anchored x")
        near(zt.yToPx(0.0).toDouble(), 300.0, 1e-3, "centre anchored y")

        // Cursor-anchored zoom keeps the world point under the cursor fixed.
        val anchorPx = 200f to 150f
        val before = GraphTransform(base, 800f, 600f)
        val anchorWorld = before.screenToWorld(anchorPx.first, anchorPx.second)
        val anchored = GraphViewportMath.zoomAt(base, 2.0, anchorPx.first, anchorPx.second, 800f, 600f)
        val after = GraphTransform(anchored, 800f, 600f)
        near(after.xToPx(anchorWorld.x).toDouble(), anchorPx.first.toDouble(), 1e-2, "anchor x")
        near(after.yToPx(anchorWorld.y).toDouble(), anchorPx.second.toDouble(), 1e-2, "anchor y")

        // Linked zoom: Y range derives from the X range and the plot aspect ratio.
        val linked = GraphViewportMath.zoomAt(base.copy(independentZoom = false), 2.0, 400f, 300f, 800f, 600f)
        near(linked.minX, -5.0, 1e-9)
        near(linked.maxX, 5.0, 1e-9)
        // new Y span = new X span * height / width = 10 * 600 / 800 = 7.5
        near(linked.maxY - linked.minY, 7.5, 1e-9)
        near(linked.minY, -3.75, 1e-9)
        near(linked.maxY, 3.75, 1e-9)

        // Reset restores the default window but keeps appearance settings.
        val styled = zoomed.copy(darkTheme = false, showGrid = false, parameterValue = 3.0)
        val reset = GraphViewportMath.reset(styled)
        near(reset.minX, -10.0, 1e-9)
        near(reset.maxX, 10.0, 1e-9)
        near(reset.minY, -6.0, 1e-9)
        near(reset.maxY, 6.0, 1e-9)
        assertFalse(reset.darkTheme)
        assertFalse(reset.showGrid)
        near(reset.parameterValue, 3.0, 1e-9)
    }

    @Test
    fun `fit bounds enforces aspect and contains the original bounds`() {
        val bounds = WorldBounds(minX = -2.5, maxX = 5.5, minY = -1.0, maxY = 4.0)
        val fit = GraphViewportMath.fitBounds(bounds, aspect = 2.0f, paddingFraction = 0.1)
        // padded size 8*1.2 = 9.6 x 5*1.2 = 6.0; aspect 2.0 -> width becomes 12.0, height 6.0; centre (1.5, 1.5)
        near(fit.minX, -4.5, 1e-9)
        near(fit.maxX, 7.5, 1e-9)
        near(fit.minY, -1.5, 1e-9)
        near(fit.maxY, 4.5, 1e-9)
        near((fit.maxX - fit.minX) / (fit.maxY - fit.minY), 2.0, 1e-9, "fit aspect")
        assertTrue(fit.minX <= bounds.minX && fit.maxX >= bounds.maxX && fit.minY <= bounds.minY && fit.maxY >= bounds.maxY, "fit contains bounds")
        // degenerate input expands to a usable window
        val tiny = GraphViewportMath.fitBounds(WorldBounds(3.0, 3.0, 2.0, 2.0), aspect = 1.0f)
        assertTrue(tiny.maxX - tiny.minX > 0.5 && tiny.maxY - tiny.minY > 0.5)
        assertTrue(tiny.minX < 3.0 && tiny.maxX > 3.0 && tiny.minY < 2.0 && tiny.maxY > 2.0)
    }

    @Test
    fun `fitViewport frames points and preserves appearance settings`() {
        val ge = graph()
        val view = GraphViewport(darkTheme = false, showGrid = false, parameterValue = 2.5)
        val workspace = ws(
            GraphItem(id = "a", kind = GraphItemKind.POINT, x = -2.0, y = -1.0),
            GraphItem(id = "b", kind = GraphItemKind.POINT, x = 5.0, y = 4.0),
            view = view,
        )
        val fit = ge.fitViewport(workspace, aspect = 2.0f)
        assertTrue(fit.minX < -2.0 && fit.maxX > 5.0, "x fit: [${fit.minX}, ${fit.maxX}]")
        assertTrue(fit.minY < -1.0 && fit.maxY > 4.0, "y fit: [${fit.minY}, ${fit.maxY}]")
        near((fit.maxX - fit.minX) / (fit.maxY - fit.minY), 2.0, 1e-6, "fit aspect")
        assertFalse(fit.darkTheme, "appearance preserved")
        assertFalse(fit.showGrid, "appearance preserved")
        near(fit.parameterValue, 2.5, 1e-9, "parameter preserved")
        // empty content falls back to the current window
        val emptyFit = ge.fitViewport(ws(view = view), aspect = 2.0f)
        near(emptyFit.minX, -10.0, 1e-9)
        near(emptyFit.maxX, 10.0, 1e-9)
    }

    @Test
    fun `trace finds the nearest curve point and line`() {
        val workspace = ws(
            GraphItem(id = "p", kind = GraphItemKind.CARTESIAN, expression = "x^2", name = "Parabola", showRoot = false, showExtrema = false, showIntersections = false),
            GraphItem(id = "l", kind = GraphItemKind.LINE, slope = 1.0, yIntersect = 0.0, name = "Line"),
            view = GraphViewport(minX = -5.0, maxX = 5.0, minY = -4.0, maxY = 8.0),
        )
        val scene = graph().sampleWorkspace(workspace)
        val t = GraphTransform(scene.viewport, 800f, 600f)
        // Just above the parabola at x = 2 (y = 4.2): trace should snap onto y = x^2.
        val hit = GraphTrace.find(scene, 2.0, 4.2, t, maxDistancePx = 60f)
        assertNotNull(hit)
        assertEquals("p", hit!!.itemId)
        near(hit.x, 2.0, 1e-9, "trace x")
        near(hit.y, 4.0, 0.03, "trace y")
        // Near the line but away from the parabola (x = -3, line y = -3, parabola y = 9, outside viewport).
        val lineHit = GraphTrace.find(scene, -3.0, -2.8, t, maxDistancePx = 40f)
        assertNotNull(lineHit)
        assertEquals("l", lineHit!!.itemId)
        near(lineHit.y, -3.0, 1e-6, "line trace y")
        // Far from everything -> null.
        assertNull(GraphTrace.find(scene, 4.5, 7.5, t, maxDistancePx = 20f))
    }

    // ------------------------------------------------------------ parameters

    @Test
    fun `parameter a is substituted into sampled expressions`() {
        val ge = graph()
        val item = GraphItem(id = "p", kind = GraphItemKind.CARTESIAN, expression = "a*x")
        val vp = GraphViewport(minX = -2.0, maxX = 2.0, minY = -6.0, maxY = 6.0, parameterName = "a", parameterValue = 2.0)
        val two = ge.sampleWorkspace(ws(item, view = vp), samples = 100, computeAnalysis = false)
        assertTrue(two.errors.isEmpty(), "errors: ${two.errors}")
        for (p in two.curves[0].segments.flatten()) near(p.y, 2.0 * p.x, 1e-6, "a=2")
        val minus = ge.sampleWorkspace(ws(item, view = vp.copy(parameterValue = -3.0)), samples = 100, computeAnalysis = false)
        for (p in minus.curves[0].segments.flatten()) near(p.y, -3.0 * p.x, 1e-6, "a=-3")
        // custom parameter name
        val k = ge.sampleWorkspace(ws(GraphItem(id = "k", kind = GraphItemKind.CARTESIAN, expression = "k*x^2"), view = vp.copy(parameterName = "k", parameterValue = 4.0)), samples = 80, computeAnalysis = false)
        assertTrue(k.errors.isEmpty(), "errors: ${k.errors}")
        for (p in k.curves[0].segments.flatten()) near(p.y, 4.0 * p.x * p.x, 1e-5, "k=4")
        // parameter inside a polar/parametric expression
        val rose = ge.sampleWorkspace(ws(GraphItem(id = "r", kind = GraphItemKind.POLAR, expression = "a*cos(3t)"), view = vp.copy(parameterValue = 1.5)), samples = 100, computeAnalysis = false)
        assertTrue(rose.errors.isEmpty(), "errors: ${rose.errors}")
        near(rose.polar[0].segments.flatten().maxOf { hypot(it.x, it.y) }, 1.5, 0.01, "polar parameter radius")
    }

    @Test
    fun `evaluateAt and evaluateXY evaluate expression values directly`() {
        val ge = graph()
        near(ge.evaluateAt("a*x^2", "x", 3.0, "a", 2.0) ?: Double.NaN, 18.0, 1e-9, "evaluateAt")
        near(ge.evaluateAt("a*x^2", "x", 3.0, "a", -1.0) ?: Double.NaN, -9.0, 1e-9, "evaluateAt negative a")
        near(ge.evaluateAt("y = 2*x + 1", "x", 2.0) ?: Double.NaN, 5.0, 1e-9, "y prefix")
        near(ge.evaluateXY("x^2+y^2-4", 3.0, 4.0) ?: Double.NaN, 21.0, 1e-9, "evaluateXY")
        near(ge.evaluateXY("x^2+y^2=4", 2.0, 0.0) ?: Double.NaN, 0.0, 1e-9, "evaluateXY equation")
        assertNull(ge.evaluateAt("sin(", "x", 1.0), "parse error -> null")
    }

    @Test
    fun `invalid expressions surface as item errors instead of throwing`() {
        val ge = graph()
        val scene = ge.sampleWorkspace(
            ws(
                GraphItem(id = "bad", kind = GraphItemKind.CARTESIAN, expression = "x^"), // incomplete
                GraphItem(id = "ok", kind = GraphItemKind.CARTESIAN, expression = "x"),
                GraphItem(id = "empty", kind = GraphItemKind.IMPLICIT, expression = ""),
            ),
            computeAnalysis = false,
        )
        assertNotNull(scene.curves[0].error)
        assertNull(scene.curves[1].error)
        assertEquals(1, scene.curves[1].segments.size)
        assertNotNull(scene.implicit[0].error)
        assertTrue(scene.errors.size >= 2, "scene errors: ${scene.errors}")
        // hidden items are not sampled
        val hidden = ge.sampleWorkspace(ws(GraphItem(id = "h", kind = GraphItemKind.CARTESIAN, expression = "x^2", active = false)), computeAnalysis = false)
        assertTrue(hidden.curves.isEmpty())
        assertTrue(hidden.isEmpty)
    }
}
