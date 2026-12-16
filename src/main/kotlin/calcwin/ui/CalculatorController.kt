package calcwin.ui

import calcwin.data.AppSettings
import calcwin.data.GraphWorkspacesRepository
import calcwin.data.HistoryEntry
import calcwin.data.HistoryRepository
import calcwin.data.MatrixData
import calcwin.data.ScientificConstants
import calcwin.data.SettingsRepository
import calcwin.data.UnitConverter
import calcwin.data.UserFunction
import calcwin.data.UserFunctionSaveResult
import calcwin.data.UserFunctionService
import calcwin.data.UserFunctionValidation
import calcwin.data.UserFunctionsRepository
import calcwin.data.VariableNames
import calcwin.data.VariableStoreRepository
import calcwin.data.VectorData
import calcwin.details.DetailsEngine
import calcwin.details.DetailsOutcome
import calcwin.details.DetailsReport
import calcwin.input.AstJson
import calcwin.input.MathNode
import calcwin.input.ParseException
import calcwin.input.Parser
import calcwin.math.AngleMode
import calcwin.math.BaseNConfig
import calcwin.math.CalcType
import calcwin.math.EvalConfig
import calcwin.math.EvalOutcome
import calcwin.math.FormattedResult
import calcwin.math.NumBase
import calcwin.math.OutputFormat
import calcwin.math.StatMode
import calcwin.math.StatOutcome
import calcwin.math.StatRow
import calcwin.math.StatResult
import calcwin.math.StatService
import calcwin.math.SymjaEngine
import calcwin.math.TableOutcome
import calcwin.math.TableResult
import calcwin.math.TableService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

/** Observable UI state for the Phase 2 calculator. */
data class CalcState(
    val input: String = "",
    val result: FormattedResult? = null,
    val error: String? = null,
    val evaluating: Boolean = false,
    val engineReady: Boolean = false,
    val engineError: String? = null,
    val history: List<HistoryEntry> = emptyList(),
    val historyOpen: Boolean = true,
    val settings: AppSettings = AppSettings(),
    val shift: Boolean = false,
    val alpha: Boolean = false,
    /** -1 = not browsing history; 0 = newest entry, 1 = next older, ... */
    val historyIndex: Int = -1,
    // ---- Phase 2
    val mode: CalculatorMode = CalculatorMode.COMPUTE,
    val userFunctions: List<UserFunction> = emptyList(),
    val toolPanel: ToolPanel? = null,
    val detailsOpen: Boolean = false,
    val detailsLoading: Boolean = false,
    val details: DetailsReport? = null,
    val detailsError: String? = null,
    val baseN: BaseNConfig = BaseNConfig(),
    val statResult: StatResult? = null,
    val statError: String? = null,
    val statBusy: Boolean = false,
    val tableResult: TableResult? = null,
    val tableError: String? = null,
    val tableBusy: Boolean = false,
)

/**
 * Calculator controller (Phase 2): owns input text, evaluation lifecycle, settings,
 * keypad layers, Ans/PreAns (inside [SymjaEngine]), history, modes, expression
 * details, statistics, tables, user functions and matrix/vector persistence.
 *
 * All blocking work (Symja/SQLite/file IO) runs on Dispatchers.Default/IO; the
 * deterministic suspend entry points (`evaluateNow`, `loadDetailsNow`, …) are used
 * by tests and available to callers that await results.
 */
class CalculatorController(
    private val engine: SymjaEngine,
    private val history: HistoryRepository,
    private val settingsRepo: SettingsRepository,
    private val scope: CoroutineScope,
    initialSettings: AppSettings? = null,
    /** When false, [close] leaves the engine open (used by tests sharing an engine). */
    private val closeEngineOnClose: Boolean = true,
    private val userFunctionsRepo: UserFunctionsRepository? = null,
    private val variableStoreRepo: VariableStoreRepository? = null,
    private val graphWorkspacesRepo: GraphWorkspacesRepository? = null,
) {
    private val log = LoggerFactory.getLogger(CalculatorController::class.java)

    /** Exposed for Phase 3 panels (graph sampling, script execution) and tests. */
    val symjaEngine: SymjaEngine get() = engine

    /** Graph workspace persistence, when configured (the GUI always provides it). */
    val graphWorkspaces: GraphWorkspacesRepository? get() = graphWorkspacesRepo

    val unitConverter: UnitConverter = UnitConverter.loadDefault()
    val scientificConstants: ScientificConstants = ScientificConstants.loadDefault()

    private val detailsEngine = DetailsEngine(engine)
    private val statService = StatService(engine)
    private val tableService = TableService(engine)
    private val userFunctionService: UserFunctionService? =
        if (userFunctionsRepo != null) UserFunctionService(engine, userFunctionsRepo) else null

    private val _state = MutableStateFlow(CalcState(historyOpen = true))
    val state: StateFlow<CalcState> = _state.asStateFlow()

    private var evalJob: Job? = null
    private var detailsJob: Job? = null
    private var statJob: Job? = null
    private var tableJob: Job? = null
    private var historyDraft: String = ""

    @Volatile
    private var initialized: Boolean = false

    init {
        val settings = (initialSettings ?: settingsRepo.load()).sanitized()
        runCatching { history.updateLimit(settings.historyLimit) }
            .onFailure { log.warn("Could not apply history limit", it) }
        val entries = runCatching { history.list() }.getOrDefault(emptyList())
        val functions = loadUserFunctionsFromRepo()
        if (functions.isNotEmpty()) {
            runCatching { engine.setUserDefinitions(functions.map { it.symjaDefinition() }) }
                .onFailure { log.warn("Could not register user functions", it) }
        }
        _state.value = CalcState(
            settings = settings,
            history = entries,
            historyOpen = true,
            engineReady = engine.initialized,
            userFunctions = functions,
        )
    }

    // ------------------------------------------------------------ lifecycle

    /** Initializes the Symja engine in the background (called once at startup). */
    fun initializeAsync() {
        if (initialized) return
        scope.launch { initialize() }
    }

    /** Suspend initialization; idempotent. Safe to call concurrently. */
    suspend fun initialize() {
        if (initialized) return
        val report = runCatching {
            withContext(Dispatchers.Default) { engine.initialize() }
        }
        val failure = report.exceptionOrNull()
        if (failure != null) {
            log.warn("Symja engine initialization failed", failure)
            _state.update {
                it.copy(
                    engineReady = false,
                    engineError = failure.message ?: failure.javaClass.simpleName,
                )
            }
            return
        }
        val r = report.getOrThrow()
        val entries = runCatching { withContext(Dispatchers.IO) { history.list() } }.getOrDefault(emptyList())
        val functions = loadUserFunctionsFromRepo()
        initialized = true
        _state.update {
            it.copy(
                engineReady = true,
                engineError = null,
                history = entries,
                userFunctions = functions,
            )
        }
        log.info(
            "Controller initialized: engine ready in {} ms, {} definitions ({} failed), {} history entries, {} user functions",
            r.initDurationMs, r.definitionsTotal, r.definitionsFailed, entries.size, functions.size,
        )
    }

    fun close() {
        evalJob?.cancel()
        detailsJob?.cancel()
        statJob?.cancel()
        tableJob?.cancel()
        if (closeEngineOnClose) engine.close()
    }

    // ------------------------------------------------------------ modes / tools / config

    fun setMode(mode: CalculatorMode) {
        _state.update {
            it.copy(mode = mode, error = null, detailsOpen = false, detailsError = null, historyIndex = -1)
        }
    }

    fun setBaseN(base: NumBase? = null, bitWidth: Int? = null) {
        val current = _state.value.baseN
        val updated = BaseNConfig(
            base = base ?: current.base,
            bitWidth = bitWidth ?: current.bitWidth,
        )
        _state.update { it.copy(baseN = updated) }
    }

    /** S⇌D: quick FRAC (symbolic) ↔ DEC (decimal) toggle. */
    fun toggleCalcType() {
        val next = if (_state.value.settings.calcType == CalcType.SYMBOLIC) CalcType.DECIMAL else CalcType.SYMBOLIC
        setCalcType(next)
    }

    fun openTool(panel: ToolPanel) {
        _state.update { it.copy(toolPanel = panel) }
    }

    fun closeTool() {
        _state.update { it.copy(toolPanel = null) }
    }

    /** Parser entry point that knows user-function names, constants and matrix/vector names. */
    fun parseInput(text: String): MathNode = Parser.parse(
        text,
        userFunctions = userFunctionNames(),
        variables = knownSymbols(),
    )

    fun userFunctionNames(): Set<String> = _state.value.userFunctions.map { it.name }.toSet()

    fun knownSymbols(): Set<String> = buildSet {
        addAll(scientificConstants.toKnownSymbols())
        addAll(VariableNames.MATRICES)
        addAll(VariableNames.VECTORS)
    }

    /** Symja input values for constants and persisted matrix/vector variables. */
    fun variableContext(): Map<String, String> {
        val out = LinkedHashMap<String, String>(scientificConstants.toVariablesMap())
        runCatching { variableStoreRepo?.toVariablesMap() }.getOrNull()?.let { out.putAll(it) }
        return out
    }

    private fun currentEvalConfig(): EvalConfig {
        val s = _state.value.settings
        return when (_state.value.mode) {
            CalculatorMode.BASE_N -> EvalConfig(
                angleMode = s.angleMode,
                calcType = CalcType.SYMBOLIC,
                outputFormat = OutputFormat.NORMAL,
                baseN = _state.value.baseN,
            )
            CalculatorMode.MATRIX, CalculatorMode.VECTOR -> EvalConfig(s.angleMode, s.calcType, OutputFormat.NORMAL)
            else -> EvalConfig(s.angleMode, s.calcType, s.outputFormat)
        }
    }

    // ------------------------------------------------------------ input / evaluation

    fun updateInput(text: String) {
        _state.update { it.copy(input = text, historyIndex = -1) }
    }

    /** Clears input, result and error (AC); Ans/PreAns and history are kept. */
    fun clear() {
        _state.update { it.copy(input = "", result = null, error = null, historyIndex = -1) }
    }

    /** Shows a client-side validation error (e.g. unfilled 2D placeholders) in the display card. */
    fun reportError(message: String) {
        _state.update { it.copy(error = message, result = null, evaluating = false, historyIndex = -1) }
    }

    fun evaluate() {
        if (_state.value.evaluating) return
        val input = _state.value.input
        evalJob = scope.launch {
            runCatching { performEvaluation(input) }
                .onFailure { t ->
                    log.warn("Evaluation coroutine failed", t)
                    _state.update {
                        it.copy(evaluating = false, error = t.message ?: "Evaluation failed")
                    }
                }
        }
    }

    /** Evaluates [text] immediately (sets the input first); used by matrix/vector operation buttons. */
    fun evaluateText(text: String) {
        _state.update { it.copy(input = text, historyIndex = -1) }
        evaluate()
    }

    /** Deterministic suspend evaluation used by tests (and available to callers that await results). */
    suspend fun evaluateNow(input: String = _state.value.input): EvalOutcome {
        if (!initialized) initialize()
        return performEvaluation(input)
    }

    private suspend fun performEvaluation(rawInput: String): EvalOutcome {
        val input = rawInput.trim()
        if (input.isEmpty()) {
            val message = "Enter an expression"
            _state.update { it.copy(error = message, result = null, evaluating = false, historyIndex = -1) }
            return EvalOutcome.failure(message)
        }
        val ast = try {
            parseInput(input)
        } catch (e: ParseException) {
            val message = e.message ?: "Invalid expression"
            _state.update { it.copy(error = message, result = null, evaluating = false, historyIndex = -1) }
            return EvalOutcome.failure(message)
        }
        _state.update { it.copy(evaluating = true, error = null, historyIndex = -1) }
        val config = currentEvalConfig()
        val variables = variableContext()
        val outcome = withContext(Dispatchers.Default) { engine.evaluate(ast, config, variables) }
        if (outcome.ok && outcome.result != null) {
            val result = outcome.result
            recordHistory(input, ast, result)
            val entries = runCatching { withContext(Dispatchers.IO) { history.list() } }
                .getOrDefault(_state.value.history)
            _state.update {
                it.copy(evaluating = false, result = result, error = null, history = entries)
            }
        } else {
            _state.update {
                it.copy(evaluating = false, result = null, error = outcome.error ?: "Evaluation failed")
            }
        }
        return outcome
    }

    private suspend fun recordHistory(input: String, ast: MathNode, result: FormattedResult) {
        val inputJson = runCatching { AstJson.encode(ast) }.getOrDefault("")
        val outputJson = runCatching { AstJson.encodeResult(result.text, result.latex) }.getOrDefault("")
        val mode = _state.value.mode.name
        val write = runCatching {
            withContext(Dispatchers.IO) {
                history.add(
                    inputText = input,
                    inputJson = inputJson,
                    outputText = result.text,
                    outputJson = outputJson,
                    mode = mode,
                )
            }
        }
        write.onFailure { log.warn("Could not write history entry", it) }
    }

    // ------------------------------------------------------------ expression details

    fun openDetails() {
        _state.update { it.copy(detailsOpen = true, detailsLoading = true, detailsError = null) }
        detailsJob?.cancel()
        detailsJob = scope.launch {
            runCatching { loadDetailsNow() }
                .onFailure { t ->
                    log.warn("Details coroutine failed", t)
                    _state.update { it.copy(detailsLoading = false, detailsError = t.message ?: "Could not build details") }
                }
        }
    }

    fun toggleDetails() {
        if (_state.value.detailsOpen) closeDetails() else openDetails()
    }

    fun closeDetails() {
        detailsJob?.cancel()
        _state.update { it.copy(detailsOpen = false, detailsLoading = false) }
    }

    /** Builds the details report for [input] and updates state; deterministic for tests. */
    suspend fun loadDetailsNow(input: String = _state.value.input): DetailsOutcome {
        val text = input.trim()
        if (text.isEmpty()) {
            val failure = DetailsOutcome(false, error = "Enter an expression first")
            _state.update { it.copy(detailsOpen = true, detailsLoading = false, detailsError = failure.error, details = null) }
            return failure
        }
        val ast = try {
            parseInput(text)
        } catch (e: ParseException) {
            val failure = DetailsOutcome(false, error = e.message ?: "Invalid expression")
            _state.update { it.copy(detailsOpen = true, detailsLoading = false, detailsError = failure.error, details = null) }
            return failure
        }
        _state.update { it.copy(detailsOpen = true, detailsLoading = true, detailsError = null) }
        val settings = _state.value.settings
        val config = EvalConfig(settings.angleMode, settings.calcType, OutputFormat.NORMAL)
        val variables = variableContext()
        val outcome = withContext(Dispatchers.Default) {
            detailsEngine.build(ast, text, config, variables)
        }
        _state.update {
            it.copy(
                detailsOpen = true,
                detailsLoading = false,
                details = outcome.report,
                detailsError = if (outcome.ok) null else (outcome.error ?: "Could not build details"),
            )
        }
        return outcome
    }

    // ------------------------------------------------------------ statistics

    fun computeStats(mode: StatMode, rows: List<StatRow>) {
        statJob?.cancel()
        _state.update { it.copy(statBusy = true, statError = null, statResult = null) }
        statJob = scope.launch {
            val outcome = withContext(Dispatchers.Default) { statService.compute(mode, rows) }
            applyStatOutcome(outcome)
        }
    }

    suspend fun computeStatsNow(mode: StatMode, rows: List<StatRow>): StatOutcome {
        _state.update { it.copy(statBusy = true, statError = null, statResult = null) }
        val outcome = withContext(Dispatchers.Default) { statService.compute(mode, rows) }
        applyStatOutcome(outcome)
        return outcome
    }

    private fun applyStatOutcome(outcome: StatOutcome) {
        _state.update {
            it.copy(
                statBusy = false,
                statResult = outcome.result,
                statError = if (outcome.ok) null else (outcome.error ?: "Statistics failed"),
            )
        }
    }

    // ------------------------------------------------------------ tables

    fun generateTable(f: String, g: String?, start: String, end: String, step: String) {
        tableJob?.cancel()
        _state.update { it.copy(tableBusy = true, tableError = null, tableResult = null) }
        tableJob = scope.launch {
            val outcome = withContext(Dispatchers.Default) {
                generateTableBlocking(f, g, start, end, step)
            }
            applyTableOutcome(outcome)
        }
    }

    suspend fun generateTableNow(f: String, g: String?, start: String, end: String, step: String): TableOutcome {
        _state.update { it.copy(tableBusy = true, tableError = null, tableResult = null) }
        val outcome = withContext(Dispatchers.Default) { generateTableBlocking(f, g, start, end, step) }
        applyTableOutcome(outcome)
        return outcome
    }

    private fun generateTableBlocking(f: String, g: String?, start: String, end: String, step: String): TableOutcome {
        val settings = _state.value.settings
        val config = EvalConfig(settings.angleMode, settings.calcType, OutputFormat.NORMAL)
        return tableService.generate(
            fText = f,
            gText = g,
            startText = start,
            endText = end,
            stepText = step,
            config = config,
            userFunctions = userFunctionNames(),
            variables = variableContext(),
        )
    }

    private fun applyTableOutcome(outcome: TableOutcome) {
        _state.update {
            it.copy(
                tableBusy = false,
                tableResult = outcome.result,
                tableError = if (outcome.ok) null else (outcome.error ?: "Could not generate table"),
            )
        }
    }

    // ------------------------------------------------------------ user functions

    private fun loadUserFunctionsFromRepo(): List<UserFunction> {
        val repo = userFunctionsRepo ?: return emptyList()
        return runCatching {
            repo.seedDefaults()
            repo.list()
        }.onFailure { log.warn("Could not load user functions", it) }.getOrDefault(emptyList())
    }

    fun refreshUserFunctions() {
        val functions = loadUserFunctionsFromRepo()
        _state.update { it.copy(userFunctions = functions) }
    }

    fun validateUserFunction(fn: UserFunction): UserFunctionValidation {
        val service = userFunctionService
            ?: return UserFunctionValidation(false, "User functions are unavailable")
        return service.validate(fn)
    }

    suspend fun saveUserFunction(fn: UserFunction): UserFunctionSaveResult {
        val service = userFunctionService
            ?: return UserFunctionSaveResult(false, error = "User functions are unavailable")
        val result = withContext(Dispatchers.Default) { service.save(fn) }
        if (result.ok) refreshUserFunctions()
        return result
    }

    suspend fun deleteUserFunction(id: String): Boolean {
        val service = userFunctionService ?: return false
        val deleted = withContext(Dispatchers.Default) { service.delete(id) }
        if (deleted) refreshUserFunctions()
        return deleted
    }

    // ------------------------------------------------------------ matrices / vectors

    suspend fun loadMatrix(name: String): MatrixData? = withContext(Dispatchers.IO) {
        runCatching { variableStoreRepo?.loadMatrix(name) }.getOrNull()
    }

    suspend fun saveMatrix(name: String, data: MatrixData): Boolean = withContext(Dispatchers.IO) {
        runCatching { variableStoreRepo?.saveMatrix(name, data); variableStoreRepo != null }.getOrDefault(false)
    }

    suspend fun loadVector(name: String): VectorData? = withContext(Dispatchers.IO) {
        runCatching { variableStoreRepo?.loadVector(name) }.getOrNull()
    }

    suspend fun saveVector(name: String, data: VectorData): Boolean = withContext(Dispatchers.IO) {
        runCatching { variableStoreRepo?.saveVector(name, data); variableStoreRepo != null }.getOrDefault(false)
    }

    // ------------------------------------------------------------ history actions

    fun recall(entry: HistoryEntry) {
        _state.update {
            it.copy(input = entry.inputText, result = null, error = null, historyIndex = -1)
        }
    }

    fun historyPrev() {
        val s = _state.value
        if (s.history.isEmpty()) return
        val next = if (s.historyIndex < 0) 0 else (s.historyIndex + 1).coerceAtMost(s.history.size - 1)
        if (s.historyIndex < 0) historyDraft = s.input
        _state.update {
            it.copy(historyIndex = next, input = s.history[next].inputText, result = null, error = null)
        }
    }

    fun historyNext() {
        val s = _state.value
        if (s.historyIndex < 0) return
        if (s.historyIndex == 0) {
            _state.update { it.copy(historyIndex = -1, input = historyDraft) }
        } else {
            val next = s.historyIndex - 1
            _state.update {
                it.copy(historyIndex = next, input = s.history[next].inputText, result = null, error = null)
            }
        }
    }

    fun deleteHistory(id: Long) {
        runCatching { history.delete(id) }.onFailure { log.warn("Could not delete history entry", it) }
        refreshHistory()
    }

    fun clearHistory() {
        runCatching { history.clear() }.onFailure { log.warn("Could not clear history", it) }
        refreshHistory()
    }

    private fun refreshHistory() {
        val entries = runCatching { history.list() }.getOrDefault(emptyList())
        _state.update { it.copy(history = entries, historyIndex = -1) }
    }

    // ------------------------------------------------------------ settings / keypad layers

    fun setAngle(mode: AngleMode) = updateSettings { it.copy(angleMode = mode) }

    fun setCalcType(type: CalcType) = updateSettings { it.copy(calcType = type) }

    fun setOutputFormat(format: OutputFormat) = updateSettings { it.copy(outputFormat = format) }

    fun setHistoryLimit(limit: Int) = updateSettings { it.copy(historyLimit = limit) }

    fun toggleTheme() = updateSettings { it.copy(darkTheme = !it.darkTheme) }

    fun toggleHistoryPanel() {
        _state.update { it.copy(historyOpen = !it.historyOpen) }
    }

    fun toggleShift() {
        _state.update {
            if (it.shift) it.copy(shift = false) else it.copy(shift = true, alpha = false)
        }
    }

    fun toggleAlpha() {
        _state.update {
            if (it.alpha) it.copy(alpha = false) else it.copy(alpha = true, shift = false)
        }
    }

    fun resetShift() {
        if (_state.value.shift) _state.update { it.copy(shift = false) }
    }

    private fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val old = _state.value.settings
        val updated = transform(old).sanitized()
        if (updated == old) return
        _state.update { it.copy(settings = updated) }
        runCatching { settingsRepo.save(updated) }.onFailure { log.warn("Could not save settings", it) }
        if (updated.historyLimit != old.historyLimit) {
            runCatching { history.updateLimit(updated.historyLimit) }
                .onFailure { log.warn("Could not apply history limit", it) }
            refreshHistory()
        }
    }
}
