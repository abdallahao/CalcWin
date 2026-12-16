package calcwin.math

import org.matheclipse.core.interfaces.IComplex
import org.matheclipse.core.interfaces.IComplexNum
import org.matheclipse.core.interfaces.IExpr
import java.math.BigDecimal

/**
 * Renders a Symja result back into Symja input syntax.
 *
 * Used to remember `Ans`/`PreAns`: because the stored result is already
 * evaluated, it must be re-inserted as an angle-independent Symja expression
 * (e.g. `Sin[30]`, not `sin(30)`), otherwise lowering it again in DEG mode
 * would apply the angle wrapper a second time.
 */
object SymjaInputPrinter {
    private const val P_ADD = 10
    private const val P_MUL = 20
    private const val P_NEG = 25
    private const val P_POW = 30
    private const val P_ATOM = 100

    fun print(expr: IExpr): String = render(expr, 0)

    private fun render(expr: IExpr, parentPrec: Int): String {
        if (expr is IComplexNum) {
            val re = formatDouble(expr.realPart)
            val im = formatDouble(expr.imaginaryPart)
            return wrap("($re + $im*I)", P_ADD, parentPrec)
        }
        if (expr.isComplex()) {
            val c = expr as IComplex
            return wrap("(${c.re()} + ${c.im()}*I)", P_ADD, parentPrec)
        }
        if (expr.isInteger()) {
            val s = expr.toString()
            return wrap(s, if (s.startsWith("-")) P_NEG else P_ATOM, parentPrec)
        }
        if (expr.isRational()) {
            val s = expr.toString()
            return wrap(s, if (s.startsWith("-")) P_NEG else P_MUL, parentPrec)
        }
        if (expr.isReal()) {
            val s = PlainTextPrinter.formatReal(expr)
            val p = when {
                s.startsWith("-") -> P_NEG
                s.contains('*') || s.contains('E') || s.contains('e') -> P_MUL
                else -> P_ATOM
            }
            return wrap(s, p, parentPrec)
        }
        if (expr.isSymbol()) return expr.toString()
        if (expr.isPlus()) return wrap(renderPlus(expr), P_ADD, parentPrec)
        if (expr.isTimes()) return wrap(renderTimes(expr), P_MUL, parentPrec)
        if (expr.isPower()) return wrap(renderPower(expr), P_POW, parentPrec)
        if (expr.isAST()) {
            val head = expr.head().toString()
            val n = expr.argSize()
            if (head == "List") {
                return "{" + (0 until n).joinToString(", ") { render(expr.argAt(it), 0) } + "}"
            }
            return head + "[" + (0 until n).joinToString(", ") { render(expr.argAt(it), 0) } + "]"
        }
        return expr.toString()
    }

    private fun wrap(text: String, nodePrec: Int, parentPrec: Int): String =
        if (nodePrec < parentPrec) "($text)" else text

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

    private fun renderTimes(expr: IExpr): String {
        val n = expr.argSize()
        if (n == 1) return render(expr.argAt(0), P_MUL)
        val parts = (0 until n).map { render(expr.argAt(it), P_MUL) }
        return parts.joinToString("*")
    }

    private fun renderPower(expr: IExpr): String {
        val base = render(expr.argAt(0), P_POW + 1)
        val exp = expr.argAt(1)
        val expText = if (isAtomicExponent(exp)) render(exp, 0) else "(${render(exp, 0)})"
        return "$base^$expText"
    }

    private fun isAtomicExponent(exp: IExpr): Boolean =
        (exp.isInteger() && !exp.toString().startsWith("-")) ||
            exp.isSymbol() ||
            (exp.isReal() && !exp.toString().startsWith("-"))

    private fun formatDouble(d: Double): String {
        if (d.isNaN()) return "Indeterminate"
        if (d.isInfinite()) return if (d > 0) "Infinity" else "(-Infinity)"
        val bd = BigDecimal.valueOf(d).stripTrailingZeros()
        return if (bd.scale() <= 0) bd.toBigInteger().toString() else bd.toPlainString()
    }
}
