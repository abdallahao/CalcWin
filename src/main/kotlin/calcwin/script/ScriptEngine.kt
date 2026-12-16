package calcwin.script

import calcwin.math.LatexPrinter
import calcwin.math.PlainTextPrinter
import calcwin.math.SymjaEngine
import org.matheclipse.core.expression.S
import org.matheclipse.core.interfaces.IExpr
import java.util.Locale

/**
 * One line of console output produced by a script run.
 *
 * @property kind RESULT (a statement value, rendered from LaTeX + plain text),
 *   PRINT (captured `Print[...]` output), ERROR (the run stopped with this message)
 *   or INFO (non-fatal notices such as truncated output).
 * @property text plain-text form. Always present; for RESULT it is the
 *   [PlainTextPrinter] rendering and is also used as the LaTeX fallback.
 * @property latex LaTeX for RESULT entries (null for PRINT/ERROR/INFO, or when the
 *   printer could not produce a formula).
 * @property statementIndex 0-based index of the top-level statement that produced the
 *   entry (matches [ScriptRunResult.statements] ordering).
 */
data class ScriptOutput(
    val kind: Kind,
    val text: String,
    val latex: String? = null,
    val statementIndex: Int = 0,
) {
    enum class Kind { RESULT, PRINT, ERROR, INFO }
}

/**
 * Outcome of one [ScriptEngine.run] call.
 *
 * @property ok true when every statement executed without an error, timeout or
 *   cancellation (a script with no statements is ok).
 * @property outputs console entries in execution order (printed output of a statement
 *   precedes its RESULT; an ERROR entry is last when the run stopped abnormally).
 * @property error human-readable failure description when [ok] is false; null otherwise.
 * @property timedOut the per-run deadline ([ScriptEngine.TIMEOUT_MS] unless overridden)
 *   was reached and execution stopped.
 * @property cancelled [ScriptEngine.cancel] was called while the run was in flight.
 * @property durationMs wall-clock duration of the run.
 * @property statements number of top-level statements found in the script.
 * @property iterationLimit effective iteration limit applied to every statement.
 * @property recursionLimit recursion limit enforced by the Symja engine.
 */
data class ScriptRunResult(
    val ok: Boolean,
    val outputs: List<ScriptOutput>,
    val error: String? = null,
    val timedOut: Boolean = false,
    val cancelled: Boolean = false,
    val durationMs: Long = 0L,
    val statements: Int = 0,
    val iterationLimit: Int = ScriptEngine.DEFAULT_ITERATION_LIMIT,
    val recursionLimit: Int = ScriptEngine.RECURSION_LIMIT,
) {
    /** Number of RESULT entries (printed values that were not suppressed). */
    val resultCount: Int get() = outputs.count { it.kind == ScriptOutput.Kind.RESULT }

    /** Number of PRINT entries. */
    val printCount: Int get() = outputs.count { it.kind == ScriptOutput.Kind.PRINT }

    /** True when the run produced an ERROR entry or carries a failure [error]. */
    val hasError: Boolean get() = error != null || outputs.any { it.kind == ScriptOutput.Kind.ERROR }
}

/**
 * Executes Mathematica/Symja-language scripts one top-level statement at a time on an
 * existing [SymjaEngine] (so custom definitions, scientific constants, user functions
 * and the app's other CAS behaviour are all available).
 *
 * Behaviour:
 *  - statements are split by [ScriptSource.split] (top-level newline / `;`; trailing
 *    `;` suppresses a statement's value, `Print[...]` output is always captured);
 *  - each statement runs through [SymjaEngine.evaluateCapture] with the selected
 *    [iterationLimit] and the remaining share of the total deadline ([timeoutMs],
 *    default 60 s); recursion stays at [RECURSION_LIMIT] (512);
 *  - `Print[...]` output becomes PRINT entries (one per printed line, blank lines
 *    kept); non-`Null` statement values become RESULT entries with both plain text
 *    and LaTeX; definitions, assignments, loops and suppressed statements produce no
 *    RESULT;
 *  - the first error/timeout/cancellation adds an ERROR entry and stops the script
 *    (statements after it do not run);
 *  - after a timeout/cancel/recursion/iteration abort the Symja worker session is
 *    rebuilt by [SymjaEngine]; the next [run] recovers automatically (script-local
 *    definitions from the aborted run are gone, as expected).
 *
 * [cancel] may be called from any thread while [run] is executing; the in-flight
 * statement is aborted and [run] returns promptly with `cancelled = true`.
 *
 * The engine is single-threaded: concurrent [run] calls serialize inside
 * [SymjaEngine]; callers normally issue one run at a time (the UI disables Run while
 * running).
 *
 * @param engine Symja engine to execute on (normally `controller.symjaEngine`).
 * @param userFunctions names of registered user functions, used for diagnostics; the
 *   definitions themselves are registered in [engine] by the controller/
 *   [calcwin.data.UserFunctionService].
 */
class ScriptEngine(
    private val engine: SymjaEngine,
    private val userFunctions: Set<String> = emptySet(),
) {
    /** Names of the user functions this script engine was told about. */
    val userFunctionNames: Set<String> get() = userFunctions

    @Volatile
    private var cancelRequested: Boolean = false

    /**
     * Requests cancellation of the in-flight [run]. Safe to call from any thread and
     * when nothing is running (the next [run] clears the request first).
     */
    fun cancel() {
        cancelRequested = true
        try {
            engine.cancelCurrent()
        } catch (_: Throwable) {
            // The engine may already be closed; there is nothing left to cancel.
        }
    }

    /**
     * Runs [script] statement by statement.
     *
     * @param script Mathematica/Symja source, possibly multi-line.
     * @param iterationLimit per-statement loop/iteration budget; clamped to
     *   [MIN_ITERATION_LIMIT]..[MAX_ITERATION_LIMIT]. Use one of
     *   [ITERATION_LIMIT_CHOICES] from the UI.
     * @param timeoutMs total wall-clock budget for the whole run (default 60 s); every
     *   statement receives only the remaining share.
     */
    fun run(
        script: String,
        iterationLimit: Int = DEFAULT_ITERATION_LIMIT,
        timeoutMs: Long = TIMEOUT_MS,
    ): ScriptRunResult {
        val startedNanos = System.nanoTime()
        val limit = iterationLimit.coerceIn(MIN_ITERATION_LIMIT, MAX_ITERATION_LIMIT)
        val budgetMs = timeoutMs.coerceAtLeast(1L)
        val deadlineNanos = startedNanos + budgetMs * 1_000_000L

        // A Stop click from a previous run must not poison this one.
        cancelRequested = false

        val statements = ScriptSource.split(script)
        if (statements.isEmpty()) {
            return ScriptRunResult(
                ok = true,
                outputs = emptyList(),
                statements = 0,
                iterationLimit = limit,
                recursionLimit = RECURSION_LIMIT,
                durationMs = elapsedMs(startedNanos),
            )
        }

        val outputs = ArrayList<ScriptOutput>()
        var ok = true
        var error: String? = null
        var timedOut = false
        var cancelled = false
        var printedLines = 0
        var truncationNotified = false

        fun appendPrintLines(raw: String, statementIndex: Int) {
            if (raw.isEmpty()) return
            val lines = raw.split("\r\n", "\n", "\r")
            for (line in lines) {
                if (printedLines >= MAX_PRINT_LINES) {
                    if (!truncationNotified) {
                        truncationNotified = true
                        outputs += ScriptOutput(
                            kind = ScriptOutput.Kind.INFO,
                            text = "Printed output truncated after $MAX_PRINT_LINES lines; " +
                                "further Print output from this run is suppressed.",
                            statementIndex = statementIndex,
                        )
                    }
                    continue
                }
                val shown = if (line.length > MAX_PRINT_LINE_CHARS) {
                    line.take(MAX_PRINT_LINE_CHARS) + "…"
                } else {
                    line
                }
                outputs += ScriptOutput(ScriptOutput.Kind.PRINT, shown, statementIndex = statementIndex)
                printedLines++
            }
        }

        loop@ for ((index, statement) in statements.withIndex()) {
            // Cancellation requested between statements.
            if (cancelRequested) {
                val message = "Execution cancelled at statement ${index + 1} (line ${statement.line})"
                cancelled = true
                ok = false
                error = message
                outputs += ScriptOutput(ScriptOutput.Kind.ERROR, message, statementIndex = index)
                break@loop
            }

            // Total deadline exhausted before this statement could start.
            val remainingMs = (deadlineNanos - System.nanoTime()) / 1_000_000L
            if (remainingMs <= 0L) {
                val message = "Timed out after ${formatDuration(budgetMs)} at statement ${index + 1} (line ${statement.line})"
                timedOut = true
                ok = false
                error = message
                outputs += ScriptOutput(ScriptOutput.Kind.ERROR, message, statementIndex = index)
                break@loop
            }

            val outcome = try {
                engine.evaluateCapture(
                    rawExpr = statement.text,
                    timeoutMsOverride = remainingMs,
                    iterationLimit = limit,
                )
            } catch (t: Throwable) {
                // evaluateCapture normally reports failures as data; guard anyway so a
                // surprise exception cannot take the UI down.
                val message = "Unexpected script error: ${t.message ?: t.javaClass.simpleName}"
                ok = false
                error = "Statement ${index + 1} (line ${statement.line}): $message"
                outputs += ScriptOutput(ScriptOutput.Kind.ERROR, message, statementIndex = index)
                break@loop
            }

            // Captured Print output always belongs to the console, even when the
            // statement later failed or timed out.
            appendPrintLines(outcome.stdout, index)

            if (outcome.cancelled || cancelRequested) {
                val message = "Execution cancelled at statement ${index + 1} (line ${statement.line})"
                cancelled = true
                ok = false
                error = message
                outputs += ScriptOutput(ScriptOutput.Kind.ERROR, message, statementIndex = index)
                break@loop
            }

            if (outcome.timedOut) {
                val message = "Timed out after ${formatDuration(budgetMs)} at statement ${index + 1} (line ${statement.line})"
                timedOut = true
                ok = false
                error = message
                outputs += ScriptOutput(ScriptOutput.Kind.ERROR, message, statementIndex = index)
                break@loop
            }

            if (!outcome.ok) {
                val message = normalizeEngineError(outcome.error, limit)
                ok = false
                error = "Statement ${index + 1} (line ${statement.line}): $message"
                outputs += ScriptOutput(ScriptOutput.Kind.ERROR, message, statementIndex = index)
                break@loop
            }

            // Statement value -> RESULT (unless suppressed with a trailing ';' or Null).
            if (!statement.suppressOutput) {
                val expr = outcome.expr
                if (expr != null && !isNullExpr(expr)) {
                    val text = runCatching { PlainTextPrinter.print(expr) }
                        .getOrElse { expr.toString() }
                        .trim()
                    if (text.isNotEmpty() && text != "Null") {
                        val latex = runCatching { LatexPrinter.toLatex(expr) }.getOrNull().orEmpty().trim()
                        outputs += ScriptOutput(
                            kind = ScriptOutput.Kind.RESULT,
                            text = text,
                            latex = latex.ifEmpty { null },
                            statementIndex = index,
                        )
                    }
                }
            }
        }

        // A Stop click that landed just as the final statement finished still counts as
        // cancelled, so the UI never reports a successful run after the user hit Stop.
        if (ok && cancelRequested) {
            val lastIndex = statements.lastIndex
            val message = "Execution cancelled at statement ${lastIndex + 1} (line ${statements[lastIndex].line})"
            ok = false
            cancelled = true
            error = message
            outputs += ScriptOutput(ScriptOutput.Kind.ERROR, message, statementIndex = lastIndex)
        }

        return ScriptRunResult(
            ok = ok,
            outputs = outputs,
            error = error,
            timedOut = timedOut,
            cancelled = cancelled,
            durationMs = elapsedMs(startedNanos),
            statements = statements.size,
            iterationLimit = limit,
            recursionLimit = RECURSION_LIMIT,
        )
    }

    private fun elapsedMs(startedNanos: Long): Long = (System.nanoTime() - startedNanos) / 1_000_000L

    /**
     * Symja's friendly errors are produced by [SymjaEngine] with its own hard-coded
     * default limits (`Iteration limit exceeded (100000)`), while script runs can use a
     * lower per-run limit. Report the limit that was actually in force.
     */
    private fun normalizeEngineError(raw: String?, iterationLimit: Int): String {
        val cleaned = raw?.trim().orEmpty().ifEmpty { "Evaluation failed" }
        val line = cleaned.lineSequence().firstOrNull()?.trim().orEmpty().ifEmpty { cleaned }
        val withIteration = if (line.contains("Iteration limit", ignoreCase = true)) {
            Regex("""Iteration limit exceeded \(\d+\)""").replace(line, "Iteration limit exceeded ($iterationLimit)")
        } else {
            line
        }
        return withIteration
    }

    private fun isNullExpr(expr: IExpr): Boolean =
        expr === S.Null || (expr.isSymbol() && expr.toString() == "Null")

    companion object {
        /** Recursion limit enforced by the Symja worker (not configurable per run). */
        const val RECURSION_LIMIT: Int = SymjaEngine.RECURSION_LIMIT

        /** Iteration limit used when the caller does not pick one. */
        const val DEFAULT_ITERATION_LIMIT: Int = SymjaEngine.ITERATION_LIMIT

        /** Iteration-limit choices offered by the Script panel. */
        val ITERATION_LIMIT_CHOICES: List<Int> = listOf(10_000, 50_000, 100_000)

        /** Total per-run wall-clock budget (also the default engine timeout). */
        const val TIMEOUT_MS: Long = SymjaEngine.DEFAULT_TIMEOUT_MS

        /** Per-run iteration limits are clamped to this range (same as [SymjaEngine]). */
        const val MIN_ITERATION_LIMIT: Int = 1_000
        const val MAX_ITERATION_LIMIT: Int = 1_000_000

        /** Safety cap on captured `Print` lines per run; excess prints are reported once. */
        const val MAX_PRINT_LINES: Int = 2_000

        /** Safety cap on one printed line; longer lines are truncated with an ellipsis. */
        const val MAX_PRINT_LINE_CHARS: Int = 10_000

        /** Formats an iteration limit with thousands separators, e.g. `100,000`. */
        fun formatIterationLimit(limit: Int): String = String.format(Locale.ROOT, "%,d", limit)

        /** Short human-readable duration: `60000` -> `60 s`, `500` -> `500 ms`. */
        fun formatDuration(ms: Long): String = when {
            ms >= 1_000L && ms % 1_000L == 0L -> "${ms / 1_000L} s"
            ms >= 1_000L -> String.format(Locale.ROOT, "%.1f s", ms / 1_000.0)
            else -> "$ms ms"
        }

        /**
         * One-line limits summary used by the Script panel status line and tests, e.g.
         * `iteration limit 100,000 · recursion 512 · timeout 60 s`.
         */
        fun describeLimits(
            iterationLimit: Int = DEFAULT_ITERATION_LIMIT,
            timeoutMs: Long = TIMEOUT_MS,
        ): String = "iteration limit ${formatIterationLimit(iterationLimit)} · " +
            "recursion $RECURSION_LIMIT · timeout ${formatDuration(timeoutMs)}"
    }
}
