package calcwin.graph

import calcwin.input.ParseException
import calcwin.input.Parser
import calcwin.math.AstLowering
import calcwin.math.EvalConfig
import calcwin.math.SymjaEngine
import org.matheclipse.core.interfaces.IExpr
import kotlin.math.abs
import kotlin.math.max

/** Shared lowering, batched Symja evaluation, and curve-sampling utilities. */
open class GraphSamplingRuntime(
    protected val engine: SymjaEngine,
    protected val config: EvalConfig,
    protected val userFunctions: Set<String>,
) {
    protected sealed interface Lowered {
        data class Ok(val body: String) : Lowered
        data class Err(val message: String) : Lowered
    }

    protected data class Prepared(val body: String, val variable: String)
    protected fun lowerExpression(source: String, variables: List<String>, paramName: String, paramValue: Double): Lowered {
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

    protected fun normalizeCartesian(raw: String): String {
        var s = raw.trim()
        CARTESIAN_PREFIX.find(s)?.let { s = s.substring(it.range.last + 1).trim() }
        s = s.replace("==", "=")
        // `y = x^2` handled above; tolerate a stray `x^2 = y` only when the RHS is exactly y.
        return s
    }

    protected fun normalizePolar(raw: String): String {
        var s = raw.trim()
        POLAR_PREFIX.find(s)?.let { s = s.substring(it.range.last + 1).trim() }
        return s
    }

    protected fun normalizeParamX(raw: String): String {
        var s = raw.trim()
        PARAM_X_PREFIX.find(s)?.let { s = s.substring(it.range.last + 1).trim() }
        return s
    }

    protected fun normalizeParamY(raw: String): String {
        var s = raw.trim()
        PARAM_Y_PREFIX.find(s)?.let { s = s.substring(it.range.last + 1).trim() }
        return s
    }

    protected fun normalizeImplicit(raw: String): String {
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


    protected data class RangeSamples(val xs: DoubleArray, val ys: DoubleArray)

    protected data class PairSamples(val xs: DoubleArray, val ys: DoubleArray, val ys2: DoubleArray)

    protected fun evalSingle(prep: Prepared, x: Double): Double? {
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
    protected fun evalRange(prep: Prepared, lo: Double, hi: Double, n: Int): RangeSamples? {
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
    protected fun evalRangePair(prep1: Prepared, prep2: Prepared, lo: Double, hi: Double, n: Int): PairSamples? {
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

    /** Analytic derivative via Symja `D[...]`; null when the result is not numerically usable. */
    protected fun analyticDerivative(prep: Prepared): String? {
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

    protected fun round6(value: Double): Double = if (value.isFinite()) Math.round(value * 1_000_000.0) / 1_000_000.0 else 0.0

    /** Formats a double as an exact rational expression (6-decimal precision) for Symja. */
    protected fun rational(value: Double): String {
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

    protected fun gcd(a: Long, b: Long): Long {
        var x = a
        var y = b
        while (y != 0L) {
            val t = x % y
            x = y
            y = t
        }
        return if (x == 0L) 1L else x
    }

    protected fun numericDerivativeSamples(xs: DoubleArray, ys: DoubleArray): DoubleArray {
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

    protected fun toDouble(expr: IExpr?): Double {
        if (expr == null) return Double.NaN
        if (expr.isList()) return Double.NaN
        if (expr.isNaN() || expr.isIndeterminate() || expr.isInfinity() || expr.isComplexInfinity() ||
            expr.isComplex() || expr.isComplexNumeric() || expr.isDirectedInfinity()
        ) return Double.NaN
        val d = runCatching { expr.evalDouble() }.getOrNull() ?: return Double.NaN
        return if (d.isFinite()) d else Double.NaN
    }

    /** Removes obvious Symja-isms from a derivative expression for the legend. */
    protected fun prettify(expr: String): String {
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


    /**
     * Splits a sampled series into drawable segments. Breaks on non-finite values,
     * on large vertical jumps, and at asymptote signatures (a sign change where
     * both sides grow in magnitude away from the gap, e.g. 1/x at x = 0).
     */
    protected fun splitSegments(xs: DoubleArray, ys: DoubleArray, viewHeight: Double): List<List<PlotPoint>> {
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

    protected fun linspace(a: Double, b: Double, n: Int): DoubleArray =
        DoubleArray(n) { i -> a + (b - a) * i.toDouble() / (n - 1).toDouble() }

    companion object {
        private const val SINGLE_TIMEOUT_MS = 5_000L
        private const val BATCH_TIMEOUT_MS = 20_000L
        private val CARTESIAN_PREFIX = Regex("""^\s*(?:y|f\s*\(\s*x\s*\))\s*=\s*""", RegexOption.IGNORE_CASE)
        private val POLAR_PREFIX = Regex("""^\s*(?:r(?:\s*\(\s*t\s*\))?)\s*=\s*""", RegexOption.IGNORE_CASE)
        private val PARAM_X_PREFIX = Regex("""^\s*x\s*\(\s*t\s*\)\s*=\s*""", RegexOption.IGNORE_CASE)
        private val PARAM_Y_PREFIX = Regex("""^\s*y\s*\(\s*t\s*\)\s*=\s*""", RegexOption.IGNORE_CASE)
        private val IMPLICIT_PREFIX = Regex("""^\s*f\s*\(\s*x\s*,\s*y\s*\)\s*=\s*""", RegexOption.IGNORE_CASE)
    }
}
