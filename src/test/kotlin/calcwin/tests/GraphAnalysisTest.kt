package calcwin.tests

import calcwin.graph.AnalysisMarker
import calcwin.graph.GraphAnalysis
import calcwin.graph.GraphMarkerLayout
import calcwin.graph.GraphSampleAnalysis
import calcwin.graph.GraphTransform
import calcwin.graph.GraphViewport
import calcwin.graph.MarkerKind
import calcwin.graph.PlotPoint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Numeric analysis: roots, extrema, intersections, inflections + sampled refinement and label layout. */
class GraphAnalysisTest {
    private val tol = 1e-6

    private fun assertClose(expected: Double, actual: Double, eps: Double = tol, what: String = "") {
        assertTrue(abs(expected - actual) <= eps, "$what expected $expected but was $actual (tol $eps)")
    }

    private fun assertListClose(expected: List<Double>, actual: List<Double>, eps: Double = tol, what: String = "") {
        assertEquals(expected.size, actual.size, "$what size: expected $expected but was $actual")
        for (i in expected.indices) assertClose(expected[i], actual[i], eps, "$what[$i]")
    }

    @Test
    fun `roots of x^2-4 are -2 and 2`() {
        val roots = GraphAnalysis.findRoots({ x -> x * x - 4.0 }, -10.0, 10.0)
        assertListClose(listOf(-2.0, 2.0), roots, 1e-6, "roots")
        // Tight refinement: residual is essentially zero.
        for (r in roots) assertTrue(abs(r * r - 4.0) < 1e-8, "residual at $r")
    }

    @Test
    fun `roots of sin over -10 to 10 are the multiples of pi`() {
        val roots = GraphAnalysis.findRoots({ x -> sin(x) }, -10.0, 10.0)
        val expected = listOf(-3 * PI, -2 * PI, -PI, 0.0, PI, 2 * PI, 3 * PI)
        assertListClose(expected, roots, 1e-6, "sin roots")
    }

    @Test
    fun `roots of x^3-3x include zero and the two turning points`() {
        val roots = GraphAnalysis.findRoots({ x -> x * x * x - 3.0 * x }, -3.0, 3.0)
        assertListClose(listOf(-sqrt(3.0), 0.0, sqrt(3.0)), roots, 1e-6, "cubic roots")
    }

    @Test
    fun `no false roots for x^2+1 or poles`() {
        assertTrue(GraphAnalysis.findRoots({ x -> x * x + 1.0 }, -5.0, 5.0).isEmpty(), "x^2+1 has no real roots")
        assertTrue(GraphAnalysis.findRoots({ x -> 1.0 / x }, -5.0, 5.0).isEmpty(), "1/x has a pole, not a root")
        assertTrue(GraphAnalysis.findRoots({ x -> 1.0 / (x - 0.3) }, -5.0, 5.0).isEmpty(), "1/(x-0.3) has a pole, not a root")
        assertTrue(GraphAnalysis.findRoots({ x -> Double.NaN }, -1.0, 1.0).isEmpty())
    }

    @Test
    fun `local extrema of x^3-3x are max at -1 and min at 1`() {
        val ext = GraphAnalysis.findExtrema({ x -> x * x * x - 3.0 * x }, -3.0, 3.0)
        assertEquals(2, ext.size, "extrema: $ext")
        assertEquals(MarkerKind.MAX, ext[0].kind)
        assertClose(-1.0, ext[0].x, 1e-6, "max x")
        assertClose(2.0, ext[0].y, 1e-6, "max y")
        assertEquals(MarkerKind.MIN, ext[1].kind)
        assertClose(1.0, ext[1].x, 1e-6, "min x")
        assertClose(-2.0, ext[1].y, 1e-6, "min y")
    }

    @Test
    fun `extrema of x^2 find the symmetric minimum between samples`() {
        // 400 samples over [-2, 2] do not include x = 0; both neighbours at ±0.0025 are equal.
        val ext = GraphAnalysis.findExtrema({ x -> x * x }, -2.0, 2.0, samples = 400)
        assertEquals(1, ext.size, "extrema: $ext")
        assertEquals(MarkerKind.MIN, ext[0].kind)
        assertClose(0.0, ext[0].x, 1e-6, "min x")
        assertClose(0.0, ext[0].y, 1e-6, "min y")
    }

    @Test
    fun `monotone functions have no extrema and x^2+1 has a minimum but no roots`() {
        assertTrue(GraphAnalysis.findExtrema({ x -> x * x * x }, -2.0, 2.0).isEmpty(), "x^3 is monotone")
        assertTrue(GraphAnalysis.findExtrema({ x -> Math.exp(x) }, -3.0, 3.0).isEmpty(), "exp is monotone")
        val ext = GraphAnalysis.findExtrema({ x -> x * x + 1.0 }, -2.0, 2.0)
        assertEquals(1, ext.size)
        assertClose(0.0, ext[0].x, 1e-6)
        assertClose(1.0, ext[0].y, 1e-6)
        assertTrue(GraphAnalysis.findRoots({ x -> x * x + 1.0 }, -2.0, 2.0).isEmpty())
    }

    @Test
    fun `intersections of x and x^2 are 0 and 1`() {
        val xs = GraphAnalysis.findIntersections({ x -> x }, { x -> x * x }, -2.0, 2.0)
        assertListClose(listOf(0.0, 1.0), xs, 1e-6, "x = x^2")
    }

    @Test
    fun `intersections of x^3 and x are -1, 0 and 1`() {
        val xs = GraphAnalysis.findIntersections({ x -> x * x * x }, { x -> x }, -2.0, 2.0)
        assertListClose(listOf(-1.0, 0.0, 1.0), xs, 1e-6, "x^3 = x")
    }

    @Test
    fun `intersections of 1 over x and x ignore the pole`() {
        val xs = GraphAnalysis.findIntersections({ x -> 1.0 / x }, { x -> x }, -5.0, 5.0)
        assertListClose(listOf(-1.0, 1.0), xs, 1e-6, "1/x = x")
    }

    @Test
    fun `intersections of sin and cos are spaced by pi`() {
        val xs = GraphAnalysis.findIntersections({ x -> sin(x) }, { x -> cos(x) }, -1.0, 5.0)
        // tan(x) = 1 -> x = pi/4 + k*pi -> -? in [-1,5]: pi/4, 5pi/4
        assertListClose(listOf(PI / 4.0, 5.0 * PI / 4.0), xs, 1e-6, "sin = cos")
    }

    @Test
    fun `inflection of x^3 is zero and x^2 has none`() {
        val infl = GraphAnalysis.findInflections({ x -> x * x * x }, -2.0, 2.0)
        assertListClose(listOf(0.0), infl, 1e-6, "x^3 inflections")
        assertTrue(GraphAnalysis.findInflections({ x -> x * x }, -2.0, 2.0).isEmpty(), "x^2 has no inflection")
        assertTrue(GraphAnalysis.findInflections({ x -> 2.0 * x + 1.0 }, -2.0, 2.0).isEmpty(), "line has no inflection")
        assertTrue(GraphAnalysis.findInflections({ x -> Math.abs(x) }, -2.0, 2.0).isEmpty(), "|x| has no inflection")
    }

    @Test
    fun `inflections of sin are the multiples of pi`() {
        val infl = GraphAnalysis.findInflections({ x -> sin(x) }, -10.0, 10.0)
        val expected = listOf(-3 * PI, -2 * PI, -PI, 0.0, PI, 2 * PI, 3 * PI)
        assertListClose(expected, infl, 1e-5, "sin inflections")
    }

    @Test
    fun `dedupe merges close values`() {
        assertEquals(listOf(1.0, 2.0), GraphAnalysis.dedupe(listOf(2.0, 1.0, 1.000001, 2.00002), 1e-4))
        val merged = GraphAnalysis.dedupe(listOf(-1e-9, 1e-9), 1e-6)
        assertEquals(1, merged.size, "near-identical values merge: $merged")
        assertTrue(abs(merged[0]) < 1e-6, "merged value stays within tolerance: ${merged[0]}")
    }

    @Test
    fun `parameter substitution works through the engine`() {
        // f(x) = a*x^2 with a = 2 and a = -1: roots and extrema are parameter-driven.
        val a1 = 2.0
        val ext1 = GraphAnalysis.findExtrema({ x -> a1 * x * x }, -2.0, 2.0)
        assertEquals(1, ext1.size)
        assertClose(0.0, ext1[0].x, 1e-6)
        assertTrue(GraphAnalysis.findRoots({ x -> a1 * (x - 3.0) * (x + 1.0) }, -5.0, 5.0).let { roots ->
            roots.size == 2 && abs(roots[0] + 1.0) < 1e-6 && abs(roots[1] - 3.0) < 1e-6
        }, "roots with a=2")
        val a2 = -1.0
        val ext2 = GraphAnalysis.findExtrema({ x -> a2 * x * x }, -2.0, 2.0)
        assertEquals(1, ext2.size)
        assertEquals(MarkerKind.MAX, ext2[0].kind, "a<0 flips the extremum kind")
    }

    // ------------------------------------------------------------ sampled refinement (used by scenes)

    private fun samples(f: (Double) -> Double, lo: Double, hi: Double, n: Int = 400): List<PlotPoint> =
        (0 until n).map { i ->
            val x = lo + (hi - lo) * i / (n - 1)
            PlotPoint(x, f(x))
        }

    @Test
    fun `tangent roots exclude near misses at different vertical scales`() {
        for (scale in listOf(1.0, 1e-12, -1e6)) {
            for (offset in listOf(1e-6, 0.0)) {
                val f = { x: Double -> scale * (x * x + offset) }
                val expected = if (offset == 0.0) listOf(0.0) else emptyList()
                val points = samples(f, -10.0, 10.0)
                val summary = GraphSampleAnalysis.analyze(listOf(points), true, false, false)
                assertListClose(expected, summary.roots, what = "sampled scale=$scale offset=$offset")
                assertListClose(expected, GraphAnalysis.findRoots(f, -10.0, 10.0), what = "direct scale=$scale offset=$offset")
            }
        }
    }

    @Test
    fun `sampled analysis finds sine roots and extrema without Symja`() {
        val pts = samples({ x -> 2.0 * sin(x) }, -10.0, 10.0)
        val s = GraphSampleAnalysis.analyze(listOf(pts), findRoots = true, findExtrema = true, findInflections = false)
        val expectedRoots = listOf(-3 * PI, -2 * PI, -PI, 0.0, PI, 2 * PI, 3 * PI)
        assertEquals(expectedRoots.size, s.roots.size, "roots: ${s.roots}")
        for (i in expectedRoots.indices) assertClose(expectedRoots[i], s.roots[i], 1e-3, "sampled root[$i]")
        val expectedExtremaX = listOf(-5 * PI / 2, -3 * PI / 2, -PI / 2, PI / 2, 3 * PI / 2, 5 * PI / 2)
        assertEquals(expectedExtremaX.size, s.extrema.size, "extrema: ${s.extrema}")
        for (i in expectedExtremaX.indices) assertClose(expectedExtremaX[i], s.extrema[i].x, 2e-2, "sampled extremum[$i]")
        assertTrue(s.extrema.all { abs(abs(it.y) - 2.0) < 1e-3 }, "extremum y values: ${s.extrema.map { it.y }}")
    }

    @Test
    fun `sampled analysis finds intersections of x^2 and 2sin`() {
        val a = calcwin.graph.CartesianPlot("a", "a", 0, "x^2", sampleMinX = -10.0, sampleMaxX = 10.0, segments = listOf(samples({ x -> x * x }, -10.0, 10.0)))
        val b = calcwin.graph.CartesianPlot("b", "b", 0, "2*sin(x)", sampleMinX = -10.0, sampleMaxX = 10.0, segments = listOf(samples({ x -> 2.0 * sin(x) }, -10.0, 10.0)))
        val hits = GraphSampleAnalysis.intersections(a, b)
        assertEquals(2, hits.size, "intersections: $hits")
        assertClose(0.0, hits[0].first, 1e-3, "intersection 0 x")
        assertClose(0.0, hits[0].second, 1e-3, "intersection 0 y")
        // x^2 = 2 sin(x) has its positive solution near 1.4041, y ≈ 1.9715.
        assertClose(1.4041, hits[1].first, 5e-3, "intersection 1 x")
        assertClose(1.9715, hits[1].second, 1e-2, "intersection 1 y")
    }

    @Test
    fun `sampled analysis finds x^3 inflection and tangent root of x^2`() {
        val cubic = GraphSampleAnalysis.analyze(listOf(samples({ x -> x * x * x }, -2.0, 2.0)), findRoots = true, findExtrema = true, findInflections = true)
        assertTrue(cubic.roots.any { abs(it) < 1e-3 }, "x^3 root at 0: ${cubic.roots}")
        assertTrue(cubic.inflections.any { abs(it) < 1e-3 }, "x^3 inflection at 0: ${cubic.inflections}")
        assertTrue(cubic.extrema.isEmpty(), "x^3 has no extrema")

        val parabola = GraphSampleAnalysis.analyze(listOf(samples({ x -> x * x }, -2.0, 2.0)), findRoots = true, findExtrema = true, findInflections = true)
        assertTrue(parabola.roots.any { abs(it) < 1e-3 }, "x^2 tangent root at 0: ${parabola.roots}")
        assertTrue(parabola.extrema.any { it.kind == MarkerKind.MIN && abs(it.x) < 1e-3 && abs(it.y) < 1e-3 }, "x^2 min: ${parabola.extrema}")
        assertTrue(parabola.inflections.isEmpty(), "x^2 has no inflection")
    }

    // ------------------------------------------------------------ label layout

    @Test
    fun `marker labels avoid overlap and stay inside the plot`() {
        val vp = GraphViewport()
        val t = GraphTransform(vp, 800f, 600f)
        val markers = listOf(
            AnalysisMarker(MarkerKind.ROOT, 0.0, 0.0, "x = 0"),
            AnalysisMarker(MarkerKind.INTERSECTION, 0.0, 0.0, "(0, 0)"),
            AnalysisMarker(MarkerKind.MIN, -2.0, -3.0, "min (-2, -3)"),
            AnalysisMarker(MarkerKind.MAX, 2.0, 3.0, "max (2, 3)"),
            AnalysisMarker(MarkerKind.ROOT, 5.0, 0.0, "x = 5"),
        )
        val placed = GraphMarkerLayout.layout(markers, t, 800f, 600f)
        assertEquals(markers.size, placed.size)
        for (p in placed) {
            assertTrue(p.left >= -0.01f && p.top >= -0.01f, "label ${p.text} outside (top-left): ${p.left},${p.top}")
            assertTrue(p.right <= 802f && p.bottom <= 602f, "label ${p.text} outside (bottom-right): ${p.right},${p.bottom}")
        }
        for (i in placed.indices) for (j in i + 1 until placed.size) {
            assertFalse(placed[i].overlaps(placed[j], gap = 0f), "labels overlap: '${placed[i].text}' and '${placed[j].text}'")
        }
    }

    @Test
    fun `marker layout clamps labels and handles empty input`() {
        assertTrue(GraphMarkerLayout.layout(emptyList(), GraphTransform(GraphViewport(), 400f, 300f), 400f, 300f).isEmpty())
        val corner = listOf(AnalysisMarker(MarkerKind.ROOT, 10.0, 6.0, "x = 10"))
        val placed = GraphMarkerLayout.layout(corner, GraphTransform(GraphViewport(), 400f, 300f), 400f, 300f)
        assertEquals(1, placed.size)
        assertNotNull(placed[0])
        assertTrue(placed[0].left >= 0f && placed[0].top >= 0f)
        assertTrue(placed[0].right <= 401f && placed[0].bottom <= 301f)
    }
}
