package calces.tests

import calces.data.ScientificConstant
import calces.data.ScientificConstants
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import kotlin.math.abs

/**
 * Characterization tests for the Phase 2 scientific-constants data layer:
 * all 40 CODATA entries, Unicode clean units, deterministic safe symbols,
 * parser/Symja value renderings, search and loading.
 */
class ScientificConstantsTest {
    private val constants: ScientificConstants = ScientificConstants.loadDefault()
    private val all: List<ScientificConstant> = constants.all()
    private val bySymbol: Map<String, ScientificConstant> = all.associateBy { it.symbol }

    private fun constant(symbol: String): ScientificConstant =
        bySymbol[symbol] ?: error("No scientific constant with symbol '$symbol'")

    private fun resourceText(name: String): String =
        requireNotNull(ScientificConstants::class.java.getResourceAsStream("/$name")) {
            "missing classpath resource /$name"
        }.bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
            .removePrefix("\uFEFF")

    /** Evaluates a `symjaValue` (`"m*10^(e)"` or an integer literal) into an exact decimal. */
    private fun evalSymja(expr: String): BigDecimal =
        SYMJA_RE.matchEntire(expr)?.let { match ->
            BigDecimal(match.groupValues[1]).scaleByPowerOfTen(match.groupValues[2].toInt())
        } ?: BigDecimal(expr)

    // ------------------------------------------------------------------ catalog

    @Test
    fun `loads 40 constants in order with unique symbols and exact safe-symbol mapping`() {
        assertEquals(40, all.size)

        // Symbols and order follow scientific_constants.json exactly.
        assertEquals(EXPECTED_SYMBOLS, all.map { it.symbol }, "symbols must be in JSON order")
        assertEquals((0 until 40).toList(), all.map { it.order }, "order must be the zero-based JSON index")
        assertEquals(40, all.map { it.symbol }.toSet().size, "symbols must be unique")
        assertEquals(40, all.map { it.order }.toSet().size, "orders must be unique")

        // The exact deterministic mapping required for the 40 constants.
        assertEquals(
            EXPECTED_SAFE_SYMBOLS,
            all.map { it.safeSymbol },
            "safe symbols must follow the required mapping",
        )
        assertEquals(40, all.map { it.safeSymbol }.toSet().size, "safe symbols must be unique")

        for (c in all) {
            assertTrue(
                SAFE_SYMBOL_RE.matches(c.safeSymbol),
                "safeSymbol '${c.safeSymbol}' for ${c.symbol} must match [A-Za-z_][A-Za-z0-9_]*",
            )
            assertTrue(c.safeSymbol.length > 1, "single-letter safeSymbol '${c.safeSymbol}' for ${c.symbol}")
            assertTrue(c.safeSymbol.all { it.code < 128 }, "safeSymbol '${c.safeSymbol}' must be ASCII")
            assertTrue(c.name.isNotBlank(), "blank name for ${c.symbol}")
            assertTrue(c.value.isFinite(), "non-finite value for ${c.symbol}")
            assertTrue(c.value != 0.0, "unexpected zero value for ${c.symbol}")
            assertEquals(c.symbol, c.symbol.trim(), "symbol must not be padded")
            assertEquals(c.name, c.name.trim(), "name must not be padded")
        }

        // Raw JSON values are preserved on the record.
        assertEquals("Proton mass", constant("mp").name)
        assertEquals(1.67262189821e-27, constant("mp").value)
        assertEquals(299792458.0, constant("C₀").value)
        assertEquals(273.15, constant("t").value)
        assertEquals(-9.28476462057e-24, constant("µe").value)
        assertEquals(6.02214085774e23, constant("NA").value)
        assertEquals(101325.0, constant("atm").value)
        assertEquals("Cmol<sup><small>-1</small></sup>", constant("F").unit)

        // bySymbol / bySafeSymbol round-trip for every constant, plus null for misses.
        for (c in all) {
            assertEquals(c, constants.bySymbol(c.symbol), "bySymbol(${c.symbol})")
            assertEquals(c, constants.bySafeSymbol(c.safeSymbol), "bySafeSymbol(${c.safeSymbol})")
        }
        assertNull(constants.bySymbol("nope"))
        assertNull(constants.bySymbol(""))
        assertNull(constants.bySafeSymbol("nope"))
        assertNull(constants.bySafeSymbol("h"), "raw symbol 'h' is not a safe symbol (h -> h_planck)")
        assertNull(constants.bySafeSymbol("e"), "raw symbol 'e' is not a safe symbol (e -> e_charge)")

        // A representative slice of the mapping (h/e/k/R/g/t/G/F are expanded so they
        // cannot collide with calculator variables or built-in constants).
        assertEquals("mp", constant("mp").safeSymbol)
        assertEquals("mmu", constant("mµ").safeSymbol)
        assertEquals("a0", constant("a₀").safeSymbol)
        assertEquals("h_planck", constant("h").safeSymbol)
        assertEquals("muN", constant("µN").safeSymbol)
        assertEquals("muB", constant("µB").safeSymbol)
        assertEquals("hbar", constant("ℏ").safeSymbol)
        assertEquals("alpha", constant("α").safeSymbol)
        assertEquals("r_e", constant("re").safeSymbol)
        assertEquals("lambda_c", constant("λc").safeSymbol)
        assertEquals("gamma_p", constant("γp").safeSymbol)
        assertEquals("lambda_cp", constant("λcp").safeSymbol)
        assertEquals("lambda_cn", constant("λcn").safeSymbol)
        assertEquals("R_inf", constant("R∞").safeSymbol)
        assertEquals("u_atomic", constant("u").safeSymbol)
        assertEquals("mu_p", constant("µp").safeSymbol)
        assertEquals("mu_e", constant("µe").safeSymbol)
        assertEquals("mu_n", constant("µn").safeSymbol)
        assertEquals("mu_mu", constant("µµ").safeSymbol)
        assertEquals("F_faraday", constant("F").safeSymbol)
        assertEquals("e_charge", constant("e").safeSymbol)
        assertEquals("N_A", constant("NA").safeSymbol)
        assertEquals("k_B", constant("k").safeSymbol)
        assertEquals("V_m", constant("Vm").safeSymbol)
        assertEquals("R_gas", constant("R").safeSymbol)
        assertEquals("c_0", constant("C₀").safeSymbol)
        assertEquals("c_1", constant("C₁").safeSymbol)
        assertEquals("c_2", constant("C₂").safeSymbol)
        assertEquals("sigma_SB", constant("σ").safeSymbol)
        assertEquals("eps_0", constant("ε₀").safeSymbol)
        assertEquals("mu_0", constant("µ₀").safeSymbol)
        assertEquals("phi_0", constant("φ₀").safeSymbol)
        assertEquals("g_std", constant("g").safeSymbol)
        assertEquals("G_0", constant("G₀").safeSymbol)
        assertEquals("Z_0", constant("Z₀").safeSymbol)
        assertEquals("t_celsius", constant("t").safeSymbol)
        assertEquals("G_grav", constant("G").safeSymbol)
        assertEquals("atm_std", constant("atm").safeSymbol)
    }

    // ----------------------------------------------------------------- cleanUnit

    @Test
    fun `clean units render Unicode superscripts and contain no HTML`() {
        // Raw units keep the original markup; cleanUnit is display-ready Unicode.
        val expectedRaw = mapOf(
            "µN" to "JT<sup><small>-1</small></sup>",
            "µB" to "JT<sup><small>-1</small></sup>",
            "Vm" to "m<sup><small>3</small></sup>mol<sup><small>-1</small></sup>",
            "R" to "Jmol<sup><small>-1</small></sup>K<sup><small>-1</small></sup>",
            "G" to "m<sup><small>3</small></sup>kg<sup><small>-1</small></sup>s<sup><small>-2</small></sup>",
            "γp" to "s<sup><small>-1</small></sup>T<sup><small>-1</small></sup>",
            "R∞" to "m<sup><small>-1</small></sup>",
            "C₁" to "Wm<sup><small>2</small></sup>",
            "Z₀" to "Ω",
            "α" to "",
        )
        for ((symbol, raw) in expectedRaw) {
            assertEquals(raw, constant(symbol).unit, "raw unit for $symbol")
        }

        // Every one of the 40 clean units, in JSON order (the raw HTML superscripts
        // become Unicode superscript characters; remaining tags are stripped).
        val expectedClean = mapOf(
            "mp" to "kg", "mn" to "kg", "me" to "kg", "mµ" to "kg",
            "a₀" to "m", "h" to "Js", "µN" to "JT⁻¹", "µB" to "JT⁻¹",
            "ℏ" to "Js", "α" to "", "re" to "m", "λc" to "m",
            "γp" to "s⁻¹T⁻¹", "λcp" to "m", "λcn" to "m", "R∞" to "m⁻¹",
            "u" to "kg", "µp" to "JT⁻¹", "µe" to "JT⁻¹", "µn" to "JT⁻¹",
            "µµ" to "JT⁻¹", "F" to "Cmol⁻¹", "e" to "C", "NA" to "mol⁻¹",
            "k" to "JK⁻¹", "Vm" to "m³mol⁻¹", "R" to "Jmol⁻¹K⁻¹", "C₀" to "ms⁻¹",
            "C₁" to "Wm²", "C₂" to "mK", "σ" to "Wm⁻²K⁻⁴", "ε₀" to "Fm⁻¹",
            "µ₀" to "NA⁻²", "φ₀" to "Wb", "g" to "ms⁻²", "G₀" to "S",
            "Z₀" to "Ω", "t" to "K", "G" to "m³kg⁻¹s⁻²", "atm" to "Pa",
        )
        assertEquals(40, expectedClean.size)
        assertEquals(EXPECTED_SYMBOLS.toSet(), expectedClean.keys)

        val tagPattern = Regex("<[^>]*>")
        for (c in all) {
            assertEquals(expectedClean.getValue(c.symbol), c.cleanUnit, "cleanUnit for ${c.symbol}")
            assertFalse(c.cleanUnit.contains("<"), "raw '<' left in cleanUnit for ${c.symbol}: ${c.cleanUnit}")
            assertFalse(c.cleanUnit.contains(">"), "raw '>' left in cleanUnit for ${c.symbol}: ${c.cleanUnit}")
            assertFalse(c.cleanUnit.contains("sup", ignoreCase = true), "tag left in cleanUnit for ${c.symbol}")
            assertFalse(tagPattern.containsMatchIn(c.cleanUnit), "HTML tag in cleanUnit for ${c.symbol}")
            assertEquals(c.cleanUnit, c.cleanUnit.trim(), "cleanUnit not trimmed for ${c.symbol}")
            assertFalse(c.cleanUnit.contains("&"), "HTML entity in cleanUnit for ${c.symbol}")
        }

        // Exact examples from the task description.
        assertEquals("JT⁻¹", constant("µN").cleanUnit)
        assertEquals("JT⁻¹", constant("µB").cleanUnit)
        assertEquals("JT⁻¹", constant("µe").cleanUnit)
        assertEquals("m³mol⁻¹", constant("Vm").cleanUnit)
        assertEquals("ms⁻¹", constant("C₀").cleanUnit)
        assertEquals("mol⁻¹", constant("NA").cleanUnit)
        assertEquals("Cmol⁻¹", constant("F").cleanUnit)
        assertEquals("Ω", constant("Z₀").cleanUnit)
        assertEquals("Fm⁻¹", constant("ε₀").cleanUnit)
        assertEquals("NA⁻²", constant("µ₀").cleanUnit)
        assertEquals("m³kg⁻¹s⁻²", constant("G").cleanUnit)
        assertEquals("Wm⁻²K⁻⁴", constant("σ").cleanUnit)
        assertEquals("Jmol⁻¹K⁻¹", constant("R").cleanUnit)
        assertEquals("s⁻¹T⁻¹", constant("γp").cleanUnit)
        assertEquals("m⁻¹", constant("R∞").cleanUnit)
        assertEquals("Wm²", constant("C₁").cleanUnit)
        assertEquals("ms⁻²", constant("g").cleanUnit)
        assertEquals("JK⁻¹", constant("k").cleanUnit)
        assertEquals("", constant("α").cleanUnit)
    }

    // ------------------------------------------------------------------- search

    @Test
    fun `search finds constants case-insensitively in catalog order`() {
        // Empty / blank query returns every constant in JSON order.
        assertEquals(all, constants.search())
        assertEquals(all, constants.search(""))
        assertEquals(all, constants.search("   "))

        // "proton" matches FOUR constants, not three. The task note said 3, but the data
        // has Proton mass, Proton gyromagnetic ratio, Proton Compton wavelength and
        // Proton magnetic moment; assert the exact expected list by name in JSON order.
        val proton = constants.search("proton")
        assertEquals(
            listOf(
                "Proton mass",
                "Proton gyromagnetic ratio",
                "Proton Compton wavelength",
                "Proton magnetic moment",
            ),
            proton.map { it.name },
        )
        assertEquals(listOf("mp", "γp", "λcp", "µp"), proton.map { it.symbol })
        assertEquals(4, proton.size)
        assertEquals(proton, constants.search("PROTON"))
        assertEquals(proton, constants.search("Proton"))
        assertEquals(proton, constants.search("  proton  "))

        // "planck" matches the two Planck constants (name and safeSymbol h_planck).
        val planck = constants.search("planck")
        assertEquals(listOf("Planck constant", "Planck constant,rationalized"), planck.map { it.name })
        assertEquals(listOf("h", "ℏ"), planck.map { it.symbol })
        assertEquals(2, planck.size)
        assertEquals(planck, constants.search("PLANCK"))
        assertEquals(planck, constants.search("  planck  "))

        // Search covers symbol, name, raw unit, safeSymbol and cleanUnit.
        assertEquals(listOf("ℏ"), constants.search("hbar").map { it.symbol }, "safeSymbol match")
        assertEquals(listOf("C₀"), constants.search("c₀").map { it.symbol }, "symbol match, case-insensitive")
        assertEquals(listOf("C₀"), constants.search("c_0").map { it.symbol }, "safeSymbol match")
        assertEquals(listOf("Z₀"), constants.search("Ω").map { it.symbol }, "raw unit match")
        assertEquals(listOf("Z₀"), constants.search("z_0").map { it.symbol }, "safeSymbol match")
        assertEquals(listOf("NA"), constants.search("avogadro").map { it.symbol })
        assertEquals(listOf("C₀"), constants.search("speed of light").map { it.symbol })
        assertEquals(listOf("Vm", "R"), constants.search("molar").map { it.symbol })
        assertEquals(listOf("t"), constants.search("celsius").map { it.symbol })

        // cleanUnit superscripts are searchable, as is the raw HTML unit.
        val jtPerTesla = constants.search("JT⁻¹")
        assertEquals(listOf("µN", "µB", "µp", "µe", "µn", "µµ"), jtPerTesla.map { it.symbol })
        assertEquals(jtPerTesla, constants.search("JT<sup>"), "raw unit match")
        assertEquals(listOf("a₀", "µB"), constants.search("bohr").map { it.symbol })
        // "mu" matches the µ symbols/names and their mu* safe symbols (8 constants).
        assertEquals(
            listOf("mµ", "µN", "µB", "µp", "µe", "µn", "µµ", "µ₀"),
            constants.search("mu").map { it.symbol },
        )

        // "kg" appears in kg-valued constants plus G's unit (m³kg⁻¹s⁻²).
        val kg = constants.search("kg")
        assertEquals(listOf("mp", "mn", "me", "mµ", "u", "G"), kg.map { it.symbol })
        assertEquals(6, kg.size)

        // Unknown queries return empty.
        assertTrue(constants.search("zzzz-not-a-constant").isEmpty())
        assertTrue(constants.search("proton planck").isEmpty())
    }

    // ------------------------------------------- valueExpression / symjaValue

    @Test
    fun `valueExpression and symjaValue are exact deterministic renderings`() {
        // Selected exact valueExpression strings (calculator-input literals; may use E).
        val expectedValueExpressions = mapOf(
            "mp" to "1.67262189821E-27",
            "a₀" to "5.291772106712E-11",
            "µB" to "9.27400999457E-24",
            "µe" to "-9.28476462057E-24",
            "h" to "6.62607004081E-34",
            "α" to "0.007297352566417",
            "C₀" to "299792458",
            "NA" to "6.02214085774E+23",
            "F" to "96485.332895",
            "R" to "8.3144598484848",
            "g" to "9.80665",
            "C₂" to "0.014387773683",
            "G₀" to "0.00007748091731018",
            "t" to "273.15",
            "γp" to "267522190.018",
            "R∞" to "10973731.56850865",
            "Z₀" to "376.730313461",
            "atm" to "101325",
        )
        assertEquals(18, expectedValueExpressions.size)
        for ((symbol, expected) in expectedValueExpressions) {
            assertEquals(expected, constant(symbol).valueExpression, "valueExpression for $symbol")
        }

        // Selected exact symjaValue strings (never bare E floats).
        val expectedSymja = mapOf(
            "mp" to "1.67262189821*10^(-27)",
            "a₀" to "5.291772106712*10^(-11)",
            "µB" to "9.27400999457*10^(-24)",
            "µe" to "-9.28476462057*10^(-24)",
            "h" to "6.62607004081*10^(-34)",
            "α" to "7.297352566417*10^(-3)",
            "C₀" to "299792458",
            "NA" to "6.02214085774*10^(23)",
            "F" to "9.6485332895*10^(4)",
            "R" to "8.3144598484848*10^(0)",
            "g" to "9.80665*10^(0)",
            "C₂" to "1.4387773683*10^(-2)",
            "G₀" to "7.748091731018*10^(-5)",
            "t" to "2.7315*10^(2)",
            "γp" to "2.67522190018*10^(8)",
            "R∞" to "1.097373156850865*10^(7)",
            "Z₀" to "3.76730313461*10^(2)",
            "atm" to "101325",
        )
        assertEquals(18, expectedSymja.size)
        for ((symbol, expected) in expectedSymja) {
            assertEquals(expected, constant(symbol).symjaValue, "symjaValue for $symbol")
        }

        // Explicit requirement spot checks.
        assertEquals("1.67262189821E-27", constant("mp").valueExpression)
        assertEquals("299792458", constant("C₀").valueExpression)
        assertEquals("9.80665", constant("g").valueExpression)
        assertTrue(
            constant("µe").valueExpression.startsWith("-9.28476462057E-24"),
            "µe valueExpression must preserve the negative sign: ${constant("µe").valueExpression}",
        )
        assertFalse(constant("µe").symjaValue.contains("E"), "symjaValue must not use bare E")
        assertTrue(constant("µe").symjaValue.startsWith("-9.28476462057*10^("), "µe symjaValue: ${constant("µe").symjaValue}")

        // All 40: integer-vs-decimal rule, format, exact value and relative tolerance.
        val integralConstants = all.filter { it.value == Math.rint(it.value) && abs(it.value) < 1e15 }
        assertEquals(listOf("C₀", "atm"), integralConstants.map { it.symbol })

        for (c in all) {
            assertTrue(c.valueExpression.isNotBlank(), "blank valueExpression for ${c.symbol}")
            assertTrue(c.symjaValue.isNotBlank(), "blank symjaValue for ${c.symbol}")
            val expected = BigDecimal.valueOf(c.value)
            val isIntegral = c.value == Math.rint(c.value) && abs(c.value) < 1e15

            // valueExpression parses back to the exact decimal of the JSON Double.
            val fromValueExpression = BigDecimal(c.valueExpression)
            assertEquals(
                0,
                fromValueExpression.compareTo(expected),
                "valueExpression must round-trip exactly for ${c.symbol}: ${c.valueExpression}",
            )
            assertFalse(c.symjaValue.contains("E"), "symjaValue must not contain 'E' for ${c.symbol}: ${c.symjaValue}")
            assertFalse(c.symjaValue.contains("e"), "symjaValue must not contain 'e' for ${c.symbol}: ${c.symjaValue}")

            if (isIntegral) {
                assertTrue(INTEGER_RE.matches(c.valueExpression), "integral valueExpression for ${c.symbol}")
                assertTrue(INTEGER_RE.matches(c.symjaValue), "integral symjaValue for ${c.symbol}: ${c.symjaValue}")
                assertEquals(c.value.toLong().toString(), c.valueExpression, "integer valueExpression for ${c.symbol}")
                assertEquals(c.value.toLong().toString(), c.symjaValue, "integer symjaValue for ${c.symbol}")
            } else {
                val match = SYMJA_RE.matchEntire(c.symjaValue)
                    ?: error("symjaValue has unexpected form for ${c.symbol}: ${c.symjaValue}")
                val mantissa = BigDecimal(match.groupValues[1])
                val exponent = match.groupValues[2].toInt()
                // Normalized scientific mantissa in [1, 10), negative values keep their sign.
                assertTrue(
                    mantissa.abs() >= BigDecimal.ONE && mantissa.abs() < BigDecimal.TEN,
                    "mantissa out of range for ${c.symbol}: ${c.symjaValue}",
                )
                assertEquals(
                    c.value < 0,
                    mantissa.signum() < 0,
                    "sign mismatch for ${c.symbol}: ${c.symjaValue}",
                )
                // Exact evaluation of mantissa*10^(exp) equals the JSON Double's decimal.
                assertEquals(
                    0,
                    mantissa.scaleByPowerOfTen(exponent).compareTo(expected),
                    "symjaValue must evaluate exactly for ${c.symbol}: ${c.symjaValue}",
                )
                assertFalse(INTEGER_RE.matches(c.symjaValue), "non-integral ${c.symbol} rendered as integer")
            }

            // Independent relative-tolerance check (both forms within 1e-9 of the value).
            val valueError = abs(fromValueExpression.toDouble() - c.value) / abs(c.value)
            val symjaError = abs(evalSymja(c.symjaValue).toDouble() - c.value) / abs(c.value)
            assertTrue(valueError <= 1e-9, "valueExpression relative error for ${c.symbol}: $valueError")
            assertTrue(symjaError <= 1e-9, "symjaValue relative error for ${c.symbol}: $symjaError")
        }
    }

    // ----------------------------------------------------- variables / symbols

    @Test
    fun `toVariablesMap and toKnownSymbols expose every safe symbol`() {
        val variables = constants.toVariablesMap()
        assertEquals(40, variables.size)
        assertEquals(EXPECTED_SAFE_SYMBOLS, variables.keys.toList(), "map keys must be safe symbols in catalog order")
        assertEquals(all.associate { it.safeSymbol to it.symjaValue }, variables)
        for (c in all) {
            assertEquals(c.symjaValue, variables[c.safeSymbol], "variables map value for ${c.symbol}")
            assertEquals(c.symjaValue, variables.getValue(c.safeSymbol))
        }
        assertTrue(variables.values.none { it.contains("E") || it.contains("e") }, "no bare E/e in substituted values")
        assertEquals("1.67262189821*10^(-27)", variables["mp"])
        assertEquals("299792458", variables["c_0"])
        assertEquals("9.80665*10^(0)", variables["g_std"])
        assertEquals("-9.28476462057*10^(-24)", variables["mu_e"])
        assertEquals("6.02214085774*10^(23)", variables["N_A"])

        val known = constants.toKnownSymbols()
        assertEquals(40, known.size)
        assertEquals(EXPECTED_SAFE_SYMBOLS.toSet(), known)
        assertEquals(all.map { it.safeSymbol }.toSet(), known)
        assertEquals(EXPECTED_SAFE_SYMBOLS, known.toList(), "known symbols keep catalog order")
        for (s in known) {
            assertTrue(SAFE_SYMBOL_RE.matches(s), "invalid known symbol: $s")
            assertTrue(s.length > 1, "single-letter known symbol would collide with variables: $s")
            assertTrue(s.any { it.isLetter() }, "known symbol has no letter: $s")
        }
        // Deliberately no single-letter identifiers that could shadow calculator variables/built-ins.
        for (raw in listOf("h", "e", "k", "R", "g", "t", "G", "F", "u", "c", "i", "x", "y", "z")) {
            assertFalse(known.contains(raw), "known symbols must not include single-letter '$raw'")
        }
        // Every known symbol resolves back to its constant.
        for (c in all) assertEquals(c, constants.bySafeSymbol(c.safeSymbol), "bySafeSymbol(${c.safeSymbol})")
    }

    // -------------------------------------------------------------------- loading

    @Test
    fun `loadDefault matches load of resource text and ignores unknown keys`() {
        val text = resourceText("scientific_constants.json")
        val loaded = ScientificConstants.load(text)
        assertEquals(all, loaded.all())
        assertEquals(constants.toVariablesMap(), loaded.toVariablesMap())
        assertEquals(constants.toKnownSymbols(), loaded.toKnownSymbols())
        assertEquals(constants.search("proton"), loaded.search("proton"))
        assertEquals(constants.bySymbol("mp"), loaded.bySymbol("mp"))
        // loadDefault is repeatable.
        assertEquals(all, ScientificConstants.loadDefault().all())

        // Unknown root/entry keys are ignored; derived metadata is still computed.
        val customJson = """
            {
              "meta": {"source": "unit-test", "version": [1, 2]},
              "data": [
                {
                  "symbol": "x", "name": "Test constant", "value": 1.5,
                  "unit": "m<sup><small>2</small></sup>", "extra": {"ignored": true}
                },
                {
                  "symbol": "y", "name": "Integral constant", "value": 42, "unit": "kg",
                  "anotherUnknown": "ignored"
                }
              ]
            }
        """.trimIndent()
        val custom = ScientificConstants.load(customJson)
        assertEquals(2, custom.all().size)

        val x = custom.all()[0]
        assertEquals(0, x.order)
        assertEquals("x", x.symbol)
        assertEquals("Test constant", x.name)
        assertEquals(1.5, x.value)
        assertEquals("m<sup><small>2</small></sup>", x.unit)
        assertEquals("m²", x.cleanUnit)
        assertEquals("1.5", x.valueExpression)
        assertEquals("1.5*10^(0)", x.symjaValue)
        // Unknown raw symbols get a deterministic ASCII fallback identifier (const_<order>).
        assertEquals("const_0", x.safeSymbol)

        val y = custom.all()[1]
        assertEquals(1, y.order)
        assertEquals("y", y.symbol)
        assertEquals(42.0, y.value)
        assertEquals("kg", y.cleanUnit)
        assertEquals("42", y.valueExpression)
        assertEquals("42", y.symjaValue)
        assertEquals("const_1", y.safeSymbol)

        assertEquals(mapOf("const_0" to "1.5*10^(0)", "const_1" to "42"), custom.toVariablesMap())
        assertEquals(setOf("const_0", "const_1"), custom.toKnownSymbols())
        assertEquals(listOf("x"), custom.search("test").map { it.symbol })
        assertEquals(listOf("x"), custom.search("m²").map { it.symbol }, "cleanUnit search")
        assertEquals(listOf("y"), custom.search("kg").map { it.symbol })
        assertEquals(listOf("y"), custom.search("const_1").map { it.symbol }, "safeSymbol search")
        assertEquals(x, custom.bySymbol("x"))
        assertEquals(y, custom.bySafeSymbol("const_1"))
        assertNull(custom.bySymbol("nope"))
    }

    @Test
    fun `load rejects malformed JSON and missing required fields`() {
        val badInputs = listOf(
            "",
            "   ",
            "not json",
            "{",
            """{"data": [}""",
            """{"entries": []}""",
            """{}""",
            """{"data": "x"}""",
            """{"data": null}""",
            """{"data": [42]}""",
            """{"data": [{"name": "No symbol", "value": 1, "unit": "kg"}]}""",
            """{"data": [{"symbol": "x", "name": "No value", "unit": "kg"}]}""",
            """{"data": [{"symbol": "x", "value": null}]}""",
            """{"data": [{"symbol": "x", "value": [1]}]}""",
            """{"data": [{"symbol": 1, "value": 1.5}]}""",
            """{"data": [{"symbol": "x", "value": 1.5}]} trailing""",
        )
        for (bad in badInputs) {
            assertThrows(
                IllegalArgumentException::class.java,
                { ScientificConstants.load(bad) },
                "load should reject: $bad",
            )
        }
    }

    private companion object {
        val SAFE_SYMBOL_RE = Regex("[A-Za-z_][A-Za-z0-9_]*")
        val INTEGER_RE = Regex("-?\\d+")
        val SYMJA_RE = Regex("""^(-?\d+(?:\.\d+)?)\*10\^\((-?\d+)\)$""")

        /** Symbols in scientific_constants.json order. */
        val EXPECTED_SYMBOLS: List<String> = listOf(
            "mp", "mn", "me", "mµ", "a₀", "h", "µN", "µB", "ℏ", "α",
            "re", "λc", "γp", "λcp", "λcn", "R∞", "u", "µp", "µe", "µn",
            "µµ", "F", "e", "NA", "k", "Vm", "R", "C₀", "C₁", "C₂",
            "σ", "ε₀", "µ₀", "φ₀", "g", "G₀", "Z₀", "t", "G", "atm",
        )

        /** The exact deterministic safeSymbol mapping required for the 40 constants, in file order. */
        val EXPECTED_SAFE_SYMBOLS: List<String> = listOf(
            "mp", "mn", "me", "mmu", "a0", "h_planck", "muN", "muB", "hbar", "alpha",
            "r_e", "lambda_c", "gamma_p", "lambda_cp", "lambda_cn", "R_inf", "u_atomic", "mu_p", "mu_e", "mu_n",
            "mu_mu", "F_faraday", "e_charge", "N_A", "k_B", "V_m", "R_gas", "c_0", "c_1", "c_2",
            "sigma_SB", "eps_0", "mu_0", "phi_0", "g_std", "G_0", "Z_0", "t_celsius", "G_grav", "atm_std",
        )
    }
}
