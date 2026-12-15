package calces.graph

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs

/** Graph item kinds; wire names match `graph_items.kind` and the workspace XML tags. */
@Serializable
enum class GraphItemKind(val wire: String, val label: String) {
    CARTESIAN("cartesian", "Cartesian f(x)"),
    POLAR("polar", "Polar r(t)"),
    PARAMETRIC("parametric", "Parametric x(t), y(t)"),
    IMPLICIT("implicit", "Implicit f(x,y)"),
    POINT("point", "Point (x, y)"),
    POINTS("points", "Points / scatter"),
    LINE("line", "Line y = m·x + b"),
    HISTOGRAM("histogram", "Histogram"),
    BOXPLOT("boxplot", "Box plot"),
    SETTINGS("settings", "Analysis settings");

    val drawable: Boolean get() = this != SETTINGS

    companion object {
        fun fromWire(text: String?): GraphItemKind? =
            entries.firstOrNull { it.wire.equals(text?.trim(), ignoreCase = true) }
    }
}

/** Clean curve palette used for newly added items (ARGB). */
val GRAPH_PALETTE: List<Int> = listOf(
    0xFF4FC3F7.toInt(), // sky
    0xFFFFB74D.toInt(), // amber
    0xFF81C784.toInt(), // green
    0xFFF06292.toInt(), // pink
    0xFFBA68C8.toInt(), // purple
    0xFF4DB6AC.toInt(), // teal
    0xFFE57373.toInt(), // coral
    0xFFDCE775.toInt(), // lime
    0xFF7986CB.toInt(), // indigo
    0xFFFF8A65.toInt(), // orange
)

val GRAPH_DEFAULT_COLOR: Int = GRAPH_PALETTE[0]

/** Global analysis overlay toggles (serialized as the `settings` element / item). */
@Serializable
data class GraphAnalysisSettings(
    val showIntersect: Boolean = true,
    val showRoot: Boolean = true,
    val showExtrema: Boolean = true,
    val showInflection: Boolean = true,
)

/**
 * One graph object. A single payload covers every [GraphItemKind] so that DB
 * payload JSON and the workspace XML stay round-trippable; fields not relevant
 * to a kind keep their defaults.
 *
 * `showRoot` / `showExtrema` / `showIntersections` / `showInflection` are the
 * per-item analysis switches (the global switches live in the `settings` item
 * and are exposed as [GraphWorkspace.analysis]).
 */
@Serializable
data class GraphItem(
    val id: String = "",
    val kind: GraphItemKind = GraphItemKind.CARTESIAN,
    val name: String = "",
    val active: Boolean = true,
    val color: Int = GRAPH_DEFAULT_COLOR,
    // cartesian / polar / implicit expression; parametric x(t)
    val expression: String = "",
    // parametric y(t)
    val expression2: String = "",
    // trace variable for parametric items (t)
    val variable: String = "t",
    // cartesian trace X range (falls back to the viewport when null)
    val min: Double? = null,
    val max: Double? = null,
    // polar angle range (radians)
    val startPolar: Double = 0.0,
    val endPolar: Double = 2.0 * PI,
    // parametric parameter range
    val startT: Double = 0.0,
    val endT: Double = 2.0 * PI,
    // point
    val x: Double = 0.0,
    val y: Double = 0.0,
    // points / scatter
    val xValues: List<Double> = emptyList(),
    val yValues: List<Double> = emptyList(),
    val connected: Boolean = false,
    val showPoints: Boolean = true,
    val xPrefix: String = "",
    val yPrefix: String = "",
    val plotStart: Double = 0.0,
    val plotStep: Double = 1.0,
    // line y = slope * x + yIntersect
    val slope: Double = 1.0,
    val yIntersect: Double = 0.0,
    // histogram / boxplot data
    val values: List<Double> = emptyList(),
    val freqs: List<Double> = emptyList(),
    val topY: Double? = null,
    val bottomY: Double? = null,
    val scale: Double = 1.0,
    // cartesian derivative (dashed)
    val showDerivative: Boolean = false,
    val derivativeExpression: String? = null,
    // per-item analysis overlays
    val showRoot: Boolean = true,
    val showExtrema: Boolean = true,
    val showIntersections: Boolean = true,
    val showInflection: Boolean = true,
) {
    val isSettings: Boolean get() = kind == GraphItemKind.SETTINGS
    val isDrawable: Boolean get() = kind.drawable

    /** Named label used in lists/legends; falls back to the expression. */
    fun displayName(): String = when {
        name.isNotBlank() -> name
        kind == GraphItemKind.SETTINGS -> "Analysis"
        else -> kind.label
    }

    /** Expression summary, e.g. `y = x^2`, `r = 2*cos(3t)`, `(cos(t), sin(t))`. */
    fun expressionSummary(): String = when (kind) {
        GraphItemKind.CARTESIAN -> "y = ${expression.trim()}"
        GraphItemKind.POLAR -> "r = ${expression.trim()}"
        GraphItemKind.PARAMETRIC -> "(${expression.trim()}, ${expression2.trim()})"
        GraphItemKind.IMPLICIT -> "${expression.trim()} = 0"
        GraphItemKind.POINT -> "(${fmtShort(x)}, ${fmtShort(y)})"
        GraphItemKind.POINTS -> "${minOf(xValues.size, yValues.size)} points"
        GraphItemKind.LINE -> "y = ${fmtShort(slope)}*x + ${fmtShort(yIntersect)}"
        GraphItemKind.HISTOGRAM -> "${values.size} values"
        GraphItemKind.BOXPLOT -> "${values.size} values"
        GraphItemKind.SETTINGS -> "roots · extrema · intersections · inflections"
    }

    /** Legend label: `Name: expression` when a name is set, else just the expression. */
    fun legendLabel(): String {
        val summary = expressionSummary()
        if (kind == GraphItemKind.SETTINGS) return ""
        return when {
            name.isBlank() -> summary
            summary.isBlank() -> name
            else -> "$name: $summary"
        }
    }

    companion object {
        /** A sensible item for a freshly added object of [kind]. */
        fun defaultFor(kind: GraphItemKind, index: Int = 0, id: String = ""): GraphItem {
            val color = GRAPH_PALETTE[index.mod(GRAPH_PALETTE.size)]
            val base = GraphItem(id = id.ifBlank { "item-${System.nanoTime()}" }, kind = kind, color = color)
            return when (kind) {
                GraphItemKind.CARTESIAN -> base.copy(expression = "x^2", name = "f(x)")
                GraphItemKind.POLAR -> base.copy(expression = "2*cos(3t)", name = "r(t)", startPolar = 0.0, endPolar = 2.0 * PI)
                GraphItemKind.PARAMETRIC -> base.copy(
                    expression = "cos(t)", expression2 = "sin(t)", variable = "t", name = "x(t), y(t)",
                    startT = 0.0, endT = 2.0 * PI,
                )
                GraphItemKind.IMPLICIT -> base.copy(expression = "x^2+y^2-4", name = "f(x,y) = 0")
                GraphItemKind.POINT -> base.copy(x = 1.0, y = 2.0, name = "Point")
                GraphItemKind.POINTS -> base.copy(
                    xValues = listOf(1.0, 2.0, 3.0, 4.0, 5.0),
                    yValues = listOf(2.0, 3.5, 3.0, 5.0, 4.5),
                    connected = true, showPoints = true, name = "Scatter",
                )
                GraphItemKind.LINE -> base.copy(slope = 0.5, yIntersect = 1.0, name = "Line")
                GraphItemKind.HISTOGRAM -> base.copy(
                    values = listOf(1.0, 2.0, 2.0, 3.0, 4.0, 4.0, 4.0, 5.0), scale = 1.0, name = "Histogram",
                )
                GraphItemKind.BOXPLOT -> base.copy(
                    values = listOf(1.0, 2.0, 2.0, 3.0, 4.0, 4.0, 4.0, 5.0), name = "Box plot",
                )
                GraphItemKind.SETTINGS -> base.copy(name = "Analysis", showRoot = true, showExtrema = true, showIntersections = true, showInflection = true)
            }
        }

        private fun fmtShort(v: Double): String {
            if (v == 0.0) return "0"
            if (abs(v - Math.rint(v)) < 1e-9 && abs(v) < 1e12) return Math.rint(v).toLong().toString()
            return String.format(java.util.Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
        }
    }
}

/** Viewport + appearance + parameter state. */
@Serializable
data class GraphViewport(
    val minX: Double = -10.0,
    val maxX: Double = 10.0,
    val minY: Double = -6.0,
    val maxY: Double = 6.0,
    val independentZoom: Boolean = true,
    val showGrid: Boolean = true,
    val showAxes: Boolean = true,
    val showTicks: Boolean = true,
    val showLegend: Boolean = true,
    val showTrace: Boolean = true,
    val darkTheme: Boolean = true,
    val parameterValue: Double = 1.0,
    val parameterName: String = "a",
) {
    val width: Double get() = maxX - minX
    val height: Double get() = maxY - minY

    /** Repairs inverted/degenerate ranges and non-finite values. */
    fun sanitized(): GraphViewport {
        fun cleanRange(lo: Double, hi: Double, fallbackLo: Double, fallbackHi: Double): Pair<Double, Double> {
            if (!lo.isFinite() || !hi.isFinite() || hi - lo < 1e-9) return fallbackLo to fallbackHi
            return lo to hi
        }
        val (x0, x1) = cleanRange(minX, maxX, -10.0, 10.0)
        val (y0, y1) = cleanRange(minY, maxY, -6.0, 6.0)
        val param = if (parameterValue.isFinite()) parameterValue else 1.0
        return copy(
            minX = x0, maxX = x1, minY = y0, maxY = y1, parameterValue = param,
            parameterName = parameterName.trim().ifBlank { "a" },
        )
    }

    companion object {
        val DEFAULT = GraphViewport()
    }
}

/** A graph workspace: viewport, ordered items (including the `settings` item) and persistence metadata. */
@Serializable
data class GraphWorkspace(
    val id: Long? = null,
    val name: String = "",
    val isBuiltin: Boolean = false,
    val updatedAt: Long = 0L,
    val view: GraphViewport = GraphViewport(),
    val items: List<GraphItem> = emptyList(),
    val rawXml: String? = null,
) {
    fun item(id: String?): GraphItem? = if (id == null) null else items.firstOrNull { it.id == id }
    fun drawableItems(): List<GraphItem> = items.filter { it.isDrawable }
    fun settingsItem(): GraphItem? = items.firstOrNull { it.isSettings }

    /** Effective global analysis switches (missing settings item → all enabled). */
    val analysis: GraphAnalysisSettings
        get() = settingsItem()?.let {
            GraphAnalysisSettings(
                showIntersect = it.showIntersections,
                showRoot = it.showRoot,
                showExtrema = it.showExtrema,
                showInflection = it.showInflection,
            )
        } ?: GraphAnalysisSettings()

    /** Replaces the settings item in place (or appends one at the end). */
    fun withAnalysis(settings: GraphAnalysisSettings): GraphWorkspace {
        val updated = (settingsItem() ?: GraphItem(id = "settings", kind = GraphItemKind.SETTINGS, name = "Analysis")).copy(
            showIntersections = settings.showIntersect,
            showRoot = settings.showRoot,
            showExtrema = settings.showExtrema,
            showInflection = settings.showInflection,
        )
        val existing = items.indexOfFirst { it.isSettings }
        return if (existing >= 0) copy(items = items.toMutableList().also { it[existing] = updated })
        else copy(items = items + updated)
    }

    /** Replaces an item with the same id, or inserts it before the settings item. */
    fun withItem(item: GraphItem): GraphWorkspace {
        val idx = items.indexOfFirst { it.id == item.id && item.id.isNotBlank() }
        if (idx >= 0) return copy(items = items.toMutableList().also { it[idx] = item })
        val settingsIdx = items.indexOfFirst { it.isSettings }
        val list = items.toMutableList()
        if (settingsIdx >= 0) list.add(settingsIdx, item) else list.add(item)
        return copy(items = list)
    }

    fun withoutItem(id: String): GraphWorkspace = copy(items = items.filterNot { it.id == id })

    /** Next unused palette color. */
    fun nextColor(): Int {
        val used = items.map { it.color }.toSet()
        return GRAPH_PALETTE.firstOrNull { it !in used } ?: GRAPH_PALETTE[drawableItems().size % GRAPH_PALETTE.size]
    }

    /** Assigns ids to items that lack one and makes sure a settings item exists. */
    fun normalized(): GraphWorkspace {
        var out = this
        val fixed = items.mapIndexed { i, item ->
            if (item.id.isBlank()) item.copy(id = "item-${i + 1}") else item
        }
        // Drop duplicate ids (keep the first) and collapse multiple settings items.
        val seen = HashSet<String>()
        val kept = ArrayList<GraphItem>()
        var settingsSeen = false
        for (item in fixed) {
            if (!seen.add(item.id)) continue
            if (item.isSettings) {
                if (settingsSeen) continue
                settingsSeen = true
            }
            kept += item
        }
        out = out.copy(items = kept)
        if (out.settingsItem() == null) out = out.withAnalysis(out.analysis)
        return out.copy(view = out.view.sanitized())
    }
}

/** Seed contents for the built-in workspaces (`Graph1`..`Graph3`). */
object GraphDefaults {
    const val SETTINGS_ID = "settings"

    private fun settingsItem(showIntersect: Boolean = true, showRoot: Boolean = true, showExtrema: Boolean = true, showInflection: Boolean = true) =
        GraphItem(
            id = SETTINGS_ID,
            kind = GraphItemKind.SETTINGS,
            name = "Analysis",
            color = GRAPH_DEFAULT_COLOR,
            showIntersections = showIntersect,
            showRoot = showRoot,
            showExtrema = showExtrema,
            showInflection = showInflection,
        )

    /** Graph1 — dark default viewport; x² with dashed derivative + 2·sin(x) with root/extremum/intersection markers. */
    fun graph1(): GraphWorkspace = GraphWorkspace(
        name = "Graph1",
        isBuiltin = true,
        view = GraphViewport(),
        items = listOf(
            GraphItem(
                id = "g1-parabola",
                kind = GraphItemKind.CARTESIAN,
                name = "Parabola",
                expression = "x^2",
                color = 0xFF4FC3F7.toInt(),
                showDerivative = true,
                derivativeExpression = "2*x",
                showRoot = false,
                showExtrema = false,
                showIntersections = true,
                showInflection = false,
            ),
            GraphItem(
                id = "g1-sine",
                kind = GraphItemKind.CARTESIAN,
                name = "Sine wave",
                expression = "2*sin(x)",
                color = 0xFFFFB74D.toInt(),
                showRoot = true,
                showExtrema = true,
                showIntersections = true,
                showInflection = false,
            ),
            settingsItem(),
        ),
    )

    /** Graph2 — polar rose 2·cos(3t) and the parametric unit circle. */
    fun graph2(): GraphWorkspace = GraphWorkspace(
        name = "Graph2",
        isBuiltin = true,
        view = GraphViewport(minX = -4.0, maxX = 4.0, minY = -2.5, maxY = 2.5),
        items = listOf(
            GraphItem(
                id = "g2-rose",
                kind = GraphItemKind.POLAR,
                name = "Rose",
                expression = "2*cos(3t)",
                color = 0xFF81C784.toInt(),
                startPolar = 0.0,
                endPolar = 2.0 * PI,
            ),
            GraphItem(
                id = "g2-circle",
                kind = GraphItemKind.PARAMETRIC,
                name = "Circle",
                expression = "cos(t)",
                expression2 = "sin(t)",
                variable = "t",
                color = 0xFFF06292.toInt(),
                startT = 0.0,
                endT = 2.0 * PI,
            ),
            settingsItem(),
        ),
    )

    /** Graph3 — implicit circle x²+y²=4, the line y=0.5x+1 and a point on the circle. */
    fun graph3(): GraphWorkspace = GraphWorkspace(
        name = "Graph3",
        isBuiltin = true,
        view = GraphViewport(minX = -5.0, maxX = 5.0, minY = -3.5, maxY = 3.5),
        items = listOf(
            GraphItem(
                id = "g3-circle",
                kind = GraphItemKind.IMPLICIT,
                name = "Circle",
                expression = "x^2+y^2-4",
                color = 0xFF4FC3F7.toInt(),
            ),
            GraphItem(
                id = "g3-line",
                kind = GraphItemKind.LINE,
                name = "Line",
                slope = 0.5,
                yIntersect = 1.0,
                color = 0xFFFFB74D.toInt(),
            ),
            GraphItem(
                id = "g3-point",
                kind = GraphItemKind.POINT,
                name = "Point (2, 0)",
                x = 2.0,
                y = 0.0,
                color = 0xFFF06292.toInt(),
            ),
            settingsItem(),
        ),
    )

    fun builtins(): List<GraphWorkspace> = listOf(graph1(), graph2(), graph3())

    fun forName(name: String): GraphWorkspace = when (name) {
        "Graph1" -> graph1()
        "Graph2" -> graph2()
        "Graph3" -> graph3()
        else -> GraphWorkspace(name = name)
    }
}
