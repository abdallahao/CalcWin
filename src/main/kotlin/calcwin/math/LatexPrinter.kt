package calcwin.math

import calcwin.input.BinaryOp
import calcwin.input.MathNode
import calcwin.input.NodeNames
import calcwin.input.PostfixOp
import calcwin.input.UnaryOp
import org.matheclipse.core.interfaces.IComplex
import org.matheclipse.core.interfaces.IComplexNum
import org.matheclipse.core.interfaces.IExpr
import java.math.BigDecimal

/**
 * Converts the clean AST (live input preview) and Symja results to LaTeX for
 * JLaTeXMath. Output is deliberately limited to commands supported by
 * JLaTeXMath 1.0.7 (fractions, roots, \left...\right, trig/log commands,
 * \binom, \overline, \mathrm, \begin{pmatrix}, ...).
 */
object LatexPrinter {
    private const val P_ADD = 10
    private const val P_MUL = 20
    private const val P_NEG = 25
    private const val P_POW = 30
    private const val P_POSTFIX = 40
    private const val P_ATOM = 100
    private const val P_EQUAL = 5
    private const val P_BIT = 7
    private val SCI_RE = Regex("^([+-]?[0-9.]+)\\*10\\^([+-]?\\d+)$")


    private fun wrap(text: String, nodePrec: Int, parentPrec: Int): String =
        if (nodePrec < parentPrec) "\\left($text\\right)" else text

    // ============================================================ AST

    fun toLatex(node: MathNode): String = runCatching { renderAst(node, 0) }
        .getOrElse { escapeText(node.toString()) }

    private fun renderAst(node: MathNode, parentPrec: Int): String = when (node) {
        is MathNode.Number -> latexNumber(node.raw)
        is MathNode.Symbol -> latexSymbol(node.name)
        is MathNode.Unary -> when (node.op) {
            UnaryOp.NEG -> {
                val inner = renderAst(node.operand, P_NEG + 1)
                wrap("-$inner", P_NEG, parentPrec)
            }
            UnaryOp.NOT -> {
                val inner = renderAst(node.operand, P_NEG + 1)
                wrap("\\mathrm{NOT}\\ $inner", P_NEG, parentPrec)
            }
        }
        is MathNode.Postfix -> {
            val inner = renderAst(node.operand, P_POSTFIX)
            val body = when (node.op) {
                PostfixOp.FACTORIAL -> "$inner!"
                PostfixOp.PERCENT -> "$inner\\%"
            }
            wrap(body, P_POSTFIX, parentPrec)
        }
        is MathNode.Binary -> renderAstBinary(node, parentPrec)
        is MathNode.Call -> renderAstCall(node, parentPrec)
        is MathNode.Matrix -> wrap(renderAstMatrix(node), P_ATOM, parentPrec)
    }

    /**
     * Renders an inline matrix literal as a JLaTeXMath `pmatrix`.
     * A 1×N matrix becomes one row (`a & b`), an N×1 matrix becomes one column
     * (`a \\ b`); an empty matrix renders as an empty `pmatrix` (never produced by
     * the parser, only by hand-built ASTs).
     */
    private fun renderAstMatrix(node: MathNode.Matrix): String {
        if (node.rows.isEmpty()) return "\\begin{pmatrix} \\end{pmatrix}"
        val body = node.rows.joinToString(" \\\\ ") { row ->
            row.joinToString(" & ") { renderAst(it, 0) }
        }
        return "\\begin{pmatrix} $body \\end{pmatrix}"
    }

    private fun renderAstBinary(node: MathNode.Binary, parentPrec: Int): String = when (node.op) {
        BinaryOp.ADD -> {
            val l = renderAst(node.left, P_ADD)
            val r = if (node.right is MathNode.Unary && node.right.op == UnaryOp.NEG) {
                "-" + renderAst(node.right.operand, P_ADD + 1)
            } else {
                renderAst(node.right, P_ADD)
            }
            val body = if (r.startsWith("-")) "$l - ${r.substring(1)}" else "$l + $r"
            wrap(body, P_ADD, parentPrec)
        }
        BinaryOp.SUB -> {
            val l = renderAst(node.left, P_ADD)
            val right = node.right
            val r = if (right is MathNode.Unary || (right is MathNode.Binary && (right.op == BinaryOp.ADD || right.op == BinaryOp.SUB))) {
                "\\left(${renderAst(right, 0)}\\right)"
            } else {
                renderAst(right, P_ADD + 1)
            }
            wrap("$l - $r", P_ADD, parentPrec)
        }
        BinaryOp.MUL -> {
            val l = renderAst(node.left, P_MUL)
            val r = if (node.right is MathNode.Unary) "\\left(${renderAst(node.right, 0)}\\right)" else renderAst(node.right, P_MUL)
            wrap("$l \\times $r", P_MUL, parentPrec)
        }
        BinaryOp.IMPLICIT_MUL -> {
            val l = renderAst(node.left, P_MUL)
            val r = if (node.right is MathNode.Unary) "\\left(${renderAst(node.right, 0)}\\right)" else renderAst(node.right, P_MUL)
            val sep = if (l.lastOrNull()?.isDigit() == true && r.firstOrNull()?.isDigit() == true) "\\," else ""
            wrap("$l$sep$r", P_MUL, parentPrec)
        }
        BinaryOp.DIV -> wrap(
            "\\frac{${renderAst(node.left, 0)}}{${renderAst(node.right, 0)}}",
            P_MUL,
            parentPrec,
        )
        BinaryOp.POW -> wrap(
            "${renderAst(node.left, P_POW + 1)}^{${renderAst(node.right, 0)}}",
            P_POW,
            parentPrec,
        )
        BinaryOp.DIVMOD -> wrap(
            "${renderAst(node.left, P_MUL)}\\ \\mathrm{R}\\ ${renderAst(node.right, P_MUL)}",
            P_MUL,
            parentPrec,
        )
        BinaryOp.EQUAL -> {
            val l = renderAst(node.left, P_EQUAL)
            val r = renderAst(node.right, P_EQUAL + 1)
            wrap("$l = $r", P_EQUAL, parentPrec)
        }
        BinaryOp.POLAR -> wrap(
            "${renderAst(node.left, P_MUL)}\\angle ${renderAst(node.right, P_MUL + 1)}",
            P_MUL,
            parentPrec,
        )
        BinaryOp.AND, BinaryOp.OR, BinaryOp.XOR, BinaryOp.NAND, BinaryOp.NOR -> {
            val opText = when (node.op) {
                BinaryOp.AND -> "AND"
                BinaryOp.OR -> "OR"
                BinaryOp.XOR -> "XOR"
                BinaryOp.NAND -> "NAND"
                else -> "NOR"
            }
            wrap(
                "${renderAst(node.left, P_BIT)}\\ \\mathrm{$opText}\\ ${renderAst(node.right, P_BIT + 1)}",
                P_BIT,
                parentPrec,
            )
        }
    }

    private fun renderAstCall(node: MathNode.Call, parentPrec: Int): String {
        val args = node.args.map { renderAst(it, 0) }
        val body: String = when (node.name) {
            "sqrt" -> "\\sqrt{${args[0]}}"
            "cbrt" -> "\\sqrt[3]{${args[0]}}"
            "abs" -> "\\left|${args[0]}\\right|"
            "conj" -> "\\overline{${args[0]}}"
            "factorial" -> "${renderAst(node.args[0], P_POSTFIX)}!"
            "ncr" -> "\\binom{${args[0]}}{${args[1]}}"
            "npr" -> "\\mathrm{P}\\left(${args.joinToString(", ")}\\right)"
            "log" -> if (args.size == 1) "\\log\\left(${args[0]}\\right)" else "\\log_{${args[1]}}\\left(${args[0]}\\right)"
            "ln" -> "\\ln\\left(${args[0]}\\right)"
            "exp" -> "\\exp\\left(${args[0]}\\right)"
            "atan2" -> "\\mathrm{atan2}\\left(${args.joinToString(", ")}\\right)"
            "vectorangle" -> "\\mathrm{angle}\\left(${args.joinToString(", ")}\\right)"
            "arg" -> "\\mathrm{arg}\\left(${args[0]}\\right)"
            "re" -> "\\mathrm{Re}\\left(${args[0]}\\right)"
            "im" -> "\\mathrm{Im}\\left(${args[0]}\\right)"
            "mod" -> "\\mathrm{mod}\\left(${args.joinToString(", ")}\\right)"
            "gcd" -> "\\gcd\\left(${args.joinToString(", ")}\\right)"
            "lcm" -> "\\mathrm{lcm}\\left(${args.joinToString(", ")}\\right)"
            "min" -> "\\min\\left(${args.joinToString(", ")}\\right)"
            "max" -> "\\max\\left(${args.joinToString(", ")}\\right)"
            "sign" -> "\\mathrm{sign}\\left(${args[0]}\\right)"
            "floor" -> "\\left\\lfloor ${args[0]}\\right\\rfloor"
            "ceil" -> "\\left\\lceil ${args[0]}\\right\\rceil"
            "round" -> "\\mathrm{round}\\left(${args[0]}\\right)"
            // ---- Phase 2: calculus / analysis
            "solve" -> "\\mathrm{solve}\\left(${args.joinToString(", ")}\\right)"
            "diff" -> "\\frac{d}{d ${args[1]}}\\left(${args[0]}\\right)"
            "integrate" -> if (args.size == 2) {
                "\\int ${args[0]}\\,d${args[1]}"
            } else {
                "\\int_{${args[2]}}^{${args[3]}} ${args[0]}\\,d${args[1]}"
            }
            "sum" -> "\\sum_{${args[1]}=${args[2]}}^{${args[3]}} ${args[0]}"
            "product" -> "\\prod_{${args[1]}=${args[2]}}^{${args[3]}} ${args[0]}"
            "limit" -> "\\lim_{${args[1]} \\to ${args[2]}} ${args[0]}"
            "nthroot" -> "\\sqrt[${args[0]}]{${args[1]}}"
            // ---- Phase 2: matrix / vector operations
            "det" -> "\\det\\left(${args[0]}\\right)"
            "inv" -> "\\mathrm{inv}\\left(${args[0]}\\right)"
            "transpose" -> "\\mathrm{transpose}\\left(${args[0]}\\right)"
            "rank" -> "\\mathrm{rank}\\left(${args[0]}\\right)"
            "rowreduce" -> "\\mathrm{rowreduce}\\left(${args[0]}\\right)"
            "eigenvalues" -> "\\mathrm{eigenvalues}\\left(${args[0]}\\right)"
            "eigenvectors" -> "\\mathrm{eigenvectors}\\left(${args[0]}\\right)"
            "dot" -> "\\mathrm{dot}\\left(${args.joinToString(", ")}\\right)"
            "cross" -> "\\mathrm{cross}\\left(${args.joinToString(", ")}\\right)"
            "norm" -> "\\mathrm{norm}\\left(${args[0]}\\right)"
            "normalize" -> "\\mathrm{normalize}\\left(${args[0]}\\right)"
            "trace" -> "\\mathrm{tr}\\left(${args[0]}\\right)"
            "dimensions" -> "\\mathrm{dim}\\left(${args[0]}\\right)"
            // ---- Phase 2: bitwise function forms
            "and", "or", "xor", "nand", "nor" -> "\\mathrm{${node.name.uppercase()}}\\left(${args.joinToString(", ")}\\right)"
            "not" -> "\\mathrm{NOT}\\ ${args[0]}"
            else -> {
                val cmd = AST_COMMANDS[node.name] ?: "\\mathrm{${escapeName(node.name)}}"
                "$cmd\\left(${args.joinToString(", ")}\\right)"
            }
        }
        return wrap(body, if (node.name == "factorial") P_POSTFIX else P_ATOM, parentPrec)
    }

    private val AST_COMMANDS: Map<String, String> = mapOf(
        "sin" to "\\sin", "cos" to "\\cos", "tan" to "\\tan", "cot" to "\\cot", "sec" to "\\sec", "csc" to "\\csc",
        "asin" to "\\arcsin", "acos" to "\\arccos", "atan" to "\\arctan",
        "acot" to "\\mathrm{arccot}", "asec" to "\\mathrm{arcsec}", "acsc" to "\\mathrm{arccsc}",
        "sinh" to "\\sinh", "cosh" to "\\cosh", "tanh" to "\\tanh",
        "asinh" to "\\mathrm{arsinh}", "acosh" to "\\mathrm{arcosh}", "atanh" to "\\mathrm{artanh}",
    )

    private fun latexNumber(raw: String): String {
        var s = raw
        val eIdx = s.indexOfFirst { it == 'e' || it == 'E' }
        if (eIdx >= 0) {
            var mantissa = s.substring(0, eIdx)
            if (mantissa.startsWith(".")) mantissa = "0$mantissa"
            if (mantissa.endsWith(".")) mantissa += "0"
            val exponent = s.substring(eIdx + 1)
            return "$mantissa \\times 10^{$exponent}"
        }
        if (s.startsWith(".")) s = "0$s"
        if (s.endsWith(".")) s += "0"
        return s
    }

    private fun latexSymbol(name: String): String = when (name) {
        NodeNames.PI -> "\\pi"
        NodeNames.E -> "e"
        NodeNames.I -> "i"
        NodeNames.INFINITY -> "\\infty"
        NodeNames.ANS -> "\\mathrm{Ans}"
        NodeNames.PRE_ANS -> "\\mathrm{PreAns}"
        else -> if (name.length == 1 && name[0].isLetter()) name else "\\mathrm{${escapeName(name)}}"
    }

    // ============================================================ Symja

    fun toLatex(expr: IExpr): String = runCatching { renderExpr(expr, 0) }
        .getOrElse { escapeText(expr.toString()) }

    private fun renderExpr(expr: IExpr, parentPrec: Int): String {
        if (expr is IComplexNum) {
            return wrap(complexLatex(formatDouble(expr.realPart), formatDouble(expr.imaginaryPart)), P_ADD, parentPrec)
        }
        if (expr.isComplex()) {
            val c = expr as IComplex
            return wrap(complexLatex(c.re().toString(), c.im().toString()), P_ADD, parentPrec)
        }
        // Rational before Real: in Symja IRational also satisfies isReal().
        if (expr.isInteger()) {
            val s = expr.toString()
            return wrap(s, if (s.startsWith("-")) P_NEG else P_ATOM, parentPrec)
        }
        if (expr.isRational()) {
            val s = expr.toString()
            val neg = s.startsWith("-")
            val body = s.removePrefix("-")
            val parts = body.split("/")
            val frac = if (parts.size == 2) "\\frac{${parts[0]}}{${parts[1]}}" else body
            return wrap(if (neg) "-$frac" else frac, P_MUL, parentPrec)
        }
        if (expr.isReal()) {
            val s = PlainTextPrinter.formatReal(expr)
            val sci = SCI_RE.matchEntire(s)
            if (sci != null) {
                val mant = sci.groupValues[1]
                val exp = sci.groupValues[2]
                val body = if (mant.startsWith("-")) "${mant.substring(1)}" else mant
                val prefix = if (mant.startsWith("-")) "-" else ""
                return wrap("$prefix$body \\times 10^{$exp}", P_MUL, parentPrec)
            }
            return wrap(s, if (s.startsWith("-")) P_NEG else P_ATOM, parentPrec)
        }
        if (expr.isSymbol()) return latexSymjaSymbol(expr.toString())
        if (expr.isPlus()) return wrap(renderPlus(expr), P_ADD, parentPrec)
        if (expr.isTimes()) return wrap(renderTimes(expr), P_MUL, parentPrec)
        if (expr.isPower()) return wrap(renderPower(expr), P_POW, parentPrec)
        if (expr.isAST()) return wrap(renderAstExpr(expr), P_ATOM, parentPrec)
        return escapeText(expr.toString())
    }

    private fun latexSymjaSymbol(name: String): String = when (name) {
        "Pi" -> "\\pi"
        "E" -> "e"
        "I" -> "i"
        "Infinity" -> "\\infty"
        "ComplexInfinity" -> "\\widetilde{\\infty}"
        "Indeterminate" -> "\\mathrm{Indeterminate}"
        "True", "False" -> "\\mathrm{$name}"
        "ans", "Ans" -> "\\mathrm{Ans}"
        "preans", "PreAns" -> "\\mathrm{PreAns}"
        else -> if (name.length == 1 && name[0].isLetter()) name else "\\mathrm{${escapeName(name)}}"
    }

    private fun renderPlus(expr: IExpr): String {
        val sb = StringBuilder()
        val n = expr.argSize()
        for (i in 0 until n) {
            val term = renderExpr(expr.argAt(i), P_ADD)
            if (i == 0) {
                sb.append(term)
            } else if (term.startsWith("-")) {
                sb.append(" - ").append(term.substring(1))
            } else {
                sb.append(" + ").append(term)
            }
        }
        return sb.toString()
    }

    private fun renderTimes(expr: IExpr): String {
        var negative = false
        var bigNum = java.math.BigInteger.ONE
        var bigDen = java.math.BigInteger.ONE
        val realFactors = ArrayList<String>()
        val symFactors = ArrayList<IExpr>()
        val denFactors = ArrayList<Pair<IExpr, Int>>()
        val n = expr.argSize()
        for (i in 0 until n) {
            val a = expr.argAt(i)
            when {
                a.isInteger() -> {
                    val s = a.toString()
                    if (s.startsWith("-")) {
                        negative = !negative
                        bigNum = bigNum.multiply(java.math.BigInteger(s.substring(1)))
                    } else {
                        bigNum = bigNum.multiply(java.math.BigInteger(s))
                    }
                }
                a.isRational() -> {
                    val s = a.toString()
                    val neg = s.startsWith("-")
                    val body = if (neg) s.substring(1) else s
                    if (neg) negative = !negative
                    val parts = body.split("/")
                    bigNum = bigNum.multiply(java.math.BigInteger(parts[0]))
                    bigDen = bigDen.multiply(java.math.BigInteger(parts[1]))
                }
                a.isReal() -> {
                    var s = PlainTextPrinter.formatReal(a)
                    if (s.startsWith("-")) {
                        negative = !negative
                        s = s.substring(1)
                    }
                    realFactors += s
                }
                a.isPower() && negativeIntegerExponent(a) != null -> {
                    denFactors += a.argAt(0) to negativeIntegerExponent(a)!!
                }
                else -> symFactors += a
            }
        }
        if (bigNum.signum() == 0) return "0"
        val g = bigNum.gcd(bigDen)
        if (g > java.math.BigInteger.ONE) {
            bigNum = bigNum.divide(g)
            bigDen = bigDen.divide(g)
        }

        val numParts = ArrayList<String>()
        if (bigNum != java.math.BigInteger.ONE || (realFactors.isEmpty() && symFactors.isEmpty() && denFactors.isEmpty() && bigDen == java.math.BigInteger.ONE)) {
            numParts += bigNum.toString()
        }
        numParts += realFactors
        numParts += symFactors.map { renderExpr(it, P_MUL) }
        if (numParts.isEmpty()) numParts += "1"

        val denParts = ArrayList<String>()
        if (bigDen != java.math.BigInteger.ONE) denParts += bigDen.toString()
        denParts += denFactors.map { (base, exp) ->
            val b = renderExpr(base, P_POW + 1)
            if (exp == 1) b else "$b^{$exp}"
        }

        val numStr = concatFactors(numParts)
        val body = if (denParts.isEmpty()) numStr else "\\frac{$numStr}{${concatFactors(denParts)}}"
        return if (negative) "-$body" else body
    }

    private fun concatFactors(parts: List<String>): String {
        val sb = StringBuilder()
        for (p in parts) {
            if (sb.isNotEmpty()) {
                val prev = sb.last()
                val first = p.firstOrNull()
                if (prev.isDigit() && first != null && first.isDigit()) sb.append("\\cdot ")
            }
            sb.append(p)
        }
        return sb.toString()
    }

    private fun negativeIntegerExponent(e: IExpr): Int? {
        if (!e.isPower()) return null
        val exp = e.argAt(1)
        if (!exp.isInteger()) return null
        val s = exp.toString()
        if (!s.startsWith("-") || s.length > 9) return null
        return -s.toInt()
    }

    private fun renderPower(expr: IExpr): String {
        val base = expr.argAt(0)
        val exp = expr.argAt(1)
        if (exp.isRational()) {
            when (exp.toString()) {
                "1/2" -> return "\\sqrt{${renderExpr(base, 0)}}"
                "-1/2" -> return "\\frac{1}{\\sqrt{${renderExpr(base, 0)}}}"
                "1/3" -> return "\\sqrt[3]{${renderExpr(base, 0)}}"
            }
        }
        val baseText = renderExpr(base, P_POW + 1)
        val expText = renderExpr(exp, 0)
        return "$baseText^{$expText}"
    }

    private fun renderAstExpr(expr: IExpr): String {
        val head = expr.head().toString()
        val n = expr.argSize()
        fun arg(i: Int): String = renderExpr(expr.argAt(i), 0)

        when (head) {
            "List" -> return renderList(expr)
            "Sqrt" -> return "\\sqrt{${arg(0)}}"
            "CubeRoot" -> return "\\sqrt[3]{${arg(0)}}"
            "Abs" -> return "\\left|${arg(0)}\\right|"
            "Conjugate" -> return "\\overline{${arg(0)}}"
            "Log" -> return if (n == 1) "\\ln\\left(${arg(0)}\\right)" else "\\log_{${arg(1)}}\\left(${arg(0)}\\right)"
            "Log10" -> return "\\log\\left(${arg(0)}\\right)"
            "Exp" -> return "\\exp\\left(${arg(0)}\\right)"
            "ArcTan" -> return if (n == 2) "\\mathrm{atan2}\\left(${arg(1)}, ${arg(0)}\\right)" else "\\arctan\\left(${arg(0)}\\right)"
            "Binomial" -> return "\\binom{${arg(0)}}{${arg(1)}}"
            "Permutation" -> return "\\mathrm{P}\\left(${arg(0)}, ${arg(1)}\\right)"
            "Factorial" -> return "${renderExpr(expr.argAt(0), P_POSTFIX)}!"
            "Mod" -> return "\\mathrm{mod}\\left(${arg(0)}, ${arg(1)}\\right)"
            "Floor" -> return "\\left\\lfloor ${arg(0)}\\right\\rfloor"
            "Ceiling" -> return "\\left\\lceil ${arg(0)}\\right\\rceil"
            "Round" -> return "\\mathrm{round}\\left(${arg(0)}\\right)"
            "Sign" -> return "\\mathrm{sign}\\left(${arg(0)}\\right)"
            "Re" -> return "\\mathrm{Re}\\left(${arg(0)}\\right)"
            "Im" -> return "\\mathrm{Im}\\left(${arg(0)}\\right)"
            "Arg" -> return "\\mathrm{arg}\\left(${arg(0)}\\right)"
            "VectorAngle" -> return "\\mathrm{angle}\\left(${(0 until n).joinToString(", ") { arg(it) }}\\right)"
            "Min" -> return "\\min\\left(${(0 until n).joinToString(", ") { arg(it) }}\\right)"
            "Max" -> return "\\max\\left(${(0 until n).joinToString(", ") { arg(it) }}\\right)"
            "GCD" -> return "\\gcd\\left(${(0 until n).joinToString(", ") { arg(it) }}\\right)"
            "LCM" -> return "\\mathrm{lcm}\\left(${(0 until n).joinToString(", ") { arg(it) }}\\right)"
            "Complex" -> return complexLatex(arg(0), arg(1))
            "DirectedInfinity", "ComplexInfinity" -> {
                val sign = if (n >= 1) arg(0).toString() else "1"
                return when (sign) {
                    "-1" -> "-\\infty"
                    "I" -> "i\\infty"
                    "-I" -> "-i\\infty"
                    else -> "\\infty"
                }
            }
            "Infinity" -> return "\\infty"
            "Equal" -> return "${arg(0)} = ${arg(1)}"
            "Unequal" -> return "${arg(0)} \\ne ${arg(1)}"
            "Less" -> return "${arg(0)} < ${arg(1)}"
            "Greater" -> return "${arg(0)} > ${arg(1)}"
            "LessEqual" -> return "${arg(0)} \\le ${arg(1)}"
            "GreaterEqual" -> return "${arg(0)} \\ge ${arg(1)}"
            "Rule", "RuleDelayed" -> return "${arg(0)} \\to ${arg(1)}"
            "Surd" -> return "\\sqrt[${arg(1)}]{${arg(0)}}"
            "And" -> return (0 until n).joinToString(" \\land ") { arg(it) }
            "Or" -> return (0 until n).joinToString(" \\lor ") { arg(it) }
            "Not" -> return "\\lnot ${arg(0)}"
        }
        CMD_FUNCTIONS[head]?.let { cmd ->
            return "$cmd\\left(${(0 until n).joinToString(", ") { arg(it) }}\\right)"
        }
        return "\\mathrm{${escapeName(head)}}\\left(${(0 until n).joinToString(", ") { arg(it) }}\\right)"
    }

    private fun renderList(expr: IExpr): String {
        val n = expr.argSize()
        val rows = (0 until n).map { expr.argAt(it) }
        val isTupleList = n > 0 && rows.all { it.isList() } && rows.none { containsRule(it) }
        if (isTupleList) {
            val body = rows.joinToString(" \\\\ ") { row ->
                (0 until row.argSize()).joinToString(" & ") { renderExpr(row.argAt(it), 0) }
            }
            return "\\begin{pmatrix} $body \\end{pmatrix}"
        }
        return "\\left\\{" + rows.joinToString(", ") { renderExpr(it, 0) } + "\\right\\}"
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

    private val CMD_FUNCTIONS: Map<String, String> = mapOf(
        "Sin" to "\\sin", "Cos" to "\\cos", "Tan" to "\\tan", "Cot" to "\\cot", "Sec" to "\\sec", "Csc" to "\\csc",
        "ArcSin" to "\\arcsin", "ArcCos" to "\\arccos",
        "Sinh" to "\\sinh", "Cosh" to "\\cosh", "Tanh" to "\\tanh",
        "ArcSinh" to "\\mathrm{arsinh}", "ArcCosh" to "\\mathrm{arcosh}", "ArcTanh" to "\\mathrm{artanh}",
        "ArcCot" to "\\mathrm{arccot}", "ArcSec" to "\\mathrm{arcsec}", "ArcCsc" to "\\mathrm{arccsc}",
    )

    // ------------------------------------------------------------ helpers

    private fun formatDouble(d: Double): String {
        if (d.isNaN()) return "\\mathrm{NaN}"
        if (d.isInfinite()) return if (d > 0) "\\infty" else "-\\infty"
        val bd = BigDecimal.valueOf(d).stripTrailingZeros()
        return if (bd.scale() <= 0) bd.toBigInteger().toString() else bd.toPlainString()
    }

    private fun latexScalarString(s: String): String {
        if (s == "\\infty" || s == "-\\infty") return s
        return if (s.matches(Regex("-?\\d+/\\d+"))) {
            val neg = s.startsWith("-")
            val body = s.removePrefix("-")
            val parts = body.split("/")
            val frac = "\\frac{${parts[0]}}{${parts[1]}}"
            if (neg) "-$frac" else frac
        } else {
            s
        }
    }

    private fun complexLatex(reRaw: String, imRaw: String): String {
        val re = latexScalarString(reRaw)
        val im = latexScalarString(imRaw)
        val reZero = reRaw == "0" || reRaw == "0.0"
        val imZero = imRaw == "0" || imRaw == "0.0"
        if (imZero) return re
        val negIm = imRaw.startsWith("-")
        val imAbs = im.removePrefix("-")
        val imPart = if (imAbs == "1" || imAbs == "1.0") "i" else "${imAbs}i"
        return when {
            reZero -> if (negIm) "-$imPart" else imPart
            negIm -> "$re - $imPart"
            else -> "$re + $imPart"
        }
    }

    private fun escapeName(name: String): String = name
        .replace("\\", "\\backslash ")
        .replace("_", "\\_")
        .replace("%", "\\%")
        .replace("#", "\\#")
        .replace("&", "\\&")
        .replace("$", "\\$")

    private fun escapeText(text: String): String = escapeName(text)
}
