package calcwin.tests

import calcwin.data.FactorEvaluator
import calcwin.data.MetricConversionEntry
import calcwin.data.Rational
import calcwin.data.UnitConversionResult
import calcwin.data.UnitConverter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigInteger

/**
 * Characterization tests for the conversion catalog and exact rational engine.
 *
 * Expected values use standard SI/NIST conversion factors: the exact rational
 * factor for all 38 linear rows and the temperature formulas evaluated at
 * terms 1, 0, 32, 100 and -40.
 */
class UnitConverterTest {
    private val converter: UnitConverter = UnitConverter.loadDefault()
    private val entries: List<MetricConversionEntry> = converter.all()
    private val byId: Map<String, MetricConversionEntry> = entries.associateBy { it.id }

    private fun entry(id: String): MetricConversionEntry =
        byId[id] ?: error("No metric conversion entry with id '$id'")

    private fun resourceText(name: String): String =
        requireNotNull(UnitConverter::class.java.getResourceAsStream("/$name")) { "missing classpath resource /$name" }
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
            .removePrefix("\uFEFF")

    // ------------------------------------------------------------------ catalog

    @Test
    fun `loads all 40 entries with unique ids and parseable factors`() {
        assertEquals(40, entries.size)
        assertEquals(entries.size, entries.map { it.id }.toSet().size, "ids must be unique")
        assertEquals(
            setOf("Length", "Area", "Volume", "Mass", "Speed", "Pressure", "Energy", "Temperature"),
            entries.map { it.group }.toSet(),
        )

        for (e in entries) {
            assertTrue(Regex("[a-z][a-z0-9_]*").matches(e.id), "invalid id: ${e.id}")
            assertTrue(e.label.isNotBlank(), "blank label for ${e.id}")
            assertTrue(e.group.isNotBlank(), "blank group for ${e.id}")
            assertTrue(e.fromUnit.isNotBlank(), "blank from-unit for ${e.id}")
            assertTrue(e.toUnit.isNotBlank(), "blank to-unit for ${e.id}")
            assertEquals(e.fromUnit, e.fromUnit.trim())
            assertEquals(e.toUnit, e.toUnit.trim())
            assertTrue(e.factorExpr.isNotBlank(), "blank factor for ${e.id}")
            // Every factor expression must parse exactly when value is bound to 1.
            assertNotNull(FactorEvaluator.evaluate(e.factorExpr, Rational.ONE), "factor for ${e.id}")
            assertNotNull(converter.factor(e), "converter.factorExpr for ${e.id}")
        }

        val formulas = entries.filter { it.isFormula }
        assertEquals(2, formulas.size, "exactly two formula rows expected")
        assertEquals(listOf("f_to_c", "c_to_f"), formulas.map { it.id })
        assertEquals(listOf("Temperature", "Temperature"), formulas.map { it.group })
        assertTrue(entries.filter { it.group == "Temperature" }.all { it.isFormula })
        assertTrue(entries.filter { !it.isFormula }.all { !it.factorExpr.contains("{value}") })
    }

    // ------------------------------------------------------- exact linear factors

    @Test
    fun `all 38 linear entries convert exactly to the expected rationals`() {
        val linear = entries.filter { !it.isFormula }
        assertEquals(38, linear.size)
        assertEquals(38, EXPECTED_LINEAR.size)
        assertEquals(EXPECTED_LINEAR.keys, linear.map { it.id }.toSet())

        val five = r(5)
        for (e in linear) {
            val expected = EXPECTED_LINEAR.getValue(e.id)

            // The expected table itself must be canonical (guards typos in this test).
            assertEquals(BigInteger.ONE, expected.numerator.gcd(expected.denominator), "expected ${e.id}")
            assertTrue(expected.denominator > BigInteger.ZERO, "expected denominator ${e.id}")

            assertEquals(expected, converter.factor(e), "factor(${e.id})")
            assertEquals(expected, converter.convert(e, Rational.ONE), "1 ${e.id}")
            assertEquals(expected * five, converter.convert(e, five), "5 ${e.id}")
            assertEquals(expected * five, converter.convert(e, 5), "5 (Int overload) ${e.id}")
            assertEquals(expected * five, converter.convert(e, 5L), "5 (Long overload) ${e.id}")
            assertEquals(expected, converter.convert(e, "1"), "text 1 ${e.id}")
            assertEquals(expected * five, converter.convert(e, "5"), "text 5 ${e.id}")
            assertEquals(expected * five, converter.convert(e, "10/2"), "text 10/2 ${e.id}")
        }

        // Linear rows come in reciprocal forward/reverse pairs (19 pairs); converting
        // forward and then backward must return the exact original rational.
        for (i in linear.indices step 2) {
            val forward = linear[i]
            val reverse = linear[i + 1]
            assertEquals(
                Rational.ONE,
                EXPECTED_LINEAR.getValue(forward.id) * EXPECTED_LINEAR.getValue(reverse.id),
                "expected reciprocal pair ${forward.id} / ${reverse.id}",
            )
            val value = r(37, 4)
            val roundTrip = converter.convert(reverse, converter.convert(forward, value))
            assertEquals(value, roundTrip, "round-trip ${forward.id} then ${reverse.id}")
        }
    }

    // -------------------------------------------------------- temperature formulas

    @Test
    fun `temperature formulas evaluate exactly at key terms and round-trip`() {
        val fToC = entry("f_to_c")
        val cToF = entry("c_to_f")
        assertTrue(fToC.isFormula)
        assertTrue(cToF.isFormula)
        assertEquals("({value}-32)/1.8", fToC.factorExpr)
        assertEquals("{value}*1.8+32", cToF.factorExpr)
        assertEquals("°F", fToC.fromUnit)
        assertEquals("°C", fToC.toUnit)
        assertEquals("°C", cToF.fromUnit)
        assertEquals("°F", cToF.toUnit)

        assertEquals(listOf(r(1), r(0), r(32), r(100), r(-40)), TEMP_TERMS)

        for (i in TEMP_TERMS.indices) {
            val term = TEMP_TERMS[i]
            assertEquals(EXPECTED_F_TO_C[i], converter.convert(fToC, term), "°F→°C at $term")
            assertEquals(EXPECTED_C_TO_F[i], converter.convert(cToF, term), "°C→°F at $term")
            assertEquals(EXPECTED_F_TO_C[i], converter.convert(fToC, term.toString()), "°F→°C text $term")
            assertEquals(EXPECTED_C_TO_F[i], converter.convert(cToF, term.toString()), "°C→°F text $term")
        }

        // factor(entry) evaluates the formula with value = 1.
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
        val inCm = entry("in_to_cm")
        assertEquals(r(127, 50), converter.convert(inCm, Rational.ONE))
        assertEquals("127/50", converter.convert(inCm, Rational.ONE).toString())
        assertEquals("2.54", converter.convert(inCm, Rational.ONE).toDecimalString())
        assertEquals(r(127, 50), converter.convert(inCm, "1"))
        assertEquals(r(16129, 2500), converter.convert(inCm, "2.54"))
        assertEquals("16129/2500", converter.convert(inCm, "2.54")!!.toString())
        assertEquals("6.4516", converter.convert(inCm, "2.54")!!.toDecimalString())

        // 1 km/h → m/s
        val kmh = entry("kmh_to_ms")
        assertEquals(r(5, 18), converter.convert(kmh, Rational.ONE))
        assertEquals("0.2777777778", converter.convert(kmh, Rational.ONE).toDecimalString())
        assertEquals(r(5, 18), converter.convert(kmh, "1"))
        assertEquals(r(5, 18), converter.convert(kmh, "1/1"))

        // 1 kgf/cm² → Pa
        val kgfPerCm2 = entry("kgf_cm2_to_pa")
        assertEquals(r(196133, 2), converter.convert(kgfPerCm2, Rational.ONE))
        assertEquals("98066.5", converter.convert(kgfPerCm2, Rational.ONE).toDecimalString())

        // 1 J → cal
        val jPerCal = entry("j_to_cal")
        assertEquals(r(125, 523), converter.convert(jPerCal, Rational.ONE))
        assertEquals("0.2390057361", converter.convert(jPerCal, Rational.ONE).toDecimalString())
        assertEquals("0.239006", converter.convert(jPerCal, Rational.ONE).toDecimalString(6))
        assertEquals(r(523, 125), converter.convert(entry("cal_to_j"), Rational.ONE))

        // 32 °F → 0 °C, 100 °C → 212 °F and -40 both ways.
        assertEquals(r(0), converter.convert(entry("f_to_c"), r(32)))
        assertEquals(r(212), converter.convert(entry("c_to_f"), r(100)))
        assertEquals(r(-40), converter.convert(entry("f_to_c"), r(-40)))
        assertEquals(r(-40), converter.convert(entry("c_to_f"), r(-40)))

        // Integer and E-notation rows render without scientific notation.
        assertEquals("30856775814913.673", converter.convert(entry("pc_to_km"), Rational.ONE).toDecimalString())
        assertEquals("101325", converter.convert(entry("atm_to_pa"), Rational.ONE).toDecimalString())
        assertEquals("0.7456998716", converter.convert(entry("hp_to_kw"), Rational.ONE).toDecimalString())
        assertEquals("9.80665", converter.convert(entry("kgf_m_to_j"), Rational.ONE).toDecimalString())
        assertEquals("78125/316160658", converter.convert(entry("m2_to_acre"), Rational.ONE).toString())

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

        // {value} placeholder: the default value is 1 and explicit values substitute exactly.
        assertEquals(r(-155, 9), FactorEvaluator.evaluate("({value}-32)/1.8"))
        assertEquals(r(169, 5), FactorEvaluator.evaluate("{value}*1.8+32"))
        assertEquals(r(0), FactorEvaluator.evaluate("({value}-32)/1.8", r(32)))
        assertEquals(r(340, 9), FactorEvaluator.evaluate("({value}-32)/1.8", r(100)))
        assertEquals(r(212), FactorEvaluator.evaluate("{value}*1.8+32", r(100)))
        assertEquals(r(-40), FactorEvaluator.evaluate("({value}-32)/1.8", r(-40)))
        assertEquals(r(3), FactorEvaluator.evaluate("{value}*2", r(3, 2)))
        assertEquals(r(3, 2), FactorEvaluator.evaluate(" {value} ", r(3, 2)))
        assertEquals(r(1), FactorEvaluator.evaluate("{value}"))
        assertEquals(r(7), FactorEvaluator.evaluate("({value})+(1+2)*2", r(1)))
        assertEquals(r(2), FactorEvaluator.evaluate("{value}*2/2", r(2)))
        assertEquals(r(5), FactorEvaluator.evaluate("({value}+1)*2-3", r(3)))
    }

    @Test
    fun `factor evaluator rejects malformed expressions and division by zero`() {
        val malformed = listOf(
            "", "   ", "2+", "*2", "2 3", "2(3)", "(2+3", "2+3)", "foo",
            "{term", "{value}x", "{x}", "1..2", "1e", "1e+", "2^3", "()",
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
            { FactorEvaluator.evaluate("({value}-32", r(1)) },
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
    fun `groups follow first appearance and use standard categories`() {
        assertEquals(
            listOf(
                "Length",
                "Area",
                "Volume",
                "Speed",
                "Mass",
                "Pressure",
                "Energy",
                "Temperature",
            ),
            converter.categories(),
        )
        assertEquals(converter.categories().size, converter.categories().distinct().size)
        assertEquals(converter.categories().toSet(), entries.map { it.group }.toSet())

        val counts = entries.groupingBy { it.group }.eachCount()
        assertEquals(12, counts["Length"])
        assertEquals(2, counts["Area"])
        assertEquals(4, counts["Volume"])
        assertEquals(2, counts["Speed"])
        assertEquals(4, counts["Mass"])
        assertEquals(8, counts["Pressure"])
        assertEquals(6, counts["Energy"])
        assertEquals(2, counts["Temperature"])

        // Custom catalogs preserve their own first-appearance group order.
        val custom = UnitConverter(
            listOf(
                MetricConversionEntry("a_to_b", "Beta", "a", "b", "a to b", "2"),
                MetricConversionEntry("b_to_a", "Alpha", "b", "a", "b to a", "1/2"),
                MetricConversionEntry("c_to_d", "Beta", "c", "d", "c to d", "3"),
            ),
        )
        assertEquals(listOf("Beta", "Alpha"), custom.categories())
        assertEquals(listOf("a_to_b", "c_to_d"), custom.search(group = "Beta").map { it.id })
    }

    @Test
    fun `search filters by query and group case-insensitively in stable order`() {
        // Empty / blank query and absent / blank / "All" group return everything.
        assertEquals(entries, converter.search())
        assertEquals(entries, converter.search(""))
        assertEquals(entries, converter.search("   "))
        assertEquals(entries, converter.search(group = null))
        assertEquals(entries, converter.search(group = ""))
        assertEquals(entries, converter.search(group = "   "))
        assertEquals(entries, converter.search(group = "All"))
        assertEquals(entries, converter.search(group = "all"))
        assertEquals(entries, converter.search("", "All"))

        // Exact group filter, stable order.
        val temperature = converter.search(group = "Temperature")
        assertEquals(listOf("f_to_c", "c_to_f"), temperature.map { it.id })
        assertTrue(temperature.all { it.group == "Temperature" })
        val pressure = converter.search("", "Pressure")
        assertEquals(8, pressure.size)
        assertEquals(
            listOf("atm_to_pa", "pa_to_atm", "mmhg_to_pa", "pa_to_mmhg", "kgf_cm2_to_pa", "pa_to_kgf_cm2", "psi_to_kpa", "kpa_to_psi"),
            pressure.map { it.id },
        )
        assertTrue(pressure.all { it.group == "Pressure" })

        // Unknown group -> empty; combined query + unknown group -> empty.
        assertTrue(converter.search(group = "No such category").isEmpty())
        assertTrue(converter.search("gallon", "Temperature").isEmpty())
        assertEquals(listOf("psi_to_kpa", "kpa_to_psi"), converter.search("psi", "Pressure").map { it.id })

        // "gallon" matches both forward and reverse labels.
        val gallon = converter.search("gallon")
        assertEquals(
            listOf("us_gal_to_l", "l_to_us_gal", "uk_gal_to_l", "l_to_uk_gal"),
            gallon.map { it.id },
        )
        assertEquals(gallon, converter.search("GALLON"))
        assertEquals(gallon, converter.search("  gallon  "))
        assertEquals(gallon, converter.search("gallon", "Volume"))
        assertTrue(gallon.all { it.group == "Volume" })

        // "km/h" matches both speed rows through their units.
        val kmh = converter.search("km/h")
        assertEquals(listOf("kmh_to_ms", "ms_to_kmh"), kmh.map { it.id })
        assertEquals(kmh, converter.search("KM/H"))
        assertEquals(kmh, converter.search(" km/h "))

        // Combined query + group.
        val pressurePa = converter.search("Pa", "Pressure")
        assertEquals(pressure, pressurePa)
        assertEquals(converter.search("pa", "Pressure"), pressurePa)

        // IDs, labels, units and groups are all searchable.
        assertEquals(listOf("f_to_c"), converter.search("F_TO_C").map { it.id })
        assertEquals(listOf("f_to_c", "c_to_f"), converter.search("°c").map { it.id })
        assertEquals(listOf("f_to_c", "c_to_f"), converter.search("temperature").map { it.id })
        assertEquals(listOf("us_gal_to_l", "l_to_us_gal", "uk_gal_to_l", "l_to_uk_gal"), converter.search("gal").map { it.id })
    }

    // -------------------------------------------------------------------- loading

    @Test
    fun `loadDefault matches resource text and requires the clean schema`() {
        val text = resourceText("metric_conversion.json")
        val loaded = UnitConverter.load(text)
        assertEquals(entries, loaded.all())
        assertEquals(entries.map { it.id }, loaded.all().map { it.id })
        assertEquals(converter.categories(), loaded.categories())
        assertEquals(converter.search("gallon"), loaded.search("gallon"))
        // loadDefault is repeatable.
        assertEquals(entries, UnitConverter.loadDefault().all())

        // Unknown keys are ignored, while every schema field is required.
        val customJson = """
            {
              "meta": {"generator": "unit-test", "version": 1},
              "data": [
                {
                  "id": "a_to_b", "group": "Custom", "fromUnit": "a", "toUnit": "b",
                  "label": "a to b", "factorExpr": "2", "unknownField": [1, 2, 3]
                },
                {
                  "id": "b_to_a", "group": "Custom", "fromUnit": "b", "toUnit": "a",
                  "label": "b to a", "factorExpr": "1/2", "anotherUnknown": true
                }
              ]
            }
        """.trimIndent()
        val custom = UnitConverter.load(customJson)
        assertEquals(2, custom.all().size)

        val first = custom.all()[0]
        assertEquals("a_to_b", first.id)
        assertEquals("a", first.fromUnit)
        assertEquals("b", first.toUnit)
        assertEquals("a to b", first.label)
        assertEquals("Custom", first.group)
        assertEquals("2", first.factorExpr)
        assertFalse(first.isFormula)
        assertTrue(first.factorExpr == "2")
        assertEquals(r(2), custom.convert(first, Rational.ONE))

        val second = custom.all()[1]
        assertEquals("b_to_a", second.id)
        assertEquals("b to a", second.label)
        assertEquals("Custom", second.group)
        assertEquals("b", second.fromUnit)
        assertEquals("a", second.toUnit)
        assertFalse(second.isFormula)
        assertEquals(r(1, 2), custom.convert(second, Rational.ONE))

        assertEquals(listOf("Custom"), custom.categories())
        assertEquals(listOf("a_to_b", "b_to_a"), custom.search("custom").map { it.id })

        // A formula row loaded from custom JSON still evaluates with {value}.
        val customFormula = UnitConverter.load(
            """{"data":[{"id":"kelvin_to_celsius","group":"Temperature","fromUnit":"K","toUnit":"°C","label":"kelvin to celsius","factorExpr":"{value}-273.15"}]}""",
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
            """{"data": [{"id": "a_to_b", "group": "Custom", "fromUnit": "a", "toUnit": "b", "label": "a to b", "factorExpr": 2}]}""",
            """{"data": [{"id": "a_to_b", "group": "Custom", "fromUnit": "a", "toUnit": "b", "label": "a to b", "factorExpr": "2"}]} trailing""",
            """{"data": [{"id": "a_to_b", "group": "Custom", "fromUnit": "a", "toUnit": "b", "factorExpr": "2"}]}""",
            """{"data": [{"id": "a_to_b", "group": "Custom", "fromUnit": "a", "toUnit": "b", "label": "a to b", "factorExpr": "2"}, {"id": "a_to_b", "group": "Custom", "fromUnit": "a", "toUnit": "b", "label": "a to b", "factorExpr": "2"}]}""",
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
        val inCm = entry("in_to_cm")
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
        val cal = converter.pretty(entry("j_to_cal"), r(1), maxDecimals = 2)
        assertEquals(r(125, 523), cal.output)
        assertEquals("0.24", cal.outputDecimal)
        assertEquals("125/523", cal.outputFraction)

        // Temperature formula result.
        val f2c = converter.pretty(entry("f_to_c"), r(100))
        assertEquals(r(340, 9), f2c.output)
        assertEquals("340/9", f2c.outputFraction)
        assertEquals("37.7777777778", f2c.outputDecimal)
        assertEquals("100", f2c.inputFraction)

        // Negative result and integer result.
        val minus40 = converter.pretty(entry("f_to_c"), r(-40))
        assertEquals(r(-40), minus40.output)
        assertEquals("-40", minus40.outputDecimal)
        assertEquals("-40", minus40.outputFraction)
        val pa = converter.pretty(entry("atm_to_pa"), Rational.ONE)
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
            "in_to_cm" to r(127, 50),
            "cm_to_in" to r(50, 127),
            "ft_to_m" to r(381, 1250),
            "m_to_ft" to r(1250, 381),
            "yd_to_m" to r(1143, 1250),
            "m_to_yd" to r(1250, 1143),
            "mi_to_km" to r(25146, 15625),
            "km_to_mi" to r(15625, 25146),
            "nmi_to_m" to r(1852),
            "m_to_nmi" to r(1, 1852),
            "acre_to_m2" to q("4046.8564224"),
            "m2_to_acre" to q("1/4046.8564224"),
            "us_gal_to_l" to q("3.785411784"),
            "l_to_us_gal" to q("1/3.785411784"),
            "uk_gal_to_l" to r(454609, 100000),
            "l_to_uk_gal" to r(100000, 454609),
            "pc_to_km" to q("3.0856775814913673E13"),
            "km_to_pc" to q("1/3.0856775814913673E13"),
            "kmh_to_ms" to r(5, 18),
            "ms_to_kmh" to r(18, 5),
            "oz_to_g" to q("28.349523125"),
            "g_to_oz" to q("1/28.349523125"),
            "lb_to_kg" to q("0.45359237"),
            "kg_to_lb" to q("1/0.45359237"),
            "atm_to_pa" to r(101325),
            "pa_to_atm" to r(1, 101325),
            "mmhg_to_pa" to q("133.3224"),
            "pa_to_mmhg" to q("1/133.3224"),
            "hp_to_kw" to q("0.74569987158227022"),
            "kw_to_hp" to q("1/0.74569987158227022"),
            "kgf_cm2_to_pa" to r(196133, 2),
            "pa_to_kgf_cm2" to r(2, 196133),
            "kgf_m_to_j" to r(196133, 20000),
            "j_to_kgf_m" to r(20000, 196133),
            "psi_to_kpa" to r(6894757, 1000000),
            "kpa_to_psi" to r(1000000, 6894757),
            "j_to_cal" to r(125, 523),
            "cal_to_j" to r(523, 125),
        )

        /** Representative values evaluated for both temperature conversions. */
        val TEMP_TERMS: List<Rational> = listOf(r(1), r(0), r(32), r(100), r(-40))

        /** °F►°C = ({value}-32)/1.8 at [TEMP_TERMS]. */
        val EXPECTED_F_TO_C: List<Rational> = listOf(
            r(-155, 9), r(-160, 9), r(0), r(340, 9), r(-40),
        )

        /** °C►°F = {value}*1.8+32 at [TEMP_TERMS]. */
        val EXPECTED_C_TO_F: List<Rational> = listOf(
            r(169, 5), r(32), r(448, 5), r(212), r(-40),
        )
    }
}
