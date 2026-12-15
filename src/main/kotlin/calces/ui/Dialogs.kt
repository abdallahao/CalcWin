package calces.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import calces.data.Rational
import calces.data.ScientificConstant
import calces.data.ScientificConstants
import calces.data.UnitConverter
import calces.data.UserFunction
import calces.input.Parser
import calces.platform.LatexRenderer
import kotlinx.coroutines.launch

// ---------------------------------------------------------------- expression details

@Composable
fun DetailsOverlay(
    state: CalcState,
    controller: CalculatorController,
    renderer: LatexRenderer,
) {
    val colors = MaterialTheme.colorScheme
    val report = state.details
    OverlayDialog(
        title = "Expression Details",
        subtitle = report?.let { "Preset: ${it.preset.label} • ${it.inputText}" } ?: "F9",
        onClose = { controller.closeDetails() },
        width = 1120.dp,
        height = 700.dp,
    ) {
        when {
            state.detailsLoading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.height(20.dp).width(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Analyzing expression…", color = colors.onSurfaceVariant)
            }
            state.detailsError != null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("⚠ ${state.detailsError}", color = colors.error)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton("Retry", onClick = { controller.openDetails() }, accent = true)
                    ActionButton("Close", onClick = { controller.closeDetails() })
                }
            }
            report == null -> Text("Press F9 or Details to analyze the current expression.", color = colors.onSurfaceVariant)
            else -> Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Sections are computed live with Symja (FullSimplify, Factor, D, Integrate, Limit, Solve, matrix/vector and number-theory properties).",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
                if (report.sections.isEmpty()) {
                    Text("No additional properties were found for this expression.", color = colors.onSurfaceVariant)
                }
                report.sections.forEach { section ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colors.surfaceVariant.copy(alpha = 0.35f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(section.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = colors.primary)
                            section.items.forEach { item ->
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (item.label.isNotBlank()) {
                                        Text(item.label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                                    }
                                    LatexView(
                                        latex = item.latex,
                                        fallbackText = item.text,
                                        renderer = renderer,
                                        fontSizeSp = 19f,
                                        color = colors.onSurface,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    if (item.text.isNotBlank() && item.label.isNotBlank()) {
                                        Text(
                                            item.text,
                                            fontFamily = FontFamily.Monospace,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Text(
                    "Tip: matrix/vector properties use the result shape; number theory appears for integer results.",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

// ---------------------------------------------------------------- unit converter

@Composable
fun UnitsOverlay(
    converter: UnitConverter,
    onInsert: (String) -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    val entries = remember(query, category) { converter.search(query, category) }
    var selected by remember { mutableStateOf(entries.firstOrNull()) }
    var valueText by remember { mutableStateOf("1") }
    var status by remember { mutableStateOf<String?>(null) }

    // Keep the selection valid when filtering changes the list.
    if (selected == null || entries.none { it.order == selected?.order }) {
        selected = entries.firstOrNull()
    }
    val input = Rational.parse(valueText)
    val output = if (selected != null && input != null) converter.convert(selected!!, input) else null

    OverlayDialog(
        title = "Unit Converter",
        subtitle = "${converter.all().size} conversion factors from metric_conversion.json • exact rational evaluation",
        onClose = onClose,
        width = 1120.dp,
        height = 700.dp,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search units") },
                placeholder = { Text("inch, gallon, km/h, pressure…") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            SectionLabel("CATEGORY")
            Chip("All", selected = category == null, onClick = { category = null })
            converter.categories().forEach { cat ->
                Chip(cat, selected = category == cat, onClick = { category = cat })
            }
        }
        Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Entry list
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colors.surfaceVariant.copy(alpha = 0.35f),
                modifier = Modifier.weight(1.15f).fillMaxSize(),
            ) {
                if (entries.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No conversions match this search.", color = colors.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(Modifier.fillMaxSize().padding(6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        items(entries, key = { it.order + it.symbol }) { entry ->
                            val isSelected = selected?.order == entry.order
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) colors.primaryContainer else colors.surface,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    selected = entry
                                    status = null
                                },
                            ) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            entry.symbol,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (isSelected) colors.onPrimaryContainer else colors.onSurface,
                                        )
                                        Spacer(Modifier.weight(1f))
                                        Text(
                                            entry.displayCategory,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isSelected) colors.onPrimaryContainer.copy(alpha = 0.8f) else colors.onSurfaceVariant,
                                        )
                                    }
                                    if (entry.desc.isNotBlank()) {
                                        Text(
                                            entry.desc,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (isSelected) colors.onPrimaryContainer.copy(alpha = 0.9f) else colors.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        "factor: ${entry.factor}",
                                        fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isSelected) colors.onPrimaryContainer.copy(alpha = 0.8f) else colors.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            // Conversion card
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colors.surfaceVariant.copy(alpha = 0.35f),
                modifier = Modifier.weight(0.85f).fillMaxSize(),
            ) {
                Column(Modifier.fillMaxSize().padding(14.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val e = selected
                    if (e == null) {
                        Text("Select a conversion from the list.", color = colors.onSurfaceVariant)
                    } else {
                        SectionLabel("SELECTED")
                        Text(e.symbol, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        if (e.desc.isNotBlank()) Text(e.desc, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        Text("Category: ${e.displayCategory}", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        Text("Factor expression: ${e.factor}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        Text(
                            if (e.isFormula) {
                                "Formula: value → ${e.factor.replace("{term}", "value")}"
                            } else {
                                "value × (${e.factor})"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = valueText,
                            onValueChange = { valueText = it; status = null },
                            label = { Text("Value") },
                            singleLine = true,
                            isError = input == null,
                            supportingText = { if (input == null) Text("Enter a number, fraction or decimal (e.g. 2, 1/2, 3.5)") },
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 16.sp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        SectionLabel("RESULT")
                        if (output == null) {
                            Text("Enter a valid numeric value to convert.", color = colors.error)
                        } else {
                            Text(output.toString(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = colors.primary)
                            Text(
                                "≈ ${output.toDecimalString(10)}",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface,
                            )
                            Text(
                                "${e.fromSymbol.trim()} → ${e.toSymbol.trim()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ActionButton(
                                    "Insert into expression",
                                    onClick = {
                                        onInsert(output.toString())
                                        status = "Inserted ${output} into the expression"
                                        onClose()
                                    },
                                    accent = true,
                                )
                                ActionButton(
                                    "Insert decimal",
                                    onClick = {
                                        onInsert(output.toDecimalString(10))
                                        onClose()
                                    },
                                )
                            }
                        }
                        status?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = colors.primary) }
                        Text(
                            "All factors are evaluated as exact rationals; decimals above are rounded for display.",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- scientific constants

@Composable
fun ConstantsOverlay(
    constants: ScientificConstants,
    onInsert: (String) -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    val filtered = remember(query) { constants.search(query) }

    OverlayDialog(
        title = "Scientific Constants",
        subtitle = "${constants.all().size} constants from scientific_constants.json • insert a symbol or its numeric value",
        onClose = onClose,
        width = 1040.dp,
        height = 700.dp,
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search constants") },
            placeholder = { Text("proton, planck, bohr, avogadro, speed of light…") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "Symbols are parser-safe identifiers (e.g. mp, c_0, h_planck); they are substituted with their CODATA values during evaluation. Values insert as scientific numbers.",
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
        )
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = colors.surfaceVariant.copy(alpha = 0.35f),
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) {
            if (filtered.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No constants match '${query}'.", color = colors.onSurfaceVariant)
                }
            } else {
                LazyColumn(Modifier.fillMaxSize().padding(6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    items(filtered, key = { it.symbol + it.name }) { c ->
                        ConstantRow(c, onInsert, onClose)
                    }
                }
            }
        }
        Text("Showing ${filtered.size} of ${constants.all().size} constants.", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun ConstantRow(c: ScientificConstant, onInsert: (String) -> Unit, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = colors.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(92.dp)) {
                Text(c.symbol, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(c.safeSymbol, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            Column(Modifier.weight(1f)) {
                Text(c.name, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${c.valueExpression} ${c.cleanUnit}".trim(),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ActionButton("Insert symbol", onClick = { onInsert(c.safeSymbol); onClose() })
            Spacer(Modifier.width(6.dp))
            ActionButton("Insert value", onClick = { onInsert(c.valueExpression); onClose() }, accent = true)
        }
    }
}

// ---------------------------------------------------------------- user functions

@Composable
fun FunctionsOverlay(
    controller: CalculatorController,
    state: CalcState,
    onInsert: (String) -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<UserFunction?>(null) }
    var name by remember { mutableStateOf("") }
    var paramsText by remember { mutableStateOf("") }
    var expression by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun startNew() {
        editing = UserFunction()
        name = ""
        paramsText = "x"
        expression = ""
        description = ""
        error = null
        note = null
    }

    fun startEdit(fn: UserFunction) {
        editing = fn
        name = fn.name
        paramsText = fn.params.joinToString(", ")
        expression = fn.expression
        description = fn.description
        error = null
        note = null
    }

    fun save() {
        val current = editing ?: return
        val params = paramsText.split(',', ' ', '\t').map { it.trim() }.filter { it.isNotEmpty() }
        val candidate = current.copy(
            name = name.trim(),
            params = params,
            expression = expression.trim(),
            description = description.trim(),
        )
        busy = true
        error = null
        note = null
        scope.launch {
            val result = controller.saveUserFunction(candidate)
            busy = false
            if (result.ok) {
                note = "Saved and registered ${result.function?.name ?: candidate.name}."
                editing = null
            } else {
                error = result.error ?: "Could not save the function"
            }
        }
    }

    OverlayDialog(
        title = "User Functions",
        subtitle = "Persisted in user_functions and evaluated as Name[p1_, …] := expression. Seed: Hypot(x, y) = Sqrt(x^2 + y^2).",
        onClose = onClose,
        width = 1120.dp,
        height = 700.dp,
    ) {
        Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // List panel
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colors.surfaceVariant.copy(alpha = 0.35f),
                modifier = Modifier.weight(0.95f).fillMaxSize(),
            ) {
                Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        SectionLabel("FUNCTIONS (${state.userFunctions.size})")
                        Spacer(Modifier.weight(1f))
                        ActionButton("+ New function", onClick = { startNew() }, accent = true)
                    }
                    note?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = colors.primary) }
                    if (state.userFunctions.isEmpty()) {
                        Text("No user functions yet. Create one or restart to seed Hypot.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    } else {
                        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(state.userFunctions, key = { it.id }) { fn ->
                                val active = editing?.id == fn.id && editing?.id?.isNotBlank() == true
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (active) colors.primaryContainer else colors.surface,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            "${fn.name}(${fn.params.joinToString(", ")}) = ${fn.expression}",
                                            fontFamily = FontFamily.Monospace,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (active) colors.onPrimaryContainer else colors.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (fn.description.isNotBlank()) {
                                            Text(
                                                fn.description,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (active) colors.onPrimaryContainer.copy(alpha = 0.8f) else colors.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            ActionButton("Insert", onClick = { onInsert("${fn.name}("); onClose() })
                                            ActionButton("Edit", onClick = { startEdit(fn) })
                                            ActionButton("Delete", onClick = {
                                                busy = true
                                                error = null
                                                scope.launch {
                                                    val ok = controller.deleteUserFunction(fn.id)
                                                    busy = false
                                                    if (ok) {
                                                        note = "Deleted ${fn.name}."
                                                        if (editing?.id == fn.id) editing = null
                                                    } else {
                                                        error = "Could not delete ${fn.name}"
                                                    }
                                                }
                                            }, enabled = !busy)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            // Editor panel
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colors.surfaceVariant.copy(alpha = 0.35f),
                modifier = Modifier.weight(1.05f).fillMaxSize(),
            ) {
                Column(Modifier.fillMaxSize().padding(14.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel(if (editing == null) "FUNCTION EDITOR — choose Edit or New" else if (editing?.id.isNullOrBlank()) "NEW FUNCTION" else "EDIT ${editing?.name}")
                    if (editing == null) {
                        Text(
                            "User functions are validated by Symja (definition + test call), saved in SQLite (user_functions) and registered on startup. Use them in any expression by typing their name.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        Text(
                            "Example: name Area, params w, h, expression w*h → Area(3, 4) = 12.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    } else {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Name") },
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = paramsText,
                            onValueChange = { paramsText = it },
                            label = { Text("Parameters (comma-separated)") },
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = expression,
                            onValueChange = { expression = it },
                            label = { Text("Expression (Symja syntax, e.g. Sqrt(x^2 + y^2))") },
                            minLines = 2,
                            maxLines = 5,
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it },
                            label = { Text("Description (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        val preview = runCatching {
                            val params = paramsText.split(',', ' ', '\t').map { it.trim() }.filter { it.isNotEmpty() }
                            "${name.trim().ifEmpty { "f" }}[${params.joinToString(", ") { "${it}_" }}] := ${expression.trim()}"
                        }.getOrDefault("")
                        Text("Symja definition preview: $preview", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        error?.let { Text("⚠ $it", color = colors.error, style = MaterialTheme.typography.bodySmall) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            ActionButton("Save & register", onClick = { if (!busy) save() }, accent = true, enabled = !busy)
                            ActionButton("Cancel", onClick = { editing = null; error = null })
                            if (busy) {
                                CircularProgressIndicator(modifier = Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp)
                                Text("Validating with Symja…", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                            }
                        }
                        Text(
                            "Save validates the name/parameters, evaluates the definition in Symja and runs a test call (arguments 1, 2, …); invalid functions are rejected and not saved.",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    error?.takeIf { editing == null }?.let { Text("⚠ $it", color = colors.error, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}
