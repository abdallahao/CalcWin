// The classic `BasicTextField(value, onValueChange, visualTransformation = ...)` API is
// deprecated in Compose 1.13 in favour of `TextFieldState` + `OutputTransformation`, but it
// is the API that accepts a `VisualTransformation` for `AnnotatedString` span highlighting
// and keeps cursor/selection behaviour stable. The deprecation warnings are suppressed for
// this file; migrating the colouring to `OutputTransformation` (or drawing highlighted text
// behind a transparent field) can be done later without changing the panel's behaviour.
@file:Suppress("DEPRECATION")

package calces.ui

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
import calces.platform.LatexRenderer
import calces.script.ScriptEngine
import calces.script.ScriptFiles
import calces.script.ScriptOutput
import calces.script.ScriptPalette
import calces.script.ScriptRunResult
import calces.script.ScriptSamples
import calces.script.ScriptSource
import calces.script.ScriptSyntax
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Path
import java.util.Locale

/**
 * Phase 3 Programming / Scripting panel (`CalculatorMode.SCRIPT`).
 *
 * Layout at 1360×800 dp (the app's default window):
 *  - toolbar row 1: title + file name + unsaved dot, Run / Stop, Open / Save / Sample / New;
 *  - toolbar row 2: iteration-limit chips (10,000 / 50,000 / 100,000), theme chips
 *    (Light / Dark / Monokai) and the fixed recursion 512 / timeout 60 s indicator;
 *  - two-pane work area: a line-numbered code editor on the left (~57 % width) and the
 *    console on the right (~43 % width). Both panes use the full remaining height, so a
 *    typical script and its full transcript (printed lines + LaTeX results) are visible
 *    at once without scrolling the window;
 *  - status line: running / stopped / done + duration / error, cursor Ln/Col and the
 *    active limits (`iteration limit 100,000 · recursion 512 · timeout 60 s`).
 *
 * Behaviour:
 *  - the editor is a multiline [BasicTextField] with a visual transformation that
 *    applies [ScriptSyntax] colours from the active [ScriptPalette] (offsets unchanged);
 *    a gutter shows logical line numbers aligned through the text layout (soft-wrapped
 *    lines stay correct) and shares the editor's scroll;
 *  - Run executes the script on [controller]'s [calces.math.SymjaEngine] via
 *    [ScriptEngine] on `Dispatchers.Default`; Stop calls [ScriptEngine.cancel] and the
 *    console reports "Stopped"; the engine recovers for the next run;
 *  - Ctrl+Enter inside the editor runs the script (the root CalcApp key handler passes
 *    SCRIPT-mode keys through);
 *  - `Print[...]` lines are selectable monospace text, CAS results render with
 *    [LatexView] (JLaTeXMath) plus a small plain-text line; Copy copies the transcript,
 *    Clear empties the console; long lines wrap and the pane scrolls (auto-follows the
 *    newest output);
 *  - Open / Save use [ScriptFiles] native dialogs for `.wl` / `.txt`; Open failure is
 *    reported in the status line; Save updates the file name and clears the unsaved dot;
 *  - the draft (code, file name, palette, iteration limit, last console) survives
 *    leaving and re-entering SCRIPT mode during the same app session (see
 *    [ScriptDraftStore]); it is not written to disk.
 *
 * @param controller calculator controller; provides `symjaEngine`, `initialize()` and
 *   the user-function names (registered definitions are already loaded in the engine).
 * @param renderer JLaTeXMath renderer used for RESULT entries.
 * @param autoRunSample when true, the built-in sample script is loaded and executed
 *   once on first composition (used by the screenshot / `--start-mode SCRIPT` helper);
 *   defaults to false so the panel opens idle with the sample in the editor and a ready
 *   hint in the console.
 */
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
            // Toolbar row 1: title, file name, actions.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f).padding(start = 2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (running) palette.accent else palette.success),
                        )
                        Text(
                            "Script Editor",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.foreground,
                            maxLines = 1,
                        )
                        Text(
                            "· $fileName" + if (dirty) " ●" else "",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            color = if (dirty) palette.accent else palette.consoleMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        "Mathematica / Symja language · one statement per line · ; hides a result",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.consoleMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                PaletteButton(
                    label = if (running) "Running…" else "▶  Run",
                    onClick = { startRun() },
                    palette = palette,
                    enabled = !running,
                    style = ScriptButtonStyle.PRIMARY,
                )
                PaletteButton(
                    label = "■  Stop",
                    onClick = { stopRun() },
                    palette = palette,
                    enabled = running,
                    style = if (running) ScriptButtonStyle.DANGER else ScriptButtonStyle.GHOST,
                )
                Box(Modifier.width(1.dp).height(22.dp).background(palette.border))
                PaletteButton("Open", onClick = { openFile() }, palette = palette, enabled = !running)
                PaletteButton("Save", onClick = { saveFile() }, palette = palette, enabled = !running)
                PaletteButton("Sample", onClick = { loadSample() }, palette = palette, enabled = !running)
                PaletteButton("New", onClick = { newScript() }, palette = palette, enabled = !running)
            }

            // Toolbar row 2: execution limits, palette chips, fixed recursion/timeout.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "ITERATION LIMIT",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.consoleMuted,
                    maxLines = 1,
                )
                ScriptEngine.ITERATION_LIMIT_CHOICES.forEach { choice ->
                    PaletteChip(
                        label = ScriptEngine.formatIterationLimit(choice),
                        selected = iterationLimit == choice,
                        onClick = {
                            iterationLimit = choice
                            ScriptDraftStore.iterationLimit = choice
                        },
                        palette = palette,
                        enabled = !running,
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    "THEME",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.consoleMuted,
                    maxLines = 1,
                )
                ScriptPalette.ALL.forEach { option ->
                    PaletteChip(
                        label = option.name,
                        selected = palette.name == option.name,
                        onClick = {
                            paletteName = option.name
                            ScriptDraftStore.paletteName = option.name
                        },
                        palette = palette,
                    )
                }
                Spacer(Modifier.weight(1f))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    appState.engineError != null -> palette.error
                                    appState.engineReady -> palette.success
                                    else -> palette.accent
                                },
                            ),
                    )
                    Text(
                        if (appState.engineReady) {
                            "Recursion ${ScriptEngine.RECURSION_LIMIT} · Timeout ${ScriptEngine.formatDuration(ScriptEngine.TIMEOUT_MS)}"
                        } else {
                            "Recursion ${ScriptEngine.RECURSION_LIMIT} · Timeout ${ScriptEngine.formatDuration(ScriptEngine.TIMEOUT_MS)} · engine starting…"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.consoleMuted,
                        maxLines = 1,
                    )
                }
            }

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
private object ScriptDraftStore {
    var code: String = ScriptSamples.DEFAULT_SCRIPT
    var fileName: String = ScriptSamples.SAMPLE_FILE_NAME
    var currentPath: Path? = null
    var dirty: Boolean = false
    var paletteName: String? = null
    var iterationLimit: Int = ScriptEngine.DEFAULT_ITERATION_LIMIT
    var outputs: List<ScriptOutput> = emptyList()
    var lastResult: ScriptRunResult? = null
    var autoRan: Boolean = false
}

// ---------------------------------------------------------------- editor pane

@Composable
private fun ScriptEditorPane(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onRun: () -> Unit,
    palette: ScriptPalette,
    userFunctions: Set<String>,
    fileName: String,
    dirty: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = palette.editorBackground,
        border = BorderStroke(1.dp, palette.border),
        modifier = modifier,
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
            ) {
                Text(
                    "EDITOR",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.consoleMuted,
                    maxLines = 1,
                )
                Text(
                    fileName + if (dirty) " ●" else "",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = if (dirty) palette.accent else palette.consoleMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "Ctrl+Enter ▸ Run",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.consoleMuted,
                    maxLines = 1,
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(palette.border.copy(alpha = 0.7f)))
            ScriptEditorBody(
                value = value,
                onValueChange = onValueChange,
                onRun = onRun,
                palette = palette,
                userFunctions = userFunctions,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Multi-line code editor: gutter with logical line numbers, highlighting, shared scroll. */
@Composable
private fun ScriptEditorBody(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onRun: () -> Unit,
    palette: ScriptPalette,
    userFunctions: Set<String>,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val code = value.text
    val lineHeight = 20.sp
    val fontSize = 13.sp
    val codeStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = fontSize,
        lineHeight = lineHeight,
        color = palette.foreground,
    )
    val gutterStyle = codeStyle.copy(color = palette.gutter)
    val lineHeightPx = with(density) { lineHeight.toPx() }
    val verticalPaddingPx = with(density) { 10.dp.toPx() }
    val gutterWidth = 44.dp

    // Syntax colours are applied as spans; the text (and therefore every offset) is unchanged.
    val visualTransformation = remember(palette, userFunctions) {
        object : VisualTransformation {
            override fun filter(text: AnnotatedString): TransformedText =
                TransformedText(
                    ScriptSyntax.annotate(text.text, palette, userFunctions),
                    OffsetMapping.Identity,
                )
        }
    }

    val lineStarts = remember(code) { lineStartOffsets(code) }
    val scroll = rememberScrollState()
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }

    // Logical line starts mapped onto visual lines, so wrapped lines keep the gutter aligned.
    val lineTops: List<Int> = remember(layout, lineStarts, code, lineHeightPx) {
        val textLayout = layout
        if (textLayout != null && textLayout.layoutInput.text.length == code.length) {
            lineStarts.map { start ->
                val visualLine = when {
                    // A trailing newline creates an empty final line at the very bottom.
                    start >= code.length && code.isNotEmpty() && code.endsWith('\n') ->
                        (textLayout.lineCount - 1).coerceAtLeast(0)
                    else -> textLayout.getLineForOffset(start.coerceIn(0, textLayout.layoutInput.text.length))
                }
                textLayout.getLineTop(visualLine).toInt()
            }
        } else {
            lineStarts.mapIndexed { index, _ -> (index * lineHeightPx).toInt() }
        }
    }

    BoxWithConstraints(modifier) {
        val viewportHeight = maxHeight
        val viewportPx = with(density) { viewportHeight.toPx() }
        val layoutHeightPx = layout?.size?.height?.toFloat() ?: 0f
        val gutterHeight = with(density) {
            maxOf(layoutHeightPx, (viewportPx - 2 * verticalPaddingPx).coerceAtLeast(0f)).toDp()
        }

        // Follow the caret while typing / moving it; the whole editor body scrolls together.
        LaunchedEffect(value.selection, layout, viewportPx) {
            val textLayout = layout ?: return@LaunchedEffect
            if (textLayout.layoutInput.text.length != code.length || viewportPx <= 0f) return@LaunchedEffect
            val cursor = value.selection.max.coerceIn(0, code.length)
            val rect = runCatching { textLayout.getCursorRect(cursor) }.getOrNull() ?: return@LaunchedEffect
            val top = verticalPaddingPx + rect.top
            val bottom = verticalPaddingPx + rect.bottom
            if (top < scroll.value) {
                scroll.scrollTo(top.toInt().coerceAtLeast(0))
            } else if (bottom > scroll.value + viewportPx) {
                scroll.scrollTo((bottom - viewportPx).toInt().coerceAtLeast(0))
            }
        }

        Box(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = viewportHeight)
                    .padding(vertical = 10.dp),
            ) {
                // Gutter: absolute line positions derived from the text layout.
                Box(modifier = Modifier.width(gutterWidth).height(gutterHeight)) {
                    for (index in lineStarts.indices) {
                        val top = lineTops.getOrElse(index) { (index * lineHeightPx).toInt() }
                        Text(
                            text = (index + 1).toString(),
                            style = gutterStyle,
                            maxLines = 1,
                            softWrap = false,
                            textAlign = TextAlign.End,
                            modifier = Modifier
                                .offset { IntOffset(0, top) }
                                .width(gutterWidth)
                                .padding(end = 8.dp),
                        )
                    }
                }
                Box(modifier = Modifier.weight(1f).padding(start = 6.dp, end = 18.dp)) {
                    CompositionLocalProvider(
                        LocalTextSelectionColors provides TextSelectionColors(
                            handleColor = palette.accent,
                            backgroundColor = palette.selection,
                        ),
                    ) {
                        BasicTextField(
                            value = value,
                            onValueChange = onValueChange,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onPreviewKeyEvent { event ->
                                    if (event.type == KeyEventType.KeyDown &&
                                        event.key == Key.Enter &&
                                        (event.isCtrlPressed || event.isMetaPressed)
                                    ) {
                                        onRun()
                                        true
                                    } else {
                                        false
                                    }
                                },
                            enabled = true,
                            textStyle = codeStyle,
                            singleLine = false,
                            maxLines = Int.MAX_VALUE,
                            minLines = 1,
                            visualTransformation = visualTransformation,
                            onTextLayout = { result -> layout = result },
                            interactionSource = remember { MutableInteractionSource() },
                            cursorBrush = SolidColor(palette.accent),
                            decorationBox = { innerTextField ->
                                Box(Modifier.fillMaxWidth()) {
                                    if (code.isEmpty()) {
                                        Text(
                                            "Write Mathematica/Symja statements…  e.g. Print[\"hello\"]  ·  f[x_] := x^2 + 1  ·  Solve[x^2 == 4, x]",
                                            style = codeStyle.copy(color = palette.consoleMuted.copy(alpha = 0.85f)),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                        )
                    }
                }
            }
        }

        if (layoutHeightPx + 2 * verticalPaddingPx > viewportPx) {
            VerticalScrollbar(
                adapter = rememberScrollbarAdapter(scroll),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .padding(vertical = 6.dp, horizontal = 3.dp),
                style = scriptScrollbarStyle(palette),
            )
        }
    }
}

// ---------------------------------------------------------------- console pane

@Composable
private fun ScriptConsolePane(
    outputs: List<ScriptOutput>,
    lastResult: ScriptRunResult?,
    running: Boolean,
    stopping: Boolean,
    userFunctions: Set<String>,
    palette: ScriptPalette,
    renderer: LatexRenderer,
    onCopy: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val itemCount = outputs.size + if (running) 1 else 0

    // Follow the newest output (snap, so screenshots and long transcripts stay deterministic).
    LaunchedEffect(outputs.size, running) {
        if (itemCount > 0) listState.scrollToItem(itemCount - 1)
    }

    val summary = when {
        running -> if (stopping) "stopping…" else "running…"
        outputs.isNotEmpty() -> {
            val parts = ArrayList<String>()
            parts += plural(outputs.size, "entry")
            lastResult?.let { parts += formatElapsed(it.durationMs) }
            parts.joinToString(" · ")
        }
        lastResult != null -> "no output"
        else -> "idle"
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = palette.consoleBackground,
        border = BorderStroke(1.dp, palette.border),
        modifier = modifier,
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 3.dp, bottom = 3.dp),
            ) {
                Text(
                    "CONSOLE",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.consoleMuted,
                    maxLines = 1,
                )
                Text(
                    "· $summary",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.consoleMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                MiniTextButton(
                    label = "Copy",
                    onClick = onCopy,
                    palette = palette,
                    enabled = outputs.isNotEmpty() && !running,
                )
                MiniTextButton(
                    label = "Clear",
                    onClick = onClear,
                    palette = palette,
                    enabled = outputs.isNotEmpty() && !running,
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(palette.border.copy(alpha = 0.7f)))
            Box(Modifier.fillMaxSize()) {
                if (outputs.isEmpty() && !running) {
                    ScriptConsoleIdle(
                        palette = palette,
                        userFunctions = userFunctions,
                        lastResult = lastResult,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    SelectionContainer(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().padding(vertical = 5.dp),
                        ) {
                            itemsIndexed(outputs) { _, output ->
                                ScriptConsoleEntry(output, palette, renderer)
                            }
                            if (running) {
                                item { ScriptConsoleRunningRow(palette) }
                            }
                        }
                    }
                    if (outputs.isNotEmpty()) {
                        VerticalScrollbar(
                            adapter = rememberScrollbarAdapter(listState),
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .padding(vertical = 4.dp, horizontal = 3.dp),
                            style = scriptScrollbarStyle(palette),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ScriptConsoleEntry(
    output: ScriptOutput,
    palette: ScriptPalette,
    renderer: LatexRenderer,
) {
    when (output.kind) {
        ScriptOutput.Kind.RESULT -> {
            Column(
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 14.dp, top = 5.dp, bottom = 6.dp),
            ) {
                Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Out[${output.statementIndex + 1}]",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = palette.accent,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.width(52.dp).padding(top = 5.dp),
                    )
                    LatexView(
                        latex = output.latex ?: output.text,
                        fallbackText = output.text,
                        renderer = renderer,
                        fontSizeSp = 17f,
                        color = palette.foreground,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    output.text,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = palette.consoleMuted,
                    lineHeight = 16.sp,
                    modifier = Modifier.fillMaxWidth().padding(start = 52.dp, top = 2.dp),
                )
            }
        }

        ScriptOutput.Kind.PRINT -> {
            Text(
                // Keep blank printed lines visible (a plain empty Text can collapse to zero height).
                text = output.text.ifEmpty { " " },
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                color = palette.print,
                lineHeight = 20.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
            )
        }

        ScriptOutput.Kind.ERROR -> {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = palette.error.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, palette.error.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = "⚠ ${output.text}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = palette.error,
                    lineHeight = 18.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp),
                )
            }
        }

        ScriptOutput.Kind.INFO -> {
            Text(
                text = output.text,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = palette.consoleMuted,
                lineHeight = 16.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun ScriptConsoleRunningRow(palette: ScriptPalette) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(14.dp),
            color = palette.accent,
            strokeWidth = 2.dp,
        )
        Text(
            "Running script…",
            style = MaterialTheme.typography.labelMedium,
            color = palette.consoleMuted,
        )
    }
}

/** Ready hint (before any run) or the "no output" note after a run that printed nothing. */
@Composable
private fun ScriptConsoleIdle(
    palette: ScriptPalette,
    userFunctions: Set<String>,
    lastResult: ScriptRunResult?,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        val viewport = maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = viewport)
                    .padding(horizontal = 22.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                if (lastResult != null) {
                    Text(
                        "No console output",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.consoleForeground,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Ran ${plural(lastResult.statements, "statement")} in ${formatElapsed(lastResult.durationMs)} — " +
                            "every statement was suppressed with ';' or returned Null.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.consoleMuted,
                        lineHeight = 18.sp,
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(palette.success))
                        Text(
                            "Ready to run",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.consoleForeground,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Press ▶ Run or Ctrl+Enter to execute the script. Print[...] output and CAS results appear here; " +
                            "results are rendered with LaTeX plus a plain-text fallback.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.consoleMuted,
                        lineHeight = 18.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = palette.editorBackground,
                        border = BorderStroke(1.dp, palette.border.copy(alpha = 0.8f)),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                "SCRIPT CHEAT SHEET",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.accent,
                            )
                            CheatSheetLine("• One statement per line; end a line with ; to hide its value.", palette)
                            CheatSheetLine("• Definition: f[x_] := x^2 + 1 — then call f[3].", palette)
                            CheatSheetLine("• Loops: For[i = 1, i <= 5, i++, Print[i]], While[...], Do[...].", palette)
                            CheatSheetLine("• CAS: Solve[x^2 == 4, x], Integrate[x^2, x], N[Pi, 20].", palette)
                            CheatSheetLine("• Comments: (* ... *); strings: \"...\"; trailing ; suppresses the result.", palette)
                            if (userFunctions.isNotEmpty()) {
                                CheatSheetLine(
                                    "• User functions available: ${userFunctions.sorted().joinToString(", ")}.",
                                    palette,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Limits: ${ScriptEngine.describeLimits()} — Stop cancels a running script; the engine recovers for the next run.",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.consoleMuted,
                        lineHeight = 16.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun CheatSheetLine(text: String, palette: ScriptPalette) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        fontFamily = FontFamily.Monospace,
        color = palette.consoleMuted,
        lineHeight = 16.sp,
    )
}

// ---------------------------------------------------------------- toolbar controls

private enum class ScriptButtonStyle { GHOST, PRIMARY, DANGER }

@Composable
private fun PaletteButton(
    label: String,
    onClick: () -> Unit,
    palette: ScriptPalette,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: ScriptButtonStyle = ScriptButtonStyle.GHOST,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val filled = enabled && style != ScriptButtonStyle.GHOST
    val background = when {
        !enabled -> Color.Transparent
        style == ScriptButtonStyle.PRIMARY -> if (hovered) palette.success.copy(alpha = 0.86f) else palette.success
        style == ScriptButtonStyle.DANGER -> if (hovered) palette.error.copy(alpha = 0.86f) else palette.error
        else -> if (hovered) palette.selection else palette.editorBackground
    }
    val contentColor = when {
        !enabled -> palette.consoleMuted.copy(alpha = 0.55f)
        filled -> palette.onAccent
        else -> palette.foreground
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = background,
        contentColor = contentColor,
        border = if (style == ScriptButtonStyle.GHOST) {
            BorderStroke(1.dp, if (enabled) palette.border else palette.border.copy(alpha = 0.45f))
        } else {
            null
        },
        modifier = modifier
            .hoverable(interaction, enabled = enabled)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun PaletteChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    palette: ScriptPalette,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val background = when {
        selected -> palette.accent
        hovered && enabled -> palette.selection
        else -> palette.editorBackground
    }
    val contentColor = when {
        selected -> palette.onAccent
        !enabled -> palette.consoleMuted.copy(alpha = 0.55f)
        else -> palette.foreground
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = background,
        contentColor = contentColor,
        border = if (selected) null else BorderStroke(1.dp, palette.border),
        modifier = modifier
            .hoverable(interaction, enabled = enabled)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
private fun MiniTextButton(
    label: String,
    onClick: () -> Unit,
    palette: ScriptPalette,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (hovered && enabled) palette.selection else Color.Transparent)
            .hoverable(interaction, enabled = enabled)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = if (enabled) palette.consoleMuted else palette.consoleMuted.copy(alpha = 0.45f),
            maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------- pure helpers

private fun scriptScrollbarStyle(palette: ScriptPalette) = androidx.compose.foundation.ScrollbarStyle(
    minimalHeight = 24.dp,
    thickness = 8.dp,
    shape = RoundedCornerShape(4.dp),
    hoverDurationMillis = 200,
    unhoverColor = palette.gutter.copy(alpha = 0.35f),
    hoverColor = palette.gutter.copy(alpha = 0.75f),
)

/** Start offset of every logical line in [text]; always at least one line (offset 0). */
private fun lineStartOffsets(text: String): List<Int> {
    val starts = ArrayList<Int>()
    starts += 0
    for (index in text.indices) {
        if (text[index] == '\n') starts += index + 1
    }
    return starts
}

/** 1-based line and column for a character offset (used by the status line). */
private fun lineAndColumn(text: String, offset: Int): Pair<Int, Int> {
    val safe = offset.coerceIn(0, text.length)
    var line = 1
    var column = 1
    for (index in 0 until safe) {
        if (text[index] == '\n') {
            line++
            column = 1
        } else {
            column++
        }
    }
    return line to column
}

private fun lineCountOf(text: String): Int = text.count { it == '\n' } + 1

private fun plural(count: Int, noun: String): String = if (count == 1) "1 $noun" else "$count ${noun}s"

/** Compact duration for the status/console headers: `42 ms`, `0.54 s`, `5.13 s`. */
private fun formatElapsed(ms: Long): String =
    if (ms < 1_000L) "$ms ms" else String.format(Locale.ROOT, "%.2f s", ms / 1_000.0)

/**
 * Plain-text transcript of the console for the Copy button: one entry per line,
 * `Print` lines verbatim, results as `Out[n] = value`, errors prefixed with `ERROR:`.
 */
private fun buildTranscript(outputs: List<ScriptOutput>): String = outputs.joinToString("\n") { output ->
    when (output.kind) {
        ScriptOutput.Kind.RESULT -> "Out[${output.statementIndex + 1}] = ${output.text}"
        ScriptOutput.Kind.PRINT -> output.text
        ScriptOutput.Kind.ERROR -> "ERROR: ${output.text}"
        ScriptOutput.Kind.INFO -> output.text
    }
}
