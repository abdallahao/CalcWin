package calcwin.tests

import calcwin.math.AngleMode
import calcwin.math.CalcType
import calcwin.math.EvalConfig
import calcwin.math.OutputFormat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ComplexAndPolarTest {
    private fun cfg(
        mode: AngleMode = AngleMode.DEG,
        format: OutputFormat = OutputFormat.NORMAL,
        type: CalcType = CalcType.SYMBOLIC,
    ) = EvalConfig(angleMode = mode, calcType = type, outputFormat = format)

    @Test
    fun `complex arithmetic in a plus bi form`() {
        assertEquals("2*i", TestSupport.text("(1+i)^2", cfg()))
        assertEquals("5 + i", TestSupport.text("(2+3*i)*(1-i)", cfg()))
        assertEquals("-1", TestSupport.text("i^2", cfg()))
        assertEquals("-i", TestSupport.text("1/i", cfg()))
        assertEquals("i", TestSupport.text("sqrt(-1)", cfg()))
        assertEquals("i", TestSupport.text("(1+i)/(1-i)", cfg()))
        assertEquals("3 + 4*i", TestSupport.text("3+4i", cfg()))
        assertEquals("2*i", TestSupport.text("(1+i)^2", cfg(format = OutputFormat.COMPLEX)))
    }

    @Test
    fun `complex latex output`() {
        assertEquals("2i", TestSupport.latex("(1+i)^2", cfg()))
        assertEquals("5 + i", TestSupport.latex("(2+3*i)*(1-i)", cfg()))
        assertEquals("1 + i", TestSupport.latex("1+i", cfg()))
        assertEquals("2i", TestSupport.latex("2i", cfg()))
    }

    @Test
    fun `polar coordinates in degrees`() {
        val out = TestSupport.eval("1+i", cfg(format = OutputFormat.POLAR_COORDINATES))
        assertTrue(out.ok, out.error)
        assertEquals("sqrt(2) ∠ 45°", out.result?.text)
        assertEquals("\\sqrt{2}\\angle 45^{\\circ}", out.result?.latex)

        assertEquals("2 ∠ 90°", TestSupport.text("2i", cfg(format = OutputFormat.POLAR_COORDINATES)))
        assertEquals("1 ∠ 180°", TestSupport.text("-1", cfg(format = OutputFormat.POLAR_COORDINATES)))
        assertEquals("2 ∠ 90°", TestSupport.text("(1+i)^2", cfg(format = OutputFormat.POLAR_COORDINATES)))
    }

    @Test
    fun `polar coordinates in radians and gradians`() {
        assertEquals(
            "sqrt(2) ∠ pi/4",
            TestSupport.text("1+i", cfg(AngleMode.RAD, OutputFormat.POLAR_COORDINATES)),
        )
        assertEquals(
            "sqrt(2) ∠ 50 grad",
            TestSupport.text("1+i", cfg(AngleMode.GRAD, OutputFormat.POLAR_COORDINATES)),
        )
        assertEquals(
            "\\sqrt{2}\\angle \\frac{\\pi}{4}",
            TestSupport.latex("1+i", cfg(AngleMode.RAD, OutputFormat.POLAR_COORDINATES)),
        )
        assertEquals(
            "\\sqrt{2}\\angle 50\\,\\mathrm{grad}",
            TestSupport.latex("1+i", cfg(AngleMode.GRAD, OutputFormat.POLAR_COORDINATES)),
        )
    }

    @Test
    fun `polar with decimal output`() {
        val text = TestSupport.text(
            "1+i",
            cfg(AngleMode.DEG, OutputFormat.POLAR_COORDINATES, CalcType.DECIMAL),
        )
        assertTrue(text.startsWith("1.4142"), "got $text")
        assertTrue(text.contains("∠ 45"), "got $text")
    }

    @Test
    fun `real results also work in polar format`() {
        assertEquals("2 ∠ 0°", TestSupport.text("2", cfg(format = OutputFormat.POLAR_COORDINATES)))
        assertEquals("4 ∠ 0°", TestSupport.text("4", cfg(format = OutputFormat.POLAR_COORDINATES)))
    }
}
