package calcwin.ui.graph

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import calcwin.graph.AnalysisMarker
import calcwin.graph.CartesianPlot
import calcwin.graph.GRAPH_PALETTE
import calcwin.graph.GraphAnalysisSettings
import calcwin.graph.GraphDefaults
import calcwin.graph.GraphEngine
import calcwin.graph.GraphItem
import calcwin.graph.GraphItemKind
import calcwin.graph.GraphLayout
import calcwin.graph.GraphLegend
import calcwin.graph.GraphMarkerLayout
import calcwin.graph.GraphPng
import calcwin.graph.GraphScene
import calcwin.graph.GraphTicks
import calcwin.graph.GraphTrace
import calcwin.graph.GraphTransform
import calcwin.graph.GraphViewport
import calcwin.graph.GraphViewportMath
import calcwin.graph.GraphWorkspace
import calcwin.graph.GraphXml
import calcwin.graph.MarkerKind
import calcwin.graph.PlotPoint
import calcwin.graph.TraceHit
import calcwin.graph.WorldPoint
import calcwin.graph.graphTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import calcwin.ui.*

// ================================================================ toolbar

@Composable
internal fun GraphToolbar(
    view: GraphViewport,
    sampling: Boolean,
    onFit: () -> Unit,
    onReset: () -> Unit,
    onToggleIndependent: () -> Unit,
    onToggleGrid: () -> Unit,
    onToggleAxes: () -> Unit,
    onToggleTicks: () -> Unit,
    onToggleLegend: () -> Unit,
    onToggleTheme: () -> Unit,
    onExportPng: () -> Unit,
    onCopy: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 2.dp),
    ) {
        ActionButton("Fit", onClick = onFit, accent = true)
        ActionButton("Reset view", onClick = onReset)
        Chip(if (view.independentZoom) "Independent zoom" else "Linked zoom", selected = view.independentZoom, onClick = onToggleIndependent)
        Box(Modifier.width(1.dp).height(22.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)))
        Chip("Grid", selected = view.showGrid, onClick = onToggleGrid)
        Chip("Axes", selected = view.showAxes, onClick = onToggleAxes)
        Chip("Ticks", selected = view.showTicks, onClick = onToggleTicks)
        Chip("Legend", selected = view.showLegend, onClick = onToggleLegend)
        Chip(if (view.darkTheme) "☾ Dark graph" else "☀ Light graph", selected = view.darkTheme, onClick = onToggleTheme)
        Box(Modifier.width(1.dp).height(22.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)))
        ActionButton("Export PNG", onClick = onExportPng)
        ActionButton("Copy graph", onClick = onCopy)
        if (sampling) {
            Text("Sampling…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun ExprField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    key: Any? = null,
) {
    val ph = placeholder
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        placeholder = if (ph != null) {
            { Text(ph, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)) }
        } else null,
        singleLine = true,
        textStyle = TextStyle(fontSize = 12.sp, fontFamily = FontFamily.Monospace),
        modifier = modifier.fillMaxWidth(),
    )
    if (key == null) Unit
}

@Composable
internal fun NumberField(
    label: String,
    value: Double?,
    onChange: (Double?) -> Unit,
    allowBlank: Boolean = false,
    key: Any? = null,
    modifier: Modifier = Modifier,
) {
    var text by remember(key) { mutableStateOf(value?.let { GraphTicks.formatNumber(it) } ?: "") }
    val trimmed = text.trim()
    val invalid = trimmed.isNotEmpty() && trimmed.toDoubleOrNull() == null
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            text = raw
            val parsed = raw.trim().toDoubleOrNull()
            if (parsed != null && parsed.isFinite()) onChange(parsed)
            else if (raw.isBlank() && allowBlank) onChange(null)
        },
        label = { Text(if (invalid) "$label (invalid)" else label, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        isError = invalid,
        singleLine = true,
        textStyle = TextStyle(fontSize = 12.sp, fontFamily = FontFamily.Monospace),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
internal fun ListField(
    label: String,
    values: List<Double>,
    onChange: (List<Double>) -> Unit,
    key: Any? = null,
    modifier: Modifier = Modifier,
) {
    var text by remember(key) { mutableStateOf(values.joinToString("; ") { GraphTicks.formatNumber(it) }) }
    val invalid = parseSemicolonList(text) == null
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            text = raw
            val parsed = parseSemicolonList(raw)
            if (parsed != null) onChange(parsed)
        },
        label = { Text(if (invalid) "$label (use ; between numbers)" else label, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        isError = invalid,
        singleLine = true,
        textStyle = TextStyle(fontSize = 12.sp, fontFamily = FontFamily.Monospace),
        modifier = modifier.fillMaxWidth(),
    )
}

internal fun parseSemicolonList(text: String): List<Double>? {
    val parts = text.split(';').map { it.trim() }.filter { it.isNotEmpty() }
    val out = ArrayList<Double>(parts.size)
    for (p in parts) {
        val d = p.toDoubleOrNull() ?: return null
        if (!d.isFinite()) return null
        out += d
    }
    return out
}

// ================================================================ dialogs + file helpers

@Composable
internal fun TextPromptDialog(
    title: String,
    initial: String,
    label: String,
    confirmLabel: String,
    error: String?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(label) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(text) }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

internal fun chooseSaveFile(title: String, extension: String, defaultName: String): File? = runCatching {
    val chooser = JFileChooser()
    chooser.dialogTitle = title
    chooser.selectedFile = File(defaultName)
    chooser.fileFilter = FileNameExtensionFilter("${extension.uppercase()} files (*.$extension)", extension)
    if (chooser.showSaveDialog(null) != JFileChooser.APPROVE_OPTION) return null
    var file = chooser.selectedFile ?: return null
    if (!file.name.contains('.')) file = File(file.parentFile, "${file.name}.$extension")
    file
}.getOrNull()

internal fun chooseOpenFile(title: String, extension: String): File? = runCatching {
    val chooser = JFileChooser()
    chooser.dialogTitle = title
    chooser.fileFilter = FileNameExtensionFilter("${extension.uppercase()} files (*.$extension)", extension)
    if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return null
    chooser.selectedFile
}.getOrNull()
