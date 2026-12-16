package calcwin.tests

import calcwin.math.AngleMode
import calcwin.math.CalcType
import calcwin.math.EvalConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ArithmeticAndImplicitTest {
    @Test
    fun `arithmetic precedence`() {
        assertEquals("14", TestSupport.text("2+3*4"))
        assertEquals("20", TestSupport.text("(2+3)*4"))
        assertEquals("14", TestSupport.text("2+3*4"))
        assertEquals("5", TestSupport.text("10-6/2-2"))
        assertEquals("512", TestSupport.text("2^3^2"))
        assertEquals("-4", TestSupport.text("-2^2"))
        assertEquals("4", TestSupport.text("(-2)^2"))
        assertEquals("6", TestSupport.text("3!"))
        assertEquals("64", TestSupport.text("2^3!"))
        assertEquals("36", TestSupport.text("3!^2"))
        assertEquals("5/6", TestSupport.text("1/2+1/3"))
        assertEquals("-1/6", TestSupport.text("1/2-2/3"))
        assertEquals("6", TestSupport.text("2*3"))
        assertEquals("6", TestSupport.text("2×3"))
        assertEquals("3", TestSupport.text("6/2"))
        assertEquals("3", TestSupport.text("6÷2"))
    }

    @Test
    fun `implicit multiplication evaluates correctly`() {
        assertEquals("6", TestSupport.text("2(3)"))
        assertEquals("14", TestSupport.text("2(3+4)"))
        assertEquals("30", TestSupport.text("2(3)(5)"))
        assertEquals("6", TestSupport.text("2(3)"))
        assertEquals("2*pi", TestSupport.text("2pi"))
        assertEquals("2*x", TestSupport.text("2x"))
        assertEquals("2*x", TestSupport.text("2 x"))
        assertEquals("x*y", TestSupport.text("xy"))
        // Symja decides whether to expand the product; accept the expanded or factored exact form.
        val product = TestSupport.text("(x+1)(x-1)")
        org.junit.jupiter.api.Assertions.assertTrue(
            product == "x^2 - 1" || product == "-1 + x^2" ||
                product == "(x+1)*(x-1)" || product == "(-1 + x)*(1 + x)",
            "unexpected product form: $product",
        )
        // 2sin(30) in DEG = 2 * 1/2 = 1.
        assertEquals("1", TestSupport.text("2sin(30)"))
        // 1/2x == (1/2)*x == x/2.
        assertEquals("x/2", TestSupport.text("1/2x"))
        // 2x^2 == 2*(x^2).
        assertEquals("2*x^2", TestSupport.text("2x^2"))
        // 2pi/2 == pi.
        assertEquals("pi", TestSupport.text("2pi/2"))
    }

    @Test
    fun `postfix percent and factorial`() {
        assertEquals("1/2", TestSupport.text("50%"))
        assertEquals("6", TestSupport.text("3!"))
        assertEquals("1/2", TestSupport.text("50%"))
        assertEquals("1/1000", TestSupport.text("10%%"))
        assertEquals("3/2", TestSupport.text("1+50%"))
        assertEquals("120", TestSupport.text("factorial(5)"))
    }

    @Test
    fun `functions and constants`() {
        assertEquals("4", TestSupport.text("sqrt(16)"))
        assertEquals("2", TestSupport.text("cbrt(8)"))
        assertEquals("3", TestSupport.text("abs(-3)"))
        assertEquals("2", TestSupport.text("log(100)"))
        assertEquals("3", TestSupport.text("log(8, 2)"))
        assertEquals("1", TestSupport.text("ln(e)"))
        assertEquals("10", TestSupport.text("ncr(5,2)"))
        assertEquals("20", TestSupport.text("npr(5,2)"))
        assertEquals("6", TestSupport.text("gcd(12,18)"))
        assertEquals("12", TestSupport.text("lcm(4,6)"))
        assertEquals("1", TestSupport.text("mod(7,3)"))
        assertEquals("2", TestSupport.text("floor(2.7)"))
        assertEquals("3", TestSupport.text("ceil(2.1)"))
        assertEquals("2", TestSupport.text("round(2.4)"))
        assertEquals("1", TestSupport.text("min(3,1,2)"))
        assertEquals("3", TestSupport.text("max(3,1,2)"))
        assertEquals("45", TestSupport.text("atan2(1,1)", EvalConfig(angleMode = AngleMode.DEG)))
        assertEquals("pi", TestSupport.text("pi"))
        assertEquals("e", TestSupport.text("e"))
        assertEquals("i", TestSupport.text("i"))
        assertEquals("2*pi", TestSupport.text("2*pi"))
        // Decimal literals are exact rationals in SYMBOLIC mode: 0.25 + 0.25 = 1/2.
        assertEquals("1/2", TestSupport.text("0.25+0.25", EvalConfig(calcType = CalcType.SYMBOLIC)))
        assertEquals("0.5", TestSupport.text("0.25+0.25", EvalConfig(calcType = CalcType.DECIMAL)))
    }

    @Test
    fun `divmod operator`() {
        assertEquals("3 R 1", TestSupport.text("7 div 2"))
        assertEquals("14 R 2", TestSupport.text("100 div 7"))
        assertEquals("-4 R 1", TestSupport.text("-7 div 2"))
        assertEquals("3 R 1", TestSupport.text("7 ÷R 2"))
    }
}
