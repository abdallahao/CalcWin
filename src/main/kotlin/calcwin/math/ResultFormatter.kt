package calcwin.math

import org.matheclipse.core.interfaces.IExpr
import org.matheclipse.core.interfaces.IRational
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode

/** Formats Symja results according to the selected [OutputFormat]. */
object ResultFormatter {
    private val MC = MathContext(50)

    fun normal(expr: IExpr, config: EvalConfig): FormattedResult {
        val text = PlainTextPrinter.print(expr)
        val latex = LatexPrinter.toLatex(expr)
        return FormattedResult(text, latex, expr.toString())
    }

    /** Polar coordinates: modulus ∠ argument (argument already in the selected angle unit). */
    fun polar(modulus: IExpr, argument: IExpr, angleMode: AngleMode): FormattedResult {
        val m = PlainTextPrinter.print(modulus)
        val a = PlainTextPrinter.print(argument)
        val suffix = AngleFunctionMap.angleUnitSuffix(angleMode)
        val text = "$m ∠ $a$suffix"
        val latex = "${LatexPrinter.toLatex(modulus)}\\angle ${LatexPrinter.toLatex(argument)}${AngleFunctionMap.angleUnitLatexSuffix(angleMode)}"
        return FormattedResult(text, latex, "Abs[expr] ∠ Arg[expr]")
    }

    /** Degrees-minutes-seconds. Interprets a numeric result as degrees. */
    fun dms(expr: IExpr): FormattedResult {
        val value = toBigDecimal(expr) ?: return normal(expr, EvalConfig())
        val negative = value.signum() < 0
        val v = value.abs()
        val deg = v.setScale(0, RoundingMode.FLOOR)
        val remMin = v.subtract(deg).multiply(BigDecimal(60))
        var min = remMin.setScale(0, RoundingMode.FLOOR)
        var sec = remMin.subtract(min).multiply(BigDecimal(60)).setScale(3, RoundingMode.HALF_UP)
        var degInt = deg.toBigInteger()
        var minInt = min.toInt()

        if (sec >= BigDecimal(60)) {
            sec = sec.subtract(BigDecimal(60))
            minInt += 1
        }
        if (minInt >= 60) {
            minInt -= 60
            degInt = degInt.add(BigInteger.ONE)
        }
        val sign = if (negative) "-" else ""
        val secStr = formatBigDecimal(sec)
        val text = "$sign$degInt°$minInt'$secStr\""
        val latex = "$sign$degInt^{\\circ}$minInt'$secStr''"
        return FormattedResult(text, latex, expr.toString())
    }

    /** Mixed fraction for rational results, e.g. 7/3 → "2 1/3". */
    fun mixedFraction(expr: IExpr, calcType: CalcType): FormattedResult {
        if (expr.isInteger()) return normal(expr, EvalConfig(calcType = calcType))
        if (expr.isRational()) {
            val r = expr as IRational
            val num = BigInteger(r.numerator().toString())
            val den = BigInteger(r.denominator().toString())
            if (den == BigInteger.ONE) {
                return normal(expr, EvalConfig(calcType = calcType))
            }
            val negative = num.signum() < 0
            val absNum = num.abs()
            val whole = absNum.divide(den)
            val rem = absNum.mod(den)
            val sign = if (negative) "-" else ""
            if (whole == BigInteger.ZERO) {
                val text = "$sign${absNum}/${den}"
                val latex = "${sign}\\frac{$absNum}{$den}"
                return FormattedResult(text, latex, expr.toString())
            }
            if (rem == BigInteger.ZERO) {
                val text = "$sign$whole"
                return FormattedResult(text, text, expr.toString())
            }
            val text = "$sign$whole $rem/$den"
            val latex = "$sign$whole\\frac{$rem}{$den}"
            return FormattedResult(text, latex, expr.toString())
        }
        // Decimal results: convert a terminating decimal to a mixed fraction when possible.
        val bd = toBigDecimal(expr)
        if (bd != null && bd.stripTrailingZeros().scale() > 0) {
            val frac = decimalToFraction(bd)
            if (frac != null) {
                val (num, den) = frac
                val negative = num.signum() < 0
                val absNum = num.abs()
                val whole = absNum.divide(den)
                val rem = absNum.mod(den)
                val sign = if (negative) "-" else ""
                if (whole == BigInteger.ZERO) {
                    return FormattedResult("$sign$absNum/$den", "${sign}\\frac{$absNum}{$den}", expr.toString())
                }
                if (rem == BigInteger.ZERO) return FormattedResult("$sign$whole", "$sign$whole", expr.toString())
                return FormattedResult("$sign$whole $rem/$den", "$sign$whole\\frac{$rem}{$den}", expr.toString())
            }
        }
        return normal(expr, EvalConfig(calcType = calcType))
    }

    /**
     * Percentage: numeric result × 100, e.g. 1/2 → "50%". Integral results print
     * as integers; non-integral results print in decimal form (12.5%, 33.33…%).
     */
    fun percent(expr: IExpr): FormattedResult {
        if (expr.isInteger()) {
            val v = BigInteger(expr.toString()).multiply(BigInteger.valueOf(100))
            return FormattedResult("$v%", "$v\\%", expr.toString())
        }
        if (expr.isRational()) {
            val r = expr as IRational
            var num = BigInteger(r.numerator().toString()).multiply(BigInteger.valueOf(100))
            var den = BigInteger(r.denominator().toString())
            val negative = num.signum() < 0
            if (negative) num = num.abs()
            val g = num.gcd(den)
            if (g > BigInteger.ONE) {
                num = num.divide(g)
                den = den.divide(g)
            }
            val sign = if (negative) "-" else ""
            if (den == BigInteger.ONE) {
                return FormattedResult("$sign$num%", "$sign$num\\%", expr.toString())
            }
            val value = BigDecimal(num).divide(BigDecimal(den), MathContext(12))
            val s = formatBigDecimal(value)
            return FormattedResult("$sign$s%", "$sign$s\\%", expr.toString())
        }
        if (expr.isReal()) {
            val bd = expr.toString().toBigDecimalOrNull()
            if (bd != null) {
                val v = bd.multiply(BigDecimal(100)).stripTrailingZeros()
                val s = formatBigDecimal(v)
                val latex = if (s.startsWith("-")) "-${s.substring(1)}\\%" else "$s\\%"
                return FormattedResult("$s%", latex, expr.toString())
            }
        }
        return normal(expr, EvalConfig())
    }

    /**
     * Prime factorization. [factorList] is the result of `FactorInteger[expr]`
     * (a list of `{prime, exponent}` pairs; may contain the factor -1).
     */
    fun primeFactors(original: IExpr, factorList: IExpr): FormattedResult {
        if (original.isZero()) return FormattedResult("0", "0", "0")
        if (original.isOne()) return FormattedResult("1", "1", "1")
        if (original.toString() == "-1") return FormattedResult("-1", "-1", "-1")
        if (!factorList.isList()) return normal(original, EvalConfig())

        var negative = original.toString().startsWith("-")
        val textParts = ArrayList<String>()
        val latexParts = ArrayList<String>()
        val n = factorList.argSize()
        for (i in 0 until n) {
            val pair = factorList.argAt(i)
            if (!pair.isList() || pair.argSize() < 2) continue
            val p = pair.argAt(0)
            val e = pair.argAt(1)
            val pStr = p.toString()
            if (pStr == "-1") {
                negative = true
                continue
            }
            val exp = runCatching { e.toString().toInt() }.getOrDefault(1)
            textParts += if (exp <= 1) pStr else "$pStr^$exp"
            latexParts += if (exp <= 1) pStr else "$pStr^{$exp}"
        }
        if (textParts.isEmpty()) {
            return if (negative) FormattedResult("-1", "-1", original.toString())
            else FormattedResult("1", "1", original.toString())
        }
        val text = (if (negative) "-" else "") + textParts.joinToString(" * ")
        val latex = (if (negative) "-" else "") + latexParts.joinToString(" \\cdot ")
        return FormattedResult(text, latex, original.toString())
    }

    /** Integer quotient and remainder, e.g. 7/2 → "3 R 1". */
    fun divMod(quotient: IExpr, remainder: IExpr): FormattedResult {
        val q = PlainTextPrinter.print(quotient)
        val r = PlainTextPrinter.print(remainder)
        return FormattedResult("$q R $r", "${LatexPrinter.toLatex(quotient)}\\ \\mathrm{R}\\ ${LatexPrinter.toLatex(remainder)}", "$q R $r")
    }

    // ------------------------------------------------------------ numeric helpers

    private fun toBigDecimal(expr: IExpr): BigDecimal? = when {
        expr.isInteger() -> runCatching { BigDecimal(BigInteger(expr.toString())) }.getOrNull()
        expr.isRational() -> {
            runCatching {
                val r = expr as IRational
                BigDecimal(BigInteger(r.numerator().toString()))
                    .divide(BigDecimal(BigInteger(r.denominator().toString())), MC)
            }.getOrNull()
        }
        expr.isReal() -> expr.toString().toBigDecimalOrNull()
        expr.isComplex() -> null
        else -> null
    }

    private fun formatBigDecimal(bd: BigDecimal): String {
        val s = bd.stripTrailingZeros()
        return if (s.scale() <= 0) s.toBigInteger().toString() else s.toPlainString()
    }

    /** Converts a terminating decimal to an exact fraction (numerator, denominator). */
    private fun decimalToFraction(value: BigDecimal): Pair<BigInteger, BigInteger>? {
        val bd = value.stripTrailingZeros()
        if (bd.scale() <= 0) return null
        if (bd.scale() > 12) return null
        val unscaled = bd.unscaledValue()
        val den = BigInteger.TEN.pow(bd.scale())
        val g = unscaled.gcd(den)
        return (unscaled.divide(g)) to (den.divide(g))
    }
}
