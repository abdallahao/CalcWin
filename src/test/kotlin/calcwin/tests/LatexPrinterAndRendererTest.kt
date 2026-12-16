package calcwin.tests

import calcwin.input.Parser
import calcwin.math.AngleMode
import calcwin.math.CalcType
import calcwin.math.EvalConfig
import calcwin.math.LatexPrinter
import calcwin.math.OutputFormat
import calcwin.platform.LatexRender
import calcwin.platform.LatexRenderer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LatexPrinterAndRendererTest {
    private fun ast(input: String): String = LatexPrinter.toLatex(Parser.parse(input))

    @Test
    fun `AST to LaTeX snapshots`() {
        assertEquals("\\frac{1}{2}", ast("1/2"))
        assertEquals("2x", ast("2x"))
        assertEquals("2\\pi", ast("2pi"))
        assertEquals("\\sin\\left(30\\right)", ast("sin(30)"))
        assertEquals("x^{2}", ast("x^2"))
        assertEquals("\\sqrt{2}", ast("sqrt(2)"))
        assertEquals("\\left|-3\\right|", ast("abs(-3)"))
        assertEquals("\\left(x + 1\\right)\\left(x - 1\\right)", ast("(x+1)(x-1)"))
        assertEquals("2^{3^{2}}", ast("2^3^2"))
        assertEquals("-2^{2}", ast("-2^2"))
        assertEquals("50\\%", ast("50%"))
        assertEquals("3!", ast("3!"))
        assertEquals("\\binom{5}{2}", ast("ncr(5,2)"))
        assertEquals("\\mathrm{atan2}\\left(1, 1\\right)", ast("atan2(1,1)"))
        assertEquals("\\log_{2}\\left(8\\right)", ast("log(8,2)"))
        assertEquals("\\ln\\left(e\\right)", ast("ln(e)"))
        assertEquals("\\frac{x + 1}{x - 1}", ast("(x+1)/(x-1)"))
        assertEquals("x \\times y", ast("x*y"))
        assertEquals("\\sin\\left(\\frac{\\pi}{6}\\right)", ast("sin(pi/6)"))
        assertEquals("\\arcsin\\left(0.5\\right)", ast("arcsin(0.5)"))
        assertEquals("2\\sqrt{2}", ast("2sqrt(2)"))
        assertEquals("\\frac{1}{2}i", ast("(1/2)i"))
    }

    @Test
    fun `result to LaTeX snapshots`() {
        assertEquals("\\frac{1}{2}", TestSupport.latex("1/2"))
        assertEquals("\\sqrt{2}", TestSupport.latex("sqrt(2)"))
        assertEquals("\\frac{7}{3}", TestSupport.latex("7/3"))
        assertEquals("2i", TestSupport.latex("(1+i)^2"))
        assertEquals("5 + i", TestSupport.latex("(2+3i)(1-i)"))
        assertEquals("\\frac{\\pi}{6}", TestSupport.latex("arcsin(0.5)", EvalConfig(angleMode = AngleMode.RAD)))
        assertEquals("12^{\\circ}30'0''", TestSupport.latex("12.5", EvalConfig(outputFormat = OutputFormat.DMS)))
        assertEquals("2\\frac{1}{3}", TestSupport.latex("7/3", EvalConfig(outputFormat = OutputFormat.MIXED_FRACTION)))
        assertEquals("50\\%", TestSupport.latex("1/2", EvalConfig(outputFormat = OutputFormat.PERCENT)))
        assertEquals("2^{2} \\cdot 3^{2}", TestSupport.latex("36", EvalConfig(outputFormat = OutputFormat.FACTOR_INTEGER)))
        assertEquals(
            "\\sqrt{2}\\angle 45^{\\circ}",
            TestSupport.latex("1+i", EvalConfig(outputFormat = OutputFormat.POLAR_COORDINATES)),
        )
        assertEquals("0.5", TestSupport.latex("sin(30)", EvalConfig(calcType = CalcType.DECIMAL)))
    }

    @Test
    fun `all printed LaTeX is accepted by JLaTeXMath`() {
        val renderer = LatexRenderer()
        val printerOutputs = listOf(
            "1/2", "2x", "2pi", "sin(30)", "x^2", "sqrt(2)", "abs(-3)", "(x+1)(x-1)", "2^3^2", "-2^2",
            "50%", "3!", "ncr(5,2)", "atan2(1,1)", "log(8,2)", "ln(e)", "(x+1)/(x-1)", "x*y", "sin(pi/6)",
            "arcsin(0.5)", "2sqrt(2)", "(1/2)i", "cbrt(8)", "2^100", "x^(2/3)", "1/(x+2)", "a+b*c",
        ).map { ast(it) }
        val results = listOf(
            "1/2" to EvalConfig(),
            "sqrt(2)" to EvalConfig(),
            "7/3" to EvalConfig(outputFormat = OutputFormat.MIXED_FRACTION),
            "(1+i)^2" to EvalConfig(),
            "(2+3i)(1-i)" to EvalConfig(),
            "arcsin(0.5)" to EvalConfig(angleMode = AngleMode.RAD),
            "1+i" to EvalConfig(outputFormat = OutputFormat.POLAR_COORDINATES),
            "12.5" to EvalConfig(outputFormat = OutputFormat.DMS),
            "36" to EvalConfig(outputFormat = OutputFormat.FACTOR_INTEGER),
            "1/2" to EvalConfig(outputFormat = OutputFormat.PERCENT),
            "7/2" to EvalConfig(outputFormat = OutputFormat.DIV_MOD),
        ).map { (input, cfg) ->
            val out = TestSupport.eval(input, cfg)
            assertTrue(out.ok, "eval failed for $input: ${out.error}")
            out.result!!.latex
        }
        val all = printerOutputs + results
        val failures = all.filter { latex ->
            renderer.renderSync(latex, 24f, 0xFF8FD3FF.toInt(), 1f, latex) !is LatexRender.Bitmap
        }
        assertTrue(failures.isEmpty(), "JLaTeXMath rejected: $failures")
    }

    @Test
    fun `renderer returns bitmap with dimensions and caches`() {
        val renderer = LatexRenderer()
        val first = renderer.renderSync("\\frac{1}{2}", 24f, 0xFF8FD3FF.toInt(), 1f, "1/2")
        assertTrue(first is LatexRender.Bitmap, "expected bitmap")
        first as LatexRender.Bitmap
        assertTrue(first.widthPx > 0 && first.heightPx > 0)
        assertEquals(1f, first.density)
        val second = renderer.renderSync("\\frac{1}{2}", 24f, 0xFF8FD3FF.toInt(), 1f, "1/2")
        assertTrue(second === first, "expected cache hit to return same object")
        assertEquals(1, renderer.cacheHits)
        assertEquals(1, renderer.cacheSize)
        renderer.clearCache()
        assertEquals(0, renderer.cacheSize)
    }

    @Test
    fun `renderer scales with density for HiDPI`() {
        val renderer = LatexRenderer()
        val one = renderer.renderSync("\\frac{1}{2}", 20f, 0xFF8FD3FF.toInt(), 1f, "1/2") as LatexRender.Bitmap
        val two = renderer.renderSync("\\frac{1}{2}", 20f, 0xFF8FD3FF.toInt(), 2f, "1/2") as LatexRender.Bitmap
        assertTrue(two.heightPx > one.heightPx, "2x bitmap should be taller: ${one.heightPx} vs ${two.heightPx}")
        assertEquals(2f, two.density)
        assertEquals(1f, one.density)
        // Different colour produces a different cache entry.
        val blue = renderer.renderSync("\\frac{1}{2}", 20f, 0xFF0000FF.toInt(), 1f, "1/2") as LatexRender.Bitmap
        assertNotNull(blue)
        assertTrue(renderer.cacheSize >= 3)
    }

    @Test
    fun `renderer falls back on invalid LaTeX`() {
        val renderer = LatexRenderer()
        val fallback = renderer.renderSync("\\notacommand{1}", 20f, 0xFF8FD3FF.toInt(), 1f, "plain fallback")
        assertTrue(fallback is LatexRender.Fallback)
        assertEquals("plain fallback", (fallback as LatexRender.Fallback).text)
        val empty = renderer.renderSync("   ", 20f, 0xFF8FD3FF.toInt(), 1f, "empty")
        assertTrue(empty is LatexRender.Fallback)
        assertEquals("empty", (empty as LatexRender.Fallback).text)
    }
}
