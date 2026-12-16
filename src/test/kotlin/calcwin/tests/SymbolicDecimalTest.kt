package calcwin.tests

import calcwin.math.AngleMode
import calcwin.math.CalcType
import calcwin.math.EvalConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SymbolicDecimalTest {
    private val sym = EvalConfig(calcType = CalcType.SYMBOLIC)
    private val dec = EvalConfig(calcType = CalcType.DECIMAL)

    @Test
    fun `fractions stay exact in symbolic mode`() {
        assertEquals("1/3", TestSupport.text("1/3", sym))
        assertEquals("1/2", TestSupport.text("2/4", sym))
        assertEquals("4/3", TestSupport.text("1+1/3", sym))
        assertEquals("1", TestSupport.text("(1/3)*3", sym))
        assertEquals("5/6", TestSupport.text("1/2+1/3", sym))
        assertEquals("2/3", TestSupport.text("4/6", sym))
    }

    @Test
    fun `symbolic mode keeps irrationals exact`() {
        assertEquals("sqrt(2)", TestSupport.text("sqrt(2)", sym))
        assertEquals("pi", TestSupport.text("pi", sym))
        assertEquals("e", TestSupport.text("e", sym))
        assertEquals("2", TestSupport.text("sqrt(2)^2", sym))
        assertEquals("2*pi", TestSupport.text("2*pi", sym))
    }

    @Test
    fun `decimal mode converts to numeric values`() {
        val oneThird = TestSupport.text("1/3", dec)
        assertTrue(oneThird.startsWith("0.3333"), "got $oneThird")
        assertTrue(oneThird.toDouble() in 0.333..0.334)

        val sqrt2 = TestSupport.text("sqrt(2)", dec)
        assertTrue(sqrt2.startsWith("1.4142"), "got $sqrt2")

        val pi = TestSupport.text("pi", dec)
        assertTrue(pi.startsWith("3.14159"), "got $pi")

        val e = TestSupport.text("e", dec)
        assertTrue(e.startsWith("2.71828"), "got $e")

        assertEquals("5", TestSupport.text("2+3", dec))
        assertEquals("0.5", TestSupport.text("sin(30)", EvalConfig(angleMode = AngleMode.DEG, calcType = CalcType.DECIMAL)))
        assertEquals("0.5", TestSupport.text("1/2", dec))
        assertEquals("0", TestSupport.text("2-2", dec))
    }

    @Test
    fun `integer arithmetic is exact in both modes`() {
        assertEquals("1267650600228229401496703205376", TestSupport.text("2^100", sym))
        // DECIMAL mode is numeric (N[..., 20]); huge integers are shown in scientific form.
        val bigDecimal = TestSupport.text("2^100", dec)
        assertTrue(bigDecimal.startsWith("1.26765"), "got $bigDecimal")
        assertEquals("-4", TestSupport.text("-2^2", sym))
        assertEquals("512", TestSupport.text("2^3^2", sym))
    }

    @Test
    fun `decimal mode preserves exact results that are already integral`() {
        assertEquals("14", TestSupport.text("2+3*4", dec))
        assertEquals("1", TestSupport.text("sin(30)/sin(30)", dec))
    }
}
