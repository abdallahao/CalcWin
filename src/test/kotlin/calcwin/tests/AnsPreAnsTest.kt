package calcwin.tests

import calcwin.math.EvalConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class AnsPreAnsTest {
    private val engine get() = TestSupport.engine

    @BeforeEach
    fun reset() {
        engine.resetAns()
    }

    @Test
    fun `Ans and PreAns track the last two results`() {
        assertNull(engine.ansExpression)
        assertNull(engine.preAnsExpression)

        assertEquals("5", TestSupport.text("2+3"))
        assertEquals("5", engine.ansExpression)
        assertNull(engine.preAnsExpression)

        assertEquals("10", TestSupport.text("Ans*2"))
        assertEquals("10", engine.ansExpression)
        assertEquals("5", engine.preAnsExpression)

        assertEquals("6", TestSupport.text("PreAns+1"))
        assertEquals("6", engine.ansExpression)
        assertEquals("10", engine.preAnsExpression)

        assertEquals("6", TestSupport.text("Ans"))
    }

    @Test
    fun `Ans preserves symbolic results`() {
        assertEquals("1/3", TestSupport.text("1/3"))
        assertEquals("1/3", engine.ansExpression)
        assertEquals("1", TestSupport.text("Ans*3"))
        assertEquals("1", TestSupport.text("Ans"))
    }

    @Test
    fun `unset Ans and PreAns remain symbolic`() {
        assertEquals("Ans", TestSupport.text("Ans"))
        engine.resetAns()
        assertEquals("PreAns", TestSupport.text("PreAns"))
        engine.resetAns()
        val plus = TestSupport.text("Ans+1")
        assertTrue(plus.contains("Ans"), "expected symbolic Ans in: $plus")
    }

    @Test
    fun `Ans is substituted after angle and decimal modes`() {
        assertEquals("1/2", TestSupport.text("sin(30)"))
        assertEquals("1/2", engine.ansExpression)
        assertEquals("1", TestSupport.text("Ans*2"))
        // A numeric result becomes the next Ans; Ans can be reused in another mode.
        assertEquals("0.5", TestSupport.text("1/2", EvalConfig(calcType = calcwin.math.CalcType.DECIMAL)))
        val reused = TestSupport.text("Ans*2")
        assertTrue(reused == "1" || reused.startsWith("1."), "expected ~1, got $reused")
    }

    @Test
    fun `errors do not overwrite Ans`() {
        assertEquals("5", TestSupport.text("2+3"))
        val failed = engine.evaluateSymja("1 +", timeoutMsOverride = 5_000)
        assertTrue(!failed.ok)
        assertEquals("5", engine.ansExpression)
        assertEquals("5", TestSupport.text("Ans"))
        // A parse error never reaches the engine and therefore also keeps Ans.
        assertEquals("5", TestSupport.text("Ans+0"))
    }

    @Test
    fun `resetAns clears both slots`() {
        TestSupport.text("2+3")
        TestSupport.text("Ans*2")
        assertEquals("10", engine.ansExpression)
        assertEquals("5", engine.preAnsExpression)
        engine.resetAns()
        assertNull(engine.ansExpression)
        assertNull(engine.preAnsExpression)
        assertEquals("Ans", TestSupport.text("Ans"))
    }
}
