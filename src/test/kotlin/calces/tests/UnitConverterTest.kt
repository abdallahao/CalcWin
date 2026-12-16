package calces.tests

import calces.data.FactorEvaluator
import calces.data.MetricConversionEntry
import calces.data.Rational
import calces.data.UnitConversionResult
import calces.data.UnitConverter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigInteger

/**
 * Characterization tests for the Phase 2 unit-converter data layer.
 *
 * Expected values use standard SI/NIST conversion factors: the exact rational
 * factor for all 38 linear rows and the temperature formulas evaluated at
 * terms 1, 0, 32, 100 and -40.
 */
class UnitConverterTest {
    private val converter: UnitConverter = UnitConverter.loadDefault()
    private val entries: List<MetricConversionEntry> = converter.all()
    private val bySymbol: Map<String, MetricConversionEntry> = entries.associateBy { it.symbol }

    private fun entry(symbol: String): MetricConversionEntry =
        bySymbol[symbol] ?: error("No metric conversion entry with symbol '$symbol'")

    private fun resourceText(name: String): String =
        requireNotNull(UnitConverter::class.java.getResourceAsStream("/$name")) { "missing classpath resource /$name" }
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
            .removePrefix("\uFEFF")

    // ------------------------------------------------------------------ catalog

    @Test
    fun `loads all 40 entries in order with unique symbols and parseable factors`() {
        assertEquals(40, entries.size)

        // Orders are "01".."40" in file order.
        assertEquals((1..40).map { it.toString().padStart(2, '0') }, entries.map { it.order })
        assertEquals(40, entries.map { it.symbol }.toSet().size, "symbols must be unique")
        assertEquals(40, entries.map { it.order }.toSet().size, "orders must be unique")

        for (e in entries) {
            assertTrue(e.symbol.contains("►"), "symbol must contain ►: ${e.symbol}")
            assertTrue(e.fromSymbol.isNotBlank(), "blank from-unit for ${e.symbol}")
            assertTrue(e.toSymbol.isNotBlank(), "blank to-unit for ${e.symbol}")
            assertEquals(e.fromSymbol, e.fromSymbol.trim())
            assertEquals(e.toSymbol, e.toSymbol.trim())
            assertEquals("${e.fromSymbol}►${e.toSymbol}", e.symbol, "from/to split for ${e.symbol}")
            assertTrue(e.factor.isNotBlank(), "blank factor for ${e.symbol}")
            assertTrue(e.desc.isNotBlank(), "blank description for ${e.symbol}")
            assertTrue(e.category.isNotBlank(), "blank category for ${e.symbol}")
            assertTrue(e.code.isNotBlank(), "blank code for ${e.symbol}")
            // Every factor expression must parse (at term = 1) to an exact rational.
            assertNotNull(FactorEvaluator.evaluate(e.factor, Rational.ONE), "factor for ${e.symbol}")
            assertNotNull(converter.factor(e), "converter.factor for ${e.symbol}")
        }

        // The eight miscellaneous entries are explicitly categorized as "Other".
        val miscellaneous = entries.filter { it.category == "Other" }
        assertEquals(8, miscellaneous.size)
        assertTrue(miscellaneous.all { it.displayCategory == "Other" })
        assertTrue(entries.filter { it.category.isNotBlank() }.all { it.displayCategory == it.category })

        // Exactly the two temperature rows are formulas; their codes match the data.
        val formulas = entries.filter { it.isFormula }
        assertEquals(2, formulas.size, "exactly two formula rows expected")
        assertEquals(listOf("°F►°C", "°C►°F"), formulas.map { it.symbol })
        assertEquals(listOf("37", "38"), formulas.map { it.order })
        assertEquals(listOf("F_to_C", "C_to_F"), formulas.map { it.code })
        assertEquals(listOf("Temperature conversion", "Temperature conversion"), formulas.map { it.displayCategory })
        assertTrue(entries.filter { it.category == "Temperature conversion" }.all { it.isFormula })

        // No other row carries the placeholder.
        assertTrue(entries.filter { !it.isFormula }.all { !it.factor.contains("{term}") })
    }

    // ------------------------------------------------------- exact linear factors

    @Test
    fun `all 38 linear entries convert exactly to the expected rationals`() {
        val linear = entries.filter { !it.isFormula }
        assertEquals(38, linear.size)
        assertEquals(38, EXPECTED_LINEAR.size)
        assertEquals(EXPECTED_LINEAR.keys, linear.map { it.symbol }.toSet())

        val five = r(5)
        for (e in linear) {
            val expected = EXPECTED_LINEAR.getValue(e.symbol)

            // The expected table itself must be canonical (guards typos in this test).
            assertEquals(BigInteger.ONE, expected.numerator.gcd(expected.denominator), "expected ${e.symbol}")
            assertTrue(expected.denominator > BigInteger.ZERO, "expected denominator ${e.symbol}")

            assertEquals(expected, converter.factor(e), "factor(${e.symbol})")
            assertEquals(expected, converter.convert(e, Rational.ONE), "1 ${e.symbol}")
            assertEquals(expected * five, converter.convert(e, five), "5 ${e.symbol}")
            assertEquals(expected * five, converter.convert(e, 5), "5 (Int overload) ${e.symbol}")
            assertEquals(expected * five, converter.convert(e, 5L), "5 (Long overload) ${e.symbol}")
            assertEquals(expected, converter.convert(e, "1"), "text 1 ${e.symbol}")
            assertEquals(expected * five, converter.convert(e, "5"), "text 5 ${e.symbol}")
            assertEquals(expected * five, converter.convert(e, "10/2"), "text 10/2 ${e.symbol}")
        }

        // Linear rows come in reciprocal forward/reverse pairs (19 pairs); converting
        // forward and then backward must return the exact original rational.
        for (i in linear.indices step 2) {
            val forward = linear[i]
            val reverse = linear[i + 1]
            assertEquals(
                Rational.ONE,
                EXPECTED_LINEAR.getValue(forward.symbol) * EXPECTED_LINEAR.getValue(reverse.symbol),
                "expected reciprocal pair ${forward.symbol} / ${reverse.symbol}",
            )
            val value = r(37, 4)
            val roundTrip = converter.convert(reverse, converter.convert(forward, value))
            assertEquals(value, roundTrip, "round-trip ${forward.symbol} then ${reverse.symbol}")
        }
    }

    // -------------------------------------------------------- temperature formulas

    @Test
    fun `temperature formulas evaluate exactly at key terms and round-trip`() {
        val fToC = entry("°F►°C")
        val cToF = entry("°C►°F")
        assertTrue(fToC.isFormula)
        assertTrue(cToF.isFormula)
        assertEquals("({term}-32)/1.8", fToC.factor)
        assertEquals("{term}*1.8+32", cToF.factor)
        assertEquals("°F", fToC.fromSymbol)
        assertEquals("°C", fToC.toSymbol)
        assertEquals("°C", cToF.fromSymbol)
        assertEquals("°F", cToF.toSymbol)

        assertEquals(listOf(r(1), r(0), r(32), r(100), r(-40)), TEMP_TERMS)

        for (i in TEMP_TERMS.indices) {
            val term = TEMP_TERMS[i]
            assertEquals(EXPECTED_F_TO_C[i], converter.convert(fToC, term), "°F→°C at $term")
            assertEquals(EXPECTED_C_TO_F[i], converter.convert(cToF, term), "°C→°F at $term")
            assertEquals(EXPECTED_F_TO_C[i], converter.convert(fToC, term.toString()), "°F→°C text $term")
            assertEquals(EXPECTED_C_TO_F[i], converter.convert(cToF, term.toString()), "°C→°F text $term")
        }

        // factor(entry) evaluates the formula at term = 1.
        assertEquals(r(-155, 9), converter.factor(fToC))
        assertEquals(r(169, 5), converter.factor(cToF))
        assertEquals(converter.convert(fToC, Rational.ONE), converter.factor(fToC))
        assertEquals(converter.convert(cToF, Rational.ONE), converter.factor(cToF))

        // Required spot checks: 32 °F → 0 °C, 100 °C → 212 °F, -40 is fixed in both scales.
        assertEquals(r(0), converter.convert(fToC, r(32)))
        assertEquals(r(212), converter.convert(cToF, r(100)))
        assertEquals(r(-40), converter.convert(fToC, r(-40)))
        assertEquals(r(-40), converter.convert(cToF, r(-40)))
        assertEquals("0", converter.convert(fToC, r(32)).toString())

        // Decimal rendering at the default 10 fractional digits.
        assertEquals("-17.2222222222", converter.convert(fToC, r(1)).toDecimalString())
        assertEquals("-17.7777777778", converter.convert(fToC, r(0)).toDecimalString())
        assertEquals("37.7777777778", converter.convert(fToC, r(100)).toDecimalString())
        assertEquals("33.8", converter.convert(cToF, r(1)).toDecimalString())
        assertEquals("89.6", converter.convert(cToF, r(32)).toDecimalString())
        assertEquals("212", converter.convert(cToF, r(100)).toDecimalString())
        assertEquals("-40", converter.convert(fToC, r(-40)).toDecimalString())
        assertEquals("-40", converter.convert(cToF, r(-40)).toDecimalString())

        // Round-trip °F→°C→°F for several values (including absolute zero as a fraction).
        val fahrenheitValues = listOf(
            r(32), r(212), r(0), r(-40), r(98), r(37), r(100),
            r(-45967, 100), r(1), r(1000, 3),
        )
        for (f in fahrenheitValues) {
            val celsius = converter.convert(fToC, f)
            assertEquals(f, converter.convert(cToF, celsius), "°F→°C→°F at $f")
        }

        // Round-trip °C→°F→°C for several values (including -273.15 °C).
        val celsiusValues = listOf(r(0), r(100), r(-40), r(37), r(-27315, 100), r(1000, 3))
        for (c in celsiusValues) {
            val fahrenheit = converter.convert(cToF, c)
            assertEquals(c, converter.convert(fToC, fahrenheit), "°C→°F→°C at $c")
        }
    }

    // ------------------------------------------------------------- spot checks

    @Test
    fun `spot checks for representative conversions`() {
        // 1 in → 2.54 cm
        val inCm = entry("in►cm")
        assertEquals(r(127, 50), converter.convert(inCm, Rational.ONE))
        assertEquals("127/50", converter.convert(inCm, Rational.ONE).toString())
        assertEquals("2.54", converter.convert(inCm, Rational.ONE).toDecimalString())
        assertEquals(r(127, 50), converter.convert(inCm, "1"))
        assertEquals(r(16129, 2500), converter.convert(inCm, "2.54"))
        assertEquals("16129/2500", converter.convert(inCm, "2.54")!!.toString())
        assertEquals("6.4516", converter.convert(inCm, "2.54")!!.toDecimalString())

        // 1 km/h → m/s
        val kmh = entry("km/h►m/s")
        assertEquals(r(5, 18), converter.convert(kmh, Rational.ONE))
        assertEquals("0.2777777778", converter.convert(kmh, Rational.ONE).toDecimalString())
        assertEquals(r(5, 18), converter.convert(kmh, "1"))
        assertEquals(r(5, 18), converter.convert(kmh, "1/1"))

        // 1 kgf/cm² → Pa
        val kgfPerCm2 = entry("kgf/cm²►Pa")
        assertEquals(r(196133, 2), converter.convert(kgfPerCm2, Rational.ONE))
        assertEquals("98066.5", converter.convert(kgfPerCm2, Rational.ONE).toDecimalString())

        // 1 J → cal
        val jPerCal = entry("J►cal")
        assertEquals(r(125, 523), converter.convert(jPerCal, Rational.ONE))
        assertEquals("0.2390057361", converter.convert(jPerCal, Rational.ONE).toDecimalString())
        assertEquals("0.239006", converter.convert(jPerCal, Rational.ONE).toDecimalString(6))
        assertEquals(r(523, 125), converter.convert(entry("cal►J"), Rational.ONE))

        // 32 °F → 0 °C, 100 °C → 212 °F and -40 both ways.
        assertEquals(r(0), converter.convert(entry("°F►°C"), r(32)))
        assertEquals(r(212), converter.convert(entry("°C►°F"), r(100)))
        assertEquals(r(-40), converter.convert(entry("°F►°C"), r(-40)))
        assertEquals(r(-40), converter.convert(entry("°C►°F"), r(-40)))

        // Integer and E-notation rows render without scientific notation.
        assertEquals("30856775814913.673", converter.convert(entry("pc►km"), Rational.ONE).toDecimalString())
        assertEquals("101325", converter.convert(entry("atm►Pa"), Rational.ONE).toDecimalString())
        assertEquals("0.7456998716", converter.convert(entry("hp►kW"), Rational.ONE).toDecimalString())
        assertEquals("9.80665", converter.convert(entry("kgf·m►J"), Rational.ONE).toDecimalString())
        assertEquals("78125/316160658", converter.convert(entry("m²►acre"), Rational.ONE).toString())

        // Text input: spaces/decimals/fractions parse; garbage and zero denominators return null.
        assertEquals(r(127, 50), converter.convert(inCm, " 1 "))
        assertNull(converter.convert(inCm, "2.5/2"), "fractions must have integer numerator/denominator")
        assertNull(converter.convert(inCm, "not a number"))
        assertNull(converter.convert(inCm, ""))
        assertNull(converter.convert(inCm, "   "))
        assertNull(converter.convert(inCm, "1/0"))
    }

    // ------------------------------------------------------------ factor evaluator

    @Test
    fun `factor evaluator is exact and supports the placeholder`() {
        assertEquals(r(127, 50), FactorEvaluator.evaluate("2.54"))
        assertEquals(r(50, 127), FactorEvaluator.evaluate("1/2.54"))
        assertEquals(q("3.0856775814913673E13"), FactorEvaluator.evaluate("3.0856775814913673E13"))
        assertEquals(q("1/3.0856775814913673E13"), FactorEvaluator.evaluate("1/3.0856775814913673E13"))
        assertEquals(q("0.74569987158227022"), FactorEvaluator.evaluate("0.74569987158227022"))
        assertEquals(r(125, 523), FactorEvaluator.evaluate("125/523"))
        assertEquals(r(9, 5), FactorEvaluator.evaluate("1.8"))
        assertEquals(r(196133, 2), FactorEvaluator.evaluate("196133/2"))
        assertEquals(r(0), FactorEvaluator.evaluate("0"))
        assertEquals(r(-5), FactorEvaluator.evaluate("-5"))
        assertEquals(r(-5), FactorEvaluator.evaluate("- 5"))
        assertEquals(r(5), FactorEvaluator.evaluate("+5"))

        // Arbitrary precision: larger than Long.MAX_VALUE.
        val huge = "12345678901234567890"
        assertEquals(Rational.of(BigInteger(huge), BigInteger.ONE), FactorEvaluator.evaluate(huge))

        // Precedence, associativity, unary signs, parentheses and whitespace.
        assertEquals(r(14), FactorEvaluator.evaluate("2+3*4"))
        assertEquals(r(20), FactorEvaluator.evaluate("(2+3)*4"))
        assertEquals(r(1), FactorEvaluator.evaluate("8/4/2"))
        assertEquals(r(5), FactorEvaluator.evaluate("10-3-2"))
        assertEquals(r(-6), FactorEvaluator.evaluate("-2*3"))
        assertEquals(r(-6), FactorEvaluator.evaluate("2*-3"))
        assertEquals(r(5), FactorEvaluator.evaluate("2--3"))
        assertEquals(r(-5), FactorEvaluator.evaluate("-(2+3)"))
        assertEquals(r(3), FactorEvaluator.evaluate(" - 6 / - 2 "))
        assertEquals(r(1), FactorEvaluator.evaluate("0.5 + .5"))
        assertEquals(r(1, 4), FactorEvaluator.evaluate("2.5E-1"))
        assertEquals(r(1000), FactorEvaluator.evaluate("1e3"))
        assertEquals(r(3), FactorEvaluator.evaluate("3."))
        assertEquals(r(1, 2), FactorEvaluator.evaluate("0.5"))
        assertEquals(r(2), FactorEvaluator.evaluate(" ( 1 + 1 ) "))

        // {term} placeholder: default term is 1, explicit values are substituted exactly.
        assertEquals(r(-155, 9), FactorEvaluator.evaluate("({term}-32)/1.8"))
        assertEquals(r(169, 5), FactorEvaluator.evaluate("{term}*1.8+32"))
        assertEquals(r(0), FactorEvaluator.evaluate("({term}-32)/1.8", r(32)))
        assertEquals(r(340, 9), FactorEvaluator.evaluate("({term}-32)/1.8", r(100)))
        assertEquals(r(212), FactorEvaluator.evaluate("{term}*1.8+32", r(100)))
        assertEquals(r(-40), FactorEvaluator.evaluate("({term}-32)/1.8", r(-40)))
        assertEquals(r(3), FactorEvaluator.evaluate("{term}*2", r(3, 2)))
        assertEquals(r(3, 2), FactorEvaluator.evaluate(" {term} ", r(3, 2)))
        assertEquals(r(1), FactorEvaluator.evaluate("{term}"))
        assertEquals(r(7), FactorEvaluator.evaluate("({term})+(1+2)*2", r(1)))
        assertEquals(r(2), FactorEvaluator.evaluate("{term}*2/2", r(2)))
        assertEquals(r(5), FactorEvaluator.evaluate("({term}+1)*2-3", r(3)))
    }

    @Test
    fun `factor evaluator rejects malformed expressions and division by zero`() {
        val malformed = listOf(
            "", "   ", "2+", "*2", "2 3", "2(3)", "(2+3", "2+3)", "foo",
            "{term", "{term}x", "{x}", "1..2", "1e", "1e+", "2^3", "()",
            "2*/3", "1//2", "/2", "1/", "2+*3", "--", ".", "1 2", "+", "2-",
        )
        for (expr in malformed) {
            val ex = assertThrows(
                IllegalArgumentException::class.java,
                { FactorEvaluator.evaluate(expr) },
                "expected IllegalArgumentException for '$expr'",
            )
            assertTrue(!ex.message.isNullOrBlank(), "exception message must be clear for '$expr'")
        }

        // Division by zero, both literal and computed.
        for (expr in listOf("1/0", "1/(2-2)", "0/0", "1/(3-1-2)", "2/(1.5-1.5)")) {
            val ex = assertThrows(
                IllegalArgumentException::class.java,
                { FactorEvaluator.evaluate(expr) },
                "expected division-by-zero failure for '$expr'",
            )
            assertTrue(
                ex.message.orEmpty().contains("division by zero", ignoreCase = true),
                "message for '$expr' should mention division by zero, was: ${ex.message}",
            )
        }

        // Placeholder has no effect on malformed surrounding expressions.
        assertThrows(
            IllegalArgumentException::class.java,
            { FactorEvaluator.evaluate("({term}-32", r(1)) },
            "unbalanced parenthesis",
        )
        assertThrows(
            IllegalArgumentException::class.java,
            { FactorEvaluator.evaluate("1/0", r(1)) },
            "division by zero with explicit term",
        )
    }

    // ------------------------------------------------------------------ rational

    @Test
    fun `rational normalizes and renders exactly`() {
        // Normalization.
        val half = Rational.of(2, 4)
        assertEquals(BigInteger.ONE, half.numerator)
        assertEquals(BigInteger.TWO, half.denominator)
        assertEquals(r(1, 2), half)
        assertEquals(r(-1, 2), Rational.of(2, -4))
        assertEquals(r(1, 2), Rational.of(-2, -4))
        assertEquals(r(0), Rational.of(0, -9))
        assertEquals(BigInteger.ONE, Rational.of(0, -9).denominator)
        assertEquals(r(127, 50), Rational.of(254, 100))
        assertEquals(r(127, 50), Rational.of(BigInteger.valueOf(254), BigInteger.valueOf(100)))
        assertEquals(r(1, 2), Rational(BigInteger.ONE, BigInteger.TWO))
        assertEquals(r(1, 2).hashCode(), Rational.of(3, 6).hashCode())

        // Canonical invariant is enforced by the constructor and by of().
        assertThrows(IllegalArgumentException::class.java, { Rational(BigInteger.valueOf(2), BigInteger.valueOf(4)) })
        assertThrows(IllegalArgumentException::class.java, { Rational(BigInteger.ONE, BigInteger.valueOf(-2)) })
        assertThrows(IllegalArgumentException::class.java, { Rational(BigInteger.ONE, BigInteger.ZERO) })
        assertThrows(IllegalArgumentException::class.java, { Rational.of(1, 0) })
        assertThrows(IllegalArgumentException::class.java, { Rational.of(1L, 0L) })

        // toString: integer when denominator == 1, otherwise "n/d".
        assertEquals("0", r(0).toString())
        assertEquals("0", r(0, 7).toString())
        assertEquals("2", r(2).toString())
        assertEquals("-7", r(-7).toString())
        assertEquals("-1/2", r(-1, 2).toString())
        assertEquals("127/50", r(127, 50).toString())
        assertEquals("30856780000000", r(30856780000000).toString())

        // Arithmetic keeps results canonical.
        assertEquals(r(5, 6), r(1, 2) + r(1, 3))
        assertEquals(r(1, 6), r(1, 2) - r(1, 3))
        assertEquals(r(1, 2), r(2, 3) * r(3, 4))
        assertEquals(r(2, 3), r(1, 2) / r(3, 4))
        assertEquals(r(-1, 2), -r(1, 2))
        assertEquals(Rational.ZERO, r(1, 2) - r(1, 2))
        assertEquals(Rational.ONE, r(7, 7))
        assertEquals(Rational.ZERO, Rational.ZERO * r(5, 7))
        assertEquals(r(3, 2), r(1, 2) * r(3))
        assertEquals(r(7, 2), r(3) + r(1, 2))
        assertEquals(r(5, 2), r(3) - r(1, 2))
        assertThrows(IllegalArgumentException::class.java, { Rational.ONE / Rational.ZERO })
        assertThrows(IllegalArgumentException::class.java, { Rational.ONE / r(0, 5) })
    }

    @Test
    fun `rational parse accepts integers fractions decimals and scientific notation`() {
        assertEquals(r(3), Rational.parse("3"))
        assertEquals(r(-7), Rational.parse("-7"))
        assertEquals(r(3), Rational.parse("+3"))
        assertEquals(r(0), Rational.parse("0"))
        assertEquals(r(1, 2), Rational.parse("1/2"))
        assertEquals(r(-1, 2), Rational.parse("-2/4"))
        assertEquals(r(1, 2), Rational.parse(" 3 / 6 "))
        assertEquals(r(-1, 2), Rational.parse("1/-2"))
        assertEquals(r(0), Rational.parse("-0/5"))
        assertEquals(r(127, 50), Rational.parse("2.54"))
        assertEquals(r(1, 2), Rational.parse("0.5"))
        assertEquals(r(1, 2), Rational.parse(".5"))
        assertEquals(r(5), Rational.parse("5."))
        assertEquals(r(-5, 2), Rational.parse("-2.5"))
        assertEquals(r(5, 2), Rational.parse("+2.5"))
        assertEquals(r(0), Rational.parse("-0.0"))
        assertEquals(r(1000), Rational.parse("1e3"))
        assertEquals(r(1000), Rational.parse("1E+3"))
        assertEquals(r(3, 2000), Rational.parse("1.5E-3"))
        assertEquals(r(30856780000000), Rational.parse("3.085678E13"))
        assertEquals(r(1, 1000000000000), Rational.parse("1e-12"))

        val invalid = listOf(
            "", "   ", "abc", "1/", "/2", "1/0", "1/2/3", "1.5/2", "1,5",
            "1e", "1e+", "2 3", "NaN", "Infinity", ".", "1/ 0", "1_000", "0x10",
        )
        for (bad in invalid) {
            assertNull(Rational.parse(bad), "parse('$bad') should be null")
        }
    }

    @Test
    fun `rational toDecimalString rounds half up trims zeros and avoids scientific notation`() {
        assertEquals("0.5", r(1, 2).toDecimalString())
        assertEquals("0.3333333333", r(1, 3).toDecimalString())
        assertEquals("0.6666666667", r(2, 3).toDecimalString())
        assertEquals("0.3333", r(1, 3).toDecimalString(4))
        assertEquals("0.6667", r(2, 3).toDecimalString(4))
        assertEquals("-0.6667", r(-2, 3).toDecimalString(4))
        assertEquals("-0.3333", r(-1, 3).toDecimalString(4))
        assertEquals("0.33333333333333333333", r(1, 3).toDecimalString(20))

        // HALF_UP (ties away from zero), including negatives and maxDecimals = 0.
        assertEquals("1", r(1, 2).toDecimalString(0))
        assertEquals("101", r(201, 2).toDecimalString(0))
        assertEquals("0.3", r(1, 4).toDecimalString(1))
        assertEquals("0.13", r(1, 8).toDecimalString(2))
        assertEquals("-0.13", r(-1, 8).toDecimalString(2))
        assertEquals("0.02", r(15, 1000).toDecimalString(2))
        assertEquals("-0.02", r(-15, 1000).toDecimalString(2))
        assertEquals("0", r(1, 1000).toDecimalString(2))
        assertEquals("0.001", r(1, 1000).toDecimalString(4))

        // Exact integers drop the decimal point; no scientific notation ever appears.
        assertEquals("0", Rational.ZERO.toDecimalString())
        assertEquals("3", r(3).toDecimalString())
        assertEquals("2.5", r(5, 2).toDecimalString())
        assertEquals("2.54", r(127, 50).toDecimalString())
        assertEquals("30856780000000", r(30856780000000).toDecimalString())
        assertEquals("10", r(10).toDecimalString(0))
        assertEquals("2000000", r(2000000).toDecimalString(0))
        assertEquals("0.000000000001", r(1, 1000000000000).toDecimalString(15))
        assertFalse(r(1, 1000000000000).toDecimalString(15).contains("E"))

        // Values used by the temperature rows.
        assertEquals("-17.2222222222", r(-155, 9).toDecimalString())
        assertEquals("-17.7777777778", r(-160, 9).toDecimalString())
        assertEquals("37.7777777778", r(340, 9).toDecimalString())
        assertEquals("33.8", r(169, 5).toDecimalString())
        assertEquals("89.6", r(448, 5).toDecimalString())
        assertEquals("-40", r(-40).toDecimalString())

        assertThrows(IllegalArgumentException::class.java, { r(1, 2).toDecimalString(-1) })
    }

    // ------------------------------------------------------- categories & search

    @Test
    fun `categories are ordered and include Other`() {
        assertEquals(
            listOf(
                "English Metric conversion",
                "Speed and length conversion",
                "Pressure conversion",
                "Power and energy conversion",
                "Temperature conversion",
                "Other",
            ),
            converter.categories(),
        )
        assertEquals(6, converter.categories().distinct().size)
        assertEquals("Other", converter.categories().last())
        assertEquals(converter.categories().toSet(), entries.map { it.displayCategory }.toSet())

        val counts = entries.groupingBy { it.displayCategory }.eachCount()
        assertEquals(20, counts["English Metric conversion"])
        assertEquals(2, counts["Speed and length conversion"])
        assertEquals(4, counts["Pressure conversion"])
        assertEquals(4, counts["Power and energy conversion"])
        assertEquals(2, counts["Temperature conversion"])
        assertEquals(8, counts["Other"])

        // Custom catalogs: first-appearance order for named categories, "Other" always last
        // (present or not).
        val custom = UnitConverter(
            listOf(
                MetricConversionEntry(order = "01", symbol = "a►b", factor = "2", category = "Beta"),
                MetricConversionEntry(order = "02", symbol = "b►a", factor = "1/2", category = "Alpha"),
                MetricConversionEntry(order = "03", symbol = "c►d", factor = "3", category = "Beta"),
            ),
        )
        assertEquals(listOf("Beta", "Alpha", "Other"), custom.categories())
        assertEquals(listOf("a►b", "c►d"), custom.search(category = "Beta").map { it.symbol })
        assertTrue(custom.search(category = "Other").isEmpty())

        val otherFirst = UnitConverter(
            listOf(
                MetricConversionEntry(order = "01", symbol = "x►y", factor = "1", category = "Other"),
                MetricConversionEntry(order = "02", symbol = "y►x", factor = "1", category = "Zeta"),
            ),
        )
        assertEquals(listOf("Zeta", "Other"), otherFirst.categories())
    }

    @Test
    fun `search filters by query and category case-insensitively in stable order`() {
        // Empty / blank query and absent / blank / "All" category return everything.
        assertEquals(entries, converter.search())
        assertEquals(entries, converter.search(""))
        assertEquals(entries, converter.search("   "))
        assertEquals(entries, converter.search(category = null))
        assertEquals(entries, converter.search(category = ""))
        assertEquals(entries, converter.search(category = "   "))
        assertEquals(entries, converter.search(category = "All"))
        assertEquals(entries, converter.search(category = "all"))
        assertEquals(entries, converter.search("", "All"))

        // Exact displayCategory filter, stable order.
        val temperature = converter.search(category = "Temperature conversion")
        assertEquals(listOf("°F►°C", "°C►°F"), temperature.map { it.symbol })
        assertTrue(temperature.all { it.displayCategory == "Temperature conversion" })
        val pressure = converter.search("", "Pressure conversion")
        assertEquals(4, pressure.size)
        assertEquals(listOf("25", "26", "27", "28"), pressure.map { it.order })
        assertTrue(pressure.all { it.displayCategory == "Pressure conversion" })

        // The 8 miscellaneous rows are selectable and searchable under "Other".
        val other = converter.search(category = "Other")
        assertEquals(8, other.size)
        assertEquals(listOf("17", "18", "31", "32", "33", "34", "35", "36"), other.map { it.order })
        assertEquals(other.map { it.order }, converter.search("other").map { it.order })

        // Unknown category -> empty; combined query + unknown category -> empty.
        assertTrue(converter.search(category = "No such category").isEmpty())
        assertTrue(converter.search("gallon", "Temperature conversion").isEmpty())
        assertTrue(converter.search("psi", "Pressure conversion").isEmpty())

        // "gallon": case-insensitive substring over symbol/desc/category/order/code matches
        // FOUR rows, not two: the two "gallon ..." rows plus the reverse rows whose desc
        // says "US gallons"/"UK gallons" (substring "gallon" is inside "gallons").
        // Substring matching includes the reverse rows' descriptions as well.
        val gallon = converter.search("gallon")
        assertEquals(listOf("13", "14", "15", "16"), gallon.map { it.order })
        assertEquals(
            listOf("gal(US)►L", "L►gal(US)", "gal(UK)►L", "L►gal(UK)"),
            gallon.map { it.symbol },
        )
        assertEquals(gallon, converter.search("GALLON"))
        assertEquals(gallon, converter.search("  gallon  "))
        assertEquals(gallon, converter.search("gallon", "English Metric conversion"))
        assertTrue(gallon.all { it.displayCategory == "English Metric conversion" })

        // "km/h" matches both speed rows through their symbols, in catalog order.
        val kmh = converter.search("km/h")
        assertEquals(listOf("19", "20"), kmh.map { it.order })
        assertEquals(listOf("km/h►m/s", "m/s►km/h"), kmh.map { it.symbol })
        assertEquals(kmh, converter.search("KM/H"))
        assertEquals(kmh, converter.search(" km/h "))

        // Combined query + category.
        val pressurePa = converter.search("Pa", "Pressure conversion")
        assertEquals(listOf("25", "26", "27", "28"), pressurePa.map { it.order })
        assertEquals(converter.search("pa", "Pressure conversion"), pressurePa)

        // "psi" appears in both forward and reverse descriptions in the Other bucket.
        assertEquals(listOf("35", "36"), converter.search("psi").map { it.order })

        // Search over order and code fields.
        assertEquals(listOf("01"), converter.search("01").map { it.order })
        assertEquals(listOf("37"), converter.search("37").map { it.order })
        assertEquals(listOf("37"), converter.search("F_to_C").map { it.order })
        assertEquals(listOf("38"), converter.search("C_to_F").map { it.order })
        assertEquals(listOf("38"), converter.search("c_to_f").map { it.order })

        // Stable order for a multi-hit query.
        assertEquals(listOf("13", "14", "15", "16"), converter.search("gal").map { it.order })
    }

    // -------------------------------------------------------------------- loading

    @Test
    fun `loadDefault matches load of resource text and load ignores unknown keys`() {
        val text = resourceText("metric_conversion.json")
        val loaded = UnitConverter.load(text)
        assertEquals(entries, loaded.all())
        assertEquals(entries.map { it.symbol }, loaded.all().map { it.symbol })
        assertEquals(converter.categories(), loaded.categories())
        assertEquals(converter.search("gallon"), loaded.search("gallon"))
        // loadDefault is repeatable.
        assertEquals(entries, UnitConverter.loadDefault().all())

        // Unknown keys are ignored at root and entry level; omitted optional fields default.
        val customJson = """
            {
              "meta": {"generator": "unit-test", "version": 1},
              "data": [
                {
                  "order": "01", "symbol": "a►b", "desc": "a to b", "factor": "2",
                  "category": "Custom", "code": "A_B", "unknownField": [1, 2, 3]
                },
                {"symbol": "b►a", "factor": "1/2", "anotherUnknown": true}
              ]
            }
        """.trimIndent()
        val custom = UnitConverter.load(customJson)
        assertEquals(2, custom.all().size)

        val first = custom.all()[0]
        assertEquals("01", first.order)
        assertEquals("a", first.fromSymbol)
        assertEquals("b", first.toSymbol)
        assertEquals("a to b", first.desc)
        assertEquals("Custom", first.displayCategory)
        assertEquals("A_B", first.code)
        assertEquals("2", first.factor)
        assertFalse(first.isFormula)
        assertTrue(first.factor == "2")
        assertEquals(r(2), custom.convert(first, Rational.ONE))

        val second = custom.all()[1]
        assertEquals("", second.order)
        assertEquals("", second.desc)
        assertEquals("", second.category)
        assertEquals("Other", second.displayCategory)
        assertEquals("", second.code)
        assertEquals("b", second.fromSymbol)
        assertEquals("a", second.toSymbol)
        assertFalse(second.isFormula)
        assertEquals(r(1, 2), custom.convert(second, Rational.ONE))

        assertEquals(listOf("Custom", "Other"), custom.categories())
        assertEquals(listOf("a►b"), custom.search("custom").map { it.symbol })
        assertEquals(listOf("b►a"), custom.search(category = "Other").map { it.symbol })

        // A formula row loaded from custom JSON still evaluates with {term}.
        val customFormula = UnitConverter.load(
            """{"data":[{"order":"01","symbol":"k►c","desc":"kelvin to celsius","factor":"{term}-273.15","category":"Temperature conversion"}]}""",
        )
        val formulaEntry = customFormula.all().single()
        assertTrue(formulaEntry.isFormula)
        assertEquals(r(-17315, 100), customFormula.convert(formulaEntry, r(100)))
        assertEquals(r(-27315, 100), customFormula.convert(formulaEntry, Rational.ZERO))
        assertEquals(r(-17315, 100), customFormula.convert(formulaEntry, "100"))
    }

    @Test
    fun `load rejects malformed JSON and missing data`() {
        val badInputs = listOf(
            "",
            "   ",
            "not json",
            "{",
            """{"data": [}""",
            """{"entries": []}""",
            """{"data": "not-an-array"}""",
            """{"data": null}""",
            """{"data": [42]}""",
            """{"data": [{"order": "01", "symbol": "a►b", "factor": 2}]}""",
            """{"data": [{"order": 1, "symbol": "a►b", "factor": "2"}]}""",
            """{"data": [{"order": "01", "symbol": "a►b", "factor": "2"}]} trailing""",
        )
        for (bad in badInputs) {
            assertThrows(
                IllegalArgumentException::class.java,
                { UnitConverter.load(bad) },
                "load should reject: $bad",
            )
        }
    }

    // -------------------------------------------------------------- pretty helper

    @Test
    fun `pretty packages exact fraction and decimal output`() {
        val inCm = entry("in►cm")
        val result: UnitConversionResult = converter.pretty(inCm, Rational.ONE)
        assertEquals(inCm, result.entry)
        assertEquals(Rational.ONE, result.input)
        assertEquals(r(127, 50), result.output)
        assertEquals("127/50", result.output.toString())
        assertEquals("2.54", result.outputDecimal)
        assertEquals("127/50", result.outputFraction)
        assertEquals("1", result.inputFraction)
        assertEquals("1", result.inputDecimal)

        // Rounding precision is configurable.
        val cal = converter.pretty(entry("J►cal"), r(1), maxDecimals = 2)
        assertEquals(r(125, 523), cal.output)
        assertEquals("0.24", cal.outputDecimal)
        assertEquals("125/523", cal.outputFraction)

        // Temperature formula result.
        val f2c = converter.pretty(entry("°F►°C"), r(100))
        assertEquals(r(340, 9), f2c.output)
        assertEquals("340/9", f2c.outputFraction)
        assertEquals("37.7777777778", f2c.outputDecimal)
        assertEquals("100", f2c.inputFraction)

        // Negative result and integer result.
        val minus40 = converter.pretty(entry("°F►°C"), r(-40))
        assertEquals(r(-40), minus40.output)
        assertEquals("-40", minus40.outputDecimal)
        assertEquals("-40", minus40.outputFraction)
        val pa = converter.pretty(entry("atm►Pa"), Rational.ONE)
        assertEquals("101325", pa.outputDecimal)
        assertEquals("101325", pa.outputFraction)

        // Text-input overload mirrors the Rational overload; invalid text returns null.
        assertEquals(converter.pretty(inCm, Rational.ONE), converter.pretty(inCm, "1"))
        assertEquals(r(127, 50), converter.pretty(inCm, " 1 ")?.output)
        assertNull(converter.pretty(inCm, "abc"))
        assertNull(converter.pretty(inCm, ""))
        assertNull(converter.pretty(inCm, "1/0"))
    }

    private companion object {
        fun r(n: Long, d: Long = 1): Rational = Rational.of(n, d)
        fun q(value: String): Rational = FactorEvaluator.evaluate(value)

        /**
         * Exact expected outputs for `convert(entry, Rational.ONE)` on the 38
         * non-temperature rows. Canonical numerator/denominator pairs.
         */
        val EXPECTED_LINEAR: Map<String, Rational> = mapOf(
            "in►cm" to r(127, 50),
            "cm►in" to r(50, 127),
            "ft►m" to r(381, 1250),
            "m►ft" to r(1250, 381),
            "yd►m" to r(1143, 1250),
            "m►yd" to r(1250, 1143),
            "mile►km" to r(25146, 15625),
            "km►mile" to r(15625, 25146),
            "n mile►m" to r(1852),
            "m►n mile" to r(1, 1852),
            "acre►m²" to q("4046.8564224"),
            "m²►acre" to q("1/4046.8564224"),
            "gal(US)►L" to q("3.785411784"),
            "L►gal(US)" to q("1/3.785411784"),
            "gal(UK)►L" to r(454609, 100000),
            "L►gal(UK)" to r(100000, 454609),
            "pc►km" to q("3.0856775814913673E13"),
            "km►pc" to q("1/3.0856775814913673E13"),
            "km/h►m/s" to r(5, 18),
            "m/s►km/h" to r(18, 5),
            "oz►g" to q("28.349523125"),
            "g►oz" to q("1/28.349523125"),
            "lb►kg" to q("0.45359237"),
            "kg►lb" to q("1/0.45359237"),
            "atm►Pa" to r(101325),
            "Pa►atm" to r(1, 101325),
            "mmHg►Pa" to q("133.3224"),
            "Pa►mmHg" to q("1/133.3224"),
            "hp►kW" to q("0.74569987158227022"),
            "kW►hp" to q("1/0.74569987158227022"),
            "kgf/cm²►Pa" to r(196133, 2),
            "Pa►kgf/cm²" to r(2, 196133),
            "kgf·m►J" to r(196133, 20000),
            "J►kgf·m" to r(20000, 196133),
            "lbf/in²►kPa" to r(6894757, 1000000),
            "kPa►lbf/in²" to r(1000000, 6894757),
            "J►cal" to r(125, 523),
            "cal►J" to r(523, 125),
        )

        /** Terms evaluated for the two temperature rows (metric_expected.txt lines 37-38). */
        val TEMP_TERMS: List<Rational> = listOf(r(1), r(0), r(32), r(100), r(-40))

        /** °F►°C = ({term}-32)/1.8 at [TEMP_TERMS]. */
        val EXPECTED_F_TO_C: List<Rational> = listOf(
            r(-155, 9), r(-160, 9), r(0), r(340, 9), r(-40),
        )

        /** °C►°F = {term}*1.8+32 at [TEMP_TERMS]. */
        val EXPECTED_C_TO_F: List<Rational> = listOf(
            r(169, 5), r(32), r(448, 5), r(212), r(-40),
        )
    }
}
