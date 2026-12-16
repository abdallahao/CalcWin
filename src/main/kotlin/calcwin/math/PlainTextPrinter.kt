package calcwin.math

import org.matheclipse.core.interfaces.IComplex
import org.matheclipse.core.interfaces.IComplexNum
import org.matheclipse.core.interfaces.IExpr
import java.math.BigDecimal
import java.math.BigInteger

/**
 * Prints a Symja expression as calculator-style plain text (used for history,
 * clipboard and the plain-text fallback under the LaTeX view).
 *
 * The output intentionally mirrors the input syntax of the parser
 * (pi, i, e, sqrt(...), sin(...), 1/2, 2*pi, ...) so it can be re-parsed.
 */
object PlainTextPrinter {
    private const val P_ADD = 10
    private const val P_MUL = 20
    private const val P_NEG = 25
    private const val P_POW = 30
    private const val P_POSTFIX = 40
    private const val P_ATOM = 100

    fun print(expr: IExpr): String = render(expr, 0)

    // ------------------------------------------------------------ dispatch

    private fun render(expr: IExpr, parentPrec: Int): String {
        specialName(expr)?.let { return it }
        if (expr is IComplexNum) {
            return wrap(complexText(formatDouble(expr.realPart), formatDouble(expr.imaginaryPart)), P_ADD, parentPrec)
        }
        if (expr.isComplex()) {
            val c = expr as IComplex
            return wrap(complexText(c.re().toString(), c.im().toString()), P_ADD, parentPrec)
        }
        // Rational is checked before Real: in Symja IRational also satisfies isReal().
        if (expr.isInteger()) {
            val s = expr.toString()
            return wrap(s, if (s.startsWith("-")) P_NEG else P_ATOM, parentPrec)
        }
        if (expr.isRational()) {
            val s = expr.toString()
            return wrap(s, if (s.startsWith("-")) P_NEG else P_MUL, parentPrec)
        }
        if (expr.isReal()) {
            val s = formatReal(expr)
            val p = when {
                s.startsWith("-") -> P_NEG
                isScientific(s) -> P_MUL
                else -> P_ATOM
            }
            return wrap(s, p, parentPrec)
        }
        if (expr.isSymbol()) return mapSymbol(expr.toString())
        if (expr.isPower()) return wrap(renderPower(expr), P_POW, parentPrec)
        if (expr.isPlus()) return wrap(renderPlus(expr), P_ADD, parentPrec)
        if (expr.isTimes()) return wrap(renderTimes(expr), P_MUL, parentPrec)
        if (expr.isAST()) return wrap(renderAST(expr), P_ATOM, parentPrec)
        return expr.toString()
    }

    private fun wrap(text: String, nodePrec: Int, parentPrec: Int): String =
        if (nodePrec < parentPrec) "($text)" else text

    private fun specialName(expr: IExpr): String? {
        if (!expr.isSymbol()) return null
        return when (expr.toString()) {
            "Infinity" -> "∞"
            "ComplexInfinity" -> "ComplexInfinity"
            "Indeterminate" -> "Indeterminate"
            "True" -> "True"
            "False" -> "False"
            else -> null
        }
    }

    private fun mapSymbol(name: String): String = when (name) {
        "Pi" -> "pi"
        "E" -> "e"
        "I" -> "i"
        "Infinity" -> "∞"
        "ComplexInfinity" -> "ComplexInfinity"
        "Indeterminate" -> "Indeterminate"
        // Symja's built-in Ans symbol is printed as "ans" in output form.
        "ans", "Ans" -> "Ans"
        "preans", "PreAns" -> "PreAns"
        else -> name
    }

    private fun isScientific(s: String): Boolean = s.contains('*') || s.contains('E') || s.contains('e')

    /** Trims trailing zeros from plain decimals; leaves scientific forms untouched. */
    internal fun normalizeReal(raw: String): String {
        var s = raw.trim().replace(Regex("`[0-9.]+"), "")
        if (isScientific(s)) return s
        if (s.contains('.')) {
            s = s.trimEnd('0').trimEnd('.')
            if (s == "-0" || s.isEmpty()) s = "0"
        }
        return s
    }

    /**
     * Formats a Symja real number (machine Real, Apfloat, CubeRoot results, ...).
     *
     * Symja's own `toString()` for reals may print only a few digits, or attach a
     * Mathematica precision mark (e.g. `2`20`), so we extract the double value and
     * format it ourselves: plain decimals for normal magnitudes and
     * `mantissa*10^exponent` for very large/small values.
     */
    internal fun formatReal(expr: IExpr): String {
        val d = runCatching { expr.evalDouble() }.getOrNull()
        if (d != null && d.isFinite()) return formatDoubleFull(d)
        return normalizeReal(expr.toString())
    }

    internal fun formatDoubleFull(d: Double): String {
        if (d == 0.0) return "0"
        if (d.isNaN()) return "NaN"
        if (d.isInfinite()) return if (d > 0) "∞" else "-∞"
        val bd = BigDecimal.valueOf(d).stripTrailingZeros()
        val abs = bd.abs()
        if (abs >= BigDecimal("1E15") || abs < BigDecimal("1E-6")) {
            val digits = bd.unscaledValue().abs().toString()
            val exp10 = digits.length - 1 - bd.scale()
            val sign = if (bd.signum() < 0) "-" else ""
            var mant = if (digits.length == 1) digits else digits.substring(0, 1) + "." + digits.substring(1)
            mant = mant.trimEnd('0').trimEnd('.')
            return "$sign$mant*10^$exp10"
        }
        var s = bd.toPlainString()
        if (s.contains('.')) s = s.trimEnd('0').trimEnd('.')
        return if (s == "-0" || s.isEmpty()) "0" else s
    }

    // ------------------------------------------------------------ complex

    private fun formatDouble(d: Double): String {
        if (d.isNaN()) return "NaN"
        if (d.isInfinite()) return if (d > 0) "∞" else "-∞"
        val bd = BigDecimal.valueOf(d).stripTrailingZeros()
        return if (bd.scale() <= 0) bd.toBigInteger().toString() else bd.toPlainString()
    }

    internal fun complexText(re: String, im: String): String {
        val reZero = re == "0" || re == "0.0" || re == "-0" || re == "-0.0"
        val imZero = im == "0" || im == "0.0" || im == "-0" || im == "-0.0"
        if (imZero) return re
        val negIm = im.startsWith("-")
        val imAbs = if (negIm) im.substring(1) else im
        val imPart = when (imAbs) {
            "1", "1.0" -> "i"
            else -> "${imAbs}*i"
        }
        return when {
            reZero -> if (negIm) "-$imPart" else imPart
            negIm -> "$re - $imPart"
            else -> "$re + $imPart"
        }
    }

    // ------------------------------------------------------------ plus

    private fun renderPlus(expr: IExpr): String {
        val sb = StringBuilder()
        val n = expr.argSize()
        for (i in 0 until n) {
            val term = render(expr.argAt(i), P_ADD)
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

    // ------------------------------------------------------------ times

    private fun renderTimes(expr: IExpr): String {
        var negative = false
        var bigNum = BigInteger.ONE
        var bigDen = BigInteger.ONE
        val realFactors = ArrayList<String>()
        val symFactors = ArrayList<String>()
        val denFactors = ArrayList<String>()
        val n = expr.argSize()
        for (i in 0 until n) {
            val a = expr.argAt(i)
            when {
                a.isInteger() -> {
                    val s = a.toString()
                    if (s.startsWith("-")) {
                        negative = !negative
                        bigNum = bigNum.multiply(BigInteger(s.substring(1)))
                    } else {
                        bigNum = bigNum.multiply(BigInteger(s))
                    }
                }
                a.isRational() -> {
                    val s = a.toString()
                    val neg = s.startsWith("-")
                    val body = if (neg) s.substring(1) else s
                    if (neg) negative = !negative
                    val parts = body.split("/")
                    bigNum = bigNum.multiply(BigInteger(parts[0]))
                    bigDen = bigDen.multiply(BigInteger(parts[1]))
                }
                a.isReal() -> {
                    var s = normalizeReal(a.toString())
                    if (s.startsWith("-")) {
                        negative = !negative
                        s = s.substring(1)
                    }
                    realFactors += s
                }
                a.isPower() && isNegativeIntegerPower(a) -> {
                    val base = a.argAt(0)
                    val exp = -(a.argAt(1).toString().toInt())
                    val baseText = render(base, P_POW + 1)
                    denFactors += if (exp == 1) baseText else "$baseText^$exp"
                }
                else -> symFactors += render(a, P_MUL)
            }
        }
        // Reduce the accumulated rational coefficient.
        if (bigNum.signum() == 0) return "0"
        val g = bigNum.gcd(bigDen)
        if (g > BigInteger.ONE) {
            bigNum = bigNum.divide(g)
            bigDen = bigDen.divide(g)
        }

        val numFactors = ArrayList<String>()
        if (bigNum != BigInteger.ONE || (symFactors.isEmpty() && realFactors.isEmpty() && denFactors.isEmpty() && bigDen == BigInteger.ONE)) {
            numFactors += bigNum.toString()
        }
        numFactors += realFactors
        numFactors += symFactors
        if (numFactors.isEmpty()) numFactors += "1"

        val denParts = ArrayList<String>()
        if (bigDen != BigInteger.ONE) denParts += bigDen.toString()
        denParts += denFactors

        val numStr = numFactors.joinToString("*")
        val body = when {
            denParts.isEmpty() -> numStr
            denParts.size == 1 -> "$numStr/${denParts[0]}"
            else -> "$numStr/(${denParts.joinToString("*")})"
        }
        return if (negative) "-$body" else body
    }

    private fun isNegativeIntegerPower(e: IExpr): Boolean {
        if (!e.isPower()) return false
        val exp = e.argAt(1)
        if (!exp.isInteger()) return false
        val s = exp.toString()
        return s.startsWith("-") && s.length <= 9
    }

    // ------------------------------------------------------------ power

    private fun renderPower(expr: IExpr): String {
        val base = expr.argAt(0)
        val exp = expr.argAt(1)
        if (exp.isRational()) {
            when (exp.toString()) {
                "1/2" -> return "sqrt(${render(base, 0)})"
                "-1/2" -> return "1/sqrt(${render(base, 0)})"
                "1/3" -> return "cbrt(${render(base, 0)})"
            }
        }
        val baseText = render(base, P_POW + 1)
        val expText = if (isAtomicExponent(exp)) render(exp, 0) else "(${render(exp, 0)})"
        return "$baseText^$expText"
    }

    private fun isAtomicExponent(exp: IExpr): Boolean =
        (exp.isInteger() && !exp.toString().startsWith("-")) ||
            exp.isSymbol() ||
            (exp.isReal() && !exp.toString().startsWith("-"))

    // ------------------------------------------------------------ AST

    private fun renderAST(expr: IExpr): String {
        val head = expr.head().toString()
        val n = expr.argSize()
        fun arg(i: Int): String = render(expr.argAt(i), 0)

        if (head == "List") return "{" + (0 until n).joinToString(", ") { arg(it) } + "}"
        if (head == "Complex") return complexText(arg(0), arg(1))
        if (head == "Sqrt") return "sqrt(${arg(0)})"
        if (head == "CubeRoot") return "cbrt(${arg(0)})"
        if (head == "Log") {
            return if (n == 1) "ln(${arg(0)})" else "log(${arg(0)}, ${arg(1)})"
        }
        if (head == "Log10") return "log(${arg(0)})"
        if (head == "ArcTan" && n == 2) return "atan2(${arg(1)}, ${arg(0)})"
        if (head == "Binomial") return "ncr(${arg(0)}, ${arg(1)})"
        if (head == "Permutation") return "npr(${arg(0)}, ${arg(1)})"
        if (head == "Factorial") return "factorial(${arg(0)})"
        if (head == "DirectedInfinity" || head == "ComplexInfinity") {
            val sign = if (n >= 1) arg(0).toString() else "1"
            return when (sign) {
                "-1" -> "-∞"
                "I" -> "i*∞"
                "-I" -> "-i*∞"
                else -> "∞"
            }
        }
        if (head == "Infinity") return "∞"
        if (head == "Equal" && n == 2) return "${arg(0)} = ${arg(1)}"
        if (head == "Unequal" && n == 2) return "${arg(0)} != ${arg(1)}"
        if (head == "Less" && n == 2) return "${arg(0)} < ${arg(1)}"
        if (head == "Greater" && n == 2) return "${arg(0)} > ${arg(1)}"
        if (head == "LessEqual" && n == 2) return "${arg(0)} <= ${arg(1)}"
        if (head == "GreaterEqual" && n == 2) return "${arg(0)} >= ${arg(1)}"
        if (head == "Rule" || head == "RuleDelayed") return "${arg(0)} -> ${arg(1)}"
        if (head == "Surd") return "nthroot(${arg(1)}, ${arg(0)})"
        if (head == "And") return (0 until n).joinToString(" AND ") { arg(it) }
        if (head == "Or") return (0 until n).joinToString(" OR ") { arg(it) }
        if (head == "Not") return "NOT ${arg(0)}"
        if (head == "Min" || head == "Max" || head == "GCD" || head == "LCM") {
            return head.lowercase() + "(" + (0 until n).joinToString(", ") { arg(it) } + ")"
        }
        val mapped = TEXT_FUNCTIONS[head]
        if (mapped != null) {
            return mapped + "(" + (0 until n).joinToString(", ") { arg(it) } + ")"
        }
        return head + "(" + (0 until n).joinToString(", ") { arg(it) } + ")"
    }

    private val TEXT_FUNCTIONS: Map<String, String> = mapOf(
        "Sin" to "sin", "Cos" to "cos", "Tan" to "tan", "Cot" to "cot", "Sec" to "sec", "Csc" to "csc",
        "ArcSin" to "asin", "ArcCos" to "acos", "ArcTan" to "atan", "ArcCot" to "acot", "ArcSec" to "asec", "ArcCsc" to "acsc",
        "Sinh" to "sinh", "Cosh" to "cosh", "Tanh" to "tanh",
        "ArcSinh" to "asinh", "ArcCosh" to "acosh", "ArcTanh" to "atanh",
        "Exp" to "exp", "Abs" to "abs", "Sign" to "sign",
        "Floor" to "floor", "Ceiling" to "ceil", "Round" to "round",
        "Mod" to "mod", "Conjugate" to "conj", "Re" to "re", "Im" to "im",
        "Arg" to "arg", "VectorAngle" to "vectorangle",
    )
}
