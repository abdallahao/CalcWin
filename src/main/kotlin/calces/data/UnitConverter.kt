package calces.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

/**
 * Exact rational number in canonical form: `numerator / denominator`, where the
 * denominator is strictly positive and `gcd(|numerator|, denominator) == 1`.
 *
 * The primary constructor enforces the canonical form (it throws
 * [IllegalArgumentException] for a non-positive denominator or an unreduced
 * fraction); prefer [of] or [parse] when constructing values from external
 * input. All arithmetic operators keep the result canonical.
 */
data class Rational(
    val numerator: BigInteger,
    val denominator: BigInteger,
) {
    init {
        require(denominator.signum() > 0) {
            "Rational denominator must be positive (was $denominator)"
        }
        require(numerator.gcd(denominator) == BigInteger.ONE) {
            "Rational must be normalized to lowest terms (got $numerator/$denominator)"
        }
    }

    /** Exact value rendered as `"n"` for integers, otherwise `"n/d"`. */
    override fun toString(): String =
        if (denominator == BigInteger.ONE) numerator.toString() else "$numerator/$denominator"

    operator fun plus(other: Rational): Rational = of(
        numerator.multiply(other.denominator).add(other.numerator.multiply(denominator)),
        denominator.multiply(other.denominator),
    )

    operator fun minus(other: Rational): Rational = of(
        numerator.multiply(other.denominator).subtract(other.numerator.multiply(denominator)),
        denominator.multiply(other.denominator),
    )

    operator fun times(other: Rational): Rational = of(
        numerator.multiply(other.numerator),
        denominator.multiply(other.denominator),
    )

    operator fun div(other: Rational): Rational {
        require(other.numerator.signum() != 0) { "Division by zero in rational arithmetic" }
        return of(
            numerator.multiply(other.denominator),
            denominator.multiply(other.numerator),
        )
    }

    operator fun unaryMinus(): Rational = Rational(numerator.negate(), denominator)

    /**
     * Rounds the value HALF_UP to at most [maxDecimals] fractional digits, trims
     * trailing zeros and returns plain (non-scientific) notation. Exact integers
     * are rendered without a decimal point.
     */
    fun toDecimalString(maxDecimals: Int = 10): String {
        require(maxDecimals >= 0) { "maxDecimals must be non-negative (was $maxDecimals)" }
        val rounded = BigDecimal(numerator)
            .divide(BigDecimal(denominator), maxDecimals, RoundingMode.HALF_UP)
        return rounded.stripTrailingZeros().toPlainString()
    }

    companion object {
        val ZERO: Rational = Rational(BigInteger.ZERO, BigInteger.ONE)
        val ONE: Rational = Rational(BigInteger.ONE, BigInteger.ONE)

        private val INTEGER_RE = Regex("""[+-]?\d+""")
        private val DECIMAL_RE = Regex("""[+-]?(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+-]?\d+)?""")

        /**
         * Builds a normalized rational from 64-bit integers. A zero denominator
         * throws [IllegalArgumentException]; a negative denominator is folded
         * into the numerator.
         */
        fun of(n: Long, d: Long = 1): Rational {
            require(d != 0L) { "Rational denominator must not be zero" }
            return of(BigInteger.valueOf(n), BigInteger.valueOf(d))
        }

        /** Builds a normalized rational from arbitrary-precision integers. */
        fun of(n: BigInteger, d: BigInteger = BigInteger.ONE): Rational = ofBig(n, d)

        /**
         * Parses `"n"`, `"n/d"` (integers, optional sign) or a decimal /
         * scientific literal such as `"2.54"`, `".5"`, `"1e3"`, `"-4.5E-2"`.
         * Returns `null` for blank, malformed or zero-denominator input.
         */
        fun parse(text: String): Rational? {
            val s = text.trim()
            if (s.isEmpty()) return null

            val slash = s.indexOf('/')
            if (slash >= 0) {
                if (s.indexOf('/', slash + 1) >= 0) return null
                val nPart = s.substring(0, slash).trim()
                val dPart = s.substring(slash + 1).trim()
                if (nPart.isEmpty() || dPart.isEmpty()) return null
                if (INTEGER_RE.matchEntire(nPart) == null || INTEGER_RE.matchEntire(dPart) == null) return null
                val n = try {
                    BigInteger(nPart)
                } catch (_: NumberFormatException) {
                    return null
                }
                val d = try {
                    BigInteger(dPart)
                } catch (_: NumberFormatException) {
                    return null
                }
                if (d.signum() == 0) return null
                return ofBig(n, d)
            }

            // No whitespace is allowed inside a numeric literal.
            if (s.any { it.isWhitespace() }) return null
            if (DECIMAL_RE.matchEntire(s) == null) return null
            return try {
                fromBigDecimal(BigDecimal(s))
            } catch (_: NumberFormatException) {
                null
            }
        }

        /** Normalizes (n, d) into canonical form. Internal helper shared by operators. */
        internal fun ofBig(n: BigInteger, d: BigInteger): Rational {
            require(d.signum() != 0) { "Rational denominator must not be zero" }
            if (n.signum() == 0) return Rational(BigInteger.ZERO, BigInteger.ONE)
            var nn = n
            var dd = d
            if (dd.signum() < 0) {
                nn = nn.negate()
                dd = dd.negate()
            }
            val g = nn.abs().gcd(dd)
            return Rational(nn.divide(g), dd.divide(g))
        }

        private fun fromBigDecimal(value: BigDecimal): Rational {
            val scale = value.scale()
            return if (scale >= 0) {
                ofBig(value.unscaledValue(), BigInteger.TEN.pow(scale))
            } else {
                ofBig(value.unscaledValue().multiply(BigInteger.TEN.pow(-scale)), BigInteger.ONE)
            }
        }
    }
}

/**
 * One metric conversion row from `metric_conversion.json`.
 *
 * `symbol` is `"<from>►<to>"`; a row is a formula when `factor` contains the
 * `{term}` placeholder (the two temperature conversions).
 */
@Serializable
data class MetricConversionEntry(
    val order: String = "",
    val symbol: String = "",
    val desc: String = "",
    val factor: String = "",
    val category: String = "",
    val code: String = "",
) {
    /** Unit on the left-hand side of `►`, trimmed. */
    val fromSymbol: String get() = symbol.substringBefore("►").trim()

    /** Unit on the right-hand side of `►`, trimmed. */
    val toSymbol: String get() = symbol.substringAfter("►", "").trim()

    /** Category shown to users; blank categories fall back to `"Other"`. */
    val displayCategory: String get() = category.ifBlank { "Other" }

    /** True for affine formulas such as `({term}-32)/1.8` rather than plain factors. */
    val isFormula: Boolean get() = factor.contains("{term}")
}

/**
 * Exact rational evaluator for the factor expressions stored in
 * `metric_conversion.json` (and any similar expression).
 *
 * Grammar:
 * ```
 * expr    := term (('+' | '-') term)*
 * term    := unary (('*' | '/') unary)*
 * unary   := ('+' | '-') unary | primary
 * primary := NUMBER | '{term}' | '(' expr ')'
 * NUMBER  := digits[.digits][e[+-]digits] | .digits[...]
 * ```
 *
 * All arithmetic is exact over [Rational]; no floating point is used.
 * Malformed input and division by zero throw [IllegalArgumentException] with a
 * message naming the expression and the offending position.
 */
object FactorEvaluator {
    /**
     * Evaluates [expression], substituting [term] for every `{term}` occurrence.
     * A plain factor such as `"2.54"` or `"745699872/1000000000"` ignores [term].
     */
    fun evaluate(expression: String, term: Rational = Rational.ONE): Rational =
        ExpressionParser(expression, term).parse()

    private val NUMBER = Regex("""(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+-]?\d+)?""")

    private class ExpressionParser(
        private val source: String,
        private val term: Rational,
    ) {
        private var pos: Int = 0

        fun parse(): Rational {
            if (source.isBlank()) fail("expression is empty")
            val value = parseExpression()
            skipWhitespace()
            if (pos < source.length) fail("unexpected character '${source[pos]}'")
            return value
        }

        private fun parseExpression(): Rational {
            var value = parseTerm()
            while (true) {
                skipWhitespace()
                when (peek()) {
                    '+' -> {
                        pos++
                        value = value + parseTerm()
                    }
                    '-' -> {
                        pos++
                        value = value - parseTerm()
                    }
                    else -> return value
                }
            }
        }

        private fun parseTerm(): Rational {
            var value = parseUnary()
            while (true) {
                skipWhitespace()
                when (peek()) {
                    '*' -> {
                        pos++
                        value = value * parseUnary()
                    }
                    '/' -> {
                        pos++
                        val divisor = parseUnary()
                        if (divisor.numerator.signum() == 0) fail("division by zero")
                        value = value / divisor
                    }
                    else -> return value
                }
            }
        }

        private fun parseUnary(): Rational {
            skipWhitespace()
            return when (peek()) {
                '+' -> {
                    pos++
                    parseUnary()
                }
                '-' -> {
                    pos++
                    -parseUnary()
                }
                else -> parsePrimary()
            }
        }

        private fun parsePrimary(): Rational {
            skipWhitespace()
            val c = peek() ?: fail("unexpected end of expression")
            return when {
                c == '(' -> {
                    pos++
                    val value = parseExpression()
                    skipWhitespace()
                    if (peek() != ')') fail("expected ')'")
                    pos++
                    value
                }
                c == '{' -> {
                    if (source.startsWith("{term}", pos)) {
                        pos += "{term}".length
                        term
                    } else {
                        fail("malformed placeholder; expected '{term}'")
                    }
                }
                c.isDigit() || c == '.' -> parseNumber()
                else -> fail("unexpected character '$c'")
            }
        }

        private fun parseNumber(): Rational {
            val match = NUMBER.find(source, pos)
            if (match == null || match.range.first != pos) fail("expected a number")
            pos = match.range.last + 1
            return Rational.parse(match.value) ?: fail("malformed number '${match.value}'")
        }

        private fun peek(): Char? = if (pos < source.length) source[pos] else null

        private fun skipWhitespace() {
            while (pos < source.length && source[pos].isWhitespace()) pos++
        }

        private fun fail(message: String): Nothing =
            throw IllegalArgumentException("Malformed factor expression '$source': $message (at position $pos)")
    }
}

/**
 * Result of converting a single value with [UnitConverter.pretty]: the exact
 * input and output rationals plus the rounded decimal rendering of the output.
 */
data class UnitConversionResult(
    val entry: MetricConversionEntry,
    val input: Rational,
    val output: Rational,
    val outputDecimal: String,
) {
    /** Exact result as a fraction (or integer), e.g. `"127/50"` or `"212"`. */
    val outputFraction: String get() = output.toString()

    /** Exact input as a fraction (or integer). */
    val inputFraction: String get() = input.toString()

    /** Decimal rendering of the input using the default precision. */
    val inputDecimal: String get() = input.toDecimalString()
}

/**
 * Read-only unit-conversion catalog with exact rational conversion.
 *
 * [convert] treats a row as a function of its input (its factor expression with
 * `{term}` bound to the input). Linear rows multiply by the constant factor
 * (`value * factor`), while the two temperature rows evaluate
 * `({term}-32)/1.8` and `{term}*1.8+32` directly. All 40 rows of the bundled
 * `metric_conversion.json` evaluate to exact fractions (no floating point).
 */
class UnitConverter(entries: List<MetricConversionEntry>) {
    private val entries: List<MetricConversionEntry> = entries.toList()

    /** All entries in JSON order. */
    fun all(): List<MetricConversionEntry> = entries

    /**
     * Distinct display categories in first-appearance order, with `"Other"`
     * always present and placed last (matching the bundled catalog's expected
     * order: English Metric, Speed and length, Pressure, Power and energy,
     * Temperature, Other).
     */
    fun categories(): List<String> {
        val ordered = LinkedHashSet<String>()
        for (entry in entries) ordered += entry.displayCategory
        ordered.remove("Other")
        ordered += "Other"
        return ordered.toList()
    }

    /**
     * Case-insensitive search over `symbol`, `desc`, `category`/`displayCategory`,
     * `order` and `code`, preserving catalog order.
     *
     * [category] is an exact [MetricConversionEntry.displayCategory] filter;
     * `null`, blank or `"All"` (any case) means no category filter. The query is
     * trimmed; a blank query matches every entry in the selected category.
     */
    fun search(query: String = "", category: String? = null): List<MetricConversionEntry> {
        val q = query.trim()
        val cat = category?.trim().orEmpty()
        val filterByCategory = cat.isNotEmpty() && !cat.equals("All", ignoreCase = true)
        return entries.filter { entry ->
            (!filterByCategory || entry.displayCategory == cat) &&
                (q.isEmpty() || entry.matches(q))
        }
    }

    private fun MetricConversionEntry.matches(query: String): Boolean =
        symbol.contains(query, ignoreCase = true) ||
            desc.contains(query, ignoreCase = true) ||
            category.contains(query, ignoreCase = true) ||
            displayCategory.contains(query, ignoreCase = true) ||
            order.contains(query, ignoreCase = true) ||
            code.contains(query, ignoreCase = true)

    /**
     * Constant factor of [entry]: the factor expression evaluated with
     * `{term}` = 1. For the temperature rows this is therefore the formula's
     * value at 1 (`-155/9` for °F→°C, `169/5` for °C→°F), not a scale factor.
     */
    fun factor(entry: MetricConversionEntry): Rational =
        FactorEvaluator.evaluate(entry.factor, Rational.ONE)

    /**
     * Converts [value] exactly.
     *
     * Formula rows (factor contains `{term}`, i.e. the two temperature rows)
     * evaluate the factor expression with `{term}` = [value]. Plain linear rows
     * return `value * factor`, so `convert(entry, Rational.ONE)` equals
     * [factor] for every row and `convert(entry, value)` is linear in `value`.
     */
    fun convert(entry: MetricConversionEntry, value: Rational): Rational =
        if (entry.isFormula) {
            FactorEvaluator.evaluate(entry.factor, value)
        } else {
            value * FactorEvaluator.evaluate(entry.factor, Rational.ONE)
        }

    /** Convenience overload: converts an integer value exactly. */
    fun convert(entry: MetricConversionEntry, value: Long): Rational =
        convert(entry, Rational.of(value))

    /** Convenience overload: converts an integer value exactly. */
    fun convert(entry: MetricConversionEntry, value: Int): Rational =
        convert(entry, Rational.of(value.toLong()))

    /**
     * Parses [valueText] as a decimal, scientific or fraction (`"n/d"`) literal
     * and converts it. Returns `null` when the input cannot be parsed; invalid
     * factor expressions still throw [IllegalArgumentException].
     */
    fun convert(entry: MetricConversionEntry, valueText: String): Rational? =
        Rational.parse(valueText)?.let { convert(entry, it) }

    /**
     * Converts [input] and packages the exact rationals plus the output rounded
     * to [maxDecimals] fractional digits (HALF_UP, trailing zeros trimmed).
     */
    fun pretty(
        entry: MetricConversionEntry,
        input: Rational,
        maxDecimals: Int = 10,
    ): UnitConversionResult {
        val output = convert(entry, input)
        return UnitConversionResult(
            entry = entry,
            input = input,
            output = output,
            outputDecimal = output.toDecimalString(maxDecimals),
        )
    }

    /** Text-input variant of [pretty]; returns `null` for unparseable input. */
    fun pretty(
        entry: MetricConversionEntry,
        valueText: String,
        maxDecimals: Int = 10,
    ): UnitConversionResult? =
        Rational.parse(valueText)?.let { pretty(entry, it, maxDecimals) }

    companion object {
        private const val RESOURCE = "/metric_conversion.json"
        private val json = Json { ignoreUnknownKeys = true }

        /** Loads the bundled `/metric_conversion.json` (40 entries in JSON order). */
        fun loadDefault(): UnitConverter {
            val stream = UnitConverter::class.java.getResourceAsStream(RESOURCE)
                ?: throw IllegalStateException("Missing classpath resource $RESOURCE")
            val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return load(text)
        }

        /**
         * Parses `{"data":[...]}` JSON. Unknown keys are ignored; omitted entry
         * fields take their defaults. Malformed JSON throws
         * [IllegalArgumentException] (kotlinx [kotlinx.serialization.SerializationException]
         * is a subclass) as does a missing `data` field.
         */
        fun load(jsonText: String): UnitConverter {
            val file = json.decodeFromString(
                MetricConversionFile.serializer(),
                jsonText.removePrefix("\uFEFF"),
            )
            return UnitConverter(file.data)
        }
    }
}

@Serializable
private data class MetricConversionFile(val data: List<MetricConversionEntry>)
