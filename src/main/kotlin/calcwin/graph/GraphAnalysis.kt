package calcwin.graph

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Kind of an analysis marker; also selects the marker color/shape. */
enum class MarkerKind(val label: String) {
    ROOT("root"),
    MIN("min"),
    MAX("max"),
    INTERSECTION("intersection"),
    INFLECTION("inflection"),
}

/** A local extremum found by [GraphAnalysis.findExtrema]. */
data class Extremum(val x: Double, val y: Double, val kind: MarkerKind)

/** An analysis marker in world coordinates. */
data class AnalysisMarker(
    val kind: MarkerKind,
    val x: Double,
    val y: Double,
    val label: String,
    val itemId: String? = null,
    val itemIds: List<String> = emptyList(),
    val color: Int = GRAPH_DEFAULT_COLOR,
    val expression: String = "",
)

/**
 * Numeric analysis for Cartesian curves: roots, local extrema, intersections
 * and inflection points.
 *
 * Strategy: a batched scan over [xMin, xMax] locates sign changes / local
 * extrema of f (or of a numeric derivative); each candidate is then refined
 * with bisection (roots) or golden-section search (extrema / inflections) to
 * well below 1e-6. Poles and jump discontinuities are rejected by checking the
 * residual at the refined root, so `1/x` does not produce a phantom root at 0.
 */
object GraphAnalysis {
    const val DEFAULT_SAMPLES: Int = 400
    const val REFINE_TOL: Double = 1e-10
    const val DEDUPE_TOL: Double = 1e-5

    // ------------------------------------------------------------ roots

    /** Refines a bracketed root with bisection. Returns null for poles/jumps. */
    fun bisectRoot(f: (Double) -> Double, a: Double, b: Double, tol: Double = REFINE_TOL): Double? {
        var lo = min(a, b)
        var hi = max(a, b)
        var flo = safe(f, lo)
        var fhi = safe(f, hi)
        if (flo.isNaN() || fhi.isNaN() || !flo.isFinite() || !fhi.isFinite()) return null
        if (flo == 0.0) return lo
        if (fhi == 0.0) return hi
        if ((flo > 0.0) == (fhi > 0.0)) return null
        val residualScale = max(1.0, max(abs(flo), abs(fhi)))
        var iterations = 0
        while (hi - lo > tol && iterations++ < 120) {
            val mid = 0.5 * (lo + hi)
            if (mid == lo || mid == hi) break
            val fm = safe(f, mid)
            // A non-finite value inside the bracket means a pole/domain gap, not a root.
            if (fm.isNaN() || !fm.isFinite()) return null
            if (fm == 0.0) return mid
            if ((flo > 0.0) != (fm > 0.0)) {
                hi = mid
                fhi = fm
            } else {
                lo = mid
                flo = fm
            }
        }
        val root = 0.5 * (lo + hi)
        val residual = safe(f, root)
        if (residual.isNaN() || !residual.isFinite()) return null
        // Near a genuine root the residual is tiny; near a pole it is huge.
        if (abs(residual) > max(1e-6, 1e-9 * residualScale)) return null
        return root
    }

    /** All roots of f(x) = 0 in [xMin, xMax], sorted and deduplicated. */
    fun findRoots(
        f: (Double) -> Double,
        xMin: Double,
        xMax: Double,
        samples: Int = DEFAULT_SAMPLES,
        tol: Double = REFINE_TOL,
        dedupeTol: Double = DEDUPE_TOL,
    ): List<Double> {
        if (!xMin.isFinite() || !xMax.isFinite() || xMax <= xMin) return emptyList()
        val n = samples.coerceAtLeast(8)
        val xs = linspace(xMin, xMax, n)
        val ys = DoubleArray(n) { safe(f, xs[it]) }
        val roots = ArrayList<Double>()

        for (i in 0 until n - 1) {
            val y0 = ys[i]
            val y1 = ys[i + 1]
            if (!y0.isFinite() || !y1.isFinite()) continue
            if (y0 == 0.0) {
                roots += xs[i]
                continue
            }
            if (y1 == 0.0) {
                roots += xs[i + 1]
                continue
            }
            if ((y0 > 0.0) != (y1 > 0.0)) {
                bisectRoot(f, xs[i], xs[i + 1], tol)?.let { roots += it }
            }
        }

        // Tangent (even-multiplicity) roots: |f| has a local minimum that touches zero.
        for (i in 1 until n - 1) {
            val a = abs(ys[i - 1])
            val b = abs(ys[i])
            val c = abs(ys[i + 1])
            if (a.isNaN() || b.isNaN() || c.isNaN()) continue
            if (!a.isFinite() || !b.isFinite() || !c.isFinite()) continue
            val candidate = (b <= a && b <= c) && (b < a || b < c)
            if (!candidate) continue
            val localScale = max(a, c)
            if (b > localScale * 0.25) continue
            val xr = goldenSection({ x -> abs(safe(f, x)) }, xs[i - 1], xs[i + 1], maximize = false, tol = tol) ?: continue
            val residual = abs(safe(f, xr))
            if (!residual.isFinite()) continue
            if (residual <= localScale * 1e-7) roots += xr
        }

        return dedupe(roots, dedupeTol).filter { it >= xMin - dedupeTol && it <= xMax + dedupeTol }
    }

    // ------------------------------------------------------------ extrema

    /** Local minima and maxima of f in [xMin, xMax], sorted by x. */
    fun findExtrema(
        f: (Double) -> Double,
        xMin: Double,
        xMax: Double,
        samples: Int = DEFAULT_SAMPLES,
        tol: Double = REFINE_TOL,
        dedupeTol: Double = 1e-4,
    ): List<Extremum> {
        if (!xMin.isFinite() || !xMax.isFinite() || xMax <= xMin) return emptyList()
        val n = samples.coerceAtLeast(8)
        val xs = linspace(xMin, xMax, n)
        val ys = DoubleArray(n) { safe(f, xs[it]) }
        val out = ArrayList<Extremum>()
        for (i in 1 until n - 1) {
            val y0 = ys[i - 1]
            val y1 = ys[i]
            val y2 = ys[i + 1]
            if (!y0.isFinite() || !y1.isFinite() || !y2.isFinite()) continue
            val isMax = (y1 > y0 && y1 >= y2) || (y1 >= y0 && y1 > y2)
            val isMin = (y1 < y0 && y1 <= y2) || (y1 <= y0 && y1 < y2)
            if (!isMax && !isMin) continue
            val xr = goldenSection(f, xs[i - 1], xs[i + 1], maximize = isMax, tol = tol) ?: continue
            val yr = safe(f, xr)
            if (!yr.isFinite()) continue
            // Verify it is a genuine local extremum (guards against noisy brackets).
            val h = max(1e-5, (xMax - xMin) * 1e-5)
            val left = safe(f, (xr - h).coerceAtLeast(xMin))
            val right = safe(f, (xr + h).coerceAtMost(xMax))
            if (!left.isFinite() || !right.isFinite()) continue
            val ok = if (isMax) yr >= left - 1e-9 && yr >= right - 1e-9 else yr <= left + 1e-9 && yr <= right + 1e-9
            if (!ok) continue
            out += Extremum(xr, yr, if (isMax) MarkerKind.MAX else MarkerKind.MIN)
        }
        // Deduplicate by x (keep the most extreme y for the kind).
        val sorted = out.sortedBy { it.x }
        val deduped = ArrayList<Extremum>()
        for (e in sorted) {
            val last = deduped.lastOrNull()
            if (last != null && abs(last.x - e.x) <= dedupeTol && last.kind == e.kind) {
                val better = if (e.kind == MarkerKind.MAX) e.y > last.y else e.y < last.y
                if (better) deduped[deduped.size - 1] = e
            } else {
                deduped += e
            }
        }
        return deduped
    }

    // ------------------------------------------------------------ intersections

    /** x values where f(x) = g(x) in [xMin, xMax]. */
    fun findIntersections(
        f: (Double) -> Double,
        g: (Double) -> Double,
        xMin: Double,
        xMax: Double,
        samples: Int = DEFAULT_SAMPLES,
        tol: Double = REFINE_TOL,
        dedupeTol: Double = DEDUPE_TOL,
    ): List<Double> = findRoots({ x -> safe(f, x) - safe(g, x) }, xMin, xMax, samples, tol, dedupeTol)

    // ------------------------------------------------------------ inflections

    /**
     * Inflection points: x where f'' changes sign (found as extrema of a numeric
     * first derivative). Returns the x coordinates, sorted and deduplicated.
     */
    fun findInflections(
        f: (Double) -> Double,
        xMin: Double,
        xMax: Double,
        samples: Int = DEFAULT_SAMPLES,
        tol: Double = REFINE_TOL,
        dedupeTol: Double = 1e-4,
    ): List<Double> {
        if (!xMin.isFinite() || !xMax.isFinite() || xMax <= xMin) return emptyList()
        val n = samples.coerceAtLeast(12)
        val xs = linspace(xMin, xMax, n)
        val ys = DoubleArray(n) { safe(f, xs[it]) }
        // Numeric derivative at interior samples: d[i] ≈ f'(xs[i]) for i in 1..n-2.
        val ds = DoubleArray(n) { Double.NaN }
        for (i in 1 until n - 1) {
            val dy = ys[i + 1] - ys[i - 1]
            val dx = xs[i + 1] - xs[i - 1]
            if (ys[i + 1].isFinite() && ys[i - 1].isFinite() && dx > 0.0) ds[i] = dy / dx
        }
        val out = ArrayList<Double>()
        for (i in 2 until n - 2) {
            val d0 = ds[i - 1]
            val d1 = ds[i]
            val d2 = ds[i + 1]
            if (!d0.isFinite() || !d1.isFinite() || !d2.isFinite()) continue
            val isMax = (d1 > d0 && d1 >= d2) || (d1 >= d0 && d1 > d2)
            val isMin = (d1 < d0 && d1 <= d2) || (d1 <= d0 && d1 < d2)
            if (!isMax && !isMin) continue
            val xr = goldenSection({ x -> numericDerivative(f, x) }, xs[i - 1], xs[i + 1], maximize = isMax, tol = tol)
                ?: continue
            if (!xr.isFinite() || xr < xMin - 1e-9 || xr > xMax + 1e-9) continue
            // Verify the derivative really has a local extremum at xr (works for symmetric
            // functions like x^3 or sin, where f'(xr-h) == f'(xr+h)).
            val h = max(1e-3, (xMax - xMin) * 1e-3)
            val dMid = numericDerivative(f, xr)
            val dLeft = numericDerivative(f, (xr - h).coerceAtLeast(xMin))
            val dRight = numericDerivative(f, (xr + h).coerceAtMost(xMax))
            if (!dMid.isFinite() || !dLeft.isFinite() || !dRight.isFinite()) continue
            // A flat stretch of f' (e.g. |x| for x<0) is not an inflection: require real curvature.
            val variation = max(abs(dLeft - dMid), abs(dRight - dMid))
            if (variation < 1e-9) continue
            val ok = if (isMax) {
                dMid >= dLeft - 1e-9 && dMid >= dRight - 1e-9
            } else {
                dMid <= dLeft + 1e-9 && dMid <= dRight + 1e-9
            }
            if (!ok) continue
            out += xr
        }
        return dedupe(out, dedupeTol)
    }

    // ------------------------------------------------------------ helpers

    /** Sorted unique values, merging entries within [tol]. */
    fun dedupe(values: List<Double>, tol: Double = DEDUPE_TOL): List<Double> {
        val sorted = values.filter { it.isFinite() }.sorted()
        val out = ArrayList<Double>()
        for (v in sorted) {
            val last = out.lastOrNull()
            if (last == null || abs(v - last) > tol) out += v
        }
        return out
    }

    /** Central-difference derivative with a step scaled to |x|. */
    fun numericDerivative(f: (Double) -> Double, x: Double): Double {
        val h = 1e-5 * max(1.0, abs(x))
        val a = safe(f, x - h)
        val b = safe(f, x + h)
        if (!a.isFinite() || !b.isFinite()) return Double.NaN
        return (b - a) / (2.0 * h)
    }

    /** Golden-section search for a local max/min of f on [a, b]. */
    fun goldenSection(f: (Double) -> Double, a: Double, b: Double, maximize: Boolean, tol: Double = REFINE_TOL): Double? {
        var lo = min(a, b)
        var hi = max(a, b)
        if (hi - lo < 1e-14) return (lo + hi) / 2.0
        val phi = (sqrt(5.0) - 1.0) / 2.0
        var c = hi - phi * (hi - lo)
        var d = lo + phi * (hi - lo)
        var fc = safe(f, c)
        var fd = safe(f, d)
        if (!fc.isFinite() || !fd.isFinite()) return null
        var iterations = 0
        while (hi - lo > tol && iterations++ < 120) {
            if (maximize) {
                if (fc >= fd) {
                    hi = d
                    d = c
                    fd = fc
                    c = hi - phi * (hi - lo)
                    fc = safe(f, c)
                    if (!fc.isFinite()) return null
                } else {
                    lo = c
                    c = d
                    fc = fd
                    d = lo + phi * (hi - lo)
                    fd = safe(f, d)
                    if (!fd.isFinite()) return null
                }
            } else {
                if (fc <= fd) {
                    hi = d
                    d = c
                    fd = fc
                    c = hi - phi * (hi - lo)
                    fc = safe(f, c)
                    if (!fc.isFinite()) return null
                } else {
                    lo = c
                    c = d
                    fc = fd
                    d = lo + phi * (hi - lo)
                    fd = safe(f, d)
                    if (!fd.isFinite()) return null
                }
            }
        }
        return (lo + hi) / 2.0
    }

    private fun safe(f: (Double) -> Double, x: Double): Double = try {
        val y = f(x)
        if (y.isFinite()) y else Double.NaN
    } catch (t: Throwable) {
        Double.NaN
    }

    private fun linspace(a: Double, b: Double, n: Int): DoubleArray =
        DoubleArray(n) { i -> a + (b - a) * i.toDouble() / (n - 1).toDouble() }
}

/**
 * Sample-based analysis for graph scenes.
 *
 * The scene already contains a dense sample series per curve; refining roots,
 * extrema, inflections and intersections locally with a cubic interpolant of
 * those samples avoids per-point Symja evaluations (which cost ~60–100 ms each)
 * and keeps a Graph1 render fast. Accuracy is ~1e-6…1e-4 for smooth functions.
 *
 * [GraphAnalysis.findRoots] / [findExtrema] / [findIntersections] /
 * [findInflections] remain the precise function-based solvers (used by tests
 * and any caller that can evaluate f directly).
 */
object GraphSampleAnalysis {
    data class SampleSummary(
        val roots: List<Double> = emptyList(),
        val extrema: List<Extremum> = emptyList(),
        val inflections: List<Double> = emptyList(),
    )

    /** Analyses each continuous segment separately; results are combined, sorted and deduplicated. */
    fun analyze(
        segments: List<List<PlotPoint>>,
        findRoots: Boolean,
        findExtrema: Boolean,
        findInflections: Boolean,
    ): SampleSummary {
        val extrema = ArrayList<Extremum>()
        val roots = ArrayList<Double>()
        val inflections = ArrayList<Double>()
        for (seg in segments) {
            if (seg.size < 5) continue
            val xs = DoubleArray(seg.size) { seg[it].x }
            val ys = DoubleArray(seg.size) { seg[it].y }
            if (findRoots) roots += signChangeRoots(xs, ys).map { it.first }
            if (findExtrema || findRoots) {
                val segExt = extremaInSegment(xs, ys, if (findRoots) roots else null)
                if (findExtrema) extrema += segExt
            }
            if (findInflections) inflections += inflectionsInSegment(xs, ys)
        }
        return SampleSummary(
            roots = GraphAnalysis.dedupe(roots, 1e-4),
            extrema = extrema.sortedBy { it.x },
            inflections = GraphAnalysis.dedupe(inflections, 1e-3),
        )
    }

    /** Intersections of two sampled Cartesian curves as (x, y) pairs, sorted by x. */
    fun intersections(a: CartesianPlot, b: CartesianPlot, samples: Int = 400): List<Pair<Double, Double>> {
        val lo = max(a.sampleMinX, b.sampleMinX)
        val hi = min(a.sampleMaxX, b.sampleMaxX)
        if (!lo.isFinite() || !hi.isFinite() || hi - lo < 1e-9) return emptyList()
        val n = samples.coerceIn(64, 1000)
        val xs = DoubleArray(n) { lo + (hi - lo) * it.toDouble() / (n - 1).toDouble() }
        val fa = resample(a.segments, xs)
        val fb = resample(b.segments, xs)
        val h = DoubleArray(n) { i ->
            if (fa[i].isFinite() && fb[i].isFinite()) fa[i] - fb[i] else Double.NaN
        }
        val out = ArrayList<Pair<Double, Double>>()
        for ((r, idx) in signChangeRoots(xs, h)) {
            val yA = cubicAt(xs, fa, idx, r)
            val yB = cubicAt(xs, fb, idx, r)
            val y = if (yA.isFinite() && yB.isFinite()) {
                if (abs(yA - yB) > 1e-3 * max(1.0, abs(yA))) continue
                0.5 * (yA + yB)
            } else {
                continue
            }
            if (y.isFinite()) out += r to y
        }
        return out
    }

    /** Linear interpolation of a curve's value at [x] (null outside the sampled range/gaps). */
    fun valueAt(segments: List<List<PlotPoint>>, x: Double): Double? {
        for (seg in segments) {
            if (seg.size < 2) continue
            if (x < seg.first().x - 1e-9 || x > seg.last().x + 1e-9) continue
            var j = 0
            while (j < seg.size - 2 && seg[j + 1].x < x) j++
            val p0 = seg[j]
            val p1 = seg[j + 1]
            if (p1.x == p0.x) return p0.y
            val t = ((x - p0.x) / (p1.x - p0.x)).coerceIn(0.0, 1.0)
            return p0.y + t * (p1.y - p0.y)
        }
        return null
    }

    // ------------------------------------------------------------ cubic helpers

    /** Start index of a 4-point window containing the bracket [xs[i], xs[i+1]]. */
    private fun windowStart(n: Int, i: Int): Int = if (n <= 4) 0 else (i - 1).coerceIn(0, n - 4)

    /** Lagrange cubic (or lower-order when fewer than 4 points) through the window. */
    private fun cubicEval(xs: DoubleArray, ys: DoubleArray, start: Int, x: Double): Double {
        val n = xs.size
        val count = min(4, n)
        val s = start.coerceIn(0, n - count)
        var sum = 0.0
        for (a in 0 until count) {
            val xa = xs[s + a]
            val ya = ys[s + a]
            if (!ya.isFinite()) return Double.NaN
            var term = ya
            for (b in 0 until count) {
                if (b == a) continue
                val xb = xs[s + b]
                if (xb == xa) continue
                term *= (x - xb) / (xa - xb)
            }
            sum += term
        }
        return sum
    }

    private fun cubicAt(xs: DoubleArray, ys: DoubleArray, idx: Int, x: Double): Double =
        cubicEval(xs, ys, windowStart(xs.size, idx), x)

    /** Sign-change roots of sampled values, refined on the local cubic; returns (root, bracketIndex). */
    private fun signChangeRoots(xs: DoubleArray, ys: DoubleArray): List<Pair<Double, Int>> {
        val out = ArrayList<Pair<Double, Int>>()
        val n = xs.size
        for (i in 0 until n - 1) {
            val y0 = ys[i]
            val y1 = ys[i + 1]
            if (!y0.isFinite() || !y1.isFinite()) continue
            if (y0 == 0.0) {
                out += xs[i] to i
                continue
            }
            if (y1 == 0.0) {
                out += xs[i + 1] to i
                continue
            }
            if ((y0 > 0.0) == (y1 > 0.0)) continue
            val start = windowStart(n, i)
            var lo = xs[i]
            var hi = xs[i + 1]
            var flo = cubicEval(xs, ys, start, lo)
            if (!flo.isFinite()) flo = y0
            var ok = true
            for (iter in 0 until 60) {
                val mid = 0.5 * (lo + hi)
                if (mid <= lo || mid >= hi) break
                val fm = cubicEval(xs, ys, start, mid)
                if (!fm.isFinite()) {
                    ok = false
                    break
                }
                if (fm == 0.0) {
                    lo = mid
                    hi = mid
                    break
                }
                if ((flo > 0.0) != (fm > 0.0)) {
                    hi = mid
                } else {
                    lo = mid
                    flo = fm
                }
            }
            if (!ok) continue
            val r = 0.5 * (lo + hi)
            val fr = cubicEval(xs, ys, start, r)
            // Residual guard: reject jumps (the cubic only approximates f locally).
            if (fr.isFinite() && abs(fr) <= max(1e-6, 1e-2 * max(abs(y0), abs(y1)))) out += r to i
        }
        return out
    }

    /** Extrema from a change of sign in the sampled derivative; refined on the local cubic. */
    private fun extremaInSegment(
        xs: DoubleArray,
        ys: DoubleArray,
        tangentRoots: MutableList<Double>?,
    ): List<Extremum> {
        val n = xs.size
        if (n < 5) return emptyList()
        val d = DoubleArray(n) { Double.NaN }
        for (i in 0 until n) {
            val h = when (i) {
                0 -> xs[1] - xs[0]
                n - 1 -> xs[n - 1] - xs[n - 2]
                else -> xs[i + 1] - xs[i - 1]
            }
            val dy = when (i) {
                0 -> ys[1] - ys[0]
                n - 1 -> ys[n - 1] - ys[n - 2]
                else -> ys[i + 1] - ys[i - 1]
            }
            if (h > 0.0 && dy.isFinite()) d[i] = dy / h
        }
        val out = ArrayList<Extremum>()
        for (i in 0 until n - 1) {
            val a = d[i]
            val b = d[i + 1]
            if (!a.isFinite() || !b.isFinite()) continue
            if ((a > 0.0) == (b > 0.0)) continue
            val isMax = a > 0.0 && b < 0.0
            val start = windowStart(n, i)
            val xr = GraphAnalysis.goldenSection(
                { x -> cubicEval(xs, ys, start, x) },
                xs[i], xs[i + 1], maximize = isMax, tol = 1e-10,
            ) ?: continue
            val yr = cubicEval(xs, ys, start, xr)
            if (!yr.isFinite()) continue
            // Distant peaks must not turn a near miss into a tangent root.
            val localScale = max(abs(ys[i]), abs(ys[i + 1]))
            if (abs(yr) <= localScale * 1e-7) tangentRoots?.add(xr)
            out += Extremum(xr, yr, if (isMax) MarkerKind.MAX else MarkerKind.MIN)
        }
        // Deduplicate near-identical extrema (e.g. a flat top detected twice).
        val deduped = ArrayList<Extremum>()
        for (e in out.sortedBy { it.x }) {
            val last = deduped.lastOrNull()
            if (last != null && abs(last.x - e.x) <= 1e-3 && last.kind == e.kind) continue
            deduped += e
        }
        return deduped
    }

    /** Inflections: sign changes of f'' detected from the sampled derivative and refined on the local cubic. */
    private fun inflectionsInSegment(xs: DoubleArray, ys: DoubleArray): List<Double> {
        val n = xs.size
        if (n < 7) return emptyList()
        // First derivative at every sample (one-sided at the ends).
        val d = DoubleArray(n) { Double.NaN }
        for (i in 0 until n) {
            val h = when (i) {
                0 -> xs[1] - xs[0]
                n - 1 -> xs[n - 1] - xs[n - 2]
                else -> xs[i + 1] - xs[i - 1]
            }
            val dy = when (i) {
                0 -> ys[1] - ys[0]
                n - 1 -> ys[n - 1] - ys[n - 2]
                else -> ys[i + 1] - ys[i - 1]
            }
            if (h > 0.0 && dy.isFinite()) d[i] = dy / h
        }
        val s = DoubleArray(n - 1) { k -> if (d[k].isFinite() && d[k + 1].isFinite()) d[k + 1] - d[k] else Double.NaN }
        val out = ArrayList<Double>()
        var prevSign = 0
        var prevIdx = -1
        for (k in 0 until n - 1) {
            val v = s[k]
            if (!v.isFinite()) {
                prevSign = 0
                prevIdx = -1
                continue
            }
            if (abs(v) < 1e-12) continue
            val sign = if (v > 0) 1 else -1
            if (prevSign != 0 && sign != prevSign) {
                val loIdx = prevIdx.coerceIn(0, n - 1)
                val hiIdx = (k + 1).coerceIn(0, n - 1)
                if (hiIdx > loIdx) {
                    val a = xs[loIdx]
                    val b = xs[hiIdx]
                    val start = windowStart(n, (loIdx + hiIdx) / 2)
                    val h = (b - a) * 0.01
                    fun p2(x: Double): Double =
                        (cubicEval(xs, ys, start, x + h) - 2.0 * cubicEval(xs, ys, start, x) + cubicEval(xs, ys, start, x - h)) / (h * h)
                    val dA = p2(a)
                    val dB = p2(b)
                    if (dA.isFinite() && dB.isFinite() && (dA > 0.0) != (dB > 0.0)) {
                        val root = a + (b - a) * (dA / (dA - dB))
                        if (root.isFinite() && root >= a - 1e-9 && root <= b + 1e-9) out += root
                    }
                }
                prevSign = sign
                prevIdx = k
            } else if (prevSign == 0) {
                prevSign = sign
                prevIdx = k
            } else {
                prevIdx = k
            }
        }
        return out
    }

    /** Resamples sampled curve segments onto [xs] (linear interpolation; NaN outside/gaps). */
    private fun resample(segments: List<List<PlotPoint>>, xs: DoubleArray): DoubleArray {
        val out = DoubleArray(xs.size) { Double.NaN }
        for (seg in segments) {
            if (seg.size < 2) continue
            val firstX = seg.first().x
            val lastX = seg.last().x
            var j = 0
            for (i in xs.indices) {
                val x = xs[i]
                if (x < firstX - 1e-12 || x > lastX + 1e-12) continue
                while (j < seg.size - 2 && seg[j + 1].x < x) j++
                val p0 = seg[j]
                val p1 = seg[j + 1]
                if (x < p0.x - 1e-12 || x > p1.x + 1e-12) continue
                out[i] = if (p1.x == p0.x) p0.y else p0.y + (x - p0.x) / (p1.x - p0.x) * (p1.y - p0.y)
            }
        }
        return out
    }
}

/**
 * Collision-avoided label placement for analysis markers (used by the Compose
 * canvas and the PNG renderer). Marker positions are transformed to plot-local
 * pixels; labels are tried at several offsets around the marker and the first
 * non-overlapping, in-bounds candidate wins.
 */
data class PlacedLabel(
    val marker: AnalysisMarker,
    val text: String,
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height

    fun overlaps(other: PlacedLabel, gap: Float = 1f): Boolean =
        left < other.right + gap && right + gap > other.left && top < other.bottom + gap && bottom + gap > other.top
}

object GraphMarkerLayout {
    private val OFFSETS: List<Pair<Float, Float>> = listOf(
        10f to -22f,
        10f to 6f,
        -10f to -22f,
        -10f to 6f,
        -0.5f to -26f,
        -0.5f to 10f,
        14f to -36f,
        -14f to -36f,
        14f to 20f,
        -14f to 20f,
        -0.5f to -42f,
        -0.5f to 26f,
    )

    fun layout(
        markers: List<AnalysisMarker>,
        transform: GraphTransform,
        plotWidth: Float,
        plotHeight: Float,
        charWidth: Float = 6.4f,
        lineHeight: Float = 15f,
    ): List<PlacedLabel> {
        if (markers.isEmpty() || plotWidth <= 2f || plotHeight <= 2f) return emptyList()
        val placed = ArrayList<PlacedLabel>()
        for (marker in markers) {
            val sx = transform.xToPx(marker.x)
            val sy = transform.yToPx(marker.y)
            val text = marker.label
            val w = text.length * charWidth + 10f
            val h = lineHeight
            var best: PlacedLabel? = null
            var bestOverlap = Float.MAX_VALUE
            for ((dx, dy) in OFFSETS) {
                var left = if (dx == -0.5f) sx - w / 2f else if (dx < 0f) sx - w + dx else sx + dx
                var top = sy + dy
                left = left.coerceIn(2f, max(2f, plotWidth - w - 2f))
                top = top.coerceIn(2f, max(2f, plotHeight - h - 2f))
                val candidate = PlacedLabel(marker, text, left, top, w, h)
                var overlapArea = 0f
                for (p in placed) {
                    if (!candidate.overlaps(p)) continue
                    val ox = min(candidate.right, p.right) - max(candidate.left, p.left)
                    val oy = min(candidate.bottom, p.bottom) - max(candidate.top, p.top)
                    overlapArea += max(0f, ox) * max(0f, oy)
                }
                if (overlapArea <= 0f) {
                    best = candidate
                    bestOverlap = 0f
                    break
                }
                if (overlapArea < bestOverlap) {
                    bestOverlap = overlapArea
                    best = candidate
                }
            }
            if (best != null) placed += best
        }
        return placed
    }
}
