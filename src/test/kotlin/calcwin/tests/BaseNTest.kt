package calcwin.tests

import calcwin.input.BinaryOp
import calcwin.input.MathNode
import calcwin.input.Parser
import calcwin.math.BaseNConfig
import calcwin.math.BaseNFormatter
import calcwin.math.CalcType
import calcwin.math.EvalConfig
import calcwin.math.EvalOutcome
import calcwin.math.NumBase
import calcwin.math.OutputFormat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigInteger

/**
 * Phase 2 BASE-N coverage: base/bit-width formatting, base literals, bitwise
 * operators and BASE-N mode evaluation through the shared engine.
 */
class BaseNTest {
    private fun config(base: NumBase, bits: Int) =
        EvalConfig(calcType = CalcType.SYMBOLIC, baseN = BaseNConfig(base, bits))

    private fun eval(input: String, config: EvalConfig): EvalOutcome = TestSupport.eval(input, config)

    private fun evalText(input: String, config: EvalConfig): String {
        val outcome = eval(input, config)
        assertTrue(outcome.ok, "Evaluation of '$input' failed: ${outcome.error}")
        return outcome.result?.text ?: error("no result for '$input'")
    }

    private fun hex8() = config(NumBase.HEX, 8)

    // ------------------------------------------------------------ formatter

    @Test
    fun `formatter renders unsigned values in every base and width`() {
        val v = BigInteger.valueOf(255)
        assertEquals("1111 1111", BaseNFormatter.format(v, NumBase.BIN, 8))
        assertEquals("377", BaseNFormatter.format(v, NumBase.OCT, 8))
        assertEquals("FF", BaseNFormatter.format(v, NumBase.HEX, 8))
        assertEquals("255", BaseNFormatter.format(v, NumBase.DEC, 8))

        // Zero padding depends on the bit width.
        assertEquals("00FF", BaseNFormatter.format(v, NumBase.HEX, 16))
        assertEquals("000000FF", BaseNFormatter.format(v, NumBase.HEX, 32))
        assertEquals("00000000000000FF", BaseNFormatter.format(v, NumBase.HEX, 64))
        assertEquals("000377", BaseNFormatter.format(v, NumBase.OCT, 16))
        assertEquals("0000 0000 1111 1111", BaseNFormatter.format(v, NumBase.BIN, 16))
        assertEquals(
            "0000 0000 0000 0000 0000 0000 1111 1111",
            BaseNFormatter.format(v, NumBase.BIN, 32),
        )

        // BaseNConfig-based overload and the default 32-bit width.
        val hex32 = BaseNConfig(NumBase.HEX)
        assertEquals(32, hex32.bitWidth)
        assertEquals("000000FF", BaseNFormatter.format(v, hex32))
        assertEquals(BaseNFormatter.format(v, BaseNConfig(NumBase.BIN, 8)), "1111 1111")

        // Small values are padded to the selected width too.
        assertEquals("00000001", BaseNFormatter.format(BigInteger.ONE, NumBase.HEX, 32))
        assertEquals("0", BaseNFormatter.format(BigInteger.ZERO, NumBase.DEC, 8))
        assertEquals("0000 0000", BaseNFormatter.format(BigInteger.ZERO, NumBase.BIN, 8))
        assertEquals("00", BaseNFormatter.format(BigInteger.ZERO, NumBase.HEX, 8))
    }

    @Test
    fun `formatter wraps negative and overflowing values to the bit width`() {
        val minusOne = BigInteger.valueOf(-1)
        assertEquals("1111 1111", BaseNFormatter.format(minusOne, NumBase.BIN, 8))
        assertEquals("377", BaseNFormatter.format(minusOne, NumBase.OCT, 8))
        assertEquals("FF", BaseNFormatter.format(minusOne, NumBase.HEX, 8))
        assertEquals("255", BaseNFormatter.format(minusOne, NumBase.DEC, 8))

        // 256 wraps to 0; 300 wraps to 44; -300 wraps to 212.
        assertEquals("0", BaseNFormatter.format(BigInteger.valueOf(256), NumBase.DEC, 8))
        assertEquals("00", BaseNFormatter.format(BigInteger.valueOf(256), NumBase.HEX, 8))
        assertEquals("0000 0000", BaseNFormatter.format(BigInteger.valueOf(256), NumBase.BIN, 8))
        assertEquals("44", BaseNFormatter.format(BigInteger.valueOf(300), NumBase.DEC, 8))
        assertEquals("2C", BaseNFormatter.format(BigInteger.valueOf(300), NumBase.HEX, 8))
        assertEquals("0010 1100", BaseNFormatter.format(BigInteger.valueOf(300), NumBase.BIN, 8))
        assertEquals("212", BaseNFormatter.format(BigInteger.valueOf(-300), NumBase.DEC, 8))
        assertEquals("D4", BaseNFormatter.format(BigInteger.valueOf(-300), NumBase.HEX, 8))

        // The mask helper is the unsigned value modulo 2^bitWidth.
        assertEquals(BigInteger.valueOf(255), BaseNFormatter.mask(minusOne, 8))
        assertEquals(BigInteger.valueOf(44), BaseNFormatter.mask(BigInteger.valueOf(300), 8))
        assertEquals(BigInteger.valueOf(212), BaseNFormatter.mask(BigInteger.valueOf(-300), 8))
        assertEquals(BigInteger.ZERO, BaseNFormatter.mask(BigInteger.valueOf(256), 8))
    }

    @Test
    fun `formatter handles 64-bit values beyond Long range`() {
        val max64 = BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE)
        assertEquals("18446744073709551615", max64.toString())
        assertEquals("18446744073709551615", BaseNFormatter.format(max64, NumBase.DEC, 64))
        assertEquals("FFFFFFFFFFFFFFFF", BaseNFormatter.format(max64, NumBase.HEX, 64))
        assertEquals("1" + "7".repeat(21), BaseNFormatter.format(max64, NumBase.OCT, 64))
        assertEquals(List(16) { "1111" }.joinToString(" "), BaseNFormatter.format(max64, NumBase.BIN, 64))

        // 2^63 is past Long.MAX_VALUE (9223372036854775807) but still fits unsigned 64-bit.
        val highBit = BigInteger.ONE.shiftLeft(63)
        assertEquals("9223372036854775808", BaseNFormatter.format(highBit, NumBase.DEC, 64))
        assertEquals("8000000000000000", BaseNFormatter.format(highBit, NumBase.HEX, 64))
        assertEquals(BigInteger.ONE.shiftLeft(63), BaseNFormatter.mask(highBit, 64))

        // -1 in 64-bit mode is all ones; overflow past 64 bits wraps.
        assertEquals("18446744073709551615", BaseNFormatter.format(BigInteger.valueOf(-1), NumBase.DEC, 64))
        assertEquals("FFFFFFFFFFFFFFFF", BaseNFormatter.format(BigInteger.valueOf(-1), NumBase.HEX, 64))
        assertEquals("0", BaseNFormatter.format(BigInteger.ONE.shiftLeft(64), NumBase.DEC, 64))
        val wrapped = BigInteger.ONE.shiftLeft(64).add(BigInteger.valueOf(5))
        assertEquals("5", BaseNFormatter.format(wrapped, NumBase.DEC, 64))
        assertEquals("0000000000000005", BaseNFormatter.format(wrapped, NumBase.HEX, 64))
        assertEquals(BigInteger.valueOf(5), BaseNFormatter.mask(wrapped, 64))

        // Even values wider than 64 bits stay exact before masking.
        val huge = BigInteger.ONE.shiftLeft(100).add(BigInteger.valueOf(7))
        assertEquals(BigInteger.valueOf(7), BaseNFormatter.mask(huge, 64))
        assertEquals(BigInteger.valueOf(7), BaseNFormatter.mask(huge, 8))
    }

    @Test
    fun `baseN latex wrapper is monospace and keeps bit grouping`() {
        assertEquals("\\mathtt{FF}", BaseNFormatter.latex("FF"))
        assertEquals("\\mathtt{1111\\ 1111}", BaseNFormatter.latex("1111 1111"))
        val outcome = eval("255", config(NumBase.BIN, 8))
        assertTrue(outcome.ok, outcome.error)
        assertEquals("1111 1111", outcome.result?.text)
        assertEquals("\\mathtt{1111\\ 1111}", outcome.result?.latex)
    }

    @Test
    fun `config rejects unsupported bit widths`() {
        assertEquals(listOf(8, 16, 32, 64), BaseNConfig.SUPPORTED_BIT_WIDTHS)
        assertEquals(32, BaseNConfig().bitWidth)
        assertEquals(NumBase.DEC, BaseNConfig().base)
        listOf(8, 16, 32, 64).forEach { width ->
            assertEquals(width, BaseNConfig(NumBase.HEX, width).bitWidth)
        }
        listOf(0, 1, 4, 7, 12, 24, 31, 48, 128, -8).forEach { width ->
            assertThrows(
                IllegalArgumentException::class.java,
                { BaseNConfig(NumBase.BIN, width) },
                "expected bitWidth=$width to be rejected",
            )
        }
    }

    // ------------------------------------------------------------ base literals

    @Test
    fun `base literals parse and evaluate to exact decimals`() {
        assertEquals(MathNode.Number("0b1010"), Parser.parse("0b1010"))
        assertEquals(MathNode.Number("0o17"), Parser.parse("0o17"))
        assertEquals(MathNode.Number("0xFF"), Parser.parse("0xFF"))
        assertEquals(
            MathNode.Binary(BinaryOp.ADD, MathNode.Number("0x10"), MathNode.Number("0b1")),
            Parser.parse("0x10 + 0b1"),
        )

        assertEquals("10", TestSupport.text("0b1010"))
        assertEquals("15", TestSupport.text("0o17"))
        assertEquals("255", TestSupport.text("0xFF"))
        assertEquals("17", TestSupport.text("0x10 + 0b1"))
        assertEquals("34", TestSupport.text("0x10+0o17+0b11"))
        assertEquals("255", TestSupport.text("0b11111111"))
        assertEquals("3735928559", TestSupport.text("0xdeadbeef"))

        // Prefix and hex digits are case-insensitive.
        assertEquals("10", TestSupport.text("0B1010"))
        assertEquals("15", TestSupport.text("0O17"))
        assertEquals("255", TestSupport.text("0XFF"))
        assertEquals("255", TestSupport.text("0xff"))
        assertEquals("0A", TestSupport.text("0b1010", config(NumBase.HEX, 8)))

        assertEquals(BigInteger.valueOf(10), BaseNFormatter.parseBaseLiteral("0b1010"))
        assertEquals(BigInteger.valueOf(15), BaseNFormatter.parseBaseLiteral("0o17"))
        assertEquals(BigInteger.valueOf(255), BaseNFormatter.parseBaseLiteral("0xFF"))
        assertEquals(BigInteger.valueOf(255), BaseNFormatter.parseBaseLiteral("0Xff"))
        assertEquals(BigInteger("3735928559"), BaseNFormatter.parseBaseLiteral("0xdeadbeef"))
        assertNull(BaseNFormatter.parseBaseLiteral("255"))
        assertNull(BaseNFormatter.parseBaseLiteral("0"))
        assertNull(BaseNFormatter.parseBaseLiteral("0x"))
        assertNull(BaseNFormatter.parseBaseLiteral("0b2"))
    }

    // ------------------------------------------------------------ bitwise

    @Test
    fun `bitwise operators produce masked HEX results in BASE-N mode`() {
        val cfg = hex8()
        // 12 = 0x0C, 10 = 0x0A.
        assertEquals("08", evalText("12 AND 10", cfg))
        assertEquals("0E", evalText("12 OR 10", cfg))
        assertEquals("06", evalText("12 XOR 10", cfg))
        assertEquals("F7", evalText("12 NAND 10", cfg)) // ~(8) & 0xFF = 247
        assertEquals("F1", evalText("12 NOR 10", cfg)) // ~(14) & 0xFF = 241

        assertEquals("FF", evalText("NOT 0", cfg))
        assertEquals("FA", evalText("NOT 5", cfg))

        // Underlying Symja values are signed integers before masking.
        val and = eval("12 AND 10", cfg)
        assertTrue(and.ok, and.error)
        assertEquals("8", and.result?.rawSymja)
        assertEquals("\\mathtt{08}", and.result?.latex)
        val not0 = eval("NOT 0", cfg)
        assertTrue(not0.ok, not0.error)
        assertEquals("-1", not0.result?.rawSymja)
        assertEquals("FF", not0.result?.text)
        val nand = eval("12 NAND 10", cfg)
        assertTrue(nand.ok, nand.error)
        assertEquals("-9", nand.result?.rawSymja)
        assertEquals("F7", nand.result?.text)
    }

    @Test
    fun `bitwise function forms and precedence`() {
        val cfg = hex8()
        // Function forms are equivalent to the infix operators.
        assertEquals("08", evalText("AND(12, 10)", cfg))
        assertEquals("0E", evalText("OR(12, 10)", cfg))
        assertEquals("06", evalText("XOR(12, 10)", cfg))
        assertEquals("F7", evalText("NAND(12, 10)", cfg))
        assertEquals("F1", evalText("NOR(12, 10)", cfg))
        assertEquals("08", evalText("and(12, 10)", cfg))

        // Bitwise operators share one precedence level, below + - and above =
        // and left-associative: 12 AND 10 OR 3 == (8 OR 3) == 11.
        assertEquals("0B", evalText("12 AND 10 OR 3", cfg))
        // NOT binds tighter than AND: (NOT 0) AND 3 == 255 AND 3 == 3.
        assertEquals("03", evalText("NOT 0 AND 3", cfg))
        // (1 OR 2) XOR 3 == 3 XOR 3 == 0.
        assertEquals("00", evalText("1 OR 2 XOR 3", cfg))
        // (NOT 5) AND 12 == -6 AND 12 == 8 in two's complement (the mask is not applied mid-expression).
        assertEquals("08", evalText("NOT 5 AND 12", cfg))
        // Addition binds tighter than bitwise: 4+8 AND 12 == 12 AND 12 == 12.
        assertEquals("0C", evalText("4+8 AND 12", cfg))
        // N-ary function forms.
        assertEquals("00", evalText("AND(12, 10, 3)", cfg))
    }

    @Test
    fun `bitwise works at 64-bit width beyond Long range`() {
        val dec64 = config(NumBase.DEC, 64)
        val hex64 = config(NumBase.HEX, 64)
        val bin8 = config(NumBase.BIN, 8)
        assertEquals("18446744073709551615", evalText("NOT 0", dec64))
        assertEquals("FFFFFFFFFFFFFFFF", evalText("NOT 0", hex64))
        assertEquals("FFFFFFFFFFFFFFFA", evalText("NOT 5", hex64))
        // 64-bit NOT 0 is all ones -> 8-bit view is 255 / 1111 1111.
        assertEquals("1111 1111", evalText("NOT 0", bin8))
        assertEquals("18446744073709551615", evalText("0xFFFFFFFFFFFFFFFF", dec64))
        assertEquals("0000000000000000", evalText("0xFFFFFFFFFFFFFFFF AND 0", hex64))
    }

    // ------------------------------------------------------------ base switching

    @Test
    fun `base switching formats the same result in the selected base and width`() {
        // Literal and decimal input agree.
        assertEquals("1111 1111", evalText("0xFF", config(NumBase.BIN, 8)))
        assertEquals("1111 1111", evalText("255", config(NumBase.BIN, 8)))
        assertEquals("377", evalText("255", config(NumBase.OCT, 8)))
        assertEquals("255", evalText("255", config(NumBase.DEC, 8)))
        assertEquals("00FF", evalText("255", config(NumBase.HEX, 16)))
        assertEquals("FF", evalText("255", config(NumBase.HEX, 8)))
        assertEquals("000000FF", evalText("255", config(NumBase.HEX, 32)))

        // 8-bit truncation applies to every base.
        assertEquals("44", evalText("300", config(NumBase.DEC, 8)))
        assertEquals("2C", evalText("300", config(NumBase.HEX, 8)))
        assertEquals("0010 1100", evalText("300", config(NumBase.BIN, 8)))
        assertEquals("255", evalText("-1", config(NumBase.DEC, 8)))
        assertEquals("FF", evalText("-1", config(NumBase.HEX, 8)))

        // 255 in DEC mode keeps the underlying decimal value.
        val hex = eval("0xFF", config(NumBase.HEX, 8))
        assertTrue(hex.ok, hex.error)
        assertEquals("FF", hex.result?.text)
        assertEquals("255", hex.result?.rawSymja)

        // 64-bit unsigned values survive the round trip through the engine.
        val max64 = "0xFFFFFFFFFFFFFFFF"
        assertEquals("18446744073709551615", evalText(max64, config(NumBase.DEC, 64)))
        assertEquals("FFFFFFFFFFFFFFFF", evalText(max64, config(NumBase.HEX, 64)))
        assertEquals(List(16) { "1111" }.joinToString(" "), evalText(max64, config(NumBase.BIN, 64)))
        // 64-bit masked to 32 bits -> 2^32 - 1.
        assertEquals("4294967295", evalText(max64, config(NumBase.DEC, 32)))
        assertEquals("FFFFFFFF", evalText(max64, config(NumBase.HEX, 32)))
        // -1 in 64-bit mode is 2^64 - 1.
        assertEquals("18446744073709551615", evalText("-1", config(NumBase.DEC, 64)))
        // 2^64 overflows 64 bits and wraps to zero.
        assertEquals("0", evalText("2^64", config(NumBase.DEC, 64)))
        assertEquals("0000000000000000", evalText("2^64", config(NumBase.HEX, 64)))
    }

    // ------------------------------------------------------------ fallbacks

    @Test
    fun `non-integer results fall back to normal formatting in BASE-N mode`() {
        val cfg = hex8()
        assertEquals("1/2", evalText("1/2", cfg))
        assertEquals("-1/2", evalText("-1/2", cfg))
        assertEquals("3/2", evalText("1+1/2", cfg))
        assertEquals("sqrt(2)", evalText("sqrt(2)", cfg))
        assertEquals("i", evalText("sqrt(-1)", cfg))
        // sin(30) in DEG is 1/2: non-integer, so it stays a fraction rather than HEX.
        assertEquals("1/2", evalText("sin(30)", cfg))
        // Symbolic (non-numeric) results pass through untouched.
        assertEquals("x", evalText("x", cfg))
        assertEquals("2*x", evalText("2x", cfg))

        val half = eval("1/2", cfg)
        assertTrue(half.ok, half.error)
        assertEquals("1/2", half.result?.text)
        assertEquals("\\frac{1}{2}", half.result?.latex)
        assertNotNull(half.result?.rawSymja)
    }

    @Test
    fun `non-NORMAL output formats ignore the BASE-N selection`() {
        // BASE-N formatting only applies to NORMAL output; other formats keep their own rendering.
        val mixed = EvalConfig(
            calcType = CalcType.SYMBOLIC,
            outputFormat = OutputFormat.MIXED_FRACTION,
            baseN = BaseNConfig(NumBase.HEX, 8),
        )
        assertEquals("255", evalText("255", mixed))
        assertEquals("3 1/2", evalText("7/2", mixed))
        val percent = EvalConfig(
            calcType = CalcType.SYMBOLIC,
            outputFormat = OutputFormat.PERCENT,
            baseN = BaseNConfig(NumBase.HEX, 8),
        )
        assertEquals("25500%", evalText("255", percent))
        val factors = EvalConfig(
            calcType = CalcType.SYMBOLIC,
            outputFormat = OutputFormat.FACTOR_INTEGER,
            baseN = BaseNConfig(NumBase.HEX, 8),
        )
        assertEquals("2^2 * 3^2", evalText("36", factors))
        // Sanity: the same integer in NORMAL BASE-N mode is HEX.
        assertEquals("FF", evalText("255", hex8()))
    }

    @Test
    fun `base literals are rejected when malformed`() {
        listOf("0x", "0b", "0o", "0b2", "0xG").forEach { bad ->
            val failure = runCatching { Parser.parse(bad) }
            assertFalse(failure.isSuccess, "expected '$bad' to be rejected, got ${failure.getOrNull()}")
        }
        // Zero and lowercase hex still evaluate.
        assertEquals("0", TestSupport.text("0b0"))
        assertEquals("255", TestSupport.text("0xff"))
    }
}
