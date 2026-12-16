// The classic `BasicTextField(value, onValueChange, visualTransformation = ...)` API is
// deprecated in Compose 1.13 in favour of `TextFieldState` + `OutputTransformation`, but it
// is the API that accepts a `VisualTransformation` for `AnnotatedString` span highlighting
// and keeps cursor/selection behaviour stable. The deprecation warnings are suppressed for
// this file; migrating the colouring to `OutputTransformation` (or drawing highlighted text
// behind a transparent field) can be done later without changing the panel's behaviour.
@file:Suppress("DEPRECATION")

package calcwin.ui.script

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import calcwin.platform.LatexRenderer
import calcwin.script.ScriptEngine
import calcwin.script.ScriptFiles
import calcwin.script.ScriptOutput
import calcwin.script.ScriptPalette
import calcwin.script.ScriptRunResult
import calcwin.script.ScriptSamples
import calcwin.script.ScriptSource
import calcwin.script.ScriptSyntax
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Path
import java.util.Locale
import calcwin.ui.*

@Composable
fun ScriptPanel(
    controller: CalculatorController,
    renderer: LatexRenderer,
    modifier: Modifier = Modifier,
    autoRunSample: Boolean = false,
) {
    val appState by controller.state.collectAsState()
    val scope = rememberCoroutineScope()
    val userFunctions = remember(appState.userFunctions) { appState.userFunctions.map { it.name }.toSet() }
    val scriptEngine = remember(controller) { ScriptEngine(controller.symjaEngine, controller.userFunctionNames()) }

    // ---- state (restored from the in-session draft store when re-entering SCRIPT mode)
    var editorValue by remember {
        mutableStateOf(TextFieldValue(ScriptDraftStore.code, TextRange(ScriptDraftStore.code.length)))
    }
    var fileName by remember { mutableStateOf(ScriptDraftStore.fileName) }
    var currentPath by remember { mutableStateOf(ScriptDraftStore.currentPath) }
    var dirty by remember { mutableStateOf(ScriptDraftStore.dirty) }
    var paletteName by remember { mutableStateOf(ScriptDraftStore.paletteName) }
    var iterationLimit by remember { mutableStateOf(ScriptDraftStore.iterationLimit) }
    var outputs by remember { mutableStateOf(ScriptDraftStore.outputs) }
    var lastResult by remember { mutableStateOf(ScriptDraftStore.lastResult) }
    var running by remember { mutableStateOf(false) }
    var stopping by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeIsError by remember { mutableStateOf(false) }

    val palette = paletteName?.let { ScriptPalette.byName(it) } ?: ScriptPalette.forTheme(appState.settings.darkTheme)
    val statementCount = remember(editorValue.text) { ScriptSource.split(editorValue.text).size }
    val (cursorLine, cursorColumn) = remember(editorValue.text, editorValue.selection) {
        lineAndColumn(editorValue.text, editorValue.selection.max)
    }

    // ---- state helpers -------------------------------------------------------------

    fun loadScript(text: String, name: String, path: Path?) {
        editorValue = TextFieldValue(text, TextRange(0))
        fileName = name
        currentPath = path
        dirty = false
        outputs = emptyList()
        lastResult = null
        notice = null
        noticeIsError = false
        ScriptDraftStore.code = text
        ScriptDraftStore.fileName = name
        ScriptDraftStore.currentPath = path
        ScriptDraftStore.dirty = false
        ScriptDraftStore.outputs = emptyList()
        ScriptDraftStore.lastResult = null
    }

    fun startRun() {
        if (running) return
        val scriptText = editorValue.text
        if (scriptText.isBlank()) {
            notice = "Nothing to run — write a Mathematica/Symja statement first."
            noticeIsError = false
            return
        }
        notice = null
        noticeIsError = false
        outputs = emptyList()
        lastResult = null
        ScriptDraftStore.outputs = emptyList()
        ScriptDraftStore.lastResult = null
        running = true
        stopping = false
        val limit = iterationLimit
        scope.launch {
            try {
                // Idempotent: makes sure saved user functions are registered and the Symja
                // worker is warm. NonCancellable so leaving SCRIPT mode mid-init cannot
                // cancel the controller's initialization and leave a bogus engine error.
                withContext(NonCancellable) { runCatching { controller.initialize() } }
                val result = if (!isActive || stopping) {
                    // Stop was pressed while the engine was still starting.
                    val message = "Execution cancelled before the script started"
                    ScriptRunResult(
                        ok = false,
                        outputs = listOf(ScriptOutput(ScriptOutput.Kind.ERROR, message, statementIndex = 0)),
                        error = message,
                        cancelled = true,
                        statements = ScriptSource.split(scriptText).size,
                        iterationLimit = limit,
                        recursionLimit = ScriptEngine.RECURSION_LIMIT,
                    )
                } else {
                    withContext(Dispatchers.Default) {
                        scriptEngine.run(scriptText, iterationLimit = limit, timeoutMs = ScriptEngine.TIMEOUT_MS)
                    }
                }
                outputs = result.outputs
                lastResult = result
                ScriptDraftStore.outputs = result.outputs
                ScriptDraftStore.lastResult = result
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                val message = "Unexpected script error: ${t.message ?: t.javaClass.simpleName}"
                outputs = listOf(ScriptOutput(ScriptOutput.Kind.ERROR, message, statementIndex = 0))
                ScriptDraftStore.outputs = outputs
                notice = message
                noticeIsError = true
            } finally {
                running = false
                stopping = false
            }
        }
    }

    fun stopRun() {
        if (!running) return
        stopping = true
        scriptEngine.cancel()
    }

    fun openFile() {
        if (running) return
        val path = ScriptFiles.openScriptDialog(initialDirectory = currentPath?.parent) ?: return
        runCatching { ScriptFiles.read(path) }
            .onSuccess { text ->
                loadScript(text, path.fileName?.toString() ?: ScriptFiles.suggestedName(), path)
                notice = "Opened ${path.fileName} · ${lineCountOf(text)} lines"
                noticeIsError = false
            }
            .onFailure { error ->
                notice = "Could not open ${path.fileName}: ${error.message ?: error.javaClass.simpleName}"
                noticeIsError = true
            }
    }

    fun saveFile() {
        if (running) return
        val suggested = currentPath?.fileName?.toString() ?: fileName.ifBlank { ScriptFiles.suggestedName() }
        val path = ScriptFiles.saveScriptDialog(
            suggestedName = suggested,
            initialDirectory = currentPath?.parent,
        ) ?: return
        runCatching { ScriptFiles.write(path, editorValue.text) }
            .onSuccess {
                val name = path.fileName?.toString() ?: suggested
                fileName = name
                currentPath = path
                dirty = false
                ScriptDraftStore.fileName = name
                ScriptDraftStore.currentPath = path
                ScriptDraftStore.dirty = false
                notice = "Saved to ${path.toAbsolutePath()}"
                noticeIsError = false
            }
            .onFailure { error ->
                notice = "Could not save ${path.fileName}: ${error.message ?: error.javaClass.simpleName}"
                noticeIsError = true
            }
    }

    fun loadSample() {
        if (running) return
        loadScript(ScriptSamples.DEFAULT_SCRIPT, ScriptSamples.SAMPLE_FILE_NAME, null)
        notice = "Loaded the built-in sample script — press Run to execute it"
        noticeIsError = false
    }

    fun newScript() {
        if (running) return
        loadScript("", ScriptSamples.NEW_FILE_NAME, null)
        notice = "New script — write statements, then press Run"
        noticeIsError = false
    }

    fun clearConsole() {
        if (running) return
        outputs = emptyList()
        lastResult = null
        ScriptDraftStore.outputs = emptyList()
        ScriptDraftStore.lastResult = null
        notice = null
        noticeIsError = false
    }

    fun copyConsole() {
        if (outputs.isEmpty()) return
        val copied = copyToClipboard(buildTranscript(outputs))
        notice = if (copied) "Console copied to clipboard (${plural(outputs.size, "entry")})" else "Clipboard unavailable"
        noticeIsError = !copied
    }

    // ---- lifecycle: initialize once, auto-run the sample for screenshots, cancel on leave

    val runningState = rememberUpdatedState(running)
    DisposableEffect(Unit) {
        onDispose {
            // Leaving SCRIPT mode aborts an in-flight run; the engine rebuilds for the next one.
            if (runningState.value) scriptEngine.cancel()
        }
    }

    LaunchedEffect(Unit) {
        withContext(NonCancellable) { runCatching { controller.initialize() } }
        if (autoRunSample && !ScriptDraftStore.autoRan) {
            ScriptDraftStore.autoRan = true
            loadScript(ScriptSamples.DEFAULT_SCRIPT, ScriptSamples.SAMPLE_FILE_NAME, null)
            startRun()
        }
    }

    // ---- status line ---------------------------------------------------------------

    val (statusText, statusColor) = when {
        running -> (if (stopping) "Stopping…" else "Running…") to palette.accent
        notice != null -> notice!! to (if (noticeIsError) palette.error else palette.accent)
        lastResult != null -> {
            val result = lastResult!!
            when {
                result.cancelled ->
                    "Stopped after ${formatElapsed(result.durationMs)} — execution cancelled" to palette.error
                result.timedOut ->
                    "Timed out — ${result.error ?: "script exceeded ${ScriptEngine.formatDuration(ScriptEngine.TIMEOUT_MS)}"}" to palette.error
                !result.ok ->
                    "Error — ${result.error ?: "script failed"}" to palette.error
                else -> {
                    val parts = ArrayList<String>()
                    parts += "Done in ${formatElapsed(result.durationMs)}"
                    parts += plural(result.statements, "statement")
                    if (result.printCount > 0) parts += plural(result.printCount, "print")
                    if (result.resultCount > 0) parts += plural(result.resultCount, "result")
                    if (result.outputs.isEmpty()) parts += "no output"
                    parts.joinToString(" · ") to palette.success
                }
            }
        }
        else -> {
            val hint = when {
                statementCount == 0 -> "Ready — write a statement, then press Run or Ctrl+Enter"
                dirty -> "Ready · ${plural(statementCount, "statement")} · unsaved changes — press Run or Ctrl+Enter"
                else -> "Ready · ${plural(statementCount, "statement")} — press Run or Ctrl+Enter"
            }
            hint to palette.consoleMuted
        }
    }

    // ---- layout --------------------------------------------------------------------

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = palette.background,
        contentColor = palette.foreground,
        border = BorderStroke(1.dp, palette.border),
        modifier = modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ScriptPanelToolbar(
                fileName = fileName,
                dirty = dirty,
                running = running,
                iterationLimit = iterationLimit,
                palette = palette,
                engineReady = appState.engineReady,
                engineError = appState.engineError != null,
                onRun = { startRun() },
                onStop = { stopRun() },
                onOpen = { openFile() },
                onSave = { saveFile() },
                onLoadSample = { loadSample() },
                onNew = { newScript() },
                onIterationLimitChange = {
                    iterationLimit = it
                    ScriptDraftStore.iterationLimit = it
                },
                onPaletteChange = {
                    paletteName = it
                    ScriptDraftStore.paletteName = it
                },
            )

            // Two-pane work area: editor (left, ~57 %) + console (right, ~43 %).
            Row(
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ScriptEditorPane(
                    value = editorValue,
                    onValueChange = { newValue ->
                        val textChanged = newValue.text != editorValue.text
                        editorValue = newValue
                        if (textChanged) {
                            dirty = true
                            notice = null
                            ScriptDraftStore.code = newValue.text
                            ScriptDraftStore.dirty = true
                        }
                    },
                    onRun = { startRun() },
                    palette = palette,
                    userFunctions = userFunctions,
                    fileName = fileName,
                    dirty = dirty,
                    modifier = Modifier.weight(0.57f).fillMaxHeight(),
                )
                ScriptConsolePane(
                    outputs = outputs,
                    lastResult = lastResult,
                    running = running,
                    stopping = stopping,
                    userFunctions = userFunctions,
                    palette = palette,
                    renderer = renderer,
                    onCopy = { copyConsole() },
                    onClear = { clearConsole() },
                    modifier = Modifier.weight(0.43f).fillMaxHeight(),
                )
            }

            // Status line: state + duration/error, cursor position, active limits.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(statusColor),
                )
                Text(
                    statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "Ln $cursorLine, Col $cursorColumn",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = palette.consoleMuted,
                    maxLines = 1,
                )
                Text("·", style = MaterialTheme.typography.labelSmall, color = palette.consoleMuted)
                Text(
                    ScriptEngine.describeLimits(iterationLimit),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.consoleMuted,
                    maxLines = 1,
                )
            }
        }
    }
}

// ---------------------------------------------------------------- in-session draft

/**
 * Process-wide draft for the Programming panel so leaving SCRIPT mode (which removes
 * [ScriptPanel] from composition) and coming back does not lose the script or console.
 * Only live for the current app session; "Open"/"Save" are the way to persist.
 */
