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

// ================================================================ sidebar

@Composable
internal fun WorkspaceSidebar(
    workspaces: List<GraphWorkspace>,
    current: GraphWorkspace,
    selectedId: String?,
    status: String?,
    storageAvailable: Boolean,
    onSelectWorkspace: (GraphWorkspace) -> Unit,
    onNew: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit,
    onImportXml: () -> Unit,
    onExportXml: () -> Unit,
    onAddItem: (GraphItemKind) -> Unit,
    addMenuOpen: Boolean,
    onAddMenuOpenChange: (Boolean) -> Unit,
    onSelectItem: (String) -> Unit,
    onRemoveItem: (String) -> Unit,
    onUpdateItem: (String, (GraphItem) -> GraphItem) -> Unit,
    onAnalysis: (GraphAnalysisSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier = modifier, color = colors.surfaceVariant.copy(alpha = 0.38f), shape = RoundedCornerShape(12.dp)) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("GRAPHING", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = colors.primary)
                Spacer(Modifier.weight(1f))
                Text("${workspaces.size} workspaces", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            // ---- workspace list
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                for (w in workspaces) {
                    val selected = w.id == current.id || (w.id == null && current.id == null && w.name == current.name)
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (selected) colors.primaryContainer else colors.surface.copy(alpha = 0.55f),
                        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
                        modifier = Modifier.fillMaxWidth().clickable { onSelectWorkspace(w) },
                    ) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(7.dp).clip(CircleShape)
                                    .background(if (w.isBuiltin) colors.tertiary else colors.primary),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                w.name,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (w.isBuiltin) {
                                Text("built-in", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant.copy(alpha = 0.8f))
                            } else {
                                Text("${w.drawableItems().size}", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant.copy(alpha = 0.8f))
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ActionButton("New", onClick = onNew, enabled = storageAvailable)
                ActionButton("Rename", onClick = onRename, enabled = storageAvailable)
                ActionButton("Delete", onClick = onDelete, enabled = storageAvailable)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ActionButton("Clear", onClick = onClear, enabled = storageAvailable)
                ActionButton("Import", onClick = onImportXml, enabled = storageAvailable)
                ActionButton("Export", onClick = onExportXml)
            }
            if (!storageAvailable) {
                Text("Storage unavailable — edits are in memory only.", style = MaterialTheme.typography.labelSmall, color = colors.error)
            }
            if (status != null) {
                Text(status, style = MaterialTheme.typography.labelSmall, color = colors.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))

            // ---- items
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                SectionLabel("ITEMS")
                Spacer(Modifier.weight(1f))
                Box {
                    ActionButton("+ Add item ▾", onClick = { onAddMenuOpenChange(true) })
                    DropdownMenu(expanded = addMenuOpen, onDismissRequest = { onAddMenuOpenChange(false) }) {
                        GraphItemKind.entries.filter { it.drawable }.forEach { kind ->
                            DropdownMenuItem(
                                text = { Text(kind.label, style = MaterialTheme.typography.bodyMedium) },
                                onClick = { onAddItem(kind) },
                            )
                        }
                    }
                }
            }
            val items = current.drawableItems()
            if (items.isEmpty()) {
                Text("No graph objects yet — add one above.", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                for (item in items) {
                    val selected = item.id == selectedId
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (selected) colors.primaryContainer.copy(alpha = 0.85f) else colors.surface.copy(alpha = 0.5f),
                        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
                        modifier = Modifier.fillMaxWidth().clickable { onSelectItem(item.id) },
                    ) {
                        Row(Modifier.padding(start = 4.dp, end = 2.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier.size(20.dp).clip(RoundedCornerShape(4.dp)).clickable {
                                    onUpdateItem(item.id) { it.copy(active = !it.active) }
                                },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (item.active) "✓" else "○",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (item.active) colors.primary else colors.onSurfaceVariant,
                                )
                            }
                            Box(Modifier.size(9.dp).clip(CircleShape).background(Color(item.color)))
                            Spacer(Modifier.width(6.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.displayName(),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    item.expressionSummary(),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                "✕",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.error.copy(alpha = 0.8f),
                                modifier = Modifier.clickable { onRemoveItem(item.id) }.padding(horizontal = 5.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))

            // ---- item editor
            val selectedItem = current.item(selectedId)?.takeIf { it.isDrawable }
            if (selectedItem != null) {
                ItemEditor(item = selectedItem, onUpdate = { transform -> onUpdateItem(selectedItem.id, transform) })
            } else {
                SectionLabel("ITEM EDITOR")
                Text("Select an object to edit its expression, colour and analysis flags.", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))

            // ---- global analysis overlays
            SectionLabel("ANALYSIS OVERLAYS")
            val analysis = current.analysis
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Chip("Roots", selected = analysis.showRoot, onClick = { onAnalysis(analysis.copy(showRoot = !analysis.showRoot)) })
                Chip("Extrema", selected = analysis.showExtrema, onClick = { onAnalysis(analysis.copy(showExtrema = !analysis.showExtrema)) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Chip("Intersections", selected = analysis.showIntersect, onClick = { onAnalysis(analysis.copy(showIntersect = !analysis.showIntersect)) })
                Chip("Inflections", selected = analysis.showInflection, onClick = { onAnalysis(analysis.copy(showInflection = !analysis.showInflection)) })
            }
            Text(
                "Global switches combine with per-item flags. Markers are refined from the sampled curves.",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Drag to pan • scroll to zoom at cursor • hover to trace • Fit frames all objects • Import/Export use workspace XML",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant.copy(alpha = 0.85f),
            )
        }
    }
}

@Composable
internal fun ItemEditor(item: GraphItem, onUpdate: ((GraphItem) -> GraphItem) -> Unit) {
    val colors = MaterialTheme.colorScheme
    SectionLabel("EDIT ${item.kind.label.uppercase()}")
    ExprField("Name (legend label)", item.name, { v -> onUpdate { it.copy(name = v) } }, key = item.id to "name")
    when (item.kind) {
        GraphItemKind.CARTESIAN -> {
            ExprField("y = f(x)", item.expression, { v -> onUpdate { it.copy(expression = v) } }, placeholder = "e.g. x^2 or 2*sin(x)", key = item.id to "expr")
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                NumberField("trace min", item.min, { v -> onUpdate { it.copy(min = v) } }, allowBlank = true, key = item.id to "min", modifier = Modifier.weight(1f))
                NumberField("trace max", item.max, { v -> onUpdate { it.copy(max = v) } }, allowBlank = true, key = item.id to "max", modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Chip("Derivative", selected = item.showDerivative, onClick = { onUpdate { it.copy(showDerivative = !it.showDerivative) } })
                if (item.showDerivative) {
                    Box(Modifier.weight(1f)) {
                        Text(
                            item.derivativeExpression ?: "d/dx",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (item.showDerivative) {
                ExprField("custom derivative (blank = auto)", item.derivativeExpression ?: "", { v -> onUpdate { it.copy(derivativeExpression = v.ifBlank { null }) } }, key = item.id to "deriv")
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Chip("Roots", selected = item.showRoot, onClick = { onUpdate { it.copy(showRoot = !it.showRoot) } })
                Chip("Extrema", selected = item.showExtrema, onClick = { onUpdate { it.copy(showExtrema = !it.showExtrema) } })
                Chip("Intersect", selected = item.showIntersections, onClick = { onUpdate { it.copy(showIntersections = !it.showIntersections) } })
                Chip("Inflect", selected = item.showInflection, onClick = { onUpdate { it.copy(showInflection = !it.showInflection) } })
            }
        }
        GraphItemKind.POLAR -> {
            ExprField("r(t)", item.expression, { v -> onUpdate { it.copy(expression = v) } }, placeholder = "e.g. 2*cos(3t)", key = item.id to "expr")
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                NumberField("start t", item.startPolar, { v -> if (v != null) onUpdate { it.copy(startPolar = v) } }, key = item.id to "sp", modifier = Modifier.weight(1f))
                NumberField("end t", item.endPolar, { v -> if (v != null) onUpdate { it.copy(endPolar = v) } }, key = item.id to "ep", modifier = Modifier.weight(1f))
            }
        }
        GraphItemKind.PARAMETRIC -> {
            ExprField("x(t)", item.expression, { v -> onUpdate { it.copy(expression = v) } }, placeholder = "cos(t)", key = item.id to "expr")
            ExprField("y(t)", item.expression2, { v -> onUpdate { it.copy(expression2 = v) } }, placeholder = "sin(t)", key = item.id to "expr2")
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ExprField("variable", item.variable, { v -> onUpdate { it.copy(variable = v.ifBlank { "t" }) } }, key = item.id to "var", modifier = Modifier.weight(0.7f))
                NumberField("start", item.startT, { v -> if (v != null) onUpdate { it.copy(startT = v) } }, key = item.id to "st", modifier = Modifier.weight(1f))
                NumberField("end", item.endT, { v -> if (v != null) onUpdate { it.copy(endT = v) } }, key = item.id to "et", modifier = Modifier.weight(1f))
            }
        }
        GraphItemKind.IMPLICIT -> {
            ExprField("f(x, y) = 0", item.expression, { v -> onUpdate { it.copy(expression = v) } }, placeholder = "e.g. x^2+y^2-4", key = item.id to "expr")
            Text("Accepts f(x,y) = 0, f(x,y) or an equation like x^2+y^2=4.", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
        GraphItemKind.POINT -> {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                NumberField("x", item.x, { v -> if (v != null) onUpdate { it.copy(x = v) } }, key = item.id to "x", modifier = Modifier.weight(1f))
                NumberField("y", item.y, { v -> if (v != null) onUpdate { it.copy(y = v) } }, key = item.id to "y", modifier = Modifier.weight(1f))
            }
        }
        GraphItemKind.POINTS -> {
            ListField("x values (a; b; c)", item.xValues, { v -> onUpdate { it.copy(xValues = v) } }, key = item.id to "xs")
            ListField("y values (a; b; c)", item.yValues, { v -> onUpdate { it.copy(yValues = v) } }, key = item.id to "ys")
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Chip("Connected", selected = item.connected, onClick = { onUpdate { it.copy(connected = !it.connected) } })
                Chip("Points", selected = item.showPoints, onClick = { onUpdate { it.copy(showPoints = !it.showPoints) } })
            }
        }
        GraphItemKind.LINE -> {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                NumberField("slope", item.slope, { v -> if (v != null) onUpdate { it.copy(slope = v) } }, key = item.id to "slope", modifier = Modifier.weight(1f))
                NumberField("y-intercept", item.yIntersect, { v -> if (v != null) onUpdate { it.copy(yIntersect = v) } }, key = item.id to "yi", modifier = Modifier.weight(1f))
            }
        }
        GraphItemKind.HISTOGRAM -> {
            ListField("values (a; b; c)", item.values, { v -> onUpdate { it.copy(values = v) } }, key = item.id to "vals")
            ListField("frequencies (optional)", item.freqs, { v -> onUpdate { it.copy(freqs = v) } }, key = item.id to "freqs")
            NumberField("bar scale", item.scale, { v -> if (v != null && v > 0) onUpdate { it.copy(scale = v) } }, key = item.id to "scale")
        }
        GraphItemKind.BOXPLOT -> {
            ListField("values (a; b; c)", item.values, { v -> onUpdate { it.copy(values = v) } }, key = item.id to "vals")
            ListField("frequencies (optional)", item.freqs, { v -> onUpdate { it.copy(freqs = v) } }, key = item.id to "freqs")
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                NumberField("bottom y", item.bottomY, { v -> onUpdate { it.copy(bottomY = v) } }, allowBlank = true, key = item.id to "by", modifier = Modifier.weight(1f))
                NumberField("top y", item.topY, { v -> onUpdate { it.copy(topY = v) } }, allowBlank = true, key = item.id to "ty", modifier = Modifier.weight(1f))
            }
        }
        GraphItemKind.SETTINGS -> Unit
    }
    // colour palette
    Text("Colour", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (c in GRAPH_PALETTE) {
            Box(
                Modifier.size(18.dp).clip(CircleShape).background(Color(c))
                    .border(if (c == item.color) 2.dp else 1.dp, if (c == item.color) colors.onSurface else colors.outlineVariant.copy(alpha = 0.6f), CircleShape)
                    .clickable { onUpdate { it.copy(color = c) } },
            )
        }
    }
}

// ================================================================ trace + parameter row

@Composable
internal fun TraceReadoutRow(
    viewport: GraphViewport,
    traceHit: TraceHit?,
    cursorWorld: WorldPoint?,
    onParameter: (Double) -> Unit,
    onResetParameter: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(10.dp), color = colors.surfaceVariant.copy(alpha = 0.38f), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val headline = when {
                    traceHit != null -> "Trace • ${traceHit.name}  (${GraphTicks.formatReadout(traceHit.x)}, ${GraphTicks.formatReadout(traceHit.y)})"
                    cursorWorld != null -> "Cursor  (${GraphTicks.formatReadout(cursorWorld.x)}, ${GraphTicks.formatReadout(cursorWorld.y)})"
                    else -> "Hover over a curve to trace — drag to pan, scroll to zoom"
                }
                Text(
                    headline,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = if (traceHit != null) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (traceHit != null) Color(traceHit.color) else colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = when {
                    traceHit != null -> traceHit.expression
                    else -> "Parameter ${viewport.parameterName} substitutes into expressions, e.g. ${viewport.parameterName}*sin(x)"
                }
                Text(sub, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(10.dp))
            Text(
                "${viewport.parameterName} = ${GraphTicks.formatCoord(viewport.parameterValue)}",
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                color = colors.onSurface,
            )
            Slider(
                value = viewport.parameterValue.coerceIn(-5.0, 5.0).toFloat(),
                onValueChange = { onParameter(it.toDouble()) },
                valueRange = -5f..5f,
                modifier = Modifier.width(170.dp).padding(horizontal = 4.dp),
            )
            ActionButton("Reset ${viewport.parameterName}", onClick = onResetParameter)
        }
    }
}
