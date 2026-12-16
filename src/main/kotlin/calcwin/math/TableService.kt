package calcwin.math

import calcwin.input.MathNode
import calcwin.input.Parser
import java.math.BigDecimal

data class TableCell(val text: String, val latex: String)

data class TableRow(val x: TableCell, val f: TableCell, val g: TableCell? = null)

data class TableResult(
    val rows: List<TableRow>,
    val csv: String,
    val fExpression: String,
    val gExpression: String?,
    val start: BigDecimal,
    val end: BigDecimal,
    val step: BigDecimal,
)

data class TableOutcome(val ok: Boolean, val result: TableResult? = null, val error: String? = null)

/**
 * TABLE mode: evaluates f(x) (and optional g(x)) over [start, end] with step and
 * returns rows (text + LaTeX cells) plus a CSV export. Supports the active angle
 * mode, user functions and named variables (constants, matrices, …).
 */
class TableService(private val engine: SymjaEngine) {

    fun generate(
        fText: String,
        gText: String?,
        startText: String,
        endText: String,
        stepText: String,
        config: EvalConfig,
        userFunctions: Set<String> = emptySet(),
        variables: Map<String, String> = emptyMap(),
        maxRows: Int = MAX_ROWS,
        timeoutMsOverride: Long = 15_000,
    ): TableOutcome {
        return try {
            val fSource = fText.trim()
            if (fSource.isEmpty()) return TableOutcome(false, error = "Enter f(x)")
            val gSource = gText?.trim()?.takeIf { it.isNotEmpty() }
            val allowed = userFunctions + variables.keys + "x"
            val fAst = Parser.parse(fSource, userFunctions = userFunctions, variables = allowed)
            val gAst = gSource?.let { Parser.parse(it, userFunctions = userFunctions, variables = allowed) }

            val start = numeric(startText, config, variables, "start", timeoutMsOverride)
                ?: return TableOutcome(false, error = "Start must be a numeric value")
            val end = numeric(endText, config, variables, "end", timeoutMsOverride)
                ?: return TableOutcome(false, error = "End must be a numeric value")
            val step = numeric(stepText, config, variables, "step", timeoutMsOverride)
                ?: return TableOutcome(false, error = "Step must be a numeric value")
            if (step.signum() == 0) return TableOutcome(false, error = "Step must not be zero")
            if ((end - start).signum() != 0 && (end - start).signum() != step.signum()) {
                return TableOutcome(false, error = "Step direction does not reach the end value")
            }

            val xValues = ArrayList<BigDecimal>()
            var x = start
            while (xValues.size <= maxRows + 1) {
                val cmp = x.compareTo(end)
                if (step.signum() > 0 && cmp > 0) break
                if (step.signum() < 0 && cmp < 0) break
                xValues += x
                if (xValues.size > maxRows) {
                    return TableOutcome(false, error = "Too many rows (max $maxRows); reduce the range or increase the step")
                }
                x = x.add(step)
            }
            if (xValues.isEmpty()) return TableOutcome(false, error = "The table range is empty")

            val rows = ArrayList<TableRow>()
            for (xVal in xValues) {
                val xText = formatX(xVal)
                val callVars = variables + ("x" to xText)
                val xCell = TableCell(xText, xText)
                val fCell = evaluateCell(fAst, callVars, config, userFunctions, timeoutMsOverride)
                val gCell = gAst?.let { evaluateCell(it, callVars, config, userFunctions, timeoutMsOverride) }
                rows += TableRow(xCell, fCell, gCell)
            }
            val csv = buildCsv(rows, gSource != null)
            return TableOutcome(
                true,
                TableResult(rows, csv, fSource, gSource, start, end, step),
            )
        } catch (e: Exception) {
            TableOutcome(false, error = e.message ?: "Could not generate the table")
        }
    }

    private fun evaluateCell(
        ast: MathNode,
        variables: Map<String, String>,
        config: EvalConfig,
        userFunctions: Set<String>,
        timeout: Long,
    ): TableCell {
        val outcome = engine.evaluate(ast, config, variables, timeout)
        val result = outcome.result
        return if (outcome.ok && result != null) {
            TableCell(result.text, result.latex)
        } else {
            TableCell("Error: ${outcome.error ?: "evaluation failed"}", "\\text{Error}")
        }
    }

    private fun numeric(
        text: String,
        config: EvalConfig,
        variables: Map<String, String>,
        name: String,
        timeout: Long,
    ): BigDecimal? {
        val source = text.trim()
        if (source.isEmpty()) return null
        return try {
            val ast = Parser.parse(source, variables = variables.keys)
            val symja = AstLowering.lower(ast, config.copy(calcType = CalcType.DECIMAL), variables = variables)
            val raw = engine.evaluateRaw("N[$symja]", timeout)
            val expr = raw.expr ?: return null
            val d = expr.evalDouble()
            if (d.isNaN() || d.isInfinite()) null else BigDecimal.valueOf(d)
        } catch (e: Exception) {
            null
        }
    }

    private fun formatX(value: BigDecimal): String {
        val stripped = value.stripTrailingZeros()
        return if (stripped.scale() <= 0) stripped.toBigInteger().toString() else stripped.toPlainString()
    }

    private fun buildCsv(rows: List<TableRow>, hasG: Boolean): String {
        val sb = StringBuilder()
        sb.append(if (hasG) "x,f(x),g(x)" else "x,f(x)")
        for (row in rows) {
            sb.append('\n')
            sb.append(csvCell(row.x.text))
            sb.append(',').append(csvCell(row.f.text))
            if (hasG) sb.append(',').append(csvCell(row.g?.text ?: ""))
        }
        return sb.toString()
    }

    private fun csvCell(text: String): String {
        val needsQuote = text.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuote) "\"" + text.replace("\"", "\"\"") + "\"" else text
    }

    companion object {
        const val MAX_ROWS: Int = 200
    }
}
