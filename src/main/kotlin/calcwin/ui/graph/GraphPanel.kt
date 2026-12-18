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
import androidx.compose.runtime.DisposableEffect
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
    val edits = controller.graphEdits
    var changingWorkspace by remember { mutableStateOf(false) }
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
            selectedId = fallback.drawableItems().firstOrNull()?.id
            status = "Workspace storage unavailable — changes are not saved"
        } else {
            val list = withContext(Dispatchers.IO) {
                runCatching { repo.seedDefaults(); repo.list() }.getOrElse { emptyList() }
            }
            workspaces = list
            val pick = edits.pending ?: list.firstOrNull { it.name == "Graph1" } ?: list.firstOrNull()
            current = pick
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
    DisposableEffect(edits) {
        onDispose { edits.flush() }
    }

    suspend fun flushEdits(): Boolean {
        if (!withContext(Dispatchers.IO) { edits.flush() }) {
            status = "Could not save workspace"
            if (showRename || showNew) dialogError = status
            return false
        }
        if (status == "Could not save workspace") status = null
        return true
    }

    LaunchedEffect(current) {
        if (edits.pending == null) return@LaunchedEffect
        delay(500)
        flushEdits()
    }

    LaunchedEffect(current?.id) {
        traceHit = null
        cursorWorld = null
    }

    fun edit(transform: (GraphWorkspace) -> GraphWorkspace) {
        if (changingWorkspace) return
        val ws = current ?: return
        val next = transform(ws).normalized()
        if (next == ws) return
        edits.record(next)
        current = next
    }

    fun updateItem(id: String, transform: (GraphItem) -> GraphItem) {
        edit { ws -> ws.item(id)?.let { ws.withItem(transform(it)) } ?: ws }
    }

    fun addItem(kind: GraphItemKind) {
        if (changingWorkspace) return
        val ws = current ?: return
        val item = GraphItem.defaultFor(kind, ws.drawableItems().size, id = "item-${System.nanoTime()}")
        edit { it.withItem(item) }
        selectedId = item.id
        addMenuOpen = false
    }

    fun removeItem(id: String) {
        if (changingWorkspace) return
        val ws = current ?: return
        val next = ws.withoutItem(id)
        edit { next }
        if (selectedId == id) selectedId = next.drawableItems().firstOrNull()?.id
    }

    fun changeWorkspace(discard: Boolean = false, action: suspend () -> Unit) {
        if (changingWorkspace) return
        changingWorkspace = true
        scope.launch {
            try {
                if (!discard) {
                    if (!flushEdits()) return@launch
                    current?.let { ws -> workspaces = workspaces.map { if (it.id == ws.id) ws else it } }
                }
                action()
            } finally {
                changingWorkspace = false
            }
        }
    }

    suspend fun reloadWorkspaces(selectId: Long?): GraphWorkspace? {
        val r = repo ?: return null
        val list = withContext(Dispatchers.IO) { runCatching { r.list() }.getOrElse { emptyList() } }
        workspaces = list
        return list.firstOrNull { it.id == selectId } ?: list.firstOrNull { it.name == "Graph1" } ?: list.firstOrNull()
    }

    fun applyPicked(pick: GraphWorkspace?) {
        current = pick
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
        changeWorkspace {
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
        changeWorkspace {
            val id = ws.id
            val ok = withContext(Dispatchers.IO) { runCatching { r.rename(id, name) }.getOrDefault(false) }
            if (ok) {
                val pick = ws.copy(name = name.trim())
                workspaces = workspaces.map { if (it.id == id) pick else it }
                showRename = false
                dialogError = null
                applyPicked(pick)
                status = "Renamed to ${pick.name}"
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
        changeWorkspace(discard = true) {
            val id = ws.id
            if (!withContext(Dispatchers.IO) { edits.discardAfter { r.delete(id) } }) {
                showDelete = false
                status = "Could not delete workspace"
                return@changeWorkspace
            }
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
        changeWorkspace(discard = true) {
            if (!withContext(Dispatchers.IO) { edits.discardAfter { r.clearAll(includeBuiltins = true); true } }) {
                showClear = false
                status = "Could not reset workspaces"
                return@changeWorkspace
            }
            val pick = reloadWorkspaces(null)
            showClear = false
            dialogError = null
            applyPicked(pick)
            status = "Workspaces reset to Graph1–Graph3"
        }
    }

    fun importXml() {
        val r = repo
        if (r == null) {
            status = "Workspace storage is unavailable"
            return
        }
        val file = chooseOpenFile("Import workspace XML", "xml") ?: return
        changeWorkspace {
            val text = withContext(Dispatchers.IO) { runCatching { file.readText() }.getOrNull() }
            if (text == null) {
                status = "Could not read ${file.name}"
                return@changeWorkspace
            }
            val result = withContext(Dispatchers.IO) { r.importXml(null, text) }
            val saved = result.workspace
            if (saved == null) {
                status = result.errors.firstOrNull() ?: "Import failed"
            } else {
                workspaces = workspaces + saved
                applyPicked(saved)
                status = if (result.errors.isEmpty()) "Imported ${saved.name}" else "Imported ${saved.name} (${result.errors.size} note(s): ${result.errors.first()})"
            }
        }
    }

    fun exportXml() {
        val ws = current ?: return
        val file = chooseSaveFile("Export workspace XML", "xml", "${ws.name.ifBlank { "graph" }}.xml") ?: return
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val xml = GraphXml.export(ws)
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
                onSelectWorkspace = { target ->
                    if (target.id != current?.id) changeWorkspace {
                        applyPicked(target)
                        status = null
                    }
                },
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
