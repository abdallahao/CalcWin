package calcwin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import calcwin.data.HistoryEntry
import calcwin.input.KeyAction
import calcwin.input.KeyCommand
import calcwin.input.KeypadKey
import calcwin.input.KeypadLayer
import calcwin.input.KeypadModel
import calcwin.input.Keymap
import calcwin.input.TwoDEditor
import calcwin.math.AngleMode
import calcwin.math.CalcType
import calcwin.math.LatexPrinter
import calcwin.math.OutputFormat
import calcwin.platform.LatexRenderer
import calcwin.ui.graph.GraphPanel
import calcwin.ui.script.ScriptPanel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Phase 2 calculator UI:
 *  - top mode bar (COMPUTE / COMPLEX / MATRIX / VECTOR / STAT / BASE-N / TABLE)
 *    and quick tools (Details F9, Units, Constants, Functions)
 *  - expanded display card with live LaTeX preview and multi-line result area
 *  - 8×6 keypad with amber SHIFT and cyan ALPHA legends above the main label,
 *    plus new EXE / '=' / ',' / S⇌D keys and template/complex/BASE-N palettes
 *  - mode panels (matrix/vector grids, STAT data grid, TABLE builder)
 *  - collapsible history side panel and modal overlays
 */
@Composable
fun CalcApp(controller: CalculatorController, renderer: LatexRenderer, autoRunScript: Boolean = false) {
    val state by controller.state.collectAsState()
    MaterialTheme(colorScheme = if (state.settings.darkTheme) DarkColors else LightColors) {
        val colors = MaterialTheme.colorScheme
        val focusRequester = remember { FocusRequester() }
        val twoDFocusRequester = remember { FocusRequester() }
        val scope = rememberCoroutineScope()
        var textField by remember { mutableStateOf(TextFieldValue("")) }
        var showClearConfirm by remember { mutableStateOf(false) }
        var inputMode by remember { mutableStateOf(InputMode.TEXT) }
        var twoDRevision by remember { mutableStateOf(0L) }
        var last2DSyncedText by remember { mutableStateOf("") }
        val twoDEditor = remember { TwoDEditor() }
        val twoDActive = (state.mode == CalculatorMode.COMPUTE || state.mode == CalculatorMode.COMPLEX) &&
            inputMode == InputMode.TWO_D
        val layer = when {
            state.shift -> KeypadLayer.SHIFT
            state.alpha -> KeypadLayer.ALPHA
            else -> KeypadLayer.MAIN
        }

        // Sync controller-driven input changes (history recall, ↑/↓, AC, matrix/vector insert) into the editor.
        LaunchedEffect(state.input) {
            if (textField.text != state.input) {
                textField = TextFieldValue(state.input, TextRange(state.input.length))
            }
        }
        LaunchedEffect(Unit) {
            runCatching { focusRequester.requestFocus() }
        }

        fun setInput(newText: String, cursor: Int) {
            textField = TextFieldValue(newText, TextRange(cursor))
            controller.updateInput(newText)
        }

        fun requestTextFocus() {
            scope.launch { runCatching { focusRequester.requestFocus() } }
        }

        fun request2DFocus() {
            scope.launch { runCatching { twoDFocusRequester.requestFocus() } }
        }

        fun syncTextTo2D() {
            twoDEditor.loadFromText(textField.text)
            twoDRevision++
        }

        fun sync2DToText() {
            val serialized = twoDEditor.toText()
            last2DSyncedText = serialized
            if (textField.text != serialized) setInput(serialized, serialized.length)
        }

        fun switchInputMode(target: InputMode) {
            if (target == inputMode) return
            if (target == InputMode.TWO_D) {
                // Only rebuild the 2D tree when the text was edited outside 2D mode;
                // otherwise keep an in-progress (possibly incomplete) 2D expression.
                if (twoDEditor.isEmpty || textField.text != last2DSyncedText) {
                    syncTextTo2D()
                }
                last2DSyncedText = textField.text
                inputMode = target
                request2DFocus()
            } else {
                sync2DToText()
                inputMode = target
                requestTextFocus()
            }
        }

        fun evaluateTwoD() {
            val ast = twoDEditor.toAst()
            if (ast == null) {
                controller.reportError(twoDEditor.validationError() ?: "Complete the 2D expression before evaluating.")
                return
            }
            val serialized = twoDEditor.toText()
            last2DSyncedText = serialized
            setInput(serialized, serialized.length)
            controller.evaluate()
        }

        LaunchedEffect(twoDActive) {
            if (twoDActive) request2DFocus()
        }

        fun insertAtCursor(text: String) {
            if (twoDActive) {
                twoDEditor.insertText(text)
                twoDRevision++
                request2DFocus()
                return
            }
            val cur = textField
            val start = cur.selection.min.coerceIn(0, cur.text.length)
            val end = cur.selection.max.coerceIn(0, cur.text.length)
            val newText = cur.text.replaceRange(start, end, text)
            setInput(newText, start + text.length)
        }

        fun insertAndFocus(text: String) {
            if (twoDActive) {
                twoDEditor.insertText(text)
                twoDRevision++
                request2DFocus()
                return
            }
            insertAtCursor(text)
            requestTextFocus()
        }

        fun deleteBackward() {
            val cur = textField
            val start = cur.selection.min.coerceIn(0, cur.text.length)
            val end = cur.selection.max.coerceIn(0, cur.text.length)
            when {
                start != end -> setInput(cur.text.removeRange(start, end), start)
                start > 0 -> setInput(cur.text.removeRange(start - 1, start), start - 1)
            }
        }

        fun deleteForward() {
            val cur = textField
            val start = cur.selection.min.coerceIn(0, cur.text.length)
            val end = cur.selection.max.coerceIn(0, cur.text.length)
            when {
                start != end -> setInput(cur.text.removeRange(start, end), start)
                start < cur.text.length -> setInput(cur.text.removeRange(start, start + 1), start)
            }
        }

        fun moveCursor(delta: Int) {
            val cur = textField
            val pos = (cur.selection.max + delta).coerceIn(0, cur.text.length)
            textField = cur.copy(selection = TextRange(pos))
        }

        fun runCommand(command: KeyCommand) {
            when (command) {
                KeyCommand.EVALUATE -> if (twoDActive) evaluateTwoD() else controller.evaluate()
                KeyCommand.CLEAR_ALL -> {
                    if (twoDActive) {
                        twoDEditor.clear()
                        twoDRevision++
                    }
                    controller.clear()
                    textField = TextFieldValue("")
                }
                KeyCommand.BACKSPACE -> if (twoDActive) {
                    twoDEditor.backspace()
                    twoDRevision++
                } else {
                    deleteBackward()
                }
                KeyCommand.DELETE -> if (twoDActive) {
                    twoDEditor.deleteForward()
                    twoDRevision++
                } else {
                    deleteForward()
                }
                KeyCommand.CURSOR_LEFT -> moveCursor(-1)
                KeyCommand.CURSOR_RIGHT -> moveCursor(1)
                KeyCommand.HISTORY_PREV -> controller.historyPrev()
                KeyCommand.HISTORY_NEXT -> controller.historyNext()
                KeyCommand.TOGGLE_HISTORY -> controller.toggleHistoryPanel()
                KeyCommand.TOGGLE_THEME -> controller.toggleTheme()
                KeyCommand.TOGGLE_SHIFT -> controller.toggleShift()
                KeyCommand.TOGGLE_ALPHA -> controller.toggleAlpha()
                KeyCommand.TOGGLE_CALC_TYPE -> controller.toggleCalcType()
                KeyCommand.OPEN_DETAILS -> controller.openDetails()
                KeyCommand.COPY, KeyCommand.PASTE, KeyCommand.CUT,
                KeyCommand.SELECT_ALL, KeyCommand.UNDO, KeyCommand.REDO -> Unit
            }
        }

        fun handleKeypad(key: KeypadKey, activeLayer: KeypadLayer) {
            when (val action = KeypadModel.actionFor(key, activeLayer)) {
                is KeyAction.Insert -> insertAtCursor(action.text)
                is KeyAction.Command -> runCommand(action.command)
            }
            if (key.toggle == null) controller.resetShift()
            if (twoDActive) request2DFocus() else requestTextFocus()
        }

        fun mapKey(key: Key): String? = when (key) {
            Key.Enter -> "Enter"
            Key.NumPadEnter -> "NumPadEnter"
            Key.Escape -> "Escape"
            Key.Backspace -> "Backspace"
            Key.Delete -> "Delete"
            Key.DirectionUp -> "DirectionUp"
            Key.DirectionDown -> "DirectionDown"
            Key.DirectionLeft -> "DirectionLeft"
            Key.DirectionRight -> "DirectionRight"
            Key.C -> "C"
            Key.V -> "V"
            Key.X -> "X"
            Key.A -> "A"
            Key.Z -> "Z"
            Key.Y -> "Y"
            Key.F2 -> "F2"
            Key.F3 -> "F3"
            Key.F9 -> "F9"
            else -> null
        }

        fun handlePhysicalKey(event: KeyEvent): Boolean {
            if (event.type != KeyEventType.KeyDown) return false
            // SCRIPT mode embeds its own code editor: let the editor receive Enter/Backspace/
            // arrows/clipboard keys instead of the calculator's input keymap.
            if (state.mode == CalculatorMode.SCRIPT) return false
            val overlayOpen = state.detailsOpen || state.toolPanel != null
            if (overlayOpen) {
                if (event.key == Key.Escape) {
                    if (state.detailsOpen) controller.closeDetails()
                    controller.closeTool()
                    return true
                }
                if (event.key == Key.F9) {
                    controller.closeTool()
                    controller.toggleDetails()
                    return true
                }
                return false
            }
            if (twoDActive) {
                // The 2D canvas handles typing, Enter, Backspace/Delete and arrow navigation;
                // only global shortcuts stay with the root handler.
                return when (event.key) {
                    Key.Escape -> {
                        twoDEditor.clear()
                        twoDRevision++
                        controller.clear()
                        textField = TextFieldValue("")
                        request2DFocus()
                        true
                    }
                    Key.F2 -> {
                        controller.toggleHistoryPanel()
                        true
                    }
                    Key.F3 -> {
                        controller.toggleTheme()
                        true
                    }
                    Key.F9 -> {
                        controller.toggleDetails()
                        true
                    }
                    else -> false
                }
            }
            val name = mapKey(event.key) ?: return false
            val binding = Keymap.resolve(
                key = name,
                ctrl = event.isCtrlPressed,
                shift = event.isShiftPressed,
                alt = event.isAltPressed,
            ) ?: return false
            // Copy/paste/cut/select-all/undo/redo are handled natively by the text editor.
            if (binding.command in Keymap.editorNativeCommands) return false
            return when (binding.command) {
                KeyCommand.EVALUATE -> {
                    controller.evaluate()
                    true
                }
                KeyCommand.CLEAR_ALL -> {
                    controller.clear()
                    textField = TextFieldValue("")
                    true
                }
                KeyCommand.BACKSPACE -> {
                    deleteBackward()
                    true
                }
                KeyCommand.DELETE -> {
                    deleteForward()
                    true
                }
                KeyCommand.HISTORY_PREV -> {
                    controller.historyPrev()
                    true
                }
                KeyCommand.HISTORY_NEXT -> {
                    controller.historyNext()
                    true
                }
                KeyCommand.CURSOR_LEFT -> {
                    moveCursor(-1)
                    true
                }
                KeyCommand.CURSOR_RIGHT -> {
                    moveCursor(1)
                    true
                }
                KeyCommand.TOGGLE_HISTORY -> {
                    controller.toggleHistoryPanel()
                    true
                }
                KeyCommand.TOGGLE_THEME -> {
                    controller.toggleTheme()
                    true
                }
                KeyCommand.OPEN_DETAILS -> {
                    controller.toggleDetails()
                    true
                }
                KeyCommand.TOGGLE_CALC_TYPE -> {
                    controller.toggleCalcType()
                    true
                }
                else -> false
            }
        }

        Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
            Box(modifier = Modifier.fillMaxSize().onPreviewKeyEvent { handlePhysicalKey(it) }) {
                Row(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight().padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TopBar(
                            state = state,
                            onToggleTheme = { controller.toggleTheme() },
                            onToggleHistory = { controller.toggleHistoryPanel() },
                            onDetails = { controller.openDetails() },
                            onTool = { controller.openTool(it) },
                        )
                        ModeBar(state = state, onMode = { controller.setMode(it) })

                        if (state.mode == CalculatorMode.COMPUTE || state.mode == CalculatorMode.COMPLEX ||
                            state.mode == CalculatorMode.BASE_N || state.mode == CalculatorMode.MATRIX ||
                            state.mode == CalculatorMode.VECTOR
                        ) {
                            DisplayCard(
                                state = state,
                                controller = controller,
                                textField = textField,
                                onValueChange = { tfv ->
                                    textField = tfv
                                    controller.updateInput(tfv.text)
                                },
                                focusRequester = focusRequester,
                                renderer = renderer,
                                onDetails = { controller.openDetails() },
                                twoDActive = twoDActive,
                                twoDEditor = twoDEditor,
                                twoDRevision = twoDRevision,
                                twoDFocusRequester = twoDFocusRequester,
                                onEditorMutated = { twoDRevision++ },
                                onEvaluate2D = { evaluateTwoD() },
                            )
                        }

                        when (state.mode) {
                            CalculatorMode.COMPUTE -> {
                                TogglesBar(
                                    state = state,
                                    onAngle = { controller.setAngle(it) },
                                    onCalcType = { controller.setCalcType(it) },
                                    onFormat = { controller.setOutputFormat(it) },
                                    inputMode = inputMode,
                                    onInputMode = { switchInputMode(it) },
                                )
                                Spacer(Modifier.weight(1f))
                                if (!twoDActive) TemplateBar(onInsert = { insertAndFocus(it) })
                                KeypadPanel(
                                    state = state,
                                    layer = layer,
                                    onKey = { key, activeLayer -> handleKeypad(key, activeLayer) },
                                    onLayer = { command -> runCommand(command) },
                                )
                            }

                            CalculatorMode.COMPLEX -> {
                                TogglesBar(
                                    state = state,
                                    onAngle = { controller.setAngle(it) },
                                    onCalcType = { controller.setCalcType(it) },
                                    onFormat = { controller.setOutputFormat(it) },
                                    inputMode = inputMode,
                                    onInputMode = { switchInputMode(it) },
                                )
                                Spacer(Modifier.weight(1f))
                                if (!twoDActive) ComplexPalette(onInsert = { insertAndFocus(it) })
                                KeypadPanel(
                                    state = state,
                                    layer = layer,
                                    onKey = { key, activeLayer -> handleKeypad(key, activeLayer) },
                                    onLayer = { command -> runCommand(command) },
                                )
                            }

                            CalculatorMode.BASE_N -> {
                                Spacer(Modifier.weight(1f))
                                BaseNControls(
                                    state = state,
                                    controller = controller,
                                    onInsert = { insertAndFocus(it) },
                                )
                                KeypadPanel(
                                    state = state,
                                    layer = layer,
                                    onKey = { key, activeLayer -> handleKeypad(key, activeLayer) },
                                    onLayer = { command -> runCommand(command) },
                                )
                            }

                            CalculatorMode.MATRIX -> MatrixPanel(controller, Modifier.weight(1f))
                            CalculatorMode.VECTOR -> VectorPanel(controller, Modifier.weight(1f))
                            CalculatorMode.STAT -> StatPanel(controller, state, renderer, Modifier.weight(1f))
                            CalculatorMode.TABLE -> TablePanel(controller, state, renderer, Modifier.weight(1f))
                            CalculatorMode.GRAPH -> GraphPanel(controller = controller, modifier = Modifier.weight(1f))
                            CalculatorMode.SCRIPT -> ScriptPanel(
                                controller = controller,
                                renderer = renderer,
                                modifier = Modifier.weight(1f),
                                autoRunSample = autoRunScript,
                            )
                        }
                    }
                    if (state.historyOpen && state.mode != CalculatorMode.GRAPH && state.mode != CalculatorMode.SCRIPT) {
                        Box(Modifier.width(1.dp).fillMaxHeight().background(colors.outlineVariant.copy(alpha = 0.6f)))
                        HistoryPanel(
                            state = state,
                            onRecall = { entry ->
                                controller.recall(entry)
                                scope.launch { runCatching { focusRequester.requestFocus() } }
                            },
                            onDelete = { controller.deleteHistory(it) },
                            onClearAll = { showClearConfirm = true },
                            modifier = Modifier.width(300.dp).fillMaxHeight(),
                        )
                    }
                }

                // ---- overlays
                if (state.detailsOpen) {
                    DetailsOverlay(state = state, controller = controller, renderer = renderer)
                }
                when (state.toolPanel) {
                    ToolPanel.UNITS -> UnitsOverlay(
                        converter = controller.unitConverter,
                        onInsert = { text -> insertAndFocus(text) },
                        onClose = { controller.closeTool(); scope.launch { runCatching { focusRequester.requestFocus() } } },
                    )
                    ToolPanel.CONSTANTS -> ConstantsOverlay(
                        constants = controller.scientificConstants,
                        onInsert = { text -> insertAndFocus(text) },
                        onClose = { controller.closeTool(); scope.launch { runCatching { focusRequester.requestFocus() } } },
                    )
                    ToolPanel.FUNCTIONS -> FunctionsOverlay(
                        controller = controller,
                        state = state,
                        onInsert = { text -> insertAndFocus(text) },
                        onClose = { controller.closeTool(); scope.launch { runCatching { focusRequester.requestFocus() } } },
                    )
                    null -> Unit
                }
            }
        }

        if (showClearConfirm) {
            AlertDialog(
                onDismissRequest = { showClearConfirm = false },
                title = { Text("Clear history?") },
                text = { Text("This removes all ${state.history.size} history entries and cannot be undone.") },
                confirmButton = {
                    TextButton(onClick = {
                        controller.clearHistory()
                        showClearConfirm = false
                    }) { Text("Clear") }
                },
                dismissButton = {
                    TextButton(onClick = { showClearConfirm = false }) { Text("Cancel") }
                },
            )
        }
    }
}

// ---------------------------------------------------------------- top bar

@Composable
private fun TopBar(
    state: CalcState,
    onToggleTheme: () -> Unit,
    onToggleHistory: () -> Unit,
    onDetails: () -> Unit,
    onTool: (ToolPanel) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text("CalcWin", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(8.dp))
        Text("Scientific Calculator", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ActionButton("Details (F9)", onClick = onDetails, accent = true)
            ToolPanel.entries.forEach { tool ->
                ActionButton(tool.label, onClick = { onTool(tool) })
            }
        }
        Spacer(Modifier.width(8.dp))
        val status = when {
            state.engineError != null -> "Engine error"
            state.evaluating -> "Evaluating…"
            state.engineReady -> "Engine ready"
            else -> "Starting engine…"
        }
        Text(
            status,
            style = MaterialTheme.typography.labelSmall,
            color = if (state.engineError != null) colors.error else colors.onSurfaceVariant,
        )
        Spacer(Modifier.width(8.dp))
        if (state.mode != CalculatorMode.GRAPH && state.mode != CalculatorMode.SCRIPT) {
            Chip(if (state.historyOpen) "Hide history" else "Show history", selected = state.historyOpen, onClick = onToggleHistory)
            Spacer(Modifier.width(4.dp))
        }
        Chip(if (state.settings.darkTheme) "☾ Dark" else "☀ Light", selected = false, onClick = onToggleTheme)
    }
}

// ---------------------------------------------------------------- display card

@Composable
private fun TogglesBar(
    state: CalcState,
    onAngle: (AngleMode) -> Unit,
    onCalcType: (CalcType) -> Unit,
    onFormat: (OutputFormat) -> Unit,
    inputMode: InputMode,
    onInputMode: (InputMode) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var formatMenu by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    ) {
        Text("Angle", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        AngleMode.entries.forEach { mode ->
            Chip(mode.label, selected = state.settings.angleMode == mode, onClick = { onAngle(mode) })
        }
        Spacer(Modifier.width(4.dp))
        Text("Output", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        Chip("FRAC", selected = state.settings.calcType == CalcType.SYMBOLIC, onClick = { onCalcType(CalcType.SYMBOLIC) })
        Chip("DEC", selected = state.settings.calcType == CalcType.DECIMAL, onClick = { onCalcType(CalcType.DECIMAL) })
        Spacer(Modifier.width(4.dp))
        Box {
            Chip(
                "Format: ${state.settings.outputFormat.label} ▾",
                selected = state.settings.outputFormat != OutputFormat.NORMAL,
                onClick = { formatMenu = true },
            )
            DropdownMenu(expanded = formatMenu, onDismissRequest = { formatMenu = false }) {
                OutputFormat.entries.forEach { fmt ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(fmt.label, fontWeight = FontWeight.Medium)
                                Text(
                                    fmt.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        },
                        onClick = {
                            onFormat(fmt)
                            formatMenu = false
                        },
                    )
                }
            }
        }
        Spacer(Modifier.width(4.dp))
        Text("Input", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        InputMode.entries.forEach { mode ->
            Chip(
                if (mode == InputMode.TWO_D) "2D" else mode.label,
                selected = inputMode == mode,
                onClick = { onInputMode(mode) },
            )
        }
    }
}
