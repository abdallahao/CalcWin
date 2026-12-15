package calces.tests

import calces.math.StatMode
import calces.math.StatResult
import calces.math.StatRow
import calces.math.StatService
import calces.math.StatItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

class StatServiceTest {
    private val engine get() = TestSupport.engine
    private val service get() = StatService(engine)

    private fun compute(mode: StatMode, rows: List<StatRow>): StatResult {
        val out = service.compute(mode, rows)
        assertTrue(out.ok, "compute failed: ${out.error}")
        return out.result ?: error("no result")
    }

    private fun item(res: StatResult, label: String): StatItem {
        res.items.firstOrNull { it.label == label }?.let { return it }
        val reg = res.regression
        reg?.coefficients?.firstOrNull { it.label == label }?.let { return it }
        reg?.correlation?.takeIf { it.label == label }?.let { return it }
        reg?.rSquared?.takeIf { it.label == label }?.let { return it }
        error("missing item '$label' in ${res.items.map { it.label }} / ${reg?.coefficients?.map { it.label }}")
    }

    private fun num(res: StatResult, label: String): Double =
        item(res, label).text.toDoubleOrNull() ?: error("not numeric: ${item(res, label).text}")

    private fun assertNear(expected: Double, actual: Double, tol: Double = 1e-7) {
        assertTrue(abs(expected - actual) <= tol, "expected $expected but was $actual (tol $tol)")
    }

    private fun rows(vararg xs: Double): List<StatRow> = xs.map { StatRow(it.toString()) }

    @Test
    fun `one variable statistics match the app definitions`() {
        val res = compute(StatMode.ONE_VAR, rows(1.0, 2.0, 3.0, 4.0, 5.0))
        assertEquals(5, res.expandedCount)
        assertEquals("5", item(res, "n").text)
        assertEquals(15.0, num(res, "Σx"))
        assertEquals(55.0, num(res, "Σx²"))
        assertNear(3.0, num(res, "Mean x̄"))
        assertNear(sqrt(2.0), num(res, "Population σx"))
        assertNear(2.0, num(res, "Population σx²"))
        assertNear(sqrt(2.5), num(res, "Sample sx"))
        assertNear(2.5, num(res, "Sample sx²"))
        assertEquals(1.0, num(res, "Min x"))
        assertEquals(5.0, num(res, "Max x"))
        assertEquals(3.0, num(res, "Median"))
        assertEquals(1.5, num(res, "Q1"))
        assertEquals(4.5, num(res, "Q3"))
        // The app definitions compute the same median/quartiles for even counts too.
        val even = compute(StatMode.ONE_VAR, rows(1.0, 2.0, 3.0, 4.0))
        assertEquals(2.5, num(even, "Median"))
        assertEquals(1.5, num(even, "Q1"))
        assertEquals(3.5, num(even, "Q3"))
    }

    @Test
    fun `decimal data and frequency expansion`() {
        val res = compute(
            StatMode.ONE_VAR,
            listOf(StatRow("1.5", freq = "2"), StatRow("3.5", freq = "1"), StatRow("6", freq = "1")),
        )
        // Expanded data: 1.5, 1.5, 3.5, 6
        assertEquals(4, res.expandedCount)
        assertEquals(4.0, num(res, "n"))
        assertNear(3.125, num(res, "Mean x̄"))
        assertNear(2.5, num(res, "Median"))
        assertNear(1.5, num(res, "Q1"))
        assertNear(4.75, num(res, "Q3"))
        assertNear(1.5, num(res, "Min x"))
        assertNear(6.0, num(res, "Max x"))
        // population variance = ((1.5-3.125)^2*2 + (3.5-3.125)^2 + (6-3.125)^2)/4
        val mean = 3.125
        val pv = ((1.5 - mean) * (1.5 - mean) * 2 + (3.5 - mean) * (3.5 - mean) + (6 - mean) * (6 - mean)) / 4.0
        assertNear(pv, num(res, "Population σx²"))
        assertNear(sqrt(pv), num(res, "Population σx"))
        assertNear(pv * 4.0 / 3.0, num(res, "Sample sx²"))
    }

    @Test
    fun `two variable statistics include y sums mean and spread`() {
        val res = compute(
            StatMode.TWO_VAR,
            listOf(StatRow("1", "3"), StatRow("2", "5"), StatRow("3", "7"), StatRow("4", "9")),
        )
        assertNull(res.regression)
        assertEquals(24.0, num(res, "Σy"))
        assertEquals(164.0, num(res, "Σy²"))
        assertEquals(70.0, num(res, "Σxy"))
        assertNear(6.0, num(res, "Mean ȳ"))
        assertEquals(3.0, num(res, "Min y"))
        assertEquals(9.0, num(res, "Max y"))
        assertNear(sqrt(20.0 / 3.0), num(res, "Sample sy"))
        assertNear(sqrt(5.0), num(res, "Population σy"))
    }

    @Test
    fun `linear regression recovers slope and intercept`() {
        val res = compute(
            StatMode.LINEAR,
            listOf(StatRow("1", "3"), StatRow("2", "5"), StatRow("3", "7"), StatRow("4", "9")),
        )
        val reg = res.regression
        assertNotNull(reg)
        assertNear(2.0, num(res, "Slope (a)"))
        assertNear(1.0, num(res, "Intercept (b)"))
        assertEquals("1 + 2*x", reg!!.modelText)
        assertNear(1.0, num(res, "Correlation r"))
        assertNear(1.0, num(res, "r²"))
    }

    @Test
    fun `quadratic regression recovers a b c`() {
        // y = x^2 + 2x + 3
        val res = compute(
            StatMode.QUADRATIC,
            listOf(StatRow("1", "6"), StatRow("2", "11"), StatRow("3", "18"), StatRow("4", "27")),
        )
        val reg = res.regression
        assertNotNull(reg)
        assertNear(3.0, num(res, "Constant (a)"))
        assertNear(2.0, num(res, "x coefficient (b)"))
        assertNear(1.0, num(res, "x² coefficient (c)"))
        assertEquals("3 + 2*x + x^2", reg!!.modelText)
        assertNull(reg.correlation)
        assertNear(1.0, num(res, "r²"))
    }

    @Test
    fun `logarithmic regression fits a plus b ln x`() {
        val rows = (1..4).map { x ->
            val y = 2.0 + 3.0 * ln(x.toDouble())
            StatRow(x.toString(), y.toString())
        }
        val res = compute(StatMode.LOGARITHMIC, rows)
        assertNear(2.0, num(res, "A"), 1e-6)
        assertNear(3.0, num(res, "B"), 1e-6)
        assertEquals("2 + 3*ln(x)", res.regression!!.modelText)
        assertNear(1.0, num(res, "Correlation r"), 1e-6)
        assertNear(1.0, num(res, "r²"), 1e-6)
    }

    @Test
    fun `exponential and ab exponential regressions`() {
        val expRows = (1..4).map { x ->
            val y = 2.0 * Math.pow(3.0, x.toDouble())
            StatRow(x.toString(), y.toString())
        }
        val expRes = compute(StatMode.EXPONENTIAL, expRows)
        assertNear(2.0, num(expRes, "A"), 1e-5)
        assertNear(3.0, num(expRes, "B"), 1e-5)
        assertEquals("2*3^x", expRes.regression!!.modelText)
        assertNear(1.0, num(expRes, "r²"), 1e-5)

        val abRows = (1..4).map { x ->
            val y = 2.0 * exp(0.5 * x)
            StatRow(x.toString(), y.toString())
        }
        val abRes = compute(StatMode.AB_EXPONENTIAL, abRows)
        assertNear(2.0, num(abRes, "A"), 1e-5)
        assertNear(0.5, num(abRes, "B"), 1e-5)
        assertEquals("2*e^(0.5*x)", abRes.regression!!.modelText)
        assertNear(1.0, num(abRes, "r²"), 1e-5)
    }

    @Test
    fun `power and inverse regressions`() {
        // y = 2 x^2
        val powerRows = (1..4).map { x ->
            StatRow(x.toString(), (2.0 * x * x).toString())
        }
        val powerRes = compute(StatMode.POWER, powerRows)
        assertNear(2.0, num(powerRes, "A"), 1e-5)
        assertNear(2.0, num(powerRes, "B"), 1e-5)
        assertEquals("2*x^2", powerRes.regression!!.modelText)
        assertNear(1.0, num(powerRes, "r²"), 1e-5)

        // y = 1 + 2/x
        val inverseRows = (1..4).map { x ->
            StatRow(x.toString(), (1.0 + 2.0 / x).toString())
        }
        val inverseRes = compute(StatMode.INVERSE, inverseRows)
        assertNear(1.0, num(inverseRes, "A"), 1e-5)
        assertNear(2.0, num(inverseRes, "B"), 1e-5)
        assertEquals("1 + 2/x", inverseRes.regression!!.modelText)
        assertNear(1.0, num(inverseRes, "r²"), 1e-5)
    }

    @Test
    fun `rows are injected into Symja as data`() {
        val res = compute(
            StatMode.ONE_VAR,
            listOf(StatRow("1", freq = "2"), StatRow("3", freq = "1"), StatRow("5", freq = "1")),
        )
        assertEquals(4, res.expandedCount)
        // $data is set in the engine: 4 expanded rows of {x, 0}.
        val raw = engine.evaluateRaw("Length[\$data]")
        assertTrue(raw.ok, raw.error)
        assertEquals(4.0, raw.expr!!.evalDouble())
        assertNear(2.5, num(res, "Mean x̄")) // (1 + 1 + 3 + 5) / 4
    }

    @Test
    fun `invalid data and impossible regressions are rejected`() {
        assertFalse(service.compute(StatMode.ONE_VAR, emptyList()).ok)
        assertFalse(service.compute(StatMode.ONE_VAR, listOf(StatRow(""))).ok)
        assertFalse(service.compute(StatMode.ONE_VAR, listOf(StatRow("abc"))).ok)
        assertFalse(service.compute(StatMode.ONE_VAR, listOf(StatRow("1", freq = "0"))).ok)
        assertFalse(service.compute(StatMode.LINEAR, listOf(StatRow("1", "2"))).ok)
        assertTrue(service.compute(StatMode.LINEAR, listOf(StatRow("1", "2"), StatRow("2", "4"))).ok)
        assertFalse(service.compute(StatMode.QUADRATIC, listOf(StatRow("1", "2"), StatRow("2", "4"))).ok)
        assertFalse(service.compute(StatMode.TWO_VAR, listOf(StatRow("1", ""))).ok)
        // Domain constraints.
        assertFalse(service.compute(StatMode.LOGARITHMIC, listOf(StatRow("0", "2"), StatRow("1", "3"))).ok)
        assertFalse(service.compute(StatMode.EXPONENTIAL, listOf(StatRow("1", "-2"), StatRow("2", "3"))).ok)
        assertFalse(service.compute(StatMode.POWER, listOf(StatRow("1", "2"), StatRow("2", "-4"))).ok)
        assertFalse(service.compute(StatMode.INVERSE, listOf(StatRow("0", "2"), StatRow("1", "3"))).ok)
        val err = service.compute(StatMode.QUADRATIC, listOf(StatRow("1", "2"), StatRow("2", "4")))
        assertFalse(err.ok)
        assertTrue(err.error!!.contains("at least 3"), err.error)
    }
}
