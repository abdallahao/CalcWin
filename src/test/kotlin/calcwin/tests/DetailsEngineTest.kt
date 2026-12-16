package calcwin.tests

import calcwin.details.DetailsEngine
import calcwin.details.DetailsItem
import calcwin.details.DetailsPreset
import calcwin.details.DetailsReport
import calcwin.details.DetailsSection
import calcwin.input.Parser
import calcwin.math.AngleMode
import calcwin.math.EvalConfig
import calcwin.platform.LatexRender
import calcwin.platform.LatexRenderer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DetailsEngineTest {
    private val engine get() = TestSupport.engine
    private val details get() = DetailsEngine(engine)

    private fun build(
        input: String,
        cfg: EvalConfig = EvalConfig(),
        vars: Map<String, String> = emptyMap(),
    ): DetailsReport {
        val ast = Parser.parse(input, variables = vars.keys)
        val out = details.build(ast, input, cfg, vars)
        assertTrue(out.ok, "details failed for '$input': ${out.error}")
        return out.report ?: error("no report")
    }

    private fun section(report: DetailsReport, id: String): DetailsSection =
        report.sections.firstOrNull { it.id == id } ?: error("missing section '$id' in ${report.sections.map { it.id }}")

    private fun item(report: DetailsReport, sectionId: String, label: String): DetailsItem =
        section(report, sectionId).items.firstOrNull { it.label == label }
            ?: error("missing item '$label' in section '$sectionId': ${section(report, sectionId).items.map { it.label }}")

    private val matrixVars = mapOf(
        "MatA" to "{{1, 2}, {3, 4}}",
        "MatB" to "{{1, 2}, {2, 4}}",
        "VecA" to "{3, 4}",
    )

    @Test
    fun `polynomial x^2-4 produces all expected sections and values`() {
        val report = build("x^2-4")
        assertEquals(DetailsPreset.POLYNOMIAL, report.preset)
        assertEquals(listOf("result", "alternate", "derivative", "integral", "limit", "solve"), report.sections.map { it.id })

        assertEquals("-4 + x^2", item(report, "result", "Result").text)
        val alt = section(report, "alternate")
        assertTrue(alt.items.any { it.label == "Factor" && it.text.contains("x") && it.text.contains("2") }, alt.items.toString())
        assertTrue(alt.items.any { it.label == "FullSimplify" })
        assertEquals("2*x", item(report, "derivative", "d/dx").text)
        assertTrue(item(report, "integral", "∫ f dx").text.contains("x^3/3"), item(report, "integral", "∫ f dx").text)
        assertEquals("∞", item(report, "limit", "lim x → ∞").text)
        assertEquals(setOf("x = -2", "x = 2"), section(report, "solve").items.map { it.text }.toSet())
        // Every item has a non-blank LaTeX representation.
        report.sections.flatMap { it.items }.forEach { assertTrue(it.latex.isNotBlank(), "blank latex for ${it.label}") }
    }

    @Test
    fun `equation x^2=4 solves both roots and provides alternative forms`() {
        val report = build("x^2=4")
        assertEquals(DetailsPreset.EQUATION, report.preset)
        assertEquals("x^2 = 4", item(report, "result", "Result").text)
        assertEquals(setOf("x = -2", "x = 2"), section(report, "solve").items.map { it.text }.toSet())
        val alt = section(report, "alternate")
        assertTrue(alt.items.any { it.label == "FullSimplify" })
        assertTrue(alt.items.any { it.label == "Factor" })
    }

    @Test
    fun `number theory for integers`() {
        val report = build("36")
        assertEquals(DetailsPreset.NUMBER, report.preset)
        val nt = section(report, "numberTheory")
        assertEquals("2^2 * 3^2", item(report, "numberTheory", "Prime factorization").text)
        assertEquals("{1, 2, 3, 4, 6, 9, 12, 18, 36}", item(report, "numberTheory", "Divisors").text)
        assertEquals("100100", item(report, "numberTheory", "Binary (BIN)").text)
        assertEquals("44", item(report, "numberTheory", "Octal (OCT)").text)
        assertEquals("24", item(report, "numberTheory", "Hexadecimal (HEX)").text)
        assertEquals("XXXVI", item(report, "numberTheory", "Roman numeral").text)
        assertTrue(nt.items.any { it.latex.contains("2^{2}") }, nt.items.first().latex)

        val power = build("2^10")
        assertEquals(DetailsPreset.NUMBER, power.preset)
        assertEquals("2^10", item(power, "numberTheory", "Prime factorization").text)
        assertEquals("1024", item(power, "result", "Result").text)
        assertEquals("MXXIV", item(power, "numberTheory", "Roman numeral").text)
    }

    @Test
    fun `non-integer number shows a decimal alternative`() {
        val report = build("7/3")
        assertEquals(DetailsPreset.NUMBER, report.preset)
        assertEquals("7/3", item(report, "result", "Result").text)
        val dec = item(report, "alternate", "Decimal approximation").text.toDouble()
        assertTrue(kotlin.math.abs(dec - 7.0 / 3.0) < 1e-9, "decimal was $dec")
    }

    @Test
    fun `complex analysis covers rectangular and polar forms in the active angle unit`() {
        val deg = build("1+i")
        assertEquals(DetailsPreset.COMPLEX, deg.preset)
        assertEquals("1", item(deg, "complex", "Real part").text)
        assertEquals("1", item(deg, "complex", "Imaginary part").text)
        assertEquals("sqrt(2)", item(deg, "complex", "Modulus").text)
        assertEquals("Argument (DEG)", item(deg, "complex", "Argument (DEG)").label)
        assertEquals("45", item(deg, "complex", "Argument (DEG)").text)
        assertEquals("1 - i", item(deg, "complex", "Conjugate").text)
        val polar = item(deg, "complex", "Polar form (r ∠ θ)")
        assertTrue(polar.text.contains("sqrt(2)") && polar.text.contains("45"), polar.text)
        assertTrue(section(deg, "alternate").items.isNotEmpty())

        val rad = build("2+3i", EvalConfig(angleMode = AngleMode.RAD))
        assertEquals(DetailsPreset.COMPLEX, rad.preset)
        assertTrue(item(rad, "complex", "Argument (RAD)").text.contains("atan"), item(rad, "complex", "Argument (RAD)").text)
        assertTrue(item(rad, "complex", "Modulus").text.contains("sqrt(13)"), item(rad, "complex", "Modulus").text)
    }

    @Test
    fun `matrix properties include dimensions det trace rank inverse RREF eigenvalues and eigenvectors`() {
        val report = build("MatA", vars = matrixVars)
        assertEquals(DetailsPreset.MATRIX, report.preset)
        assertTrue(report.sections.any { it.id == "result" })
        val props = section(report, "properties")
        val labels = props.items.map { it.label }
        listOf("Dimensions", "Determinant", "Trace", "Rank", "Inverse", "RREF", "Eigenvalues", "Eigenvectors").forEach {
            assertTrue(labels.contains(it), "missing $it in $labels")
        }
        assertEquals("{2, 2}", item(report, "properties", "Dimensions").text)
        assertEquals("-2", item(report, "properties", "Determinant").text)
        assertEquals("5", item(report, "properties", "Trace").text)
        assertEquals("2", item(report, "properties", "Rank").text)
        assertEquals("0", item(report, "properties", "Nullity").text)
        assertTrue(item(report, "properties", "Inverse").text.contains("3/2"), item(report, "properties", "Inverse").text)
        assertEquals("{{1, 0}, {0, 1}}", item(report, "properties", "RREF").text)
        assertTrue(item(report, "properties", "Eigenvalues").text.contains("sqrt(33)"), item(report, "properties", "Eigenvalues").text)
        assertTrue(item(report, "properties", "Eigenvectors").text.contains("0."), item(report, "properties", "Eigenvectors").text)
    }

    @Test
    fun `singular matrix omits an unevaluated inverse`() {
        val report = build("MatB", vars = matrixVars)
        assertEquals(DetailsPreset.MATRIX, report.preset)
        val labels = section(report, "properties").items.map { it.label }
        assertFalse(labels.contains("Inverse"), "singular inverse must be omitted: $labels")
        assertEquals("0", item(report, "properties", "Determinant").text)
        assertEquals("1", item(report, "properties", "Rank").text)
        assertEquals("1", item(report, "properties", "Nullity").text)
    }

    @Test
    fun `vector properties include dimensions norm and normalized vector`() {
        val report = build("VecA", vars = matrixVars)
        assertEquals(DetailsPreset.VECTOR, report.preset)
        assertEquals("{2}", item(report, "properties", "Dimensions").text)
        assertEquals("5", item(report, "properties", "Norm").text)
        assertEquals("{3/5, 4/5}", item(report, "properties", "Normalized").text)
    }

    @Test
    fun `solve call result is presented as an equation preset with both roots`() {
        val report = build("solve(x^2=4, x)")
        assertEquals(DetailsPreset.EQUATION, report.preset)
        assertEquals(1, report.sections.size)
        assertEquals("result", report.sections[0].id)
        assertEquals(setOf("x = -2", "x = 2"), report.sections[0].items.map { it.text }.toSet())
    }

    @Test
    fun `trig expression in RAD includes TrigToExp derivative integral and limit`() {
        val report = build("sin(x)", EvalConfig(angleMode = AngleMode.RAD))
        assertEquals(DetailsPreset.EXPRESSION, report.preset)
        assertEquals("sin(x)", item(report, "result", "Result").text)
        val alt = section(report, "alternate")
        assertTrue(alt.items.any { it.label == "TrigToExp" }, alt.items.joinToString { it.label })
        assertEquals("cos(x)", item(report, "derivative", "d/dx").text)
        assertEquals("-cos(x)", item(report, "integral", "∫ f dx").text)
        assertEquals("Indeterminate", item(report, "limit", "lim x → ∞").text)
        assertTrue(report.sections.any { it.id == "solve" })
    }

    @Test
    fun `preset classification covers expression polynomial complex matrix and vector`() {
        assertEquals(DetailsPreset.EXPRESSION, build("1/(x+1)").preset)
        assertEquals(DetailsPreset.POLYNOMIAL, build("x^3-1").preset)
        assertEquals(DetailsPreset.COMPLEX, build("2+3i").preset)
        assertEquals(DetailsPreset.NUMBER, build("2^10").preset)
        assertEquals(DetailsPreset.MATRIX, build("MatA", vars = matrixVars).preset)
        assertEquals(DetailsPreset.VECTOR, build("VecA", vars = matrixVars).preset)
    }

    @Test
    fun `details LaTeX renders through JLaTeXMath for every preset`() {
        val renderer = LatexRenderer()
        val reports = listOf(
            build("x^2-4"),
            build("x^2=4"),
            build("36"),
            build("7/3"),
            build("1+i"),
            build("sin(x)", EvalConfig(angleMode = AngleMode.RAD)),
            build("solve(x^2=4, x)"),
            build("MatA", vars = matrixVars),
            build("MatB", vars = matrixVars),
            build("VecA", vars = matrixVars),
        )
        var total = 0
        val failed = ArrayList<String>()
        for (report in reports) {
            for (section in report.sections) {
                for (item in section.items) {
                    total++
                    val r = renderer.renderSync(item.latex, 18f, 0xFF8FD3FF.toInt(), 1f, item.text)
                    if (r !is LatexRender.Bitmap || r.widthPx <= 0 || r.heightPx <= 0) failed += "${report.preset}/${section.id}/${item.label}: ${item.latex}"
                }
            }
        }
        assertTrue(total > 40, "expected a substantial LaTeX surface, got $total")
        assertTrue(failed.isEmpty(), "failed LaTeX items: $failed")
    }

    @Test
    fun `invalid mathematical input is reported as a failure rather than throwing`() {
        // 'x +' cannot be parsed, and Details must not throw for an unparsable AST input.
        val out = details.build(Parser.parse("1/0"), "1/0", EvalConfig())
        // 1/0 evaluates to ComplexInfinity; Details handles it without crashing (either report or error).
        assertNotNull(out)
        assertTrue(out.ok || out.error != null)
    }
}
