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
internal fun ScriptConsolePane(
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
internal fun ScriptConsoleEntry(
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
internal fun ScriptConsoleRunningRow(palette: ScriptPalette) {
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
internal fun ScriptConsoleIdle(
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
