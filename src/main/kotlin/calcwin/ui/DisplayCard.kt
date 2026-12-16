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
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun DisplayCard(
    state: CalcState,
    controller: CalculatorController,
    textField: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    focusRequester: FocusRequester,
    renderer: LatexRenderer,
    onDetails: () -> Unit,
    twoDActive: Boolean,
    twoDEditor: TwoDEditor,
    twoDRevision: Long,
    twoDFocusRequester: FocusRequester,
    onEditorMutated: () -> Unit,
    onEvaluate2D: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (twoDActive) {
                TwoDEditorView(
                    editor = twoDEditor,
                    revision = twoDRevision,
                    renderer = renderer,
                    focusRequester = twoDFocusRequester,
                    onMutated = onEditorMutated,
                    onEvaluate = onEvaluate2D,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                OutlinedTextField(
                    value = textField,
                    onValueChange = onValueChange,
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    label = { Text("Expression") },
                    placeholder = { Text("e.g. sin(30) + sqrt(2)/2, solve(x^2=4, x), d/dx(x^3, x)") },
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 19.sp),
                )

                val trimmed = textField.text.trim()
                val parsed = remember(trimmed, state.userFunctions) {
                    if (trimmed.isEmpty()) null else runCatching { controller.parseInput(trimmed) }
                }
                val previewLatex = parsed?.getOrNull()?.let { LatexPrinter.toLatex(it) }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp)) {
                    Text("Preview", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    when {
                        trimmed.isEmpty() -> Text(
                            "Type or tap keys — templates below insert solve, d/dx, integrate, sum, product, limit, nthroot",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        previewLatex != null -> LatexView(
                            latex = previewLatex,
                            fallbackText = trimmed,
                            renderer = renderer,
                            fontSizeSp = 19f,
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        else -> Text(
                            trimmed,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.6f))

            Column(
                modifier = Modifier.fillMaxWidth().heightIn(min = if (twoDActive) 56.dp else 68.dp, max = 150.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                when {
                    state.evaluating -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Evaluating…", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                    state.error != null -> Text(
                        "⚠ ${state.error}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.error,
                    )
                    state.result != null -> {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("Result", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                            Spacer(Modifier.weight(1f))
                            ActionButton("Details (F9)", onClick = onDetails)
                        }
                        LatexView(
                            latex = state.result.latex,
                            fallbackText = state.result.text,
                            renderer = renderer,
                            fontSizeSp = 24f,
                            color = colors.primary,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            state.result.text,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    else -> {
                        Text(
                            when {
                                !state.engineReady -> "Starting math engine…"
                                twoDActive -> "2D editor: click a placeholder, type values; tap a template to build fractions, roots, integrals, sums, matrices; Enter/EXE evaluates. Switch to TEXT for the linear editor."
                                else -> "Enter or EXE evaluates • '=' types an equation equals sign • F9 opens Details"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                if (state.mode == CalculatorMode.BASE_N) {
                    Text(
                        "BASE-N: ${state.baseN.base.label}, ${state.baseN.bitWidth}-bit — integer results are masked to the bit width.",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                if (state.engineError != null) {
                    Text("Engine error: ${state.engineError}", color = colors.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
