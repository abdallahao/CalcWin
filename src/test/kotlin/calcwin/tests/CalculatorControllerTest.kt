package calcwin.tests

import calcwin.data.AppSettings
import calcwin.data.HistoryRepository
import calcwin.data.SettingsRepository
import calcwin.input.AstJson
import calcwin.input.Parser
import calcwin.math.AngleMode
import calcwin.math.CalcType
import calcwin.math.OutputFormat
import calcwin.ui.CalculatorController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class CalculatorControllerTest {
    private lateinit var dir: Path
    private lateinit var history: HistoryRepository
    private lateinit var settingsRepo: SettingsRepository
    private lateinit var scope: CoroutineScope
    private lateinit var controller: CalculatorController

    @BeforeEach
    fun setUp() {
        dir = Files.createTempDirectory("calcwin-controller-test-")
        TestSupport.engine.resetAns()
        history = HistoryRepository(dir.resolve("calcwin.db"))
        settingsRepo = SettingsRepository(dir.resolve("settings.json"))
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        controller = CalculatorController(
            engine = TestSupport.engine,
            history = history,
            settingsRepo = settingsRepo,
            scope = scope,
            closeEngineOnClose = false,
        )
        runBlocking { controller.initialize() }
    }

    @AfterEach
    fun tearDown() {
        controller.close()
        scope.cancel()
        runCatching { dir.toFile().deleteRecursively() }
    }

    @Test
    fun `initial state loads defaults and empty history`() {
        val state = controller.state.value
        assertTrue(state.engineReady)
        assertNull(state.engineError)
        assertTrue(state.history.isEmpty())
        assertEquals(AppSettings(), state.settings)
        assertTrue(state.historyOpen)
        assertEquals("", state.input)
        assertNull(state.result)
        assertNull(state.error)
        assertFalse(state.evaluating)
    }

    @Test
    fun `evaluateNow records history and exposes the formatted result`() = runBlocking {
        controller.updateInput("2+3")
        val outcome = controller.evaluateNow()
        assertTrue(outcome.ok, outcome.error)
        val state = controller.state.value
        assertFalse(state.evaluating)
        assertNull(state.error)
        assertEquals("5", state.result?.text)
        assertEquals("5", state.result?.latex)
        assertEquals("2+3", state.input)
        assertEquals(1, state.history.size)

        val entry = state.history[0]
        assertEquals("2+3", entry.inputText)
        assertEquals("5", entry.outputText)
        assertEquals("COMPUTE", entry.mode)
        assertEquals("expression", entry.kind)
        assertEquals(Parser.parse("2+3"), AstJson.decode(entry.inputJson))
        assertEquals("5", AstJson.decodeResult(entry.outputJson).text)
        assertEquals(1, history.count())
    }

    @Test
    fun `evaluate launched from the UI path updates state`() = runBlocking {
        controller.updateInput("6*7")
        controller.evaluate()
        val done = withTimeout(20_000) {
            controller.state.first { !it.evaluating && (it.result != null || it.error != null) }
        }
        assertEquals("42", done.result?.text)
        assertNull(done.error)
        assertEquals(1, done.history.size)
    }

    @Test
    fun `parse errors are reported without recording history`() = runBlocking {
        val outcome = controller.evaluateNow("2+")
        assertFalse(outcome.ok)
        val state = controller.state.value
        assertNotNull(state.error)
        assertTrue(state.error!!.contains("Incomplete expression") || state.error!!.contains("Unexpected"), state.error)
        assertNull(state.result)
        assertFalse(state.evaluating)
        assertTrue(state.history.isEmpty())
    }

    @Test
    fun `empty input is rejected`() = runBlocking {
        val outcome = controller.evaluateNow("   ")
        assertFalse(outcome.ok)
        assertEquals("Enter an expression", controller.state.value.error)
        assertTrue(controller.state.value.history.isEmpty())
    }

    @Test
    fun `Ans and PreAns work through the controller`() = runBlocking {
        controller.evaluateNow("2+3")
        controller.evaluateNow("Ans*2")
        controller.evaluateNow("PreAns+1")
        assertEquals("6", controller.state.value.result?.text)
        assertEquals(3, controller.state.value.history.size)
    }

    @Test
    fun `settings change evaluation behavior and persist`() = runBlocking {
        controller.setAngle(AngleMode.RAD)
        assertEquals(AngleMode.RAD, settingsRepo.load().angleMode)
        assertEquals("1/2", controller.evaluateNow("sin(pi/6)").result?.text)

        controller.setCalcType(CalcType.DECIMAL)
        assertEquals(CalcType.DECIMAL, settingsRepo.load().calcType)
        val decimal = controller.evaluateNow("1/3").result?.text
        assertNotNull(decimal)
        assertTrue(decimal!!.startsWith("0.3333"), "got $decimal")

        controller.setOutputFormat(OutputFormat.MIXED_FRACTION)
        assertEquals(OutputFormat.MIXED_FRACTION, settingsRepo.load().outputFormat)
        assertEquals("2 1/3", controller.evaluateNow("7/3").result?.text)

        controller.setAngle(AngleMode.DEG)
        controller.setCalcType(CalcType.SYMBOLIC)
        assertEquals(AngleMode.DEG, settingsRepo.load().angleMode)
        assertEquals(CalcType.SYMBOLIC, settingsRepo.load().calcType)
    }

    @Test
    fun `theme history panel and keypad layers update state and persist`() {
        assertTrue(controller.state.value.settings.darkTheme)
        controller.toggleTheme()
        assertFalse(controller.state.value.settings.darkTheme)
        assertFalse(settingsRepo.load().darkTheme)

        assertTrue(controller.state.value.historyOpen)
        controller.toggleHistoryPanel()
        assertFalse(controller.state.value.historyOpen)
        controller.toggleHistoryPanel()
        assertTrue(controller.state.value.historyOpen)

        controller.toggleShift()
        assertTrue(controller.state.value.shift)
        assertFalse(controller.state.value.alpha)
        controller.toggleAlpha()
        assertTrue(controller.state.value.alpha)
        assertFalse(controller.state.value.shift)
        controller.resetShift()
        assertTrue(controller.state.value.alpha)
        controller.toggleAlpha()
        assertFalse(controller.state.value.alpha)
    }

    @Test
    fun `recall delete clear and history navigation`() = runBlocking {
        controller.evaluateNow("1+1")
        controller.evaluateNow("2+2")
        val hist = controller.state.value.history
        assertEquals(listOf("2+2", "1+1"), hist.map { it.inputText })

        controller.recall(hist[1])
        assertEquals("1+1", controller.state.value.input)
        assertNull(controller.state.value.result)

        controller.updateInput("draft")
        controller.historyPrev()
        assertEquals("2+2", controller.state.value.input)
        controller.historyPrev()
        assertEquals("1+1", controller.state.value.input)
        controller.historyPrev()
        assertEquals("1+1", controller.state.value.input)
        controller.historyNext()
        assertEquals("2+2", controller.state.value.input)
        controller.historyNext()
        assertEquals("draft", controller.state.value.input)
        assertEquals(-1, controller.state.value.historyIndex)

        controller.deleteHistory(hist[0].id)
        assertEquals(listOf("1+1"), controller.state.value.history.map { it.inputText })
        assertEquals(1, history.count())
        controller.clearHistory()
        assertTrue(controller.state.value.history.isEmpty())
        assertEquals(0, history.count())
    }

    @Test
    fun `history limit setting trims stored entries`() = runBlocking {
        controller.setHistoryLimit(2)
        assertEquals(2, settingsRepo.load().historyLimit)
        controller.evaluateNow("1+1")
        controller.evaluateNow("2+2")
        controller.evaluateNow("3+3")
        val hist = controller.state.value.history
        assertEquals(2, hist.size)
        assertEquals(listOf("3+3", "2+2"), hist.map { it.inputText })
        assertEquals(2, history.count())
    }

    @Test
    fun `AC keeps history and Ans`() = runBlocking {
        controller.evaluateNow("2+3")
        assertEquals("5", controller.state.value.result?.text)
        controller.clear()
        val state = controller.state.value
        assertEquals("", state.input)
        assertNull(state.result)
        assertNull(state.error)
        assertEquals(1, state.history.size)
        // Ans survives AC.
        assertEquals("5", TestSupport.text("Ans"))
    }

    @Test
    fun `history is reloaded on a new controller instance`() = runBlocking {
        controller.evaluateNow("9*9")
        assertEquals("81", controller.state.value.result?.text)
        assertEquals(1, controller.state.value.history.size)

        val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller2 = CalculatorController(
            engine = TestSupport.engine,
            history = HistoryRepository(dir.resolve("calcwin.db")),
            settingsRepo = SettingsRepository(dir.resolve("settings.json")),
            scope = scope2,
            closeEngineOnClose = false,
        )
        try {
            runBlocking { controller2.initialize() }
            assertEquals(1, controller2.state.value.history.size)
            assertEquals("9*9", controller2.state.value.history[0].inputText)
            assertEquals("81", controller2.state.value.history[0].outputText)
        } finally {
            controller2.close()
            scope2.cancel()
        }
    }
}
