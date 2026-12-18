package calcwin.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import calcwin.math.AngleMode
import calcwin.math.CalcType
import calcwin.math.OutputFormat

// ---------------------------------------------------------------- top bar

@Composable
internal fun TopBar(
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

// ---------------------------------------------------------------- calculator settings

@Composable
internal fun TogglesBar(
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
