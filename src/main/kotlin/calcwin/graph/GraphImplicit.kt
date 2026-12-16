package calcwin.graph

import calcwin.input.ParseException
import calcwin.input.Parser
import calcwin.math.AstLowering
import calcwin.math.EvalConfig
import calcwin.math.SymjaEngine
import org.matheclipse.core.interfaces.IExpr
import kotlin.math.abs

/** Evaluates implicit curves and extracts their zero contours with marching squares. */
internal class GraphImplicitSampler(
    private val engine: SymjaEngine,
    private val config: EvalConfig,
    private val userFunctions: Set<String>,
) {
    private sealed interface Lowered {
        data class Ok(val body: String) : Lowered
        data class Err(val message: String) : Lowered
    }

    fun sample(item: GraphItem, viewport: GraphViewport, gridX: Int, gridY: Int): ImplicitPlot {
        val vp = viewport.sanitized()
        val expression = normalizeImplicit(item.expression)
        if (expression.isBlank()) return ImplicitPlot(item.id, item.displayName(), item.color, item.expression, error = "Enter f(x, y)")
        val lowered = lower(expression, vp.parameterName, vp.parameterValue)
        if (lowered is Lowered.Err) return ImplicitPlot(item.id, item.displayName(), item.color, item.expression, error = lowered.message)
        val nx = gridX.coerceIn(24, 240)
        val ny = gridY.coerceIn(24, 240)
        val xLo = round6(vp.minX)
        val xHi = round6(vp.maxX).let { if (it > xLo) it else xLo + 1e-6 }
        val yLo = round6(vp.minY)
        val yHi = round6(vp.maxY).let { if (it > yLo) it else yLo + 1e-6 }
        val xs = linspace(xLo, xHi, nx)
        val ys = linspace(yLo, yHi, ny)
        val values = evaluateGrid((lowered as Lowered.Ok).body, xs, ys)
            ?: return ImplicitPlot(item.id, item.displayName(), item.color, item.expression, error = "Could not evaluate f(x, y)")
        return ImplicitPlot(item.id, item.displayName(), item.color, item.expression.trim(), marchingSquares(xs, ys, values))
    }

    private fun lower(source: String, parameterName: String, parameterValue: Double): Lowered {
        val params = if (parameterName.isBlank()) emptyList() else listOf(parameterName)
        return try {
            val ast = Parser.parse(source.trim(), userFunctions = userFunctions, variables = (listOf("x", "y") + params).toSet())
            val body = AstLowering.lower(
                ast,
                config,
                variables = mapOf(parameterName to GraphTicks.formatNumber(parameterValue)),
            )
            Lowered.Ok(body)
        } catch (e: ParseException) {
            Lowered.Err(e.message ?: "Invalid expression")
        } catch (e: IllegalArgumentException) {
            Lowered.Err(e.message ?: "Invalid expression")
        } catch (e: Exception) {
            Lowered.Err(e.message ?: "Invalid expression")
        }
    }

    private fun normalizeImplicit(raw: String): String {
        var source = raw.trim()
        IMPLICIT_PREFIX.find(source)?.let { source = source.substring(it.range.last + 1).trim() }
        source = source.replace("==", "=")
        var equals = -1
        for (index in source.indices) {
            if (source[index] == '=' && (index == 0 || source[index - 1] !in charArrayOf('<', '>', '!', '='))) {
                equals = index
                break
            }
        }
        if (equals >= 0) {
            val lhs = source.substring(0, equals).trim()
            val rhs = source.substring(equals + 1).trim().ifEmpty { "0" }
            if (lhs.isNotEmpty()) return "($lhs) - ($rhs)"
        }
        return source
    }

    private fun evaluateGrid(body: String, xs: DoubleArray, ys: DoubleArray): Array<DoubleArray>? {
        val nx = xs.size
        val ny = ys.size
        if (nx < 2 || ny < 2) return null
        val yLo = rational(ys.first())
        val yHi = rational(ys.last()).let { if (it != yLo) it else rational(ys.last() + 1e-6) }
        val yStep = "(($yHi - $yLo)/${ny - 1})"
        val rows = Array(nx) { DoubleArray(ny) { Double.NaN } }
        var anyOk = false
        for (i in 0 until nx) {
            val rowBody = substituteVariable(body, "x", rational(xs[i]))
            val raw = "N[Table[($rowBody), {y, $yLo, $yHi, $yStep}]]"
            val out = engine.evaluateRaw(raw, ROW_TIMEOUT_MS)
            val expr = out.expr
            if (out.ok && expr != null && expr.isList() && expr.argSize() == ny) {
                anyOk = true
                for (j in 0 until ny) rows[i][j] = toDouble(expr.get(j + 1))
            }
        }
        return if (anyOk) rows else null
    }

    private fun substituteVariable(body: String, variable: String, replacement: String): String {
        val regex = Regex("(?<![A-Za-z0-9_])" + Regex.escape(variable) + "(?![A-Za-z0-9_])")
        return regex.replace(body, "($replacement)")
    }

    private fun round6(value: Double): Double = if (value.isFinite()) Math.round(value * 1_000_000.0) / 1_000_000.0 else 0.0

    private fun rational(value: Double): String {
        val scaled = Math.round(value * 1_000_000.0)
        if (scaled == 0L) return "0"
        if (scaled % 1_000_000L == 0L) return (scaled / 1_000_000L).toString()
        var numerator = scaled
        var denominator = 1_000_000L
        val divisor = gcd(abs(numerator), denominator)
        numerator /= divisor
        denominator /= divisor
        return if (denominator == 1L) numerator.toString() else "($numerator/$denominator)"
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

    private fun toDouble(expr: IExpr?): Double {
        if (expr == null || expr.isList() || expr.isNaN() || expr.isIndeterminate() || expr.isInfinity() ||
            expr.isComplexInfinity() || expr.isComplex() || expr.isComplexNumeric() || expr.isDirectedInfinity()
        ) return Double.NaN
        val value = runCatching { expr.evalDouble() }.getOrNull() ?: return Double.NaN
        return if (value.isFinite()) value else Double.NaN
    }

    private fun linspace(start: Double, end: Double, count: Int): DoubleArray =
        DoubleArray(count) { i -> start + (end - start) * i.toDouble() / (count - 1).toDouble() }

    private fun marchingSquares(xs: DoubleArray, ys: DoubleArray, grid: Array<DoubleArray>): List<List<PlotPoint>> {
        val nx = xs.size
        val ny = ys.size
        if (nx < 2 || ny < 2) return emptyList()
        fun value(i: Int, j: Int): Double = if (grid[i][j] == 0.0) 1e-12 else grid[i][j]
        val points = HashMap<Long, PlotPoint>()
        fun horizontal(i: Int, j: Int): Long {
            val key = (i.toLong() * ny + j) * 2L
            if (key !in points) {
                val a = value(i, j); val b = value(i + 1, j)
                val t = if (a == b) 0.5 else a / (a - b)
                points[key] = PlotPoint(xs[i] + t * (xs[i + 1] - xs[i]), ys[j])
            }
            return key
        }
        fun vertical(i: Int, j: Int): Long {
            val key = (i.toLong() * ny + j) * 2L + 1L
            if (key !in points) {
                val a = value(i, j); val b = value(i, j + 1)
                val t = if (a == b) 0.5 else a / (a - b)
                points[key] = PlotPoint(xs[i], ys[j] + t * (ys[j + 1] - ys[j]))
            }
            return key
        }
        val segments = ArrayList<LongArray>()
        for (i in 0 until nx - 1) for (j in 0 until ny - 1) {
            val a = value(i, j); val b = value(i + 1, j); val c = value(i + 1, j + 1); val d = value(i, j + 1)
            if (!a.isFinite() || !b.isFinite() || !c.isFinite() || !d.isFinite()) continue
            val pa = a > 0.0; val pb = b > 0.0; val pc = c > 0.0; val pd = d > 0.0
            val edges = ArrayList<Long>(4)
            if (pa != pb) edges += horizontal(i, j)
            if (pb != pc) edges += vertical(i + 1, j)
            if (pc != pd) edges += horizontal(i, j + 1)
            if (pd != pa) edges += vertical(i, j)
            when (edges.size) {
                2 -> segments += longArrayOf(edges[0], edges[1])
                4 -> if (pa) {
                    segments += longArrayOf(edges[0], edges[3]); segments += longArrayOf(edges[1], edges[2])
                } else {
                    segments += longArrayOf(edges[0], edges[1]); segments += longArrayOf(edges[2], edges[3])
                }
            }
        }
        if (segments.isEmpty()) return emptyList()
        val adjacent = HashMap<Long, ArrayList<Long>>()
        for (segment in segments) {
            if (segment[0] == segment[1]) continue
            adjacent.getOrPut(segment[0]) { ArrayList() } += segment[1]
            adjacent.getOrPut(segment[1]) { ArrayList() } += segment[0]
        }
        val visited = HashSet<Long>()
        val lines = ArrayList<List<PlotPoint>>()
        fun walk(start: Long): List<PlotPoint> {
            val line = ArrayList<PlotPoint>()
            var previous = -1L
            var current = start
            while (visited.add(current)) {
                points[current]?.let { line += it }
                val next = adjacent[current]?.firstOrNull { it != previous && it !in visited } ?: break
                previous = current
                current = next
            }
            return line
        }
        for ((key, neighbors) in adjacent) if (neighbors.size == 1 && key !in visited) {
            walk(key).takeIf { it.size >= 2 }?.let { lines += it }
        }
        for (key in adjacent.keys) if (key !in visited) {
            walk(key).takeIf { it.size >= 2 }?.let { lines += it }
        }
        return lines
    }

    private val IMPLICIT_PREFIX = Regex("""^\s*f\s*\(\s*x\s*,\s*y\s*\)\s*=\s*""", RegexOption.IGNORE_CASE)

    companion object {
        private const val ROW_TIMEOUT_MS = 8_000L
    }
}
