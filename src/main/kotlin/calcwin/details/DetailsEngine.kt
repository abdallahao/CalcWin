package calcwin.details

import calcwin.input.BinaryOp
import calcwin.input.MathNode
import calcwin.input.NodeNames
import calcwin.math.AngleFunctionMap
import calcwin.math.AngleMode
import calcwin.math.AstLowering
import calcwin.math.BaseNFormatter
import calcwin.math.EvalConfig
import calcwin.math.LatexPrinter
import calcwin.math.PlainTextPrinter
import calcwin.math.ResultFormatter
import calcwin.math.SymjaEngine
import calcwin.math.SymjaInputPrinter
import calcwin.math.argAt
import org.matheclipse.core.interfaces.IExpr
import java.math.BigInteger

enum class DetailsPreset(val label: String) {
    EXPRESSION("Expression"),
    POLYNOMIAL("Polynomial"),
    EQUATION("Equation"),
    NUMBER("Number"),
    COMPLEX("Complex"),
    MATRIX("Matrix"),
    VECTOR("Vector"),
}

/** A single labelled result line inside a details section (both LaTeX and plain text). */
data class DetailsItem(val label: String, val latex: String, val text: String)

data class DetailsSection(val id: String, val title: String, val items: List<DetailsItem>)

data class DetailsReport(
    val preset: DetailsPreset,
    val inputText: String,
    val sections: List<DetailsSection>,
)

data class DetailsOutcome(val ok: Boolean, val report: DetailsReport? = null, val error: String? = null)

/**
 * Builds the Expression Details report (Phase 2):
 *  - Result & alternative forms (FullSimplify, ExpandAll, Factor, Apart, Together, TrigToExp)
 *  - Symbolic derivative (`D`), indefinite integral (`Integrate`), limit at +∞, roots (`Solve`)
 *  - Number theory for integer results (prime factorization, divisors, BIN/OCT/HEX, Roman numerals)
 *  - Matrix properties (dimensions, det, trace, rank, nullity, inverse, RREF, transpose,
 *    eigenvalues/eigenvectors) and vector properties (norm, normalized)
 *  - Complex components (Re, Im, Abs, Arg in the active angle unit, Conjugate, polar form)
 *
 * Presets are selected from the input/result shape: equation, matrix, vector, complex,
 * number, polynomial or general expression.
 */
class DetailsEngine(private val engine: SymjaEngine) {

    fun build(
        ast: MathNode,
        inputText: String,
        config: EvalConfig = EvalConfig(),
        variables: Map<String, String> = emptyMap(),
        timeoutMs: Long = 15_000L,
    ): DetailsOutcome {
        return try {
            buildInternal(ast, inputText, config, variables, timeoutMs)
        } catch (t: Throwable) {
            DetailsOutcome(false, error = t.message ?: "Could not build expression details")
        }
    }

    private fun buildInternal(
        ast: MathNode,
        inputText: String,
        config: EvalConfig,
        variables: Map<String, String>,
        timeout: Long,
    ): DetailsOutcome {
        val ans = engine.ansExpression
        val preAns = engine.preAnsExpression
        val equationNode = (ast as? MathNode.Binary)?.takeIf { it.op == BinaryOp.EQUAL }
        val isSolveCall = ast is MathNode.Call && ast.name == "solve"
        val base = AstLowering.lower(ast, config, ans, preAns, variables)
        val freeVars = freeVariables(ast, variables).take(4)
        val cmdTimeout = minOf(timeout, 12_000L)

        val rawResult = engine.evaluateRaw(base, timeout)
        if (!rawResult.ok || rawResult.expr == null) {
            return DetailsOutcome(false, error = "Could not evaluate expression: ${rawResult.error ?: "unknown error"}")
        }
        val resultExpr = rawResult.expr
        val resultItem = fmtItem("Result", resultExpr)
        val resultText = resultItem.text
        val sections = ArrayList<DetailsSection>()

        fun add(id: String, title: String, items: List<DetailsItem>) {
            if (items.isNotEmpty()) sections += DetailsSection(id, title, items)
        }

        val solutionResult = containsRule(resultExpr) || (isSolveCall && resultExpr.isList() && resultExpr.argSize() == 0)
        val preset: DetailsPreset
        val lhs = equationNode?.left?.let { AstLowering.lower(it, config, ans, preAns, variables) }
        val rhs = equationNode?.right?.let { AstLowering.lower(it, config, ans, preAns, variables) }
        val diffExpr = if (lhs != null && rhs != null) "(($lhs) - ($rhs))" else null

        if (solutionResult) {
            preset = DetailsPreset.EQUATION
            val items = if (resultExpr.isList() && resultExpr.argSize() == 0) {
                listOf(DetailsItem("Solutions", "\\text{No solutions}", "No solutions"))
            } else {
                solutionItems(resultExpr)
            }
            add("result", "Result", items)
            return DetailsOutcome(true, DetailsReport(preset, inputText, sections))
        }

        when {
            equationNode != null -> preset = DetailsPreset.EQUATION
            resultExpr.isList() -> {
                val rows = (0 until resultExpr.argSize()).map { resultExpr.argAt(it) }
                preset = if (rows.isNotEmpty() && rows.all { it.isList() }) DetailsPreset.MATRIX else DetailsPreset.VECTOR
            }
            containsImaginary(resultExpr) -> preset = DetailsPreset.COMPLEX
            resultExpr.isInteger() || resultExpr.isRational() || resultExpr.isReal() -> preset = DetailsPreset.NUMBER
            freeVars.isNotEmpty() && isPolynomial(base, freeVars, cmdTimeout) -> preset = DetailsPreset.POLYNOMIAL
            else -> preset = DetailsPreset.EXPRESSION
        }

        add("result", "Result", listOf(resultItem))

        when (preset) {
            DetailsPreset.EQUATION -> {
                if (diffExpr != null) {
                    add("alternate", "Alternative Forms", alternativeForms(diffExpr, null, false, cmdTimeout))
                }
                val variable = freeVars.firstOrNull()
                if (variable != null) {
                    val solveRaw = eval("Solve[$base, $variable]", cmdTimeout)
                    if (solveRaw != null) {
                        add("solve", "Solve (roots)", solutionItems(solveRaw))
                    }
                }
            }

            DetailsPreset.EXPRESSION, DetailsPreset.POLYNOMIAL -> {
                add("alternate", "Alternative Forms", alternativeForms(base, resultText, hasTrig(ast), cmdTimeout))
                if (freeVars.isNotEmpty()) {
                    val derivativeItems = ArrayList<DetailsItem>()
                    for (v in freeVars.take(3)) {
                        eval("D[($base), $v]", cmdTimeout)?.let { expr ->
                            derivativeItems += fmtItem("d/d$v", expr)
                        }
                    }
                    add("derivative", "Derivative", derivativeItems)

                    val v = freeVars.first()
                    eval("Integrate[($base), $v]", cmdTimeout)?.let { expr ->
                        add("integral", "Integral", listOf(fmtItem("∫ f d$v", expr)))
                    }
                    eval("Limit[($base), $v -> Infinity]", cmdTimeout)?.let { expr ->
                        add("limit", "Limit", listOf(fmtItem("lim $v → ∞", expr)))
                    }
                    val solveRaw = eval("Solve[($base) == 0, $v]", cmdTimeout)
                    if (solveRaw != null) {
                        add("solve", "Solve (roots)", solutionItems(solveRaw))
                    }
                }
                if (resultExpr.isInteger()) {
                    add("numberTheory", "Number Theory", numberTheoryItems(resultExpr, cmdTimeout))
                }
            }

            DetailsPreset.COMPLEX -> {
                add("alternate", "Alternative Forms", alternativeForms(base, resultText, hasTrig(ast), cmdTimeout))
                val components = ArrayList<DetailsItem>()
                eval("Re[($base)]", cmdTimeout)?.let { components += fmtItem("Real part", it) }
                eval("Im[($base)]", cmdTimeout)?.let { components += fmtItem("Imaginary part", it) }
                eval("Abs[($base)]", cmdTimeout)?.let { components += fmtItem("Modulus", it) }
                val argFn = AngleFunctionMap.symjaName("Arg", config.angleMode)
                val argRaw = eval("$argFn[($base)]", cmdTimeout)
                if (argRaw != null) {
                    components += fmtItem("Argument (${config.angleMode.name})", argRaw)
                    val modulus = eval("Abs[($base)]", cmdTimeout)
                    if (modulus != null) {
                        val m = fmtItem("", modulus)
                        val a = fmtItem("", argRaw)
                        components += DetailsItem(
                            "Polar form (r ∠ θ)",
                            "${m.latex} \\angle ${a.latex}",
                            "${m.text} ∠ ${a.text}",
                        )
                    }
                }
                eval("Conjugate[($base)]", cmdTimeout)?.let { components += fmtItem("Conjugate", it) }
                add("complex", "Complex Components", components)
            }

            DetailsPreset.MATRIX -> {
                add("properties", "Matrix Properties", matrixPropertyItems(resultExpr, cmdTimeout))
            }

            DetailsPreset.VECTOR -> {
                add("properties", "Vector Properties", vectorPropertyItems(resultExpr, cmdTimeout))
            }

            DetailsPreset.NUMBER -> {
                if (resultExpr.isInteger()) {
                    add("numberTheory", "Number Theory", numberTheoryItems(resultExpr, cmdTimeout))
                } else {
                    val alt = ArrayList<DetailsItem>()
                    eval("N[($base)]", cmdTimeout)?.let { expr ->
                        val item = fmtItem("Decimal approximation", expr)
                        if (item.text != resultText) alt += item
                    }
                    add("alternate", "Alternative Forms", alt)
                }
            }
        }

        return DetailsOutcome(true, DetailsReport(preset, inputText, sections))
    }

    // ------------------------------------------------------------ sections

    private fun matrixPropertyItems(matrix: IExpr, timeout: Long): List<DetailsItem> {
        val input = SymjaInputPrinter.print(matrix)
        val items = ArrayList<DetailsItem>()
        val properties = listOf(
            "Dimensions" to "Dimensions[($input)]",
            "Determinant" to "Det[($input)]",
            "Trace" to "Tr[($input)]",
            "Rank" to "MatrixRank[($input)]",
            "Nullity" to "Nullity[($input)]",
            "Inverse" to "Inverse[($input)]",
            "RREF" to "RowReduce[($input)]",
            "Transpose" to "Transpose[($input)]",
            "Eigenvalues" to "Eigenvalues[($input)]",
            // Symja's exact Eigenvectors can stay unevaluated for symbolic radicals; numericalize
            // the matrix so the properties section always shows the direction vectors.
            "Eigenvectors" to "Eigenvectors[N[($input)]]",
        )
        for ((label, cmd) in properties) {
            val expr = eval(cmd, timeout) ?: continue
            // Skip unevaluated Inverse[...] for singular matrices rather than showing a non-result.
            if (label == "Inverse" && expr.isAST() && expr.head().toString() == "Inverse") continue
            items += fmtItem(label, expr)
        }
        return items
    }

    private fun vectorPropertyItems(vector: IExpr, timeout: Long): List<DetailsItem> {
        val input = SymjaInputPrinter.print(vector)
        val items = ArrayList<DetailsItem>()
        val properties = listOf(
            "Dimensions" to "Dimensions[($input)]",
            "Norm" to "Norm[($input)]",
            "Normalized" to "Normalize[($input)]",
        )
        for ((label, cmd) in properties) {
            eval(cmd, timeout)?.let { items += fmtItem(label, it) }
        }
        return items
    }

    private fun alternativeForms(
        expr: String,
        resultText: String?,
        trig: Boolean,
        timeout: Long,
    ): List<DetailsItem> {
        val items = ArrayList<DetailsItem>()
        val seen = HashSet<String>()
        val forms = ArrayList<Pair<String, String>>()
        forms += "FullSimplify" to "FullSimplify"
        forms += "ExpandAll" to "Expand"
        forms += "Factor" to "Factor"
        forms += "Apart" to "Apart"
        forms += "Together" to "Together"
        if (trig) forms += "TrigToExp" to "TrigToExp"
        for ((cmd, label) in forms) {
            val raw = eval("$cmd[($expr)]", timeout) ?: continue
            val item = fmtItem(label, raw)
            if (seen.add(item.text)) items += item
        }
        if (items.isEmpty() && resultText != null) {
            items += DetailsItem("FullSimplify", resultText, resultText)
        }
        return items
    }

    private fun numberTheoryItems(value: IExpr, timeout: Long): List<DetailsItem> {
        val n = runCatching { BigInteger(value.toString()) }.getOrNull() ?: return emptyList()
        val items = ArrayList<DetailsItem>()

        if (n == BigInteger.ZERO) {
            items += DetailsItem("Prime factorization", "\\text{0 has no prime factorization}", "0 has no prime factorization")
        } else if (n.abs() == BigInteger.ONE) {
            val t = if (n.signum() < 0) "-1" else "1"
            items += DetailsItem("Prime factorization", t, t)
        } else {
            val factors = eval("FactorInteger[${n.abs()}]", timeout)
            if (factors != null) {
                items += formatPrimeFactors(factors, negative = n.signum() < 0)
            }
        }

        val absStr = n.abs().toString()
        eval("Divisors[$absStr]", timeout)?.let { divisors ->
            items += fmtItem("Divisors", divisors)
        }

        val abs = n.abs()
        val sign = if (n.signum() < 0) "-" else ""
        val bin = sign + abs.toString(2)
        val oct = sign + abs.toString(8)
        val hex = sign + abs.toString(16).uppercase()
        items += DetailsItem("Binary (BIN)", "\\mathtt{${escapeTt(bin)}}", bin)
        items += DetailsItem("Octal (OCT)", "\\mathtt{${escapeTt(oct)}}", oct)
        items += DetailsItem("Hexadecimal (HEX)", "\\mathtt{${escapeTt(hex)}}", hex)

        toRoman(n)?.let { roman ->
            items += DetailsItem("Roman numeral", "\\mathrm{$roman}", roman)
        }
        return items
    }

    private fun formatPrimeFactors(factors: IExpr, negative: Boolean): DetailsItem {
        val textParts = ArrayList<String>()
        val latexParts = ArrayList<String>()
        if (negative) {
            textParts += "-1"
            latexParts += "-1"
        }
        if (factors.isList()) {
            for (i in 0 until factors.argSize()) {
                val pair = factors.argAt(i)
                if (!pair.isList() || pair.argSize() < 2) continue
                val p = pair.argAt(0)
                val e = pair.argAt(1)
                val pText = PlainTextPrinter.print(p)
                val pLatex = LatexPrinter.toLatex(p)
                val exp = runCatching { e.toString().toInt() }.getOrDefault(1)
                if (exp == 1) {
                    textParts += pText
                    latexParts += pLatex
                } else {
                    textParts += "$pText^$exp"
                    latexParts += "$pLatex^{$exp}"
                }
            }
        }
        return DetailsItem(
            "Prime factorization",
            latexParts.joinToString(" \\cdot "),
            textParts.joinToString(" * "),
        )
    }

    private fun solutionItems(result: IExpr): List<DetailsItem> {
        val items = ArrayList<DetailsItem>()
        fun addRule(el: IExpr) {
            if (el.isAST()) {
                val head = el.head().toString()
                if ((head == "Rule" || head == "RuleDelayed") && el.argSize() >= 2) {
                    val lhs = fmtItem("", el.argAt(0))
                    val rhs = fmtItem("", el.argAt(1))
                    items += DetailsItem("Solution", "${lhs.latex} = ${rhs.latex}", "${lhs.text} = ${rhs.text}")
                    return
                }
            }
            items += fmtItem("Solution", el)
        }

        if (result.isList()) {
            for (i in 0 until result.argSize()) {
                val el = result.argAt(i)
                if (el.isList()) {
                    for (j in 0 until el.argSize()) addRule(el.argAt(j))
                } else {
                    addRule(el)
                }
            }
        } else {
            addRule(result)
        }
        if (items.isEmpty()) {
            items += DetailsItem("Solutions", "\\text{No solutions}", "No solutions")
        }
        return items
    }

    // ------------------------------------------------------------ helpers

    private fun eval(cmd: String, timeout: Long): IExpr? {
        val raw = engine.evaluateRaw(cmd, timeout)
        return if (raw.ok) raw.expr else null
    }

    private fun fmtItem(label: String, expr: IExpr): DetailsItem =
        DetailsItem(label, LatexPrinter.toLatex(expr), PlainTextPrinter.print(expr))

    private fun isPolynomial(base: String, vars: List<String>, timeout: Long): Boolean {
        if (vars.isEmpty()) return false
        val varArg = if (vars.size == 1) vars[0] else vars.joinToString(", ", "{", "}")
        val raw = engine.evaluateRaw("PolynomialQ[($base), $varArg]", timeout)
        return raw.ok && raw.expr?.toString() == "True"
    }

    private fun freeVariables(node: MathNode, variables: Map<String, String>): List<String> {
        val out = LinkedHashSet<String>()
        fun walk(n: MathNode) {
            when (n) {
                is MathNode.Symbol -> {
                    if (n.name !in CONSTANT_NAMES && n.name !in variables) out += n.name
                }
                is MathNode.Number -> Unit
                is MathNode.Unary -> walk(n.operand)
                is MathNode.Binary -> {
                    walk(n.left)
                    walk(n.right)
                }
                is MathNode.Postfix -> walk(n.operand)
                is MathNode.Call -> n.args.forEach { walk(it) }
                // Phase 3: inline matrix literal — collect free variables from every cell.
                is MathNode.Matrix -> n.rows.forEach { row -> row.forEach { walk(it) } }
            }
        }
        walk(node)
        return out.toList()
    }

    private fun containsImaginary(expr: IExpr): Boolean {
        if (expr.isComplex()) return true
        if (expr.isSymbol() && expr.toString() == "I") return true
        if (expr.isAST()) {
            if (expr.head().toString() == "Complex") return true
            for (i in 0 until expr.argSize()) if (containsImaginary(expr.argAt(i))) return true
        }
        return false
    }

    private fun containsRule(expr: IExpr): Boolean {
        if (expr.isAST()) {
            val head = expr.head().toString()
            if (head == "Rule" || head == "RuleDelayed") return true
            if (expr.isList()) {
                for (i in 0 until expr.argSize()) if (containsRule(expr.argAt(i))) return true
            }
        }
        return false
    }

    private fun hasTrig(node: MathNode): Boolean {
        return when (node) {
            is MathNode.Call -> node.name in TRIG_NAMES || node.args.any { hasTrig(it) }
            is MathNode.Binary -> hasTrig(node.left) || hasTrig(node.right)
            is MathNode.Unary -> hasTrig(node.operand)
            is MathNode.Postfix -> hasTrig(node.operand)
            else -> false
        }
    }

    private fun escapeTt(text: String): String = text.replace("\\", "\\backslash ").replace(" ", "\\ ")

    /** Standard Roman numerals for 1..3999 (used for integer results). */
    private fun toRoman(value: BigInteger): String? {
        if (value < BigInteger.ONE || value > BigInteger.valueOf(3999)) return null
        val n = value.toInt()
        val values = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
        val symbols = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
        val sb = StringBuilder()
        var remaining = n
        for (i in values.indices) {
            while (remaining >= values[i]) {
                remaining -= values[i]
                sb.append(symbols[i])
            }
        }
        return sb.toString()
    }

    companion object {
        private val CONSTANT_NAMES: Set<String> = setOf(
            NodeNames.PI, NodeNames.E, NodeNames.I, NodeNames.INFINITY, NodeNames.ANS, NodeNames.PRE_ANS,
        )
        private val TRIG_NAMES: Set<String> = setOf(
            "sin", "cos", "tan", "cot", "sec", "csc", "asin", "acos", "atan", "acot", "asec", "acsc",
            "sinh", "cosh", "tanh", "asinh", "acosh", "atanh",
        )
    }
}
