package calces.tests

import calces.math.EvalOutcome
import calces.math.SymjaEngine
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EngineTimeoutErrorTest {
    @Test
    fun `engine initializes with definitions and passes the smoke check`() {
        val engine = TestSupport.engine
        val report = engine.initReport
        assertNotNull(report)
        report!!
        assertTrue(report.smokePassed)
        assertTrue(report.definitionsTotal >= 88, "expected at least 88 custom definitions, got ${report.definitionsTotal}")
        assertEquals(0, report.definitionsFailed, "failed definitions: ${report.failedDefinitionPreviews}")
        assertTrue(engine.initialized)
        assertEquals(report, engine.initialize(), "initialize() must be idempotent")
    }

    @Test
    fun `engine constants match the pre-build spec`() {
        assertEquals(60_000L, SymjaEngine.DEFAULT_TIMEOUT_MS)
        assertEquals(512, SymjaEngine.RECURSION_LIMIT)
        assertEquals(100_000, SymjaEngine.ITERATION_LIMIT)
    }

    @Test
    fun `syntax errors are returned as failures and engine stays usable`() {
        val engine = TestSupport.engine
        val bad = engine.evaluateSymja("1 +", timeoutMsOverride = 5_000)
        assertFalse(bad.ok)
        assertNotNull(bad.error)
        assertFalse(bad.timedOut)
        assertFalse(bad.cancelled)
        val good = engine.evaluateSymja("2+2", timeoutMsOverride = 10_000)
        assertTrue(good.ok, good.error)
        assertEquals("4", good.result?.text)
    }

    @Test
    fun `timeout returns timedOut and the engine recovers on a fresh session`() {
        val engine = SymjaEngine(timeoutMs = 300)
        try {
            assertTrue(engine.initialize().smokePassed)
            val outcome = engine.evaluateSymja("Pause[2]")
            assertFalse(outcome.ok)
            assertTrue(outcome.timedOut, "expected timeout, got ${outcome.error}")
            assertTrue(outcome.error.orEmpty().contains("timed out"), outcome.error.orEmpty())

            val recovered = engine.evaluateSymja("2+2")
            assertTrue(recovered.ok, recovered.error)
            assertEquals("4", recovered.result?.text)
        } finally {
            engine.close()
        }
    }

    @Test
    fun `cancellation stops an in-flight evaluation and the engine recovers`() {
        val engine = SymjaEngine(timeoutMs = 60_000)
        try {
            assertTrue(engine.initialize().smokePassed)
            var outcome: EvalOutcome? = null
            val worker = Thread {
                outcome = engine.evaluateSymja("Pause[3]", timeoutMsOverride = 20_000)
            }.apply {
                isDaemon = true
                start()
            }
            Thread.sleep(400)
            engine.cancelCurrent()
            worker.join(15_000)
            assertFalse(worker.isAlive, "evaluateSymja did not return after cancel")
            val result = outcome
            assertNotNull(result, "no outcome captured")
            assertFalse(result!!.ok)
            assertTrue(result.cancelled || result.timedOut, "expected cancelled/timedOut, got $result")
            assertEquals("Evaluation cancelled", result.error)

            val recovered = engine.evaluateSymja("3*3", timeoutMsOverride = 20_000)
            assertTrue(recovered.ok, recovered.error)
            assertEquals("9", recovered.result?.text)
        } finally {
            engine.close()
        }
    }

    @Test
    fun `recursion limit is enforced`() {
        val engine = SymjaEngine(timeoutMs = 10_000)
        try {
            engine.initialize()
            val out = engine.evaluateSymja("f[x_] := f[x]; f[1]")
            assertFalse(out.ok)
            assertNotNull(out.error)
            assertTrue(
                out.error.orEmpty().contains("Recursion", ignoreCase = true) ||
                    out.error.orEmpty().contains("limit", ignoreCase = true),
                "unexpected error: ${out.error}",
            )
        } finally {
            engine.close()
        }
    }

    @Test
    fun `iteration limit is enforced`() {
        val engine = SymjaEngine(timeoutMs = 20_000)
        try {
            engine.initialize()
            val out = engine.evaluateSymja("Do[Null, {200000}]")
            assertFalse(out.ok)
            assertNotNull(out.error)
            assertTrue(
                out.error.orEmpty().contains("Iteration", ignoreCase = true) ||
                    out.error.orEmpty().contains("limit", ignoreCase = true),
                "unexpected error: ${out.error}",
            )
        } finally {
            engine.close()
        }
    }

    @Test
    fun `statement splitter handles nested brackets and strings`() {
        val text = """
            A[x_] := Block[{y = 1},
              y + x;
              If[x > 0, "a;b", "c"];
            ];
            SetAttributes[A, HoldAll];
            B := 2;
        """.trimIndent()
        val statements = SymjaEngine.splitStatements(text)
        assertEquals(3, statements.size)
        assertTrue(statements[0].startsWith("A[x_] :="), statements[0])
        assertEquals("SetAttributes[A, HoldAll]", statements[1])
        assertEquals("B := 2", statements[2])
    }
}
