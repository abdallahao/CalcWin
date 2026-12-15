package calces.math

import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/** STAT mode presets (1-Var, 2-Var and regression families from the app). */
enum class StatMode(val label: String) {
    ONE_VAR("1-Var"),
    TWO_VAR("2-Var"),
    LINEAR("Linear"),
    QUADRATIC("Quadratic"),
    LOGARITHMIC("Logarithmic"),
    EXPONENTIAL("Exponential"),
    AB_EXPONENTIAL("AB Exponential"),
    POWER("Power"),
    INVERSE("Inverse"),
    ;

    val twoVariable: Boolean get() = this != ONE_VAR
    val regression: Boolean get() = this != ONE_VAR && this != TWO_VAR
}

/** One row of the STAT data grid; blank cells are allowed for unused columns. */
data class StatRow(val x: String = "", val y: String = "", val freq: String = "1")

data class StatItem(val label: String, val text: String, val latex: String)

data class RegressionInfo(
    val mode: StatMode,
    val modelText: String,
    val modelLatex: String,
    val coefficients: List<StatItem>,
    val correlation: StatItem?,
    val rSquared: StatItem?,
)

data class StatResult(
    val mode: StatMode,
    val expandedCount: Int,
    val items: List<StatItem>,
    val regression: RegressionInfo? = null,
)

data class StatOutcome(
    val ok: Boolean,
    val result: StatResult? = null,
    val error: String? = null,
)

/**
 * STAT mode computations.
 *
 * Rows are validated and expanded by frequency, then injected into Symja as
 * `$data = {{x, y}, …}`. The app's definitions from `symja_custom_definitions.txt`
 * provide count, sums, mean, min/max, median and quartiles (`NumberOfItems`,
 * `SumX`, `MeanX`, `MinX`, `MaxX`, `StatMedian`, `FirstQuartile`,
 * `ThirdQuartile`, plus the Y variants), evaluated with `N[...]` for calculator
 * decimals. Standard deviation/variance and all regressions are computed natively
 * here with the same formulas as the app definitions: Symja 3.2.0's
 * `StandardDeviation`/`Total` and `TiLnReg` hit iteration limits on decimal data
 * (the extracted `Ti*` definitions remain in symja_stats_definitions.txt for
 * parity/reference and work for integer data).
 */
class StatService(private val engine: SymjaEngine) {

    /** Literal most recently injected as `$data`; re-applied to the fresh session after cleanup. */
    @Volatile
    private var lastInjectedLiteral: String? = null

    fun compute(
        mode: StatMode,
        rows: List<StatRow>,
        timeoutMsOverride: Long = 20_000,
    ): StatOutcome {
        lastInjectedLiteral = null
        return try {
            computeInternal(mode, rows, timeoutMsOverride)
        } catch (t: Throwable) {
            StatOutcome(false, error = t.message ?: "Statistics computation failed")
        } finally {
            // $data/N-stat definitions can leave Symja's numeric state such that later
            // decimal evaluations (e.g. N[Sqrt[2]]) hit the iteration limit; start clean.
            // Re-inject the expanded data into the fresh session so `$data` stays available.
            val literal = lastInjectedLiteral
            runCatching { engine.resetSession() }
            if (literal != null) {
                runCatching { engine.evaluateRaw("Set[\$data, $literal]", 10_000) }
            }
        }
    }

    private fun computeInternal(mode: StatMode, rows: List<StatRow>, timeout: Long): StatOutcome {
        val used = rows.filter { it.x.isNotBlank() || it.y.isNotBlank() }
        if (used.isEmpty()) return StatOutcome(false, error = "Enter at least one data row")

        val expanded = ArrayList<Pair<String, String>>()
        val expandedValues = ArrayList<Pair<Double, Double>>()
        used.forEachIndexed { index, row ->
            val x = row.x.trim()
            val y = row.y.trim()
            if (x.isEmpty()) return StatOutcome(false, error = "Row ${index + 1}: x is required")
            if (mode.twoVariable && y.isEmpty()) return StatOutcome(false, error = "Row ${index + 1}: y is required")
            val freqText = row.freq.trim().ifEmpty { "1" }
            val freq = freqText.toIntOrNull()
                ?: return StatOutcome(false, error = "Row ${index + 1}: frequency must be a whole number")
            if (freq !in 1..10_000) return StatOutcome(false, error = "Row ${index + 1}: frequency must be between 1 and 10000")
            if (expanded.size + freq > MAX_EXPANDED_ROWS) {
                return StatOutcome(false, error = "Too many data points after frequency expansion (max $MAX_EXPANDED_ROWS)")
            }
            val xv = numericCell(x, timeout)
                ?: return StatOutcome(false, error = "Row ${index + 1}: '$x' is not a numeric value")
            val yv = if (mode.twoVariable) {
                numericCell(y, timeout) ?: return StatOutcome(false, error = "Row ${index + 1}: '$y' is not a numeric value")
            } else {
                0.0
            }
            repeat(freq) {
                expanded += x to (if (mode.twoVariable) y else "0")
                expandedValues += xv to yv
            }
        }

        val dataLiteral = expanded.joinToString(", ", "{", "}") { (x, y) -> "{$x, $y}" }
        val dataOutcome = engine.evaluateRaw("Set[\$data, $dataLiteral]", timeout)
        if (!dataOutcome.ok) {
            return StatOutcome(false, error = "Invalid data: ${dataOutcome.error ?: "could not load values"}")
        }
        lastInjectedLiteral = dataLiteral

        val xs = expandedValues.map { it.first }
        val ys = expandedValues.map { it.second }
        val n = xs.size

        // Count/sums/mean/min/max/median/quartiles come from the app definitions using $data;
        // if a definition query fails, fall back to the equivalent native value.
        fun defNum(command: String, fallback: Double): Double {
            val raw = engine.evaluateRaw("N[$command]", timeout)
            if (raw.ok && raw.expr != null) {
                runCatching { raw.expr.evalDouble() }.getOrNull()?.let { if (!it.isNaN()) return it }
            }
            return fallback
        }

        val items = ArrayList<StatItem>()
        val meanX = defNum("MeanX", xs.average())
        items += labeled("n", defNum("NumberOfItems", n.toDouble()))
        items += labeled("Σx", defNum("SumX", xs.sum()))
        items += labeled("Σx²", defNum("SumX2", xs.sumOf { it * it }))
        items += labeled("Mean x̄", meanX)
        items += stdItems(xs, meanX, "x")
        items += labeled("Min x", defNum("MinX", xs.min()))
        items += labeled("Max x", defNum("MaxX", xs.max()))
        items += labeled("Median", defNum("StatMedian", median(xs)))
        items += labeled("Q1", defNum("FirstQuartile", quartile(xs, first = true)))
        items += labeled("Q3", defNum("ThirdQuartile", quartile(xs, first = false)))

        if (mode.twoVariable) {
            val meanY = defNum("MeanY", ys.average())
            items += labeled("Σy", defNum("SumY", ys.sum()))
            items += labeled("Σy²", defNum("SumY2", ys.sumOf { it * it }))
            items += labeled("Σxy", defNum("SumXY", xs.indices.sumOf { xs[it] * ys[it] }))
            items += labeled("Mean ȳ", meanY)
            items += stdItems(ys, meanY, "y")
            items += labeled("Min y", defNum("MinY", ys.min()))
            items += labeled("Max y", defNum("MaxY", ys.max()))
        }

        var regression: RegressionInfo? = null
        if (mode.regression) {
            val reg = buildRegression(mode, xs, ys)
            if (reg == null) {
                return StatOutcome(false, error = regressionError(mode, xs, ys))
            }
            regression = reg
        }
        return StatOutcome(true, StatResult(mode, n, items, regression))
    }

    // ------------------------------------------------------------ stats helpers

    private fun labeled(label: String, value: Double): StatItem {
        val text = formatNumber(value)
        return StatItem(label, text, text)
    }

    private fun stdItems(values: List<Double>, mean: Double, axis: String): List<StatItem> {
        val n = values.size
        val ss = values.sumOf { (it - mean) * (it - mean) }
        val popVar = ss / n
        val popStd = sqrt(popVar)
        val sampleVar = if (n > 1) ss / (n - 1) else Double.NaN
        val sampleStd = if (n > 1) sqrt(sampleVar) else Double.NaN
        return listOf(
            labeled("Population σ$axis", popStd),
            labeled("Population σ$axis²", popVar),
            labeled("Sample s$axis", sampleStd),
            labeled("Sample s$axis²", sampleVar),
        )
    }

    private fun median(values: List<Double>): Double {
        val s = values.sorted()
        val n = s.size
        return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2.0
    }

    /** Matches FirstQuartile/ThirdQuartile in symja_custom_definitions.txt (median of halves). */
    private fun quartile(values: List<Double>, first: Boolean): Double {
        val s = values.sorted()
        val n = s.size
        if (n == 1) return s[0]
        val take = n / 2
        return if (first) median(s.take(take)) else median(s.takeLast(take))
    }

    private fun numericCell(text: String, timeout: Long): Double? {
        val raw = engine.evaluateRaw("N[($text)]", timeout)
        if (!raw.ok || raw.expr == null) return null
        return runCatching { raw.expr.evalDouble() }.getOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }
    }

    // ------------------------------------------------------------ regression

    private fun buildRegression(mode: StatMode, xs: List<Double>, ys: List<Double>): RegressionInfo? {
        val n = xs.size
        return when (mode) {
            StatMode.LINEAR -> {
                if (n < 2) return null
                val fit = linearFit(xs, ys) ?: return null
                RegressionInfo(
                    mode = mode,
                    modelText = joinTerms(listOf(fit.intercept to "", fit.slope to "x")),
                    modelLatex = joinTerms(listOf(fit.intercept to "", fit.slope to "x")),
                    coefficients = listOf(labeled("Slope (a)", fit.slope), labeled("Intercept (b)", fit.intercept)),
                    correlation = labeled("Correlation r", fit.r),
                    rSquared = labeled("r²", fit.r * fit.r),
                )
            }

            StatMode.QUADRATIC -> {
                if (n < 3) return null
                val fit = quadraticFit(xs, ys) ?: return null
                RegressionInfo(
                    mode = mode,
                    modelText = joinTerms(listOf(fit.a to "", fit.b to "x", fit.c to "x^2")),
                    modelLatex = joinTerms(listOf(fit.a to "", fit.b to "x", fit.c to "x^2")),
                    coefficients = listOf(
                        labeled("Constant (a)", fit.a),
                        labeled("x coefficient (b)", fit.b),
                        labeled("x² coefficient (c)", fit.c),
                    ),
                    correlation = null,
                    rSquared = labeled("r²", fit.rSquared),
                )
            }

            StatMode.LOGARITHMIC -> {
                if (n < 2 || xs.any { it <= 0.0 }) return null
                val us = xs.map { ln(it) }
                val fit = linearFit(us, ys) ?: return null
                val model = joinTerms(listOf(fit.intercept to "", fit.slope to "ln(x)"))
                RegressionInfo(
                    mode = mode,
                    modelText = model,
                    modelLatex = model,
                    coefficients = listOf(labeled("A", fit.intercept), labeled("B", fit.slope)),
                    correlation = labeled("Correlation r", fit.r),
                    rSquared = labeled("r²", fit.r * fit.r),
                )
            }

            StatMode.EXPONENTIAL -> {
                if (n < 2 || ys.any { it <= 0.0 }) return null
                val vs = ys.map { ln(it) }
                val fit = linearFit(xs, vs) ?: return null
                val a = exp(fit.intercept)
                val b = exp(fit.slope)
                val model = "${formatNumber(a)}*${formatNumber(b)}^x"
                RegressionInfo(
                    mode = mode,
                    modelText = model,
                    modelLatex = model,
                    coefficients = listOf(labeled("A", a), labeled("B", b)),
                    correlation = labeled("Correlation r", fit.r),
                    rSquared = labeled("r²", fit.r * fit.r),
                )
            }

            StatMode.AB_EXPONENTIAL -> {
                if (n < 2 || ys.any { it <= 0.0 }) return null
                val vs = ys.map { ln(it) }
                val fit = linearFit(xs, vs) ?: return null
                val a = exp(fit.intercept)
                val b = fit.slope
                val model = "${formatNumber(a)}*e^(${formatNumber(b)}*x)"
                RegressionInfo(
                    mode = mode,
                    modelText = model,
                    modelLatex = model,
                    coefficients = listOf(labeled("A", a), labeled("B", b)),
                    correlation = labeled("Correlation r", fit.r),
                    rSquared = labeled("r²", fit.r * fit.r),
                )
            }

            StatMode.POWER -> {
                if (n < 2 || xs.any { it <= 0.0 } || ys.any { it <= 0.0 }) return null
                val us = xs.map { ln(it) }
                val vs = ys.map { ln(it) }
                val fit = linearFit(us, vs) ?: return null
                val a = exp(fit.intercept)
                val b = fit.slope
                val powerModel = if (abs(b - 1.0) < 1e-12) formatNumber(a) + "*x" else "${formatNumber(a)}*x^${formatNumber(b)}"
                RegressionInfo(
                    mode = mode,
                    modelText = powerModel,
                    modelLatex = powerModel,
                    coefficients = listOf(labeled("A", a), labeled("B", b)),
                    correlation = labeled("Correlation r", fit.r),
                    rSquared = labeled("r²", fit.r * fit.r),
                )
            }

            StatMode.INVERSE -> {
                if (n < 2 || xs.any { it == 0.0 }) return null
                val us = xs.map { 1.0 / it }
                val fit = linearFit(us, ys) ?: return null
                val model = "${formatNumber(fit.intercept)} + ${formatNumber(fit.slope)}/x"
                RegressionInfo(
                    mode = mode,
                    modelText = model,
                    modelLatex = model,
                    coefficients = listOf(labeled("A", fit.intercept), labeled("B", fit.slope)),
                    correlation = labeled("Correlation r", fit.r),
                    rSquared = labeled("r²", fit.r * fit.r),
                )
            }

            else -> null
        }
    }

    private fun regressionError(mode: StatMode, xs: List<Double>, ys: List<Double>): String = when (mode) {
        StatMode.LINEAR -> "Linear regression needs at least 2 data points"
        StatMode.QUADRATIC -> "Quadratic regression needs at least 3 data points"
        StatMode.LOGARITHMIC -> "Logarithmic regression requires x > 0 and at least 2 points"
        StatMode.EXPONENTIAL -> "Exponential regression requires y > 0 and at least 2 points"
        StatMode.AB_EXPONENTIAL -> "AB exponential regression requires y > 0 and at least 2 points"
        StatMode.POWER -> "Power regression requires x > 0, y > 0 and at least 2 points"
        StatMode.INVERSE -> "Inverse regression requires x ≠ 0 and at least 2 points"
        else -> "Regression requires at least 2 data points"
    }

    private data class LinearFit(val intercept: Double, val slope: Double, val r: Double)

    private fun linearFit(xs: List<Double>, ys: List<Double>): LinearFit? {
        val n = xs.size
        if (n < 2) return null
        val mx = xs.average()
        val my = ys.average()
        var sxx = 0.0
        var syy = 0.0
        var sxy = 0.0
        for (i in 0 until n) {
            val dx = xs[i] - mx
            val dy = ys[i] - my
            sxx += dx * dx
            syy += dy * dy
            sxy += dx * dy
        }
        if (sxx <= 1e-300) return null
        val slope = sxy / sxx
        val intercept = my - slope * mx
        val r = if (syy <= 1e-300) 0.0 else (sxy / sqrt(sxx * syy)).coerceIn(-1.0, 1.0)
        return LinearFit(intercept, slope, r)
    }

    private data class QuadraticFit(val a: Double, val b: Double, val c: Double, val rSquared: Double)

    /** Least-squares fit of y = a + b·x + c·x² via the 3×3 normal equations. */
    private fun quadraticFit(xs: List<Double>, ys: List<Double>): QuadraticFit? {
        val n = xs.size
        if (n < 3) return null
        var sx = 0.0
        var sx2 = 0.0
        var sx3 = 0.0
        var sx4 = 0.0
        var sy = 0.0
        var sxy = 0.0
        var sx2y = 0.0
        for (i in 0 until n) {
            val x = xs[i]
            val y = ys[i]
            val x2 = x * x
            sx += x
            sx2 += x2
            sx3 += x2 * x
            sx4 += x2 * x2
            sy += y
            sxy += x * y
            sx2y += x2 * y
        }
        val matrix = arrayOf(
            doubleArrayOf(n.toDouble(), sx, sx2, sy),
            doubleArrayOf(sx, sx2, sx3, sxy),
            doubleArrayOf(sx2, sx3, sx4, sx2y),
        )
        val sol = solve3(matrix) ?: return null
        val a = sol[0]
        val b = sol[1]
        val c = sol[2]
        val my = ys.average()
        var sse = 0.0
        var sst = 0.0
        for (i in 0 until n) {
            val x = xs[i]
            val pred = a + b * x + c * x * x
            val e = ys[i] - pred
            sse += e * e
            val d = ys[i] - my
            sst += d * d
        }
        val r2 = if (sst <= 1e-300) 1.0 else (1.0 - sse / sst).coerceIn(0.0, 1.0)
        return QuadraticFit(a, b, c, r2)
    }

    /** Gaussian elimination with partial pivoting for a 3×3 augmented system. */
    private fun solve3(m: Array<DoubleArray>): DoubleArray? {
        val n = 3
        for (col in 0 until n) {
            var pivot = col
            for (row in col + 1 until n) {
                if (abs(m[row][col]) > abs(m[pivot][col])) pivot = row
            }
            if (abs(m[pivot][col]) < 1e-14) return null
            if (pivot != col) {
                val tmp = m[pivot]
                m[pivot] = m[col]
                m[col] = tmp
            }
            for (row in col + 1 until n) {
                val factor = m[row][col] / m[col][col]
                for (k in col..n) m[row][k] -= factor * m[col][k]
            }
        }
        val sol = DoubleArray(n)
        for (row in n - 1 downTo 0) {
            var sum = m[row][n]
            for (k in row + 1 until n) sum -= m[row][k] * sol[k]
            sol[row] = sum / m[row][row]
        }
        return if (sol.any { it.isNaN() || it.isInfinite() }) null else sol
    }

    private fun joinTerms(terms: List<Pair<Double, String>>): String {
        val sb = StringBuilder()
        for ((coef, suffix) in terms) {
            if (abs(coef) < 1e-12) continue
            val num = formatNumber(abs(coef))
            val body = when {
                suffix.isEmpty() -> num
                abs(abs(coef) - 1.0) < 1e-12 -> suffix
                else -> "$num*$suffix"
            }
            if (sb.isEmpty()) {
                if (coef < 0) sb.append('-')
                sb.append(body)
            } else {
                sb.append(if (coef < 0) " - " else " + ").append(body)
            }
        }
        return sb.ifEmpty { "0" }.toString()
    }

    private fun formatNumber(value: Double): String {
        if (value.isNaN()) return "Undefined"
        if (value.isInfinite()) return if (value > 0) "∞" else "-∞"
        if (abs(value) < 1e-12) return "0"
        val rounded = BigDecimal.valueOf(value).round(MathContext(11)).stripTrailingZeros()
        if (rounded.scale() < 0) {
            return rounded.toBigInteger().toString()
        }
        return rounded.toPlainString()
    }

    companion object {
        const val MAX_EXPANDED_ROWS: Int = 5000
    }
}
