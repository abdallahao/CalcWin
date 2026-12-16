package calcwin.tests

import calcwin.math.AngleMode
import calcwin.math.CalcType
import calcwin.math.EvalConfig
import calcwin.math.OutputFormat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FormattingTest {
    private fun cfg(
        format: OutputFormat,
        type: CalcType = CalcType.SYMBOLIC,
        mode: AngleMode = AngleMode.DEG,
    ) = EvalConfig(angleMode = mode, calcType = type, outputFormat = format)

    @Test
    fun `DMS formatting`() {
        assertEquals("12°30'0\"", TestSupport.text("12.5", cfg(OutputFormat.DMS)))
        assertEquals("0°20'0\"", TestSupport.text("1/3", cfg(OutputFormat.DMS)))
        assertEquals("-12°30'0\"", TestSupport.text("-12.5", cfg(OutputFormat.DMS)))
        assertEquals("30°30'30\"", TestSupport.text("30 + 30/60 + 30/3600", cfg(OutputFormat.DMS)))
        assertEquals("1°51'36\"", TestSupport.text("1 + 51/60 + 36/3600", cfg(OutputFormat.DMS)))
        assertEquals("45°0'0\"", TestSupport.text("45", cfg(OutputFormat.DMS)))
        assertEquals("12^{\\circ}30'0''", TestSupport.latex("12.5", cfg(OutputFormat.DMS)))
    }

    @Test
    fun `DMS falls back for symbolic results`() {
        assertEquals("x", TestSupport.text("x", cfg(OutputFormat.DMS)))
    }

    @Test
    fun `mixed fraction formatting`() {
        assertEquals("2 1/3", TestSupport.text("7/3", cfg(OutputFormat.MIXED_FRACTION)))
        assertEquals("-2 1/3", TestSupport.text("-7/3", cfg(OutputFormat.MIXED_FRACTION)))
        assertEquals("1 1/3", TestSupport.text("4/3", cfg(OutputFormat.MIXED_FRACTION)))
        assertEquals("3/4", TestSupport.text("3/4", cfg(OutputFormat.MIXED_FRACTION)))
        assertEquals("5", TestSupport.text("5", cfg(OutputFormat.MIXED_FRACTION)))
        assertEquals("2\\frac{1}{3}", TestSupport.latex("7/3", cfg(OutputFormat.MIXED_FRACTION)))
        assertEquals("-2\\frac{1}{3}", TestSupport.latex("-7/3", cfg(OutputFormat.MIXED_FRACTION)))
        assertEquals("\\frac{3}{4}", TestSupport.latex("3/4", cfg(OutputFormat.MIXED_FRACTION)))
        // Terminating decimals are converted to exact mixed fractions.
        assertEquals("2 1/2", TestSupport.text("2.5", cfg(OutputFormat.MIXED_FRACTION)))
        assertEquals("3/4", TestSupport.text("0.75", cfg(OutputFormat.MIXED_FRACTION)))
        assertEquals("-1/2", TestSupport.text("-0.5", cfg(OutputFormat.MIXED_FRACTION)))
    }

    @Test
    fun `percent formatting`() {
        assertEquals("50%", TestSupport.text("1/2", cfg(OutputFormat.PERCENT)))
        assertEquals("25%", TestSupport.text("1/4", cfg(OutputFormat.PERCENT)))
        assertEquals("100%", TestSupport.text("1", cfg(OutputFormat.PERCENT)))
        assertEquals("-50%", TestSupport.text("-1/2", cfg(OutputFormat.PERCENT)))
        assertEquals("12.5%", TestSupport.text("0.125", cfg(OutputFormat.PERCENT)))
        assertEquals("50%", TestSupport.text("0.5", cfg(OutputFormat.PERCENT)))
        assertEquals("150%", TestSupport.text("1+1/2", cfg(OutputFormat.PERCENT)))
        assertEquals("50\\%", TestSupport.latex("1/2", cfg(OutputFormat.PERCENT)))
        assertEquals("12.5\\%", TestSupport.latex("0.125", cfg(OutputFormat.PERCENT)))
        // Non-integral percentages are shown in decimal form (12.5%), in either output type.
        assertEquals("12.5%", TestSupport.text("1/8", cfg(OutputFormat.PERCENT)))
        assertEquals("12.5%", TestSupport.text("1/8", cfg(OutputFormat.PERCENT, CalcType.DECIMAL)))
        // The percent operator composes with the percent output format.
        assertEquals("50%", TestSupport.text("50%", cfg(OutputFormat.PERCENT)))
        assertEquals("1/2", TestSupport.text("50%", cfg(OutputFormat.NORMAL)))
        assertEquals("0.5", TestSupport.text("50%", cfg(OutputFormat.NORMAL, CalcType.DECIMAL)))
    }

    @Test
    fun `prime factorization formatting`() {
        assertEquals("2^2 * 3^2", TestSupport.text("36", cfg(OutputFormat.FACTOR_INTEGER)))
        assertEquals("2^2 * 5^2", TestSupport.text("100", cfg(OutputFormat.FACTOR_INTEGER)))
        assertEquals("7", TestSupport.text("7", cfg(OutputFormat.FACTOR_INTEGER)))
        assertEquals("-2^2 * 3", TestSupport.text("-12", cfg(OutputFormat.FACTOR_INTEGER)))
        assertEquals("2 * 3 * 5 * 7", TestSupport.text("210", cfg(OutputFormat.FACTOR_INTEGER)))
        assertEquals("2^10", TestSupport.text("1024", cfg(OutputFormat.FACTOR_INTEGER)))
        assertEquals("1", TestSupport.text("1", cfg(OutputFormat.FACTOR_INTEGER)))
        assertEquals("0", TestSupport.text("0", cfg(OutputFormat.FACTOR_INTEGER)))
        assertEquals("-1", TestSupport.text("-1", cfg(OutputFormat.FACTOR_INTEGER)))
        assertEquals("2^{2} \\cdot 3^{2}", TestSupport.latex("36", cfg(OutputFormat.FACTOR_INTEGER)))
        assertEquals("-2^{2} \\cdot 3", TestSupport.latex("-12", cfg(OutputFormat.FACTOR_INTEGER)))
        // Non-integers fall back to normal formatting.
        assertEquals("7/2", TestSupport.text("7/2", cfg(OutputFormat.FACTOR_INTEGER)))
        assertEquals("x", TestSupport.text("x", cfg(OutputFormat.FACTOR_INTEGER)))
    }

    @Test
    fun `quotient and remainder formatting`() {
        assertEquals("3 R 1", TestSupport.text("7/2", cfg(OutputFormat.DIV_MOD)))
        assertEquals("-4 R 1", TestSupport.text("-7/2", cfg(OutputFormat.DIV_MOD)))
        assertEquals("3 R 0", TestSupport.text("9/3", cfg(OutputFormat.DIV_MOD)))
        assertEquals("7/2", TestSupport.text("7/2", cfg(OutputFormat.NORMAL)))
        // The divmod operator works in any output format.
        assertEquals("3 R 1", TestSupport.text("7 div 2", cfg(OutputFormat.NORMAL)))
        assertEquals("14 R 2", TestSupport.text("100 div 7", cfg(OutputFormat.NORMAL)))
        assertEquals("3\\ \\mathrm{R}\\ 1", TestSupport.latex("7/2", cfg(OutputFormat.DIV_MOD)))
    }
}
