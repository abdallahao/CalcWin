package calcwin.tests

import calcwin.math.SymjaEngine
import calcwin.script.ScriptEngine
import calcwin.script.ScriptOutput
import calcwin.script.ScriptRunResult
import calcwin.script.ScriptSamples
import calcwin.script.ScriptSource
import calcwin.script.ScriptStatement
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.util.concurrent.atomic.AtomicReference

/**
 * Behavioural tests for the Phase 3 scripting core:
 *  - [ScriptSource] statement splitting (newlines/semicolons, nesting, strings, comments,
 *    suppression, line metadata);
 *  - [ScriptEngine] execution against a dedicated [SymjaEngine] (results + LaTeX,
 *    `Print[...]` capture, definitions/loops, Solve/Integrate/N, limits, timeout,
 *    cancellation + recovery, user functions, partial output on error, output caps);
 *  - the default sample script ([ScriptSamples.DEFAULT_SCRIPT]) end to end.
 *
 * A class-scoped [SymjaEngine] is initialized once (Symja init costs a few seconds).
 * Tests never assign the CAS variable `x` and use unique helper names (`a`, `b`, `c`,
 * `g`, `rec`, `TestFn`, `s`, `i`, `t`) so they can run in any order on the shared
 * engine. Tests that lower the iteration limit, recurse infinitely, time out or cancel
 * force the engine to rebuild its worker session; every such test verifies recovery.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Suppress("UNNECESSARY_NOT_NULL_ASSERTION") // after assertNotNull(...) Kotlin smart-casts; !! keeps the intent obvious in assertions
class ScriptEngineTest {

    private lateinit var engine: SymjaEngine
    private lateinit var scripts: ScriptEngine

    @BeforeAll
    fun setUp() {
        engine = SymjaEngine()
        engine.initialize()
        scripts = ScriptEngine(engine, setOf("Hypot"))
    }

    @AfterAll
    fun tearDown() {
        engine.close()
    }

    // ------------------------------------------------------------ statement splitting

    @Test
    fun `splits on top-level newlines and semicolons and records suppression`() {
        val text = "1+2\n3+4; 5+6;\n\n7+8"
        val statements = ScriptSource.split(text)
        assertEquals(listOf("1+2", "3+4", "5+6", "7+8"), statements.map { it.text })
        assertEquals(listOf(false, true, true, false), statements.map { it.suppressOutput })
        assertEquals(listOf(1, 2, 2, 4), statements.map { it.line })
        assertEquals(listOf(1, 2, 2, 4), statements.map { it.endLine })
    }

    @Test
    fun `keeps a multi-line bracketed statement together as one statement`() {
        val text = """
            f[x_] := Module[{y = x + 1},
              y^2
            ];
            f[2]
        """.trimIndent()
        val statements = ScriptSource.split(text)
        assertEquals(2, statements.size)
        assertEquals(
            "f[x_] := Module[{y = x + 1},\n  y^2\n]",
            statements[0].text,
        )
        assertTrue(statements[0].suppressOutput, "the trailing ';' after ']' suppresses the definition's value")
        assertEquals(1, statements[0].line)
        assertEquals(3, statements[0].endLine)
        assertEquals("f[2]", statements[1].text)
        assertFalse(statements[1].suppressOutput)
        assertEquals(4, statements[1].line)
    }

    @Test
    fun `strips comments including nested ones and ignores comment-only lines`() {
        val text = """
            (* header *)
            1+2 (* inline *)
            (* multi
               line *)
            3 + (* nested (* inner *) comment *) 4
            (* trailing only *)
        """.trimIndent()
        val statements = ScriptSource.split(text)
        assertEquals(listOf("1+2", "3 +  4"), statements.map { it.text })
        assertEquals(listOf(2, 5), statements.map { it.line })
        assertTrue(statements.none { it.suppressOutput })
    }

    @Test
    fun `removing a comment between tokens does not glue them together`() {
        assertEquals(listOf("1+ 2"), ScriptSource.splitText("1+(*c*)2"))
        assertEquals(listOf("f[x_] :=  x^2"), ScriptSource.splitText("f[x_] := (* square *) x^2"))
    }

    @Test
    fun `respects semicolons, comments and escaped quotes inside strings`() {
        val text = """
            x = "a;b (* not a comment *)"; y = "say \"hi\"; ok"; x
        """.trimIndent()
        val statements = ScriptSource.split(text)
        assertEquals(3, statements.size)
        assertEquals("x = \"a;b (* not a comment *)\"", statements[0].text)
        assertTrue(statements[0].suppressOutput)
        assertEquals("y = \"say \\\"hi\\\"; ok\"", statements[1].text)
        assertTrue(statements[1].suppressOutput)
        assertEquals("x", statements[2].text)
        assertFalse(statements[2].suppressOutput)
    }

    @Test
    fun `semicolons inside brackets and loop bodies do not split the statement`() {
        val text = """
            For[i = 1, i <= 3, i++, s++; Print[s]]
            Module[{a = 1; b = 2}, a + b]
        """.trimIndent()
        val statements = ScriptSource.split(text)
        assertEquals(2, statements.size)
        assertEquals("For[i = 1, i <= 3, i++, s++; Print[s]]", statements[0].text)
        assertEquals("Module[{a = 1; b = 2}, a + b]", statements[1].text)
        assertTrue(statements.none { it.suppressOutput })
    }

    @Test
    fun `handles CRLF, repeated separators and whitespace-only scripts`() {
        val crlf = ScriptSource.split("a\r\nb\r\n")
        assertEquals(listOf("a", "b"), crlf.map { it.text })
        assertEquals(listOf(1, 2), crlf.map { it.line })

        val repeated = ScriptSource.split("1+2;; 3+4")
        assertEquals(listOf("1+2", "3+4"), repeated.map { it.text })
        assertEquals(listOf(true, false), repeated.map { it.suppressOutput })

        assertTrue(ScriptSource.split("").isEmpty())
        assertTrue(ScriptSource.split("   \n\t\n").isEmpty())
        assertTrue(ScriptSource.split("(* only a comment *)").isEmpty())
    }

    @Test
    fun `comment at end of a statement is stripped and leaves no suppression`() {
        assertEquals(listOf("1+2"), ScriptSource.splitText("1+2 (* trailing *)"))
        val multi = ScriptSource.split("1+2 (* multi\nline *) 3+4")
        assertEquals(1, multi.size)
        assertEquals("1+2  3+4", multi[0].text)
        assertEquals(1, multi[0].line)
        assertEquals(2, multi[0].endLine)
    }

    @Test
    fun `unterminated comment is stripped to end of input`() {
        assertEquals(listOf("1+2"), ScriptSource.splitText("1+2 (* never closed"))
        assertEquals(listOf<ScriptStatement>(), ScriptSource.split("(* never closed"))
    }

    // ------------------------------------------------------------ basic execution

    @Test
    fun `arithmetic result carries plain text and LaTeX`() {
        val result = scripts.run("1+2")
        assertTrue(result.ok, result.error)
        assertNull(result.error)
        assertFalse(result.timedOut)
        assertFalse(result.cancelled)
        assertEquals(1, result.statements)
        assertEquals(ScriptEngine.DEFAULT_ITERATION_LIMIT, result.iterationLimit)
        assertEquals(ScriptEngine.RECURSION_LIMIT, result.recursionLimit)
        assertEquals(0, result.printCount)
        assertEquals(1, result.resultCount)

        val output = result.outputs.single()
        assertEquals(ScriptOutput.Kind.RESULT, output.kind)
        assertEquals("3", output.text)
        assertEquals("3", output.latex)
        assertEquals(0, output.statementIndex)
        assertTrue(result.durationMs >= 0L)
    }

    @Test
    fun `suppressed assignment is not shown and the following result is`() {
        val result = scripts.run("a = 5; a*2")
        assertTrue(result.ok, result.error)
        assertEquals(2, result.statements)
        val output = result.outputs.single()
        assertEquals(ScriptOutput.Kind.RESULT, output.kind)
        assertEquals("10", output.text)
        assertEquals("10", output.latex)
        assertEquals(1, output.statementIndex)
    }

    @Test
    fun `assignment without a trailing semicolon shows the assigned value`() {
        val result = scripts.run("b = 7")
        assertTrue(result.ok, result.error)
        assertEquals("7", result.outputs.single().text)
        assertEquals(ScriptOutput.Kind.RESULT, result.outputs.single().kind)
    }

    @Test
    fun `a suppressed final statement produces no outputs`() {
        val result = scripts.run("c = 3;")
        assertTrue(result.ok, result.error)
        assertEquals(1, result.statements)
        assertTrue(result.outputs.isEmpty(), "unexpected outputs: ${result.outputs}")
    }

    @Test
    fun `definition produces no result and is reusable within the run`() {
        val result = scripts.run("g[x_] := x^2 + 1\ng[3]\ng[4]")
        assertTrue(result.ok, result.error)
        assertEquals(3, result.statements)
        assertEquals(2, result.outputs.size)
        assertEquals(listOf("10", "17"), result.outputs.map { it.text })
        assertEquals(listOf(1, 2), result.outputs.map { it.statementIndex })
        assertTrue(result.outputs.all { it.kind == ScriptOutput.Kind.RESULT })
    }

    @Test
    fun `multi-line Module expression is evaluated as one statement`() {
        val result = scripts.run("Module[{y = 2},\n  y^2\n]")
        assertTrue(result.ok, result.error)
        assertEquals(1, result.statements)
        assertEquals("4", result.outputs.single().text)
    }

    @Test
    fun `for loop accumulates and a final expression shows the sum`() {
        val result = scripts.run("s = 0;\nFor[i = 1, i <= 5, i++, s = s + i];\ns")
        assertTrue(result.ok, result.error)
        assertEquals(3, result.statements)
        assertEquals(1, result.outputs.size)
        assertEquals("15", result.outputs.single().text)
        assertEquals(ScriptOutput.Kind.RESULT, result.outputs.single().kind)
        assertEquals(2, result.outputs.single().statementIndex)
    }

    // ------------------------------------------------------------ Print capture

    @Test
    fun `Print output is captured as PRINT entries`() {
        val result = scripts.run("Print[\"hello\"]")
        assertTrue(result.ok, result.error)
        assertEquals(1, result.outputs.size)
        val output = result.outputs.single()
        assertEquals(ScriptOutput.Kind.PRINT, output.kind)
        assertEquals("hello", output.text)
        assertNull(output.latex)
        assertEquals(0, output.statementIndex)
        assertEquals(0, result.resultCount)
    }

    @Test
    fun `Print concatenates multiple arguments`() {
        val result = scripts.run("Print[\"a=\", 1+2]\nPrint[\"f(3) = \", 3*3 + 1]")
        assertTrue(result.ok, result.error)
        assertEquals(listOf("a=3", "f(3) = 10"), result.outputs.map { it.text })
        assertTrue(result.outputs.all { it.kind == ScriptOutput.Kind.PRINT })
        assertEquals(listOf(0, 1), result.outputs.map { it.statementIndex })
    }

    @Test
    fun `Print inside loops yields one entry per printed line in order`() {
        val forResult = scripts.run("For[i = 1, i <= 3, i++, Print[i]]")
        assertTrue(forResult.ok, forResult.error)
        assertEquals(listOf("1", "2", "3"), forResult.outputs.map { it.text })
        assertTrue(forResult.outputs.all { it.kind == ScriptOutput.Kind.PRINT && it.statementIndex == 0 })

        val doResult = scripts.run("Do[Print[\"x\", i], {i, 1, 3}]")
        assertTrue(doResult.ok, doResult.error)
        assertEquals(listOf("x1", "x2", "x3"), doResult.outputs.map { it.text })
    }

    @Test
    fun `blank printed lines are preserved between non-blank ones`() {
        val result = scripts.run("Print[\"a\\n\\nb\"]")
        assertTrue(result.ok, result.error)
        assertEquals(listOf("a", "", "b"), result.outputs.map { it.text })
        assertTrue(result.outputs.all { it.kind == ScriptOutput.Kind.PRINT })
    }

    @Test
    fun `escaped quotes in strings are printed literally`() {
        val result = scripts.run("Print[\"say \\\"hi\\\"\"]")
        assertTrue(result.ok, result.error)
        assertEquals("say \"hi\"", result.outputs.single().text)
    }

    @Test
    fun `print inside a compound expression precedes the statement result`() {
        val result = scripts.run("(Print[\"x\"]; 42)")
        assertTrue(result.ok, result.error)
        assertEquals(1, result.statements)
        assertEquals(2, result.outputs.size)
        assertEquals(ScriptOutput.Kind.PRINT, result.outputs[0].kind)
        assertEquals("x", result.outputs[0].text)
        assertEquals(ScriptOutput.Kind.RESULT, result.outputs[1].kind)
        assertEquals("42", result.outputs[1].text)
        assertEquals(listOf(0, 0), result.outputs.map { it.statementIndex })
    }

    @Test
    fun `printed output is truncated after the configured cap and reported once`() {
        val result = scripts.run("Do[Print[i], {i, 1, 2005}]")
        assertTrue(result.ok, result.error)
        assertEquals(ScriptEngine.MAX_PRINT_LINES, result.printCount)
        assertEquals(2001, result.outputs.size)
        assertEquals("1", result.outputs.first().text)
        assertEquals("2000", result.outputs[1999].text)
        val notice = result.outputs.last()
        assertEquals(ScriptOutput.Kind.INFO, notice.kind)
        assertTrue(notice.text.contains("truncated"), notice.text)
        assertTrue(notice.text.contains("2000"), notice.text)
        assertEquals(1, result.outputs.count { it.kind == ScriptOutput.Kind.INFO })
    }

    // ------------------------------------------------------------ strings, comments, CAS

    @Test
    fun `strings with semicolons and comments are evaluated literally`() {
        val result = scripts.run(
            """
            (* header *)
            t = "a;b"; t
            Print["semi ; inside"]
            1 + (* c *) 2
            (* a (* b *) c *)
            3+4
            """.trimIndent(),
        )
        assertTrue(result.ok, result.error)
        assertEquals(5, result.statements)
        assertEquals(
            listOf(
                ScriptOutput.Kind.RESULT to "a;b",
                ScriptOutput.Kind.PRINT to "semi ; inside",
                ScriptOutput.Kind.RESULT to "3",
                ScriptOutput.Kind.RESULT to "7",
            ),
            result.outputs.map { it.kind to it.text },
        )
        assertEquals(listOf(1, 2, 3, 4), result.outputs.map { it.statementIndex })
    }

    @Test
    fun `Solve Integrate and N produce plain and LaTeX results`() {
        val result = scripts.run("Solve[x^2 == 4, x]\nIntegrate[x^2, x]\nN[Pi, 20]")
        assertTrue(result.ok, result.error)
        assertEquals(3, result.statements)
        assertEquals(3, result.outputs.size)
        assertTrue(result.outputs.all { it.kind == ScriptOutput.Kind.RESULT })

        val solve = result.outputs[0]
        assertEquals("{{x -> -2}, {x -> 2}}", solve.text)
        assertNotNull(solve.latex)
        assertTrue(solve.latex!!.contains("x \\to -2"), solve.latex!!)
        assertTrue(solve.latex!!.contains("x \\to 2"), solve.latex!!)

        val integrate = result.outputs[1]
        assertEquals("x^3/3", integrate.text)
        assertEquals("\\frac{x^{3}}{3}", integrate.latex)

        val npi = result.outputs[2]
        // Symja's N[Pi, 20] renders 16 significant digits through PlainTextPrinter;
        // the engine still returns the numeric value (not an error or symbolic Pi).
        assertEquals("3.141592653589793", npi.text)
        assertEquals("3.141592653589793", npi.latex)
        assertTrue(npi.text.startsWith("3.14159"))
    }

    @Test
    fun `if expression and table results are evaluated`() {
        val result = scripts.run("If[2 > 1, \"yes\", \"no\"]\nTable[i^2, {i, 1, 4}]")
        assertTrue(result.ok, result.error)
        assertEquals(listOf("yes", "{1, 4, 9, 16}"), result.outputs.map { it.text })
        assertTrue(result.outputs.all { it.kind == ScriptOutput.Kind.RESULT })
    }

    // ------------------------------------------------------------ limits, timeout, cancellation

    @Test
    fun `engine defaults and limit helpers match the scripting spec`() {
        assertEquals(512, ScriptEngine.RECURSION_LIMIT)
        assertEquals(100_000, ScriptEngine.DEFAULT_ITERATION_LIMIT)
        assertEquals(60_000L, ScriptEngine.TIMEOUT_MS)
        assertEquals(listOf(10_000, 50_000, 100_000), ScriptEngine.ITERATION_LIMIT_CHOICES)
        assertEquals(SymjaEngine.RECURSION_LIMIT, ScriptEngine.RECURSION_LIMIT)
        assertEquals(SymjaEngine.ITERATION_LIMIT, ScriptEngine.DEFAULT_ITERATION_LIMIT)
        assertEquals(SymjaEngine.DEFAULT_TIMEOUT_MS, ScriptEngine.TIMEOUT_MS)

        assertEquals("100,000", ScriptEngine.formatIterationLimit(100_000))
        assertEquals("10,000", ScriptEngine.formatIterationLimit(10_000))
        assertEquals("60 s", ScriptEngine.formatDuration(60_000))
        assertEquals("500 ms", ScriptEngine.formatDuration(500))
        assertEquals("1.8 s", ScriptEngine.formatDuration(1_800))
        val summary = ScriptEngine.describeLimits()
        assertTrue(summary.contains("100,000"), summary)
        assertTrue(summary.contains("512"), summary)
        assertTrue(summary.contains("60 s"), summary)
        assertTrue(ScriptEngine.describeLimits(10_000, 60_000).contains("10,000"))
        assertEquals(setOf("Hypot"), scripts.userFunctionNames)
    }

    @Test
    fun `iteration limit aborts the loop and a higher limit succeeds`() {
        val low = scripts.run("Do[Null, {20000}]", iterationLimit = 10_000)
        assertFalse(low.ok)
        assertFalse(low.timedOut)
        assertFalse(low.cancelled)
        assertNotNull(low.error)
        assertTrue(low.error!!.contains("Iteration limit", ignoreCase = true), low.error!!)
        assertTrue(low.error!!.contains("10000"), low.error!!)
        assertEquals(10_000, low.iterationLimit)
        assertEquals(1, low.statements)
        val err = low.outputs.single()
        assertEquals(ScriptOutput.Kind.ERROR, err.kind)
        assertEquals("Iteration limit exceeded (10000)", err.text)
        assertTrue(low.error!!.startsWith("Statement 1 (line 1):"), low.error!!)

        val high = scripts.run("Do[Null, {20000}]", iterationLimit = 100_000)
        assertTrue(high.ok, high.error)
        assertEquals(100_000, high.iterationLimit)
        assertTrue(high.outputs.isEmpty(), "unexpected outputs: ${high.outputs}")
    }

    @Test
    fun `recursion limit aborts with a clear error and the engine recovers`() {
        val result = scripts.run("rec[x_] := rec[x];\nrec[1]")
        assertFalse(result.ok)
        assertFalse(result.timedOut)
        assertFalse(result.cancelled)
        val error = result.error
        assertNotNull(error)
        assertTrue(
            error!!.contains("Recursion", ignoreCase = true) || error.contains("stack", ignoreCase = true),
            "unexpected recursion error: $error",
        )
        assertEquals(ScriptEngine.RECURSION_LIMIT, result.recursionLimit)
        assertEquals(2, result.statements)
        val err = result.outputs.last()
        assertEquals(ScriptOutput.Kind.ERROR, err.kind)
        assertEquals(1, err.statementIndex)
        assertTrue(err.text.contains("Recursion", ignoreCase = true) || err.text.contains("stack", ignoreCase = true), err.text)

        val recovered = scripts.run("1+1")
        assertTrue(recovered.ok, recovered.error)
        assertEquals("2", recovered.outputs.single().text)
    }

    @Test
    fun `timeout stops a long statement and the engine recovers on the next run`() {
        val result = scripts.run("Pause[5]", timeoutMs = 500)
        assertFalse(result.ok)
        assertTrue(result.timedOut)
        assertFalse(result.cancelled)
        assertNotNull(result.error)
        assertTrue(result.error!!.contains("Timed out", ignoreCase = true), result.error!!)
        assertTrue(result.error!!.contains("500 ms"), result.error!!)
        assertTrue(result.error!!.contains("statement 1"), result.error!!)
        assertEquals(1, result.statements)
        val err = result.outputs.single()
        assertEquals(ScriptOutput.Kind.ERROR, err.kind)
        assertEquals(result.error, err.text)
        assertTrue(result.durationMs < 5_000, "timeout took ${result.durationMs} ms (expected ~500 ms)")

        val recovered = scripts.run("2+2")
        assertTrue(recovered.ok, recovered.error)
        assertEquals("4", recovered.outputs.single().text)
    }

    @Test
    fun `total timeout budget is shared across statements`() {
        // The first Pause[1] consumes ~1 s of the 2.5 s budget; the second statement
        // (Pause[3]) only gets the remaining ~1.5 s and is aborted deterministically.
        // Using a 2 s budget with two Pause[1] statements was timing-borderline: on a
        // loaded machine the second Pause[1] could finish just inside the remaining time.
        val result = scripts.run("Pause[1]; Pause[3]", timeoutMs = 2_500)
        assertFalse(result.ok)
        assertTrue(result.timedOut)
        assertNotNull(result.error)
        assertTrue(result.error!!.contains("Timed out", ignoreCase = true), result.error!!)
        assertTrue(result.error!!.contains("statement 2"), result.error!!)
        assertEquals(2, result.statements)
        assertEquals(ScriptOutput.Kind.ERROR, result.outputs.last().kind)
        assertEquals(1, result.outputs.last().statementIndex)
    }

    @Test
    fun `cancellation stops an in-flight run promptly and the engine recovers`() {
        val resultRef = AtomicReference<ScriptRunResult?>(null)
        val worker = Thread {
            resultRef.set(scripts.run("Pause[5]", timeoutMs = 20_000))
        }.apply {
            isDaemon = true
            name = "script-cancel-test"
            start()
        }
        Thread.sleep(500)
        scripts.cancel()
        worker.join(10_000)
        assertFalse(worker.isAlive, "run did not return after cancel()")

        val result = resultRef.get()
        assertNotNull(result, "no run result captured")
        assertFalse(result!!.ok)
        assertTrue(result.cancelled, "expected cancelled=true, got $result")
        assertFalse(result.timedOut)
        assertNotNull(result.error)
        assertTrue(result.error!!.contains("cancelled", ignoreCase = true), result.error!!)
        assertEquals(1, result.statements)
        assertEquals(ScriptOutput.Kind.ERROR, result.outputs.single().kind)
        assertTrue(result.durationMs < 8_000, "cancellation took ${result.durationMs} ms")

        val recovered = scripts.run("3*3")
        assertTrue(recovered.ok, recovered.error)
        assertEquals("9", recovered.outputs.single().text)
    }

    // ------------------------------------------------------------ errors, user functions, sample

    @Test
    fun `error stops the script after partial output`() {
        val result = scripts.run("Print[\"before\"]\n1 +\nPrint[\"after\"]")
        assertFalse(result.ok)
        assertFalse(result.timedOut)
        assertFalse(result.cancelled)
        assertEquals(3, result.statements)
        val error = result.error
        assertNotNull(error)
        assertTrue(error!!.startsWith("Statement 2 (line 2):"), error)
        assertTrue(error.contains("Syntax error", ignoreCase = true), error)

        assertEquals(2, result.outputs.size)
        assertEquals(ScriptOutput.Kind.PRINT, result.outputs[0].kind)
        assertEquals("before", result.outputs[0].text)
        assertEquals(0, result.outputs[0].statementIndex)
        val err = result.outputs[1]
        assertEquals(ScriptOutput.Kind.ERROR, err.kind)
        assertEquals(1, err.statementIndex)
        assertTrue(err.text.contains("Syntax error", ignoreCase = true), err.text)
        assertTrue(result.outputs.none { it.text == "after" }, "statements after the error must not run")
    }

    @Test
    fun `error on the first statement reports statement 1 and produces only the ERROR entry`() {
        val result = scripts.run("1 +* 2")
        assertFalse(result.ok)
        assertEquals(1, result.statements)
        assertEquals(ScriptOutput.Kind.ERROR, result.outputs.single().kind)
        assertEquals(0, result.outputs.single().statementIndex)
        assertTrue(result.error!!.startsWith("Statement 1 (line 1):"), result.error!!)
    }

    @Test
    fun `user functions registered in the Symja engine can be called from scripts`() {
        engine.setUserDefinitions(listOf("TestFn[x_] := x^2 + 1"))
        try {
            val tagged = ScriptEngine(engine, setOf("TestFn"))
            assertEquals(setOf("TestFn"), tagged.userFunctionNames)
            val result = tagged.run("TestFn[3]\nTestFn[4]")
            assertTrue(result.ok, result.error)
            assertEquals(listOf("10", "17"), result.outputs.map { it.text })
            assertTrue(result.outputs.all { it.kind == ScriptOutput.Kind.RESULT })
        } finally {
            engine.setUserDefinitions(emptyList())
        }
    }

    @Test
    fun `blank and comment-only scripts succeed with no outputs`() {
        val commentOnly = scripts.run("(* nothing to do *)\n\n   \n")
        assertTrue(commentOnly.ok)
        assertNull(commentOnly.error)
        assertEquals(0, commentOnly.statements)
        assertTrue(commentOnly.outputs.isEmpty())
        assertFalse(commentOnly.timedOut)
        assertFalse(commentOnly.cancelled)

        val empty = scripts.run("")
        assertTrue(empty.ok)
        assertEquals(0, empty.statements)
        assertTrue(empty.outputs.isEmpty())
    }

    @Test
    fun `default sample script runs end to end with prints and CAS results`() {
        val result = scripts.run(ScriptSamples.DEFAULT_SCRIPT)
        assertTrue(result.ok, result.error)
        assertNull(result.error)
        assertFalse(result.timedOut)
        assertFalse(result.cancelled)
        assertEquals(8, result.statements)

        assertEquals(7, result.printCount)
        assertEquals(
            listOf(
                "f(3) = 10",
                "i = 1  running sum = 1",
                "i = 2  running sum = 3",
                "i = 3  running sum = 6",
                "i = 4  running sum = 10",
                "i = 5  running sum = 15",
                "sum 1..5 = 15",
            ),
            result.outputs.filter { it.kind == ScriptOutput.Kind.PRINT }.map { it.text },
        )

        val results = result.outputs.filter { it.kind == ScriptOutput.Kind.RESULT }
        assertEquals(3, results.size)
        assertEquals("{{x -> -2}, {x -> 2}}", results[0].text)
        assertEquals("x^3/3", results[1].text)
        assertEquals("3.141592653589793", results[2].text)
        assertTrue(results.all { !it.latex.isNullOrBlank() }, "every sample result must carry LaTeX")
        assertTrue(results[0].latex!!.contains("\\to"), results[0].latex!!)
        assertTrue(results[1].latex!!.contains("\\frac"), results[1].latex!!)
        assertEquals(10, result.outputs.size)
        assertEquals(listOf(1, 3, 3, 3, 3, 3, 4, 5, 6, 7), result.outputs.map { it.statementIndex })
    }
}
