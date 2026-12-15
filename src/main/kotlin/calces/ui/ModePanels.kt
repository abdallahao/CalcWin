package calces.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import calces.data.MatrixData
import calces.data.VariableNames
import calces.data.VectorData
import calces.math.BaseNConfig
import calces.math.NumBase
import calces.math.StatMode
import calces.math.StatRow
import calces.platform.LatexRenderer
import kotlinx.coroutines.launch

// ---------------------------------------------------------------- mode bar

@Composable
fun ModeBar(
    state: CalcState,
    onMode: (CalculatorMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    ) {
        SectionLabel("MODE")
        CalculatorMode.entries.forEach { mode ->
            Chip(mode.label, selected = state.mode == mode, onClick = { onMode(mode) })
        }
    }
}

// ---------------------------------------------------------------- insertion bars

@Composable
private fun InsertionBar(
    label: String,
    items: List<Pair<String, String>>,
    onInsert: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    ) {
        SectionLabel(label)
        items.forEach { (insert, shown) ->
            ActionButton(shown, onClick = { onInsert(insert) })
        }
    }
}

/** Scientific template shortcuts for COMPUTE mode. */
@Composable
fun TemplateBar(onInsert: (String) -> Unit, modifier: Modifier = Modifier) {
    InsertionBar(
        label = "TEMPLATES",
        items = listOf(
            "solve(" to "solve(",
            "d/dx(" to "d/dx(",
            "integrate(" to "integrate(",
            "sum(" to "sum(",
            "product(" to "product(",
            "limit(" to "limit(",
            "nthroot(" to "nthroot(",
            "log(" to "log(",
        ),
        onInsert = onInsert,
        modifier = modifier,
    )
}

/** Complex shortcuts for COMPLEX mode: i, ∠, re, im, conj, arg. */
@Composable
fun ComplexPalette(onInsert: (String) -> Unit, modifier: Modifier = Modifier) {
    InsertionBar(
        label = "COMPLEX",
        items = listOf(
            "i" to "i",
            " ∠ " to "r ∠ θ",
            "re(" to "re(",
            "im(" to "im(",
            "conj(" to "conj(",
            "arg(" to "arg(",
        ),
        onInsert = onInsert,
        modifier = modifier,
    )
}

// ---------------------------------------------------------------- BASE-N controls

@Composable
fun BaseNControls(
    state: CalcState,
    controller: CalculatorController,
    onInsert: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            SectionLabel("BASE")
            NumBase.entries.forEach { base ->
                Chip(base.label, selected = state.baseN.base == base, onClick = { controller.setBaseN(base = base) })
            }
            Spacer(Modifier.width(4.dp))
            SectionLabel("WIDTH")
            BaseNConfig.SUPPORTED_BIT_WIDTHS.forEach { width ->
                Chip("${width}-bit", selected = state.baseN.bitWidth == width, onClick = { controller.setBaseN(bitWidth = width) })
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            SectionLabel("BITWISE")
            listOf("AND", "OR", "XOR", "NAND", "NOR").forEach { op ->
                ActionButton(op, onClick = { onInsert(" $op ") })
            }
            ActionButton("NOT", onClick = { onInsert("NOT ") })
            Spacer(Modifier.width(4.dp))
            SectionLabel("LITERALS")
            listOf("0b", "0o", "0x").forEach { prefix ->
                ActionButton(prefix, onClick = { onInsert(prefix) })
            }
            Spacer(Modifier.width(4.dp))
            Text(
                "Integer results are masked to ${state.baseN.bitWidth} bits (two's complement).",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

// ---------------------------------------------------------------- matrix panel

@Composable
fun MatrixPanel(
    controller: CalculatorController,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var name by remember { mutableStateOf(VariableNames.MATRICES.first()) }
    var rowCount by remember { mutableStateOf(2) }
    var colCount by remember { mutableStateOf(2) }
    var cells by remember { mutableStateOf(List(2) { List(2) { "0" } }) }
    var status by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }

    fun reshape(newRows: Int, newCols: Int) {
        val r = newRows.coerceIn(1, 4)
        val c = newCols.coerceIn(1, 4)
        rowCount = r
        colCount = c
        cells = List(r) { ri -> List(c) { ci -> cells.getOrNull(ri)?.getOrNull(ci) ?: "0" } }
    }

    LaunchedEffect(name) {
        val data = controller.loadMatrix(name)
        if (data != null && data.rows.isNotEmpty()) {
            rowCount = data.rowCount.coerceIn(1, 4)
            colCount = data.colCount.coerceIn(1, 4)
            cells = List(rowCount) { ri -> List(colCount) { ci -> data.rows.getOrNull(ri)?.getOrNull(ci) ?: "0" } }
            status = "Loaded $name from the variable store"
        } else {
            rowCount = 2
            colCount = 2
            cells = List(2) { List(2) { "0" } }
            status = "New matrix $name (not saved yet)"
        }
        loaded = true
    }

    fun saveThen(action: String?) {
        scope.launch {
            val ok = controller.saveMatrix(name, MatrixData(cells))
            if (!ok) {
                status = "Could not save $name (variable store unavailable)"
                return@launch
            }
            if (action != null) {
                status = "Saved $name • evaluating $action"
                controller.evaluateText(action)
            } else {
                status = "Saved $name"
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            SectionLabel("MATRIX")
            VariableNames.MATRICES.forEach { n -> Chip(n, selected = name == n, onClick = { name = n }) }
            Spacer(Modifier.width(4.dp))
            ActionButton("Insert $name", onClick = { controller.updateInput(name); status = "Inserted $name into the expression" })
            ActionButton("Save $name", onClick = { saveThen(null) }, accent = true)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            SectionLabel("SIZE")
            ActionButton("Rows −", onClick = { reshape(rowCount - 1, colCount) })
            Text("$rowCount × $colCount", fontWeight = FontWeight.SemiBold)
            ActionButton("Rows +", onClick = { reshape(rowCount + 1, colCount) })
            Spacer(Modifier.width(4.dp))
            ActionButton("Cols −", onClick = { reshape(rowCount, colCount - 1) })
            ActionButton("Cols +", onClick = { reshape(rowCount, colCount + 1) })
            Spacer(Modifier.width(4.dp))
            SectionLabel("CELLS = EXPRESSIONS (e.g. 1/2, sqrt(2))")
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (r in 0 until rowCount) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("R${r + 1}", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, modifier = Modifier.width(24.dp))
                    for (c in 0 until colCount) {
                        OutlinedTextField(
                            value = cells.getOrNull(r)?.getOrNull(c) ?: "0",
                            onValueChange = { v ->
                                cells = cells.mapIndexed { ri, row ->
                                    if (ri != r) row else row.mapIndexed { ci, old -> if (ci == c) v else old }
                                }
                                status = "Edited $name (not saved yet)"
                            },
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp),
                            modifier = Modifier.width(88.dp).height(54.dp),
                        )
                    }
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            SectionLabel("OPERATIONS")
            listOf(
                "det" to "det($name)",
                "inv" to "inv($name)",
                "transpose" to "transpose($name)",
                "rank" to "rank($name)",
                "rowreduce" to "rowreduce($name)",
                "eigenvalues" to "eigenvalues($name)",
                "eigenvectors" to "eigenvectors($name)",
                "trace" to "trace($name)",
                "dimensions" to "dimensions($name)",
            ).forEach { (label, expr) ->
                ActionButton(label, onClick = { saveThen(expr) })
            }
        }
        Text(
            status ?: "Edit the grid, then Save or choose an operation; the result appears in the display card.",
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
        )
        if (!loaded) {
            Text("Loading…", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
    }
}

// ---------------------------------------------------------------- vector panel

@Composable
fun VectorPanel(
    controller: CalculatorController,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var name by remember { mutableStateOf(VariableNames.VECTORS.first()) }
    var size by remember { mutableStateOf(3) }
    var values by remember { mutableStateOf(List(3) { "0" }) }
    var secondName by remember { mutableStateOf(VariableNames.VECTORS.getOrElse(1) { VariableNames.VECTORS.first() }) }
    var status by remember { mutableStateOf<String?>(null) }

    fun reshape(newSize: Int) {
        val s = newSize.coerceIn(2, 5)
        size = s
        values = List(s) { i -> values.getOrNull(i) ?: "0" }
    }

    LaunchedEffect(name) {
        val data = controller.loadVector(name)
        if (data != null && data.values.isNotEmpty()) {
            size = data.values.size.coerceIn(2, 5)
            values = List(size) { i -> data.values.getOrNull(i) ?: "0" }
            status = "Loaded $name from the variable store"
        } else {
            size = 3
            values = List(3) { "0" }
            status = "New vector $name (not saved yet)"
        }
    }

    fun saveThen(action: String?) {
        scope.launch {
            val ok = controller.saveVector(name, VectorData(values))
            if (!ok) {
                status = "Could not save $name (variable store unavailable)"
                return@launch
            }
            if (action != null) {
                status = "Saved $name • evaluating $action"
                controller.evaluateText(action)
            } else {
                status = "Saved $name"
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            SectionLabel("VECTOR")
            VariableNames.VECTORS.forEach { n -> Chip(n, selected = name == n, onClick = { name = n }) }
            Spacer(Modifier.width(4.dp))
            ActionButton("Insert $name", onClick = { controller.updateInput(name); status = "Inserted $name into the expression" })
            ActionButton("Save $name", onClick = { saveThen(null) }, accent = true)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            SectionLabel("SIZE")
            ActionButton("Size −", onClick = { reshape(size - 1) })
            Text("$size components", fontWeight = FontWeight.SemiBold)
            ActionButton("Size +", onClick = { reshape(size + 1) })
            Spacer(Modifier.width(4.dp))
            SectionLabel("SECOND VECTOR (saved)")
            VariableNames.VECTORS.forEach { n -> Chip(n, selected = secondName == n, onClick = { secondName = n }) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (i in 0 until size) {
                OutlinedTextField(
                    value = values.getOrNull(i) ?: "0",
                    onValueChange = { v ->
                        values = values.mapIndexed { idx, old -> if (idx == i) v else old }
                        status = "Edited $name (not saved yet)"
                    },
                    singleLine = true,
                    label = { Text("v${i + 1}", style = MaterialTheme.typography.labelSmall) },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp),
                    modifier = Modifier.width(96.dp).height(62.dp),
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            SectionLabel("OPERATIONS")
            listOf(
                "norm" to "norm($name)",
                "normalize" to "normalize($name)",
                "dot" to "dot($name, $secondName)",
                "cross" to "cross($name, $secondName)",
                "dimensions" to "dimensions($name)",
            ).forEach { (label, expr) ->
                ActionButton(label, onClick = { saveThen(expr) })
            }
        }
        Text(
            status ?: "Edit the components, then Save or choose an operation. Dot/cross use the saved second vector.",
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------- stat panel

@Composable
fun StatPanel(
    controller: CalculatorController,
    state: CalcState,
    renderer: LatexRenderer,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var mode by remember { mutableStateOf(StatMode.ONE_VAR) }
    var rows by remember { mutableStateOf(List(5) { StatRow() }) }
    val result = state.statResult?.takeIf { it.mode == mode }

    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            SectionLabel("STAT")
            StatMode.entries.forEach { m -> Chip(m.label, selected = mode == m, onClick = { mode = m }) }
        }
        Text(
            if (mode.twoVariable) {
                "Enter x, y and optional frequency. Blank rows are ignored; frequencies expand rows for $${'"'}data${'"'}."
            } else {
                "Enter x and optional frequency, then compute 1-Var statistics."
            },
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("#", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, modifier = Modifier.width(22.dp))
            Text("x", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
            if (mode.twoVariable) {
                Text("y", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
            }
            Text("freq", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, modifier = Modifier.width(74.dp))
            Spacer(Modifier.width(28.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            rows.forEachIndexed { index, row ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${index + 1}", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, modifier = Modifier.width(22.dp))
                    OutlinedTextField(
                        value = row.x,
                        onValueChange = { rows = rows.mapIndexed { i, r -> if (i == index) r.copy(x = it) else r } },
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp),
                        modifier = Modifier.weight(1f).height(52.dp),
                    )
                    if (mode.twoVariable) {
                        OutlinedTextField(
                            value = row.y,
                            onValueChange = { rows = rows.mapIndexed { i, r -> if (i == index) r.copy(y = it) else r } },
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp),
                            modifier = Modifier.weight(1f).height(52.dp),
                        )
                    }
                    OutlinedTextField(
                        value = row.freq,
                        onValueChange = { rows = rows.mapIndexed { i, r -> if (i == index) r.copy(freq = it) else r } },
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp),
                        modifier = Modifier.width(74.dp).height(52.dp),
                    )
                    ActionButton("✕", onClick = { if (rows.size > 1) rows = rows.filterIndexed { i, _ -> i != index } })
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ActionButton("+ Add row", onClick = { rows = rows + StatRow() })
            ActionButton("Clear data", onClick = { rows = listOf(StatRow()) })
            ActionButton("Compute", onClick = { controller.computeStats(mode, rows) }, accent = true, enabled = !state.statBusy)
            if (state.statBusy) {
                CircularProgressIndicator(modifier = Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp)
                Text("Computing…", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
        state.statError?.let { err ->
            Text("⚠ $err", style = MaterialTheme.typography.bodySmall, color = colors.error)
        }
        if (result != null) {
            SectionLabel("RESULTS — ${result.mode.label} (${result.expandedCount} data points)")
            result.items.forEach { item -> ResultRow(item.label, item.latex, item.text, renderer) }
            result.regression?.let { reg ->
                SectionLabel("REGRESSION — ${reg.mode.label}")
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Equation", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, modifier = Modifier.width(150.dp))
                    LatexView(
                        latex = reg.modelLatex,
                        fallbackText = reg.modelText,
                        renderer = renderer,
                        fontSizeSp = 17f,
                        color = colors.primary,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text("y = ${reg.modelText}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                reg.coefficients.forEach { item -> ResultRow(item.label, item.latex, item.text, renderer) }
                reg.correlation?.let { item -> ResultRow(item.label, item.latex, item.text, renderer) }
                reg.rSquared?.let { item -> ResultRow(item.label, item.latex, item.text, renderer) }
            }
        }
        if (result == null && !state.statBusy && state.statError == null) {
            Text(
                "Fill the grid and press Compute. Values are injected into the Symja engine as \$data.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ResultRow(label: String, latex: String, text: String, renderer: LatexRenderer) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, modifier = Modifier.width(150.dp))
        if (latex.isNotBlank()) {
            LatexView(
                latex = latex,
                fallbackText = text,
                renderer = renderer,
                fontSizeSp = 16f,
                color = colors.onSurface,
                modifier = Modifier.weight(1f),
            )
        } else {
            Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        }
    }
}

// ---------------------------------------------------------------- table panel

@Composable
fun TablePanel(
    controller: CalculatorController,
    state: CalcState,
    renderer: LatexRenderer,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var fText by remember { mutableStateOf("x^2") }
    var gText by remember { mutableStateOf("") }
    var startText by remember { mutableStateOf("1") }
    var endText by remember { mutableStateOf("10") }
    var stepText by remember { mutableStateOf("1") }
    var copyStatus by remember { mutableStateOf<String?>(null) }
    val result = state.tableResult

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            OutlinedTextField(
                value = fText,
                onValueChange = { fText = it },
                label = { Text("f(x)") },
                singleLine = true,
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp),
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = gText,
                onValueChange = { gText = it },
                label = { Text("g(x) (optional)") },
                singleLine = true,
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp),
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            OutlinedTextField(
                value = startText,
                onValueChange = { startText = it },
                label = { Text("Start") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp),
                modifier = Modifier.width(112.dp),
            )
            OutlinedTextField(
                value = endText,
                onValueChange = { endText = it },
                label = { Text("End") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp),
                modifier = Modifier.width(112.dp),
            )
            OutlinedTextField(
                value = stepText,
                onValueChange = { stepText = it },
                label = { Text("Step") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp),
                modifier = Modifier.width(112.dp),
            )
            ActionButton(
                "Generate",
                onClick = {
                    copyStatus = null
                    controller.generateTable(fText, gText.ifBlank { null }, startText, endText, stepText)
                },
                accent = true,
                enabled = !state.tableBusy,
            )
            if (state.tableBusy) {
                CircularProgressIndicator(modifier = Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp)
                Text("Building table…", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            Spacer(Modifier.weight(1f))
            ActionButton(
                "Copy CSV",
                onClick = {
                    val res = state.tableResult
                    if (res != null) {
                        copyStatus = if (copyToClipboard(res.csv)) "CSV copied (${res.rows.size} rows)" else "Clipboard unavailable"
                    }
                },
                enabled = result != null,
            )
        }
        state.tableError?.let { err -> Text("⚠ $err", style = MaterialTheme.typography.bodySmall, color = colors.error) }
        copyStatus?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = colors.primary) }
        if (result != null) {
            val hasG = result.gExpression != null
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                Text("x", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(80.dp))
                Text("f(x) = ${result.fExpression}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (hasG) {
                    Text("g(x) = ${result.gExpression}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                }
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colors.surfaceVariant.copy(alpha = 0.35f),
                modifier = Modifier.fillMaxWidth().weight(1f),
            ) {
                LazyColumn(modifier = Modifier.fillMaxSize().padding(4.dp)) {
                    itemsIndexed(result.rows) { idx, row ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (idx % 2 == 0) colors.surface.copy(alpha = 0.5f) else colors.surfaceVariant.copy(alpha = 0.25f),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)) {
                                Text(row.x.text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(80.dp))
                                LatexView(
                                    latex = row.f.latex,
                                    fallbackText = row.f.text,
                                    renderer = renderer,
                                    fontSizeSp = 15f,
                                    color = colors.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                if (hasG && row.g != null) {
                                    LatexView(
                                        latex = row.g.latex,
                                        fallbackText = row.g.text,
                                        renderer = renderer,
                                        fontSizeSp = 15f,
                                        color = colors.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Text(
                "Table: ${result.rows.size} rows from x = ${result.start.toPlainString()} to ${result.end.toPlainString()}, step ${result.step.toPlainString()}.",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
        } else if (!state.tableBusy) {
            Text(
                "Evaluate f(x) (and optional g(x)) over [start, end] with a fixed step. Up to 200 rows; CSV copy uses plain text values.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}
