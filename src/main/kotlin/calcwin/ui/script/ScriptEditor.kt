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

internal object ScriptDraftStore {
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
internal fun ScriptEditorPane(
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
internal fun ScriptEditorBody(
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
