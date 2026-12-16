package calcwin.tests

import calcwin.math.AngleMode
import calcwin.math.CalcType
import calcwin.math.EvalConfig
import calcwin.math.TableResult
import calcwin.math.TableService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TableServiceTest {
    private val engine get() = TestSupport.engine
    private val service get() = TableService(engine)

    private fun generate(
        f: String,
        g: String? = null,
        start: String = "1",
        end: String = "5",
        step: String = "1",
        cfg: EvalConfig = EvalConfig(),
    ): TableResult {
        val out = service.generate(f, g, start, end, step, cfg)
        assertTrue(out.ok, "table failed: ${out.error}")
        return out.result ?: error("no result")
    }

    @Test
    fun `quadratic table with optional g and CSV export`() {
        val table = generate("x^2", "2x", "1", "5", "1")
        assertEquals(5, table.rows.size)
        assertEquals(listOf("1", "2", "3", "4", "5"), table.rows.map { it.x.text })
        assertEquals(listOf("1", "4", "9", "16", "25"), table.rows.map { it.f.text })
        assertEquals(listOf("2", "4", "6", "8", "10"), table.rows.map { it.g?.text })
        assertEquals(listOf("1", "4", "9", "16", "25"), table.rows.map { it.f.latex })
        assertEquals("x,f(x),g(x)\n1,1,2\n2,4,4\n3,9,6\n4,16,8\n5,25,10", table.csv)
        assertEquals("x^2", table.fExpression)
        assertEquals("2x", table.gExpression)
        assertNotEquals("", table.rows.first().f.latex)
    }

    @Test
    fun `table without g uses a two-column CSV`() {
        val table = generate("2x+1", null, "1", "3", "1")
        assertEquals(3, table.rows.size)
        assertNull(table.gExpression)
        assertTrue(table.rows.all { it.g == null })
        assertEquals("x,f(x)\n1,3\n2,5\n3,7", table.csv)
    }

    @Test
    fun `angle mode applies to f and g`() {
        val deg = generate("sin(x)", "cos(x)", "0", "90", "30", EvalConfig(angleMode = AngleMode.DEG))
        assertEquals(listOf("0", "30", "60", "90"), deg.rows.map { it.x.text })
        assertEquals("0", deg.rows[0].f.text)
        assertEquals("1/2", deg.rows[1].f.text)
        assertEquals("1", deg.rows[3].f.text)
        assertEquals("1", deg.rows[0].g?.text)
        assertEquals("0", deg.rows[3].g?.text)
    }

    @Test
    fun `negative and fractional steps`() {
        val down = generate("x^2", null, "3", "-1", "-1")
        assertEquals(listOf("3", "2", "1", "0", "-1"), down.rows.map { it.x.text })
        assertEquals(listOf("9", "4", "1", "0", "1"), down.rows.map { it.f.text })
        // DECIMAL mode keeps fractional steps in decimal form (SYMBOLIC would show 1/2 for x/2 at x=1).
        val half = generate("x^2", "x/2", "0", "1", "0.5", EvalConfig(calcType = CalcType.DECIMAL))
        assertEquals(listOf("0", "0.5", "1"), half.rows.map { it.x.text })
        assertEquals(listOf("0", "0.25", "1"), half.rows.map { it.f.text })
        assertEquals(listOf("0", "0.25", "0.5"), half.rows.map { it.g?.text })
    }

    @Test
    fun `range bounds may be numeric expressions`() {
        val table = generate("x", null, "1/2", "2", "1/2")
        assertEquals(listOf("0.5", "1", "1.5", "2"), table.rows.map { it.x.text })
        assertEquals(listOf("0.5", "1", "1.5", "2"), table.rows.map { it.f.text })
    }

    @Test
    fun `invalid table requests return clear errors`() {
        assertFalse(service.generate("", null, "1", "5", "1", EvalConfig()).ok)
        assertFalse(service.generate("x +", null, "1", "5", "1", EvalConfig()).ok)
        assertFalse(service.generate("x", null, "1", "5", "0", EvalConfig()).ok)
        assertFalse(service.generate("x", null, "5", "1", "1", EvalConfig()).ok)
        assertFalse(service.generate("x", null, "1", "500", "1", EvalConfig()).ok)
        assertFalse(service.generate("x", null, "abc", "5", "1", EvalConfig()).ok)
        // A negative step in the right direction is valid.
        assertTrue(service.generate("x", null, "5", "1", "-1", EvalConfig()).ok)
        val tooMany = service.generate("x", null, "1", "500", "1", EvalConfig())
        assertTrue(tooMany.error!!.contains("Too many rows"), tooMany.error)
    }

    @Test
    fun `every row cell has a non-blank latex representation`() {
        val table = generate("sqrt(x)", "abs(x-2)", "0", "4", "1")
        assertEquals(5, table.rows.size)
        table.rows.forEach { row ->
            assertTrue(row.x.text.isNotBlank(), "x text")
            assertTrue(row.f.latex.isNotBlank(), "f latex")
            assertTrue(row.g?.latex?.isNotBlank() == true, "g latex")
        }
        // sqrt(0)=0, sqrt(1)=1, sqrt(4)=2.
        assertEquals("0", table.rows[0].f.text)
        assertEquals("1", table.rows[1].f.text)
        assertEquals("2", table.rows[4].f.text)
    }
}
