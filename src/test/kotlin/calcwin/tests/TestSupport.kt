package calcwin.tests

import calcwin.input.Parser
import calcwin.math.EvalConfig
import calcwin.math.EvalOutcome
import calcwin.math.SymjaEngine
import org.junit.jupiter.api.Assertions.assertTrue

/** Shared engine/helpers for the characterization test suite. */
object TestSupport {
    /** Initialized once; most tests only read/evaluate, Ans tests call resetAns(). */
    val engine: SymjaEngine by lazy {
        SymjaEngine().also { it.initialize() }
    }

    fun eval(input: String, config: EvalConfig = EvalConfig()): EvalOutcome =
        engine.evaluate(Parser.parse(input), config)

    fun text(input: String, config: EvalConfig = EvalConfig()): String {
        val outcome = eval(input, config)
        assertTrue(outcome.ok, "Evaluation of '$input' failed: ${outcome.error}")
        return outcome.result?.text ?: error("no result for '$input'")
    }

    fun latex(input: String, config: EvalConfig = EvalConfig()): String {
        val outcome = eval(input, config)
        assertTrue(outcome.ok, "Evaluation of '$input' failed: ${outcome.error}")
        return outcome.result?.latex ?: error("no result for '$input'")
    }
}
