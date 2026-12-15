package calces.ui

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
import calces.graph.AnalysisMarker
import calces.graph.CartesianPlot
import calces.graph.GRAPH_PALETTE
import calces.graph.GraphAnalysisSettings
import calces.graph.GraphDefaults
import calces.graph.GraphEngine
import calces.graph.GraphItem
import calces.graph.GraphItemKind
import calces.graph.GraphLayout
import calces.graph.GraphLegend
import calces.graph.GraphMarkerLayout
import calces.graph.GraphPng
import calces.graph.GraphScene
import calces.graph.GraphTicks
import calces.graph.GraphTrace
import calces.graph.GraphTransform
import calces.graph.GraphViewport
import calces.graph.GraphViewportMath
import calces.graph.GraphWorkspace
import calces.graph.GraphXml
import calces.graph.MarkerKind
import calces.graph.PlotPoint
import calces.graph.TraceHit
import calces.graph.WorldPoint
import calces.graph.graphTheme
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

/**
 * Phase 3 graphing panel: workspace sidebar + item editor, toolbar, Compose
 * Canvas plotter (grid/axes/ticks, curves with asymptote splitting, dashed
 * derivatives, implicit contours, points/scatter/line/histogram/box plot,
 * analysis markers with collision-avoided labels, trace crosshair + legend),
 * parameter slider, auto-save, XML import/export and PNG export/copy.
 *
 * Self-contained: uses `controller.symjaEngine` for sampling and
 * `controller.graphWorkspaces` for persistence (falls back to an in-memory
 * Graph1 when storage is unavailable). Sampling runs on Dispatchers.Default;
 * drawing and file dialogs stay on the UI thread.
 */
@Composable
fun GraphPanel(controller: CalculatorController, modifier: Modifier = Modifier) {
    val calcState by controller.state.collectAsState()
    val repo = controller.graphWorkspaces
    val scope = rememberCoroutineScope()
    val engineReady = calcState.engineReady
    val userFns = remember(calcState.userFunctions) { calcState.userFunctions.map { it.name }.toSet() }

    var workspaces by remember { mutableStateOf<List<GraphWorkspace>>(emptyList()) }
    var current by remember { mutableStateOf<GraphWorkspace?>(null) }
    var scene by remember { mutableStateOf<GraphScene?>(null) }
    var sampling by remember { mutableStateOf(false) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var traceHit by remember { mutableStateOf<TraceHit?>(null) }
    var cursorWorld by remember { mutableStateOf<WorldPoint?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var lastSaved by remember { mutableStateOf<GraphWorkspace?>(null) }
    var plotAspect by remember { mutableStateOf(20f / 12f) }
    var showNew by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var showClear by remember { mutableStateOf(false) }
    var dialogError by remember { mutableStateOf<String?>(null) }
    var addMenuOpen by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var renameText by remember { mutableStateOf("") }

    val fallback = remember { GraphDefaults.graph1() }

    // ---- load workspaces (seed defaults on first run)
    LaunchedEffect(repo) {
        if (repo == null) {
            workspaces = listOf(fallback)
            current = fallback
            lastSaved = fallback
            selectedId = fallback.drawableItems().firstOrNull()?.id
            status = "Workspace storage unavailable — changes are not saved"
        } else {
            val list = withContext(Dispatchers.IO) {
                runCatching { repo.seedDefaults(); repo.list() }.getOrElse { emptyList() }
            }
            workspaces = list
            val pick = list.firstOrNull { it.name == "Graph1" } ?: list.firstOrNull()
            current = pick
            lastSaved = pick
            selectedId = pick?.drawableItems()?.firstOrNull()?.id
            if (list.isEmpty()) status = "No workspaces yet — use New to create one"
        }
    }

    LaunchedEffect(Unit) {
        if (!engineReady) runCatching { controller.initializeAsync() }
    }

    // ---- sampling (debounced); pan/zoom keeps the old scene until resampled
    LaunchedEffect(current?.view, current?.items, engineReady, userFns) {
        val ws = current ?: return@LaunchedEffect
        if (!engineReady) {
            sampling = false
            return@LaunchedEffect
        }
        sampling = true
        delay(110)
        val result = withContext(Dispatchers.Default) {
            runCatching {
                val ge = GraphEngine(controller.symjaEngine, userFunctions = userFns)
                ge.sampleWorkspace(ws)
            }
        }
        result.onSuccess { scene = it }
        result.onFailure { status = "Graph error: ${it.message ?: it.javaClass.simpleName}" }
        sampling = false
    }

    // ---- auto-save edits
    LaunchedEffect(current) {
        val ws = current ?: return@LaunchedEffect
        val r = repo ?: return@LaunchedEffect
        if (ws.id == null || ws == lastSaved) return@LaunchedEffect
        delay(500)
        val saved = withContext(Dispatchers.IO) { runCatching { r.save(ws) }.getOrNull() }
        if (saved != null) {
            lastSaved = saved
            workspaces = workspaces.map { if (it.id == saved.id) saved else it }
            if (current == ws) current = saved
            if (status?.startsWith("Could not save") == true) status = null
        } else {
            status = "Could not save workspace"
        }
    }

    LaunchedEffect(current?.id) {
        traceHit = null
        cursorWorld = null
    }

    fun edit(transform: (GraphWorkspace) -> GraphWorkspace) {
        val ws = current ?: return
        current = transform(ws).normalized()
    }

    fun updateItem(id: String, transform: (GraphItem) -> GraphItem) {
        edit { ws -> ws.item(id)?.let { ws.withItem(transform(it)) } ?: ws }
    }

    fun addItem(kind: GraphItemKind) {
        val ws = current ?: return
        val item = GraphItem.defaultFor(kind, ws.drawableItems().size, id = "item-${System.nanoTime()}")
        current = ws.withItem(item)
        selectedId = item.id
        addMenuOpen = false
    }

    fun removeItem(id: String) {
        val ws = current ?: return
        val next = ws.withoutItem(id)
        current = next
        if (selectedId == id) selectedId = next.drawableItems().firstOrNull()?.id
    }

    fun selectWorkspace(ws: GraphWorkspace) {
        current = ws
        lastSaved = ws
        selectedId = ws.drawableItems().firstOrNull()?.id
        traceHit = null
        cursorWorld = null
        status = null
    }

    suspend fun reloadWorkspaces(selectId: Long?): GraphWorkspace? {
        val r = repo ?: return null
        val list = withContext(Dispatchers.IO) { runCatching { r.list() }.getOrElse { emptyList() } }
        workspaces = list
        return list.firstOrNull { it.id == selectId } ?: list.firstOrNull { it.name == "Graph1" } ?: list.firstOrNull()
    }

    fun applyPicked(pick: GraphWorkspace?) {
        current = pick
        lastSaved = pick
        selectedId = pick?.drawableItems()?.firstOrNull()?.id
        traceHit = null
        cursorWorld = null
    }

    // ---- workspace actions
    fun createWorkspace(name: String) {
        val r = repo
        if (r == null) {
            dialogError = "Workspace storage is unavailable"
            return
        }
        scope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { r.create(name) } }
            res.onSuccess { saved ->
                showNew = false
                dialogError = null
                workspaces = workspaces + saved
                applyPicked(saved)
                status = "Created ${saved.name}"
            }.onFailure { dialogError = it.message ?: "Could not create workspace" }
        }
    }

    fun renameWorkspace(name: String) {
        val r = repo
        val ws = current
        if (r == null || ws?.id == null) {
            dialogError = "Workspace storage is unavailable"
            return
        }
        scope.launch {
            val id = ws.id
            val ok = withContext(Dispatchers.IO) { runCatching { r.rename(id, name) }.getOrDefault(false) }
            if (ok) {
                val pick = reloadWorkspaces(id)
                showRename = false
                dialogError = null
                applyPicked(pick)
                status = "Renamed to ${pick?.name ?: name}"
            } else {
                dialogError = "That name is empty or already in use"
            }
        }
    }

    fun deleteWorkspace() {
        val r = repo
        val ws = current
        if (r == null || ws?.id == null) {
            showDelete = false
            return
        }
        scope.launch {
            val id = ws.id
            withContext(Dispatchers.IO) { runCatching { r.delete(id) } }
            val pick = reloadWorkspaces(null)
            showDelete = false
            dialogError = null
            applyPicked(pick)
            status = "Deleted ${ws.name}"
        }
    }

    fun clearWorkspaces() {
        val r = repo ?: run {
            showClear = false
            return
        }
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { r.clearAll(includeBuiltins = true) } }
            val pick = reloadWorkspaces(null)
            showClear = false
            dialogError = null
            applyPicked(pick)
            status = "Workspaces reset to Graph1–Graph3"
        }
    }

    fun importXml() {
        val r = repo
        val ws = current
        if (r == null) {
            status = "Workspace storage is unavailable"
            return
        }
        val file = chooseOpenFile("Import workspace XML", "xml") ?: return
        scope.launch {
            val text = withContext(Dispatchers.IO) { runCatching { file.readText() }.getOrNull() }
            if (text == null) {
                status = "Could not read ${file.name}"
                return@launch
            }
            val result = withContext(Dispatchers.IO) { r.importXml(null, text) }
            val saved = result.workspace
            if (saved == null) {
                status = result.errors.firstOrNull() ?: "Import failed"
            } else {
                val pick = reloadWorkspaces(saved.id)
                applyPicked(pick)
                status = if (result.errors.isEmpty()) "Imported ${saved.name}" else "Imported ${saved.name} (${result.errors.size} note(s): ${result.errors.first()})"
            }
        }
        // keep compiler happy about unused when current is null (imports don't need a selection)
        if (ws == null) Unit
    }

    fun exportXml() {
        val ws = current ?: return
        val file = chooseSaveFile("Export workspace XML", "xml", "${ws.name.ifBlank { "graph" }}.xml") ?: return
        scope.launch {
            val xml = repo?.let { r -> withContext(Dispatchers.IO) { runCatching { r.exportXml(ws.id ?: -1L) }.getOrNull() } } ?: GraphXml.export(ws)
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    file.toPath().toAbsolutePath().parent?.let { java.nio.file.Files.createDirectories(it) }
                    file.writeText(xml)
                    true
                }.getOrDefault(false)
            }
            status = if (ok) "Exported ${file.name}" else "Could not write ${file.name}"
        }
    }

    fun exportPng() {
        val ws = current ?: return
        val file = chooseSaveFile("Export graph as PNG", "png", "${ws.name.ifBlank { "graph" }}.png") ?: return
        scope.launch {
            status = "Rendering PNG…"
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val ge = GraphEngine(controller.symjaEngine, userFunctions = userFns)
                    GraphPng.save(file.toPath(), ws, ge, widthPx = 1400, heightPx = 900, darkTheme = ws.view.darkTheme)
                }.getOrDefault(false)
            }
            status = if (ok) "Exported ${file.name}" else "Could not export PNG"
        }
    }

    fun copyGraph() {
        val ws = current ?: return
        val sc = scene
        if (sc == null) {
            status = "Graph is still rendering — try again in a moment"
            return
        }
        scope.launch {
            val image = withContext(Dispatchers.Default) {
                runCatching { GraphPng.renderScene(sc, widthPx = 1400, heightPx = 900, darkTheme = ws.view.darkTheme) }.getOrNull()
            }
            val ok = image != null && GraphPng.copyImageToClipboard(image)
            status = if (ok) "Graph copied to clipboard" else "Clipboard is unavailable"
        }
    }

    fun fitView() {
        val ws = current ?: return
        val bounds = scene?.contentBounds()
        edit { w ->
            if (bounds == null) {
                w.copy(view = GraphViewportMath.reset(w.view))
            } else {
                val fit = GraphViewportMath.fitBounds(bounds, plotAspect)
                w.copy(view = w.view.copy(minX = fit.minX, maxX = fit.maxX, minY = fit.minY, maxY = fit.maxY))
            }
        }
        status = null
    }

    val ws = current

    Row(modifier = modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // ------------------------------------------------ left sidebar
        if (ws != null) {
            WorkspaceSidebar(
                workspaces = workspaces,
                current = ws,
                selectedId = selectedId,
                status = status,
                storageAvailable = repo != null,
                onSelectWorkspace = { selectWorkspace(it) },
                onNew = { newName = "Graph${workspaces.size + 1}"; dialogError = null; showNew = true },
                onRename = { renameText = ws.name; dialogError = null; showRename = true },
                onDelete = { dialogError = null; showDelete = true },
                onClear = { dialogError = null; showClear = true },
                onImportXml = { importXml() },
                onExportXml = { exportXml() },
                onAddItem = { addItem(it) },
                addMenuOpen = addMenuOpen,
                onAddMenuOpenChange = { addMenuOpen = it },
                onSelectItem = { selectedId = it },
                onRemoveItem = { removeItem(it) },
                onUpdateItem = { id, transform -> updateItem(id, transform) },
                onAnalysis = { settings -> edit { it.withAnalysis(settings) } },
                modifier = Modifier.width(252.dp).fillMaxHeight(),
            )
        } else {
            Box(Modifier.width(252.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Text("Loading workspaces…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // ------------------------------------------------ main column
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            GraphToolbar(
                view = ws?.view ?: GraphViewport(),
                sampling = sampling,
                onFit = { fitView() },
                onReset = {
                    edit { it.copy(view = GraphViewportMath.reset(it.view)) }
                    status = null
                },
                onToggleIndependent = { edit { it.copy(view = it.view.copy(independentZoom = !it.view.independentZoom)) } },
                onToggleGrid = { edit { it.copy(view = it.view.copy(showGrid = !it.view.showGrid)) } },
                onToggleAxes = { edit { it.copy(view = it.view.copy(showAxes = !it.view.showAxes)) } },
                onToggleTicks = { edit { it.copy(view = it.view.copy(showTicks = !it.view.showTicks)) } },
                onToggleLegend = { edit { it.copy(view = it.view.copy(showLegend = !it.view.showLegend)) } },
                onToggleTheme = { edit { it.copy(view = it.view.copy(darkTheme = !it.view.darkTheme)) } },
                onExportPng = { exportPng() },
                onCopy = { copyGraph() },
            )
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val measuredAspect = ((maxWidth.value - 76f) / (maxHeight.value - 56f)).coerceIn(0.3f, 5f)
                SideEffect { if (abs(plotAspect - measuredAspect) > 0.01f) plotAspect = measuredAspect }
                val vp = ws?.view ?: GraphViewport()
                val dark = vp.darkTheme
                GraphCanvas(
                    scene = scene,
                    viewport = vp,
                    darkTheme = dark,
                    traceHit = traceHit,
                    onViewportChange = { newVp -> edit { it.copy(view = newVp) } },
                    onTrace = { hit, world ->
                        if (hit != traceHit || world != cursorWorld) {
                            traceHit = hit
                            cursorWorld = world
                        }
                    },
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)),
                )
                if (!engineReady) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.align(Alignment.Center),
                    ) {
                        Text(
                            "Starting math engine…",
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                } else if (sampling && scene == null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.align(Alignment.Center),
                    ) {
                        Text("Sampling…", modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (sampling && scene != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
                    ) {
                        Text("Sampling…", modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall)
                    }
                }
                val firstError = scene?.errors?.firstOrNull()
                if (firstError != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
                    ) {
                        Text(
                            "⚠ $firstError",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onError,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            TraceReadoutRow(
                viewport = ws?.view ?: GraphViewport(),
                traceHit = traceHit,
                cursorWorld = cursorWorld,
                onParameter = { value -> edit { it.copy(view = it.view.copy(parameterValue = value)) } },
                onResetParameter = { edit { it.copy(view = it.view.copy(parameterValue = 1.0)) } },
            )
        }
    }

    // ------------------------------------------------ dialogs
    if (showNew) {
        TextPromptDialog(
            title = "New workspace",
            initial = if (dialogError != null) "" else "Graph${workspaces.size + 1}",
            label = "Workspace name",
            confirmLabel = "Create",
            error = dialogError,
            onConfirm = { name -> createWorkspace(name) },
            onDismiss = { showNew = false; dialogError = null },
        )
    }
    if (showRename) {
        TextPromptDialog(
            title = "Rename workspace",
            initial = current?.name ?: "",
            label = "Workspace name",
            confirmLabel = "Rename",
            error = dialogError,
            onConfirm = { name -> renameWorkspace(name) },
            onDismiss = { showRename = false; dialogError = null },
        )
    }
    if (showDelete) {
        ConfirmDialog(
            title = "Delete workspace?",
            message = "“${current?.name ?: ""}” and its graph items will be removed. This cannot be undone.",
            confirmLabel = "Delete",
            onConfirm = { deleteWorkspace() },
            onDismiss = { showDelete = false; dialogError = null },
        )
    }
    if (showClear) {
        ConfirmDialog(
            title = "Reset workspaces?",
            message = "This removes all custom workspaces and restores the default Graph1–Graph3 templates.",
            confirmLabel = "Reset",
            onConfirm = { clearWorkspaces() },
            onDismiss = { showClear = false; dialogError = null },
        )
    }
}

// ================================================================ toolbar

@Composable
private fun GraphToolbar(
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

// ================================================================ sidebar

@Composable
private fun WorkspaceSidebar(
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
private fun ItemEditor(item: GraphItem, onUpdate: ((GraphItem) -> GraphItem) -> Unit) {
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
private fun TraceReadoutRow(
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

// ================================================================ canvas plotter

@Composable
private fun GraphCanvas(
    scene: GraphScene?,
    viewport: GraphViewport,
    darkTheme: Boolean,
    traceHit: TraceHit?,
    onViewportChange: (GraphViewport) -> Unit,
    onTrace: (TraceHit?, WorldPoint?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    val theme = graphTheme(darkTheme)
    val textMeasurer = rememberTextMeasurer()
    val currentViewport by rememberUpdatedState(viewport)
    val currentScene by rememberUpdatedState(scene)
    val changeViewport by rememberUpdatedState(onViewportChange)
    val reportTrace by rememberUpdatedState(onTrace)

    Canvas(
        modifier = modifier
            .background(Color(theme.background))
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    var dragging = false
                    var last = Offset.Zero
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: continue
                        val pos = change.position
                        val plot = GraphLayout.plotRect(size.width.toFloat(), size.height.toFloat(), density)
                        val inside = pos.x >= plot.left && pos.x <= plot.right && pos.y >= plot.top && pos.y <= plot.bottom
                        when (event.type) {
                            PointerEventType.Scroll -> {
                                val dy = change.scrollDelta.y
                                if (dy != 0f && inside) {
                                    val factor = if (dy > 0f) 0.86 else 1.0 / 0.86
                                    val vp = currentViewport
                                    val newVp = GraphViewportMath.zoomAt(vp, factor.toDouble(), pos.x - plot.left, pos.y - plot.top, plot.width, plot.height)
                                    changeViewport(newVp)
                                }
                                change.consume()
                            }
                            PointerEventType.Press -> {
                                if (inside) {
                                    dragging = true
                                    last = pos
                                    change.consume()
                                }
                            }
                            PointerEventType.Move -> {
                                if (dragging && change.pressed) {
                                    val dx = pos.x - last.x
                                    val dy = pos.y - last.y
                                    val vp = currentViewport
                                    if (dx != 0f || dy != 0f) {
                                        changeViewport(GraphViewportMath.pan(vp, dx, dy, plot.width, plot.height))
                                    }
                                    last = pos
                                    change.consume()
                                } else if (inside) {
                                    val vp = currentViewport
                                    val world = WorldPoint(
                                        vp.minX + (pos.x - plot.left) / plot.width * vp.width,
                                        vp.minY + (plot.height - (pos.y - plot.top)) / plot.height * vp.height,
                                    )
                                    val sc = currentScene
                                    val hit = if (sc != null && vp.showTrace) {
                                        GraphTrace.find(sc, world.x, world.y, GraphTransform(vp, plot.width, plot.height), maxDistancePx = 34f * density)
                                    } else null
                                    reportTrace(hit, world)
                                } else {
                                    reportTrace(null, null)
                                }
                            }
                            PointerEventType.Release -> {
                                dragging = false
                                last = Offset.Zero
                                change.consume()
                            }
                            PointerEventType.Exit -> {
                                if (!dragging) reportTrace(null, null)
                            }
                            else -> Unit
                        }
                    }
                }
            },
    ) {
        drawGraphScene(
            scene = scene,
            viewport = viewport,
            theme = theme,
            traceHit = traceHit,
            textMeasurer = textMeasurer,
            density = density,
        )
    }
}

/**
 * Draws the full graph (background, grid/axes/ticks, curves, implicit contours,
 * markers, legend, trace). Shared by the Canvas; the PNG renderer mirrors it
 * with AWT in [GraphPng].
 */
private fun DrawScope.drawGraphScene(
    scene: GraphScene?,
    viewport: GraphViewport,
    theme: calces.graph.GraphTheme,
    traceHit: TraceHit?,
    textMeasurer: TextMeasurer,
    density: Float,
) {
    val vp = viewport.sanitized()
    // background
    drawRect(Color(theme.background))
    val rect = GraphLayout.plotRect(size.width, size.height, density)
    drawRect(Color(theme.plotBackground), topLeft = Offset(rect.left, rect.top), size = Size(rect.width, rect.height))
    val t = GraphTransform(vp, rect.width, rect.height)
    fun sx(x: Double): Float = rect.left + t.xToPx(x)
    fun sy(y: Double): Float = rect.top + t.yToPx(y)

    val xStep = GraphTicks.niceStep(vp.width, 10)
    val yStep = GraphTicks.niceStep(vp.height, 7)
    val xTicks = GraphTicks.ticks(vp.minX, vp.maxX, 10)
    val yTicks = GraphTicks.ticks(vp.minY, vp.maxY, 7)
    val labelColor = Color(theme.labelText)
    val tickStyle = TextStyle(color = Color(theme.tickText), fontSize = 11.sp, fontFamily = FontFamily.SansSerif)
    val smallStyle = TextStyle(color = Color(theme.tickText), fontSize = 10.sp, fontFamily = FontFamily.SansSerif)
    val boldSmall = TextStyle(color = labelColor, fontSize = 11.sp, fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold)
    val px = 1.dp.toPx()

    // grid + axes + border
    clipRect(rect.left, rect.top, rect.right, rect.bottom) {
        if (vp.showGrid) {
            for (x in xTicks) {
                val xp = sx(x)
                drawLine(Color(theme.grid), Offset(xp, rect.top), Offset(xp, rect.bottom), strokeWidth = 1f * density)
            }
            for (y in yTicks) {
                val yp = sy(y)
                drawLine(Color(theme.grid), Offset(rect.left, yp), Offset(rect.right, yp), strokeWidth = 1f * density)
            }
        }
        if (vp.showAxes) {
            val axis = Color(theme.axis)
            if (vp.minY <= 0.0 && vp.maxY >= 0.0) drawLine(axis, Offset(rect.left, sy(0.0)), Offset(rect.right, sy(0.0)), strokeWidth = 1.6f * density)
            if (vp.minX <= 0.0 && vp.maxX >= 0.0) drawLine(axis, Offset(sx(0.0), rect.top), Offset(sx(0.0), rect.bottom), strokeWidth = 1.6f * density)
        }
    }
    drawRect(Color(theme.grid), topLeft = Offset(rect.left, rect.top), size = Size(rect.width, rect.height), style = Stroke(1f * density))

    // tick labels
    if (vp.showTicks) {
        for (x in xTicks) {
            val text = GraphTicks.formatTick(x, xStep)
            val layout = textMeasurer.measure(text, tickStyle)
            val tw = layout.size.width.toFloat()
            val tx = (sx(x) - tw / 2f).coerceIn(2f, max(2f, size.width - tw - 2f))
            drawText(textMeasurer, text, topLeft = Offset(tx, rect.bottom + 5f * density), style = tickStyle)
        }
        for (y in yTicks) {
            val text = GraphTicks.formatTick(y, yStep)
            val layout = textMeasurer.measure(text, tickStyle)
            val tw = layout.size.width.toFloat()
            val th = layout.size.height.toFloat()
            val tx = (rect.left - 6f * density - tw).coerceAtLeast(2f)
            val ty = (sy(y) - th / 2f).coerceIn(rect.top, max(rect.top, rect.bottom - th))
            drawText(textMeasurer, text, topLeft = Offset(tx, ty), style = tickStyle)
        }
    }

    if (scene == null) return

    val xMin = rect.left - rect.width
    val xMax = rect.right + rect.width
    val yMin = rect.top - rect.height
    val yMax = rect.bottom + rect.height
    fun cx(v: Float): Float = v.coerceIn(xMin, xMax)
    fun cy(v: Float): Float = v.coerceIn(yMin, yMax)
    fun buildPath(points: List<PlotPoint>): Path {
        val path = Path()
        var started = false
        for (p in points) {
            if (!p.x.isFinite() || !p.y.isFinite()) continue
            val pxp = cx(sx(p.x))
            val pyp = cy(sy(p.y))
            if (!started) {
                path.moveTo(pxp, pyp)
                started = true
            } else {
                path.lineTo(pxp, pyp)
            }
        }
        return path
    }
    fun strokeSegments(segments: List<List<PlotPoint>>, color: Color, width: Float, dashed: Boolean = false, alpha: Float = 1f) {
        val stroke = Stroke(
            width = width,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
            pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(8f * density, 5f * density), 0f) else null,
        )
        for (seg in segments) {
            if (seg.size < 2) continue
            drawPath(buildPath(seg), color.copy(alpha = alpha), style = stroke)
        }
    }
    fun drawPill(text: String, left: Float, top: Float, style: TextStyle, maxWidth: Float, bg: Color = Color(theme.legendBackground), borderColor: Color = Color(theme.legendBorder)) {
        val layout = textMeasurer.measure(text, style, maxLines = 1)
        val tw = layout.size.width.toFloat()
        val th = layout.size.height.toFloat()
        val x = left.coerceIn(rect.left + 2f, max(rect.left + 2f, rect.right - tw - 10f))
        val y = top.coerceIn(rect.top + 2f, max(rect.top + 2f, rect.bottom - th - 5f))
        drawRoundRect(bg, topLeft = Offset(x, y), size = Size(tw + 8f * density, th + 2f * density), cornerRadius = CornerRadius(5f * density, 5f * density))
        drawRoundRect(borderColor, topLeft = Offset(x, y), size = Size(tw + 8f * density, th + 2f * density), cornerRadius = CornerRadius(5f * density, 5f * density), style = Stroke(0.9f * density))
        drawText(textMeasurer, text, topLeft = Offset(x + 4f * density, y + 1f * density), style = style)
    }

    clipRect(rect.left, rect.top, rect.right, rect.bottom) {
        // ---- implicit contours
        for (p in scene.implicit) {
            strokeSegments(p.segments, Color(p.color), 2.1f * density)
        }
        // ---- histogram bars
        for (h in scene.histograms) {
            for (bar in h.bars) {
                val x0 = cx(sx(min(bar.x0, bar.x1)))
                val x1 = cx(sx(max(bar.x0, bar.x1)))
                val top = cy(sy(max(bar.y0, bar.y1)))
                val bot = cy(sy(min(bar.y0, bar.y1)))
                val topLeft = Offset(x0, top)
                val sz = Size(max(1f, x1 - x0), max(1f, bot - top))
                drawRect(Color(h.color).copy(alpha = 0.30f), topLeft = topLeft, size = sz)
                drawRect(Color(h.color).copy(alpha = 0.92f), topLeft = topLeft, size = sz, style = Stroke(1.6f * density))
            }
        }
        // ---- box plots
        for (b in scene.boxplots) {
            val s = b.stats ?: continue
            val yTop = cy(sy(b.topY))
            val yBot = cy(sy(b.bottomY))
            val midY = (yTop + yBot) / 2f
            val q1x = cx(sx(s.q1))
            val q3x = cx(sx(s.q3))
            val medX = cx(sx(s.median))
            val loX = cx(sx(s.whiskerLow))
            val hiX = cx(sx(s.whiskerHigh))
            val col = Color(b.color)
            drawRect(col.copy(alpha = 0.22f), topLeft = Offset(min(q1x, q3x), min(yTop, yBot)), size = Size(max(1f, abs(q3x - q1x)), max(2f, abs(yBot - yTop))))
            drawRect(col, topLeft = Offset(min(q1x, q3x), min(yTop, yBot)), size = Size(max(1f, abs(q3x - q1x)), max(2f, abs(yBot - yTop))), style = Stroke(1.8f * density))
            drawLine(col, Offset(medX, yTop), Offset(medX, yBot), strokeWidth = 2.6f * density, cap = StrokeCap.Round)
            drawLine(col, Offset(loX, midY), Offset(min(q1x, q3x), midY), strokeWidth = 1.8f * density, cap = StrokeCap.Round)
            drawLine(col, Offset(max(q1x, q3x), midY), Offset(hiX, midY), strokeWidth = 1.8f * density, cap = StrokeCap.Round)
            drawLine(col, Offset(loX, yTop), Offset(loX, yBot), strokeWidth = 1.8f * density, cap = StrokeCap.Round)
            drawLine(col, Offset(hiX, yTop), Offset(hiX, yBot), strokeWidth = 1.8f * density, cap = StrokeCap.Round)
            for (o in s.outliers) {
                val ox = cx(sx(o))
                drawCircle(col, radius = 4.2f * density, center = Offset(ox, midY))
                drawCircle(Color(theme.plotBackground), radius = 4.2f * density, center = Offset(ox, midY), style = Stroke(1.2f * density))
            }
        }
        // ---- lines
        for (l in scene.lines) {
            if (l.error != null) continue
            drawLine(
                Color(l.color),
                Offset(cx(sx(vp.minX)), cy(sy(l.slope * vp.minX + l.yIntercept))),
                Offset(cx(sx(vp.maxX)), cy(sy(l.slope * vp.maxX + l.yIntercept))),
                strokeWidth = 2.1f * density,
                cap = StrokeCap.Round,
            )
        }
        // ---- scatter / connected points
        for (s in scene.scatter) {
            if (s.connected && s.points.size >= 2) {
                strokeSegments(listOf(s.points), Color(s.color), 1.9f * density)
            }
            if (s.showPoints) {
                for (p in s.points) {
                    val c = Offset(cx(sx(p.x)), cy(sy(p.y)))
                    drawCircle(Color(s.color), radius = 4.2f * density, center = c)
                    drawCircle(Color(theme.plotBackground), radius = 4.2f * density, center = c, style = Stroke(1.2f * density))
                }
            }
        }
        // ---- Cartesian curves (derivative first, then the curve)
        for (c in scene.curves) {
            strokeSegments(c.derivativeSegments, Color(c.color), 1.7f * density, dashed = true, alpha = 0.82f)
            strokeSegments(c.segments, Color(c.color), 2.2f * density)
        }
        // ---- polar + parametric
        for (p in scene.polar) strokeSegments(p.segments, Color(p.color), 2.1f * density)
        for (p in scene.parametric) strokeSegments(p.segments, Color(p.color), 2.1f * density)
        // ---- points
        for (p in scene.points) {
            if (p.error != null) continue
            val c = Offset(cx(sx(p.x)), cy(sy(p.y)))
            drawCircle(Color(p.color), radius = 5.2f * density, center = c)
            drawCircle(Color(theme.plotBackground), radius = 2.3f * density, center = c)
        }
        // ---- analysis markers
        for (m in scene.markers) {
            drawAnalysisMarker(theme, m, cx(sx(m.x)), cy(sy(m.y)), density)
        }
        // ---- marker labels (collision avoided)
        if (scene.markers.isNotEmpty()) {
            val placed = GraphMarkerLayout.layout(
                scene.markers, t, plotWidth = rect.width, plotHeight = rect.height,
                charWidth = 6.3f * density, lineHeight = 15f * density,
            )
            for (label in placed) {
                drawPill(label.text, rect.left + label.left, rect.top + label.top, boldSmall, rect.width)
            }
        }
    }

    // ---- legend (drawn above the plot, outside clipping)
    val entries = scene.legend
    if (vp.showLegend && entries.isNotEmpty()) {
        val rowH = 19f * density
        val pad = 8f * density
        val swatch = 18f * density
        val gap = 7f * density
        val layouts = entries.map { textMeasurer.measure(it.label, boldSmall) }
        val textW = layouts.maxOf { it.size.width }.toFloat()
        val boxW = pad * 2 + swatch + gap + textW + 4f * density
        val boxH = pad * 2 + entries.size * rowH
        val left = (rect.right - boxW - 10f * density).coerceAtLeast(rect.left + 4f * density)
        val top = (rect.top + 10f * density).coerceAtMost(max(rect.top + 4f * density, rect.bottom - boxH - 4f * density))
        drawRoundRect(Color(theme.legendBackground), topLeft = Offset(left, top), size = Size(boxW, boxH), cornerRadius = CornerRadius(9f * density, 9f * density))
        drawRoundRect(Color(theme.legendBorder), topLeft = Offset(left, top), size = Size(boxW, boxH), cornerRadius = CornerRadius(9f * density, 9f * density), style = Stroke(1f * density))
        for ((i, e) in entries.withIndex()) {
            val rowY = top + pad + i * rowH
            val midY = rowY + rowH / 2f
            val col = Color(e.color)
            if (e.dashed) {
                drawLine(
                    col, Offset(left + pad, midY), Offset(left + pad + swatch, midY), strokeWidth = 1.9f * density, cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f * density, 4f * density), 0f),
                )
            } else {
                drawLine(col, Offset(left + pad, midY), Offset(left + pad + swatch, midY), strokeWidth = 2.3f * density, cap = StrokeCap.Round)
            }
            if (e.kind == GraphItemKind.POINT || e.kind == GraphItemKind.POINTS) {
                drawCircle(col, radius = 3.5f * density, center = Offset(left + pad + swatch / 2f, midY))
            }
            drawText(textMeasurer, e.label, topLeft = Offset(left + pad + swatch + gap, rowY + (rowH - layouts[i].size.height) / 2f), style = boldSmall)
        }
    }

    // ---- trace crosshair
    if (vp.showTrace && traceHit != null) {
        val hx = sx(traceHit.x)
        val hy = sy(traceHit.y)
        if (hx.isFinite() && hy.isFinite()) {
            val traceColor = Color(theme.traceColor)
            clipRect(rect.left, rect.top, rect.right, rect.bottom) {
                drawLine(traceColor.copy(alpha = 0.35f), Offset(hx, rect.top), Offset(hx, rect.bottom), strokeWidth = 1f * density)
                drawLine(traceColor.copy(alpha = 0.35f), Offset(rect.left, hy), Offset(rect.right, hy), strokeWidth = 1f * density)
                drawCircle(Color(traceHit.color), radius = 5f * density, center = Offset(hx, hy))
                drawCircle(Color(theme.background), radius = 2f * density, center = Offset(hx, hy))
            }
            val label = "${traceHit.name}  (${GraphTicks.formatCoord(traceHit.x)}, ${GraphTicks.formatCoord(traceHit.y)})"
            val layout = textMeasurer.measure(label, boldSmall)
            val tw = layout.size.width.toFloat()
            val th = layout.size.height.toFloat()
            val lx = (hx + 12f * density).coerceIn(rect.left + 4f, max(rect.left + 4f, rect.right - tw - 14f))
            val ly = (hy - th - 16f * density).coerceIn(rect.top + 4f, max(rect.top + 4f, rect.bottom - th - 8f))
            drawRoundRect(Color(theme.legendBackground), topLeft = Offset(lx, ly), size = Size(tw + 10f * density, th + 4f * density), cornerRadius = CornerRadius(6f * density, 6f * density))
            drawRoundRect(Color(traceHit.color), topLeft = Offset(lx, ly), size = Size(tw + 10f * density, th + 4f * density), cornerRadius = CornerRadius(6f * density, 6f * density), style = Stroke(1.1f * density))
            drawText(textMeasurer, label, topLeft = Offset(lx + 5f * density, ly + 2f * density), style = boldSmall)
        }
    }
    // small hint text when there are no objects at all
    if (scene.isEmpty && scene.errors.isEmpty()) {
        val hint = "Add an item from the sidebar to start plotting."
        val layout = textMeasurer.measure(hint, smallStyle)
        drawText(textMeasurer, hint, topLeft = Offset(rect.left + 12f * density, rect.top + 12f * density), style = smallStyle)
        if (layout.size.width < 0) Unit
    }
}

private fun DrawScope.drawAnalysisMarker(theme: calces.graph.GraphTheme, m: AnalysisMarker, cx: Float, cy: Float, density: Float) {
    val r = 5.6f * density
    val color = Color(theme.colorOf(m.kind))
    val outline = Color(theme.markerOutline)
    when (m.kind) {
        MarkerKind.ROOT -> {
            drawCircle(color, radius = r, center = Offset(cx, cy))
            drawCircle(outline, radius = r, center = Offset(cx, cy), style = Stroke(1.3f * density))
        }
        MarkerKind.MAX, MarkerKind.MIN -> {
            val path = Path()
            if (m.kind == MarkerKind.MAX) {
                path.moveTo(cx, cy - r * 1.15f)
                path.lineTo(cx + r * 1.1f, cy + r * 0.85f)
                path.lineTo(cx - r * 1.1f, cy + r * 0.85f)
            } else {
                path.moveTo(cx, cy + r * 1.15f)
                path.lineTo(cx + r * 1.1f, cy - r * 0.85f)
                path.lineTo(cx - r * 1.1f, cy - r * 0.85f)
            }
            path.close()
            drawPath(path, color)
            drawPath(path, outline, style = Stroke(1.3f * density))
        }
        MarkerKind.INTERSECTION -> {
            val path = Path()
            path.moveTo(cx, cy - r * 1.15f)
            path.lineTo(cx + r * 1.15f, cy)
            path.lineTo(cx, cy + r * 1.15f)
            path.lineTo(cx - r * 1.15f, cy)
            path.close()
            drawPath(path, color)
            drawPath(path, outline, style = Stroke(1.3f * density))
        }
        MarkerKind.INFLECTION -> {
            drawRect(color, topLeft = Offset(cx - r * 0.9f, cy - r * 0.9f), size = Size(r * 1.8f, r * 1.8f))
            drawRect(outline, topLeft = Offset(cx - r * 0.9f, cy - r * 0.9f), size = Size(r * 1.8f, r * 1.8f), style = Stroke(1.3f * density))
        }
    }
}

// ================================================================ small form controls

@Composable
private fun ExprField(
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
private fun NumberField(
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
private fun ListField(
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

private fun parseSemicolonList(text: String): List<Double>? {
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
private fun TextPromptDialog(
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
private fun ConfirmDialog(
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

private fun chooseSaveFile(title: String, extension: String, defaultName: String): File? = runCatching {
    val chooser = JFileChooser()
    chooser.dialogTitle = title
    chooser.selectedFile = File(defaultName)
    chooser.fileFilter = FileNameExtensionFilter("${extension.uppercase()} files (*.$extension)", extension)
    if (chooser.showSaveDialog(null) != JFileChooser.APPROVE_OPTION) return null
    var file = chooser.selectedFile ?: return null
    if (!file.name.contains('.')) file = File(file.parentFile, "${file.name}.$extension")
    file
}.getOrNull()

private fun chooseOpenFile(title: String, extension: String): File? = runCatching {
    val chooser = JFileChooser()
    chooser.dialogTitle = title
    chooser.fileFilter = FileNameExtensionFilter("${extension.uppercase()} files (*.$extension)", extension)
    if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return null
    chooser.selectedFile
}.getOrNull()
