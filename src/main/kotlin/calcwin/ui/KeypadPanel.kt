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
internal fun KeypadPanel(
    state: CalcState,
    layer: KeypadLayer,
    onKey: (KeypadKey, KeypadLayer) -> Unit,
    onLayer: (KeyCommand) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        KeypadModel.rows.forEach { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                row.forEach { key ->
                    KeyButton(key, state, onKey, onLayer, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun KeyButton(
    key: KeypadKey,
    state: CalcState,
    onKey: (KeypadKey, KeypadLayer) -> Unit,
    onLayer: (KeyCommand) -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val toggle = key.toggle
    val active = when (toggle) {
        KeyCommand.TOGGLE_SHIFT -> state.shift
        KeyCommand.TOGGLE_ALPHA -> state.alpha
        else -> false
    }
    val shiftActive = toggle == KeyCommand.TOGGLE_SHIFT && state.shift
    val alphaActive = toggle == KeyCommand.TOGGLE_ALPHA && state.alpha
    val background = when {
        shiftActive -> ShiftAmber
        alphaActive -> AlphaCyan
        toggle != null -> colors.surfaceVariant
        key.id == "execute" -> colors.primary
        key.id == "equals" || key.id == "s2d" -> colors.primaryContainer
        else -> colors.surfaceVariant
    }
    val foreground = when {
        shiftActive -> Color(0xFF1A1407)
        alphaActive -> Color(0xFF06181D)
        toggle == KeyCommand.TOGGLE_SHIFT -> ShiftAmber
        toggle == KeyCommand.TOGGLE_ALPHA -> AlphaCyan
        key.id == "execute" -> colors.onPrimary
        key.id == "equals" || key.id == "s2d" -> colors.onPrimaryContainer
        else -> colors.onSurface
    }
    // The active layer determines the main label/action (main, Shift, or Alpha).
    val activeLayer = when {
        toggle != null -> KeypadLayer.MAIN
        state.shift -> KeypadLayer.SHIFT
        state.alpha -> KeypadLayer.ALPHA
        else -> KeypadLayer.MAIN
    }
    val label = KeypadModel.labelFor(key, activeLayer)
    val click: () -> Unit = {
        if (toggle != null) onLayer(toggle) else onKey(key, activeLayer)
    }
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = background,
        contentColor = foreground,
        modifier = modifier.height(44.dp).clickable(onClick = click),
    ) {
        if (toggle != null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(key.mainLabel, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.3.sp, color = foreground)
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp, vertical = 1.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                // Both secondary legends sit ABOVE the main label: SHIFT in amber, ALPHA in cyan.
                Text(
                    if (key.shiftLabel != key.mainLabel) key.shiftLabel else " ",
                    fontSize = 8.sp,
                    lineHeight = 8.5.sp,
                    color = ShiftAmber,
                    maxLines = 1,
                )
                Text(
                    if (key.alphaLabel != key.mainLabel) key.alphaLabel else " ",
                    fontSize = 8.sp,
                    lineHeight = 8.5.sp,
                    color = AlphaCyan,
                    maxLines = 1,
                )
                Text(
                    label,
                    fontSize = if (label.length > 3) 9.5.sp else 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    color = foreground,
                )
            }
        }
    }
}
