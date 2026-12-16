package calcwin.graph

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.StringWriter
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import kotlin.math.PI

/** Result of parsing a workspace XML document. A null [workspace] means a fatal error. */
data class GraphImportResult(
    val workspace: GraphWorkspace? = null,
    val errors: List<String> = emptyList(),
) {
    val ok: Boolean get() = workspace != null
    val fatal: Boolean get() = workspace == null
}

/**
 * Workspace XML import/export, following the app's `<document>` format
 * (`input_graph.md` §B.5):
 *
 * ```xml
 * <document>
 *   <bounds minX="-10" maxX="10" minY="-6" maxY="6" .../>
 *   <cartesian function="x^2" color="-11558153" name="Parabola" active="true" .../>
 *   <polar function="2*cos(3t)" startPolar="0" endPolar="6.283185307179586"/>
 *   ...
 *   <settings showIntersect="true" showRoot="true" showExtrema="true" showInflection="true"/>
 * </document>
 * ```
 *
 * Tag and attribute names follow CalcWin (`function`, `startT` with legacy
 * `starT`, `value`/`freq`, `xValues`/`yValues`, `topY`/`bottomY`, …). A few
 * Additional CalcWin attributes are added for lossless round-trips (`id`, per-item
 * analysis flags, extra `bounds` appearance fields) and are ignored by the app.
 *
 * Import is tolerant: unknown elements/attributes are ignored, missing
 * attributes get defaults, malformed values are reported in
 * [GraphImportResult.errors] and replaced by defaults, and a non-`<document>`
 * root or malformed XML returns a fatal result.
 */
object GraphXml {
    const val ROOT_TAG: String = "document"

    // ------------------------------------------------------------ export

    fun export(workspace: GraphWorkspace): String {
        val ws = workspace.normalized()
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument()
        val root = doc.createElement(ROOT_TAG)
        doc.appendChild(root)
        if (ws.name.isNotBlank()) root.setAttribute("name", ws.name)

        val v = ws.view
        val bounds = doc.createElement("bounds")
        bounds.setAttribute("minX", GraphTicks.formatNumber(v.minX))
        bounds.setAttribute("maxX", GraphTicks.formatNumber(v.maxX))
        bounds.setAttribute("minY", GraphTicks.formatNumber(v.minY))
        bounds.setAttribute("maxY", GraphTicks.formatNumber(v.maxY))
        bounds.setAttribute("independentZoom", v.independentZoom.toString())
        bounds.setAttribute("showGrid", v.showGrid.toString())
        bounds.setAttribute("showAxes", v.showAxes.toString())
        bounds.setAttribute("showTicks", v.showTicks.toString())
        bounds.setAttribute("showLegend", v.showLegend.toString())
        bounds.setAttribute("showTrace", v.showTrace.toString())
        bounds.setAttribute("darkTheme", v.darkTheme.toString())
        bounds.setAttribute("parameterValue", GraphTicks.formatNumber(v.parameterValue))
        bounds.setAttribute("parameterName", v.parameterName)
        root.appendChild(bounds)

        for (item in ws.items) {
            root.appendChild(itemElement(doc, item))
        }

        val transformer = TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.INDENT, "yes")
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
            setOutputProperty(OutputKeys.METHOD, "xml")
            runCatching { setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2") }
        }
        val writer = StringWriter()
        transformer.transform(DOMSource(doc), StreamResult(writer))
        return writer.toString()
    }

    private fun itemElement(doc: org.w3c.dom.Document, item: GraphItem): Element {
        val el = doc.createElement(item.kind.wire)
        if (item.id.isNotBlank()) el.setAttribute("id", item.id)
        if (item.name.isNotBlank()) el.setAttribute("name", item.name)
        if (!item.active) el.setAttribute("active", "false")
        // color is part of the app grammar for drawable items; the settings item also
        // round-trips its (unused) color so import/export stays lossless.
        el.setAttribute("color", item.color.toString())

        fun num(name: String, value: Double?) {
            if (value != null) el.setAttribute(name, GraphTicks.formatNumber(value))
        }
        fun bool(name: String, value: Boolean, default: Boolean) {
            if (value != default) el.setAttribute(name, value.toString())
        }
        fun analysisFlags() {
            bool("showRoot", item.showRoot, true)
            bool("showExtrema", item.showExtrema, true)
            bool("showIntersections", item.showIntersections, true)
            bool("showInflection", item.showInflection, true)
        }

        when (item.kind) {
            GraphItemKind.CARTESIAN -> {
                el.setAttribute("function", item.expression)
                num("min", item.min)
                num("max", item.max)
                if (item.showDerivative) {
                    el.setAttribute("showDerivative", "true")
                    item.derivativeExpression?.takeIf { it.isNotBlank() }?.let { el.setAttribute("derivative", it) }
                }
                analysisFlags()
            }
            GraphItemKind.POLAR -> {
                el.setAttribute("function", item.expression)
                num("startPolar", item.startPolar)
                num("endPolar", item.endPolar)
            }
            GraphItemKind.PARAMETRIC -> {
                el.setAttribute("functionX", item.expression)
                el.setAttribute("functionY", item.expression2)
                if (item.variable.isNotBlank()) el.setAttribute("variable", item.variable)
                num("startT", item.startT)
                num("endT", item.endT)
            }
            GraphItemKind.IMPLICIT -> {
                el.setAttribute("function", item.expression)
            }
            GraphItemKind.POINT -> {
                num("x", item.x)
                num("y", item.y)
            }
            GraphItemKind.POINTS -> {
                el.setAttribute("xValues", item.xValues.joinToString(";") { GraphTicks.formatNumber(it) })
                el.setAttribute("yValues", item.yValues.joinToString(";") { GraphTicks.formatNumber(it) })
                el.setAttribute("connected", item.connected.toString())
                el.setAttribute("showPoints", item.showPoints.toString())
                if (item.xPrefix.isNotBlank()) el.setAttribute("xPrefix", item.xPrefix)
                if (item.yPrefix.isNotBlank()) el.setAttribute("yPrefix", item.yPrefix)
                num("plotStart", item.plotStart)
                num("plotStep", item.plotStep)
            }
            GraphItemKind.LINE -> {
                num("slope", item.slope)
                num("yIntersect", item.yIntersect)
            }
            GraphItemKind.HISTOGRAM -> {
                el.setAttribute("value", item.values.joinToString(";") { GraphTicks.formatNumber(it) })
                el.setAttribute("freq", item.freqs.joinToString(";") { GraphTicks.formatNumber(it) })
                num("scale", item.scale)
                num("topY", item.topY)
                num("bottomY", item.bottomY)
            }
            GraphItemKind.BOXPLOT -> {
                el.setAttribute("value", item.values.joinToString(";") { GraphTicks.formatNumber(it) })
                el.setAttribute("freq", item.freqs.joinToString(";") { GraphTicks.formatNumber(it) })
                num("topY", item.topY)
                num("bottomY", item.bottomY)
            }
            GraphItemKind.SETTINGS -> {
                el.setAttribute("showIntersect", item.showIntersections.toString())
                el.setAttribute("showRoot", item.showRoot.toString())
                el.setAttribute("showExtrema", item.showExtrema.toString())
                el.setAttribute("showInflection", item.showInflection.toString())
            }
        }
        return el
    }

    // ------------------------------------------------------------ import

    fun import(xml: String): GraphImportResult {
        val errors = ArrayList<String>()
        if (xml.isBlank()) return GraphImportResult(null, listOf("Empty XML document"))
        val doc = try {
            val factory = DocumentBuilderFactory.newInstance()
            factory.isNamespaceAware = false
            factory.isValidating = false
            runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            runCatching { factory.isXIncludeAware = false }
            runCatching { factory.isExpandEntityReferences = false }
            val builder = factory.newDocumentBuilder()
            builder.setErrorHandler(null)
            builder.parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
        } catch (t: Throwable) {
            val detail = t.message?.lineSequence()?.firstOrNull()?.trim().orEmpty().ifBlank { t.javaClass.simpleName }
            return GraphImportResult(null, listOf("Malformed XML: $detail"))
        }
        val root = doc.documentElement ?: return GraphImportResult(null, listOf("Malformed XML: no root element"))
        if (!root.tagName.equals(ROOT_TAG, ignoreCase = true)) {
            return GraphImportResult(null, listOf("Unsupported root element <${root.tagName}>; expected <$ROOT_TAG>"))
        }

        var view: GraphViewport? = null
        var settingsItem: GraphItem? = null
        val items = ArrayList<GraphItem>()
        var index = 0
        val children = root.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType != Node.ELEMENT_NODE) continue
            val el = node as Element
            when (el.tagName.lowercase()) {
                "bounds" -> if (view == null) view = parseView(el, errors)
                "settings" -> {
                    settingsItem = parseSettings(el, errors)
                }
                "cartesian" -> items += parseCartesian(el, index++, errors)
                "polar" -> items += parsePolar(el, index++, errors)
                "parametric" -> items += parseParametric(el, index++, errors)
                "implicit" -> items += parseImplicit(el, index++, errors)
                "point" -> items += parsePoint(el, index++, errors)
                "points" -> items += parsePoints(el, index++, errors)
                "line" -> items += parseLine(el, index++, errors)
                "histogram" -> items += parseHistogram(el, index++, errors)
                "boxplot" -> items += parseBoxplot(el, index++, errors)
                else -> Unit // unknown elements are ignored (tolerant import)
            }
        }
        val effectiveView = (view ?: GraphViewport()).sanitized()
        val effectiveSettings = settingsItem ?: GraphItem(
            id = "settings",
            kind = GraphItemKind.SETTINGS,
            name = "Analysis",
            color = GRAPH_DEFAULT_COLOR,
        )
        val workspace = GraphWorkspace(
            id = null,
            name = root.getAttribute("name")?.trim().orEmpty(),
            isBuiltin = false,
            updatedAt = 0L,
            view = effectiveView,
            items = items + effectiveSettings,
            rawXml = null,
        ).normalized()
        return GraphImportResult(workspace, errors)
    }

    // ------------------------------------------------------------ element parsers

    private fun parseView(el: Element, errors: MutableList<String>): GraphViewport {
        val d = GraphViewport()
        return GraphViewport(
            minX = doubleAttr(el, "minX", d.minX, errors, "bounds"),
            maxX = doubleAttr(el, "maxX", d.maxX, errors, "bounds"),
            minY = doubleAttr(el, "minY", d.minY, errors, "bounds"),
            maxY = doubleAttr(el, "maxY", d.maxY, errors, "bounds"),
            independentZoom = boolAttr(el, "independentZoom", d.independentZoom, errors, "bounds"),
            showGrid = boolAttr(el, "showGrid", d.showGrid, errors, "bounds"),
            showAxes = boolAttr(el, "showAxes", d.showAxes, errors, "bounds"),
            showTicks = boolAttr(el, "showTicks", d.showTicks, errors, "bounds"),
            showLegend = boolAttr(el, "showLegend", d.showLegend, errors, "bounds"),
            showTrace = boolAttr(el, "showTrace", d.showTrace, errors, "bounds"),
            darkTheme = boolAttr(el, "darkTheme", d.darkTheme, errors, "bounds"),
            parameterValue = doubleAttr(el, "parameterValue", d.parameterValue, errors, "bounds"),
            parameterName = attr(el, "parameterName") ?: d.parameterName,
        ).sanitized()
    }

    private fun parseSettings(el: Element, errors: MutableList<String>): GraphItem {
        val d = GraphItem(id = "settings", kind = GraphItemKind.SETTINGS, name = "Analysis", color = GRAPH_DEFAULT_COLOR)
        return d.copy(
            id = attr(el, "id") ?: "settings",
            name = attr(el, "name") ?: "Analysis",
            active = boolAttr(el, "active", true, errors, "settings"),
            color = colorAttr(el, "color", GRAPH_DEFAULT_COLOR, errors, "settings"),
            showIntersections = boolAttr(el, "showIntersect", true, errors, "settings"),
            showRoot = boolAttr(el, "showRoot", true, errors, "settings"),
            showExtrema = boolAttr(el, "showExtrema", true, errors, "settings"),
            showInflection = boolAttr(el, "showInflection", true, errors, "settings"),
        )
    }

    private fun parseCartesian(el: Element, index: Int, errors: MutableList<String>): GraphItem {
        val tag = "cartesian"
        return GraphItem(
            id = attr(el, "id") ?: "item-${index + 1}",
            kind = GraphItemKind.CARTESIAN,
            name = attr(el, "name") ?: "",
            active = boolAttr(el, "active", true, errors, tag),
            color = colorAttr(el, "color", GRAPH_PALETTE[index % GRAPH_PALETTE.size], errors, tag),
            expression = attr(el, "function") ?: attr(el, "expression") ?: "",
            min = optionalDoubleAttr(el, "min", errors, tag),
            max = optionalDoubleAttr(el, "max", errors, tag),
            showDerivative = boolAttr(el, "showDerivative", false, errors, tag),
            derivativeExpression = attr(el, "derivative"),
            showRoot = boolAttr(el, "showRoot", true, errors, tag),
            showExtrema = boolAttr(el, "showExtrema", true, errors, tag),
            showIntersections = boolAttr(el, "showIntersections", boolAttr(el, "showIntersect", true, errors, tag), errors, tag),
            showInflection = boolAttr(el, "showInflection", true, errors, tag),
        )
    }

    private fun parsePolar(el: Element, index: Int, errors: MutableList<String>): GraphItem {
        val tag = "polar"
        return GraphItem(
            id = attr(el, "id") ?: "item-${index + 1}",
            kind = GraphItemKind.POLAR,
            name = attr(el, "name") ?: "",
            active = boolAttr(el, "active", true, errors, tag),
            color = colorAttr(el, "color", GRAPH_PALETTE[index % GRAPH_PALETTE.size], errors, tag),
            expression = attr(el, "function") ?: attr(el, "expression") ?: "",
            startPolar = doubleAttr(el, "startPolar", 0.0, errors, tag),
            endPolar = doubleAttr(el, "endPolar", 2.0 * PI, errors, tag),
        )
    }

    private fun parseParametric(el: Element, index: Int, errors: MutableList<String>): GraphItem {
        val tag = "parametric"
        // Legacy app files sometimes spell startT as starT; tolerate both.
        val startT = attr(el, "startT") ?: attr(el, "starT")
        val startValue = startT?.toDoubleOrNull() ?: 0.0
        if (startT != null && startT.toDoubleOrNull() == null) {
            errors += "$tag: invalid number '$startT' for startT; using 0"
        }
        return GraphItem(
            id = attr(el, "id") ?: "item-${index + 1}",
            kind = GraphItemKind.PARAMETRIC,
            name = attr(el, "name") ?: "",
            active = boolAttr(el, "active", true, errors, tag),
            color = colorAttr(el, "color", GRAPH_PALETTE[index % GRAPH_PALETTE.size], errors, tag),
            expression = attr(el, "functionX") ?: attr(el, "expression") ?: "",
            expression2 = attr(el, "functionY") ?: "",
            variable = attr(el, "variable") ?: "t",
            startT = startValue,
            endT = doubleAttr(el, "endT", 2.0 * PI, errors, tag),
        )
    }

    private fun parseImplicit(el: Element, index: Int, errors: MutableList<String>): GraphItem {
        val tag = "implicit"
        return GraphItem(
            id = attr(el, "id") ?: "item-${index + 1}",
            kind = GraphItemKind.IMPLICIT,
            name = attr(el, "name") ?: "",
            active = boolAttr(el, "active", true, errors, tag),
            color = colorAttr(el, "color", GRAPH_PALETTE[index % GRAPH_PALETTE.size], errors, tag),
            expression = attr(el, "function") ?: attr(el, "expression") ?: "",
        )
    }

    private fun parsePoint(el: Element, index: Int, errors: MutableList<String>): GraphItem {
        val tag = "point"
        return GraphItem(
            id = attr(el, "id") ?: "item-${index + 1}",
            kind = GraphItemKind.POINT,
            name = attr(el, "name") ?: "",
            active = boolAttr(el, "active", true, errors, tag),
            color = colorAttr(el, "color", GRAPH_PALETTE[index % GRAPH_PALETTE.size], errors, tag),
            x = doubleAttr(el, "x", 0.0, errors, tag),
            y = doubleAttr(el, "y", 0.0, errors, tag),
        )
    }

    private fun parsePoints(el: Element, index: Int, errors: MutableList<String>): GraphItem {
        val tag = "points"
        return GraphItem(
            id = attr(el, "id") ?: "item-${index + 1}",
            kind = GraphItemKind.POINTS,
            name = attr(el, "name") ?: "",
            active = boolAttr(el, "active", true, errors, tag),
            color = colorAttr(el, "color", GRAPH_PALETTE[index % GRAPH_PALETTE.size], errors, tag),
            xValues = listAttr(el, "xValues", errors, tag),
            yValues = listAttr(el, "yValues", errors, tag),
            connected = boolAttr(el, "connected", false, errors, tag),
            showPoints = boolAttr(el, "showPoints", true, errors, tag),
            xPrefix = attr(el, "xPrefix") ?: "",
            yPrefix = attr(el, "yPrefix") ?: "",
            plotStart = doubleAttr(el, "plotStart", 0.0, errors, tag),
            plotStep = doubleAttr(el, "plotStep", 1.0, errors, tag),
        )
    }

    private fun parseLine(el: Element, index: Int, errors: MutableList<String>): GraphItem {
        val tag = "line"
        return GraphItem(
            id = attr(el, "id") ?: "item-${index + 1}",
            kind = GraphItemKind.LINE,
            name = attr(el, "name") ?: "",
            active = boolAttr(el, "active", true, errors, tag),
            color = colorAttr(el, "color", GRAPH_PALETTE[index % GRAPH_PALETTE.size], errors, tag),
            slope = doubleAttr(el, "slope", 1.0, errors, tag),
            yIntersect = doubleAttr(el, "yIntersect", 0.0, errors, tag),
        )
    }

    private fun parseHistogram(el: Element, index: Int, errors: MutableList<String>): GraphItem {
        val tag = "histogram"
        return GraphItem(
            id = attr(el, "id") ?: "item-${index + 1}",
            kind = GraphItemKind.HISTOGRAM,
            name = attr(el, "name") ?: "",
            active = boolAttr(el, "active", true, errors, tag),
            color = colorAttr(el, "color", GRAPH_PALETTE[index % GRAPH_PALETTE.size], errors, tag),
            values = listAttr(el, "value", errors, tag).ifEmpty { listAttr(el, "values", errors, tag) },
            freqs = listAttr(el, "freq", errors, tag).ifEmpty { listAttr(el, "freqs", errors, tag) },
            scale = doubleAttr(el, "scale", 1.0, errors, tag),
            topY = optionalDoubleAttr(el, "topY", errors, tag),
            bottomY = optionalDoubleAttr(el, "bottomY", errors, tag),
        )
    }

    private fun parseBoxplot(el: Element, index: Int, errors: MutableList<String>): GraphItem {
        val tag = "boxplot"
        return GraphItem(
            id = attr(el, "id") ?: "item-${index + 1}",
            kind = GraphItemKind.BOXPLOT,
            name = attr(el, "name") ?: "",
            active = boolAttr(el, "active", true, errors, tag),
            color = colorAttr(el, "color", GRAPH_PALETTE[index % GRAPH_PALETTE.size], errors, tag),
            values = listAttr(el, "value", errors, tag).ifEmpty { listAttr(el, "values", errors, tag) },
            freqs = listAttr(el, "freq", errors, tag).ifEmpty { listAttr(el, "freqs", errors, tag) },
            topY = optionalDoubleAttr(el, "topY", errors, tag),
            bottomY = optionalDoubleAttr(el, "bottomY", errors, tag),
        )
    }

    // ------------------------------------------------------------ attribute helpers

    private fun attr(el: Element, name: String): String? =
        if (el.hasAttribute(name)) el.getAttribute(name).trim().takeIf { it.isNotEmpty() } else null

    private fun boolAttr(el: Element, name: String, default: Boolean, errors: MutableList<String>, tag: String): Boolean {
        val raw = attr(el, name) ?: return default
        return when (raw.lowercase()) {
            "true", "1", "yes", "on" -> true
            "false", "0", "no", "off" -> false
            else -> {
                errors += "$tag: invalid boolean '$raw' for $name; using $default"
                default
            }
        }
    }

    private fun doubleAttr(el: Element, name: String, default: Double, errors: MutableList<String>, tag: String): Double {
        val raw = attr(el, name) ?: return default
        return raw.toDoubleOrNull() ?: run {
            errors += "$tag: invalid number '$raw' for $name; using ${GraphTicks.formatNumber(default)}"
            default
        }
    }

    private fun optionalDoubleAttr(el: Element, name: String, errors: MutableList<String>, tag: String): Double? {
        val raw = attr(el, name) ?: return null
        return raw.toDoubleOrNull() ?: run {
            errors += "$tag: invalid number '$raw' for $name; ignored"
            null
        }
    }

    private fun colorAttr(el: Element, name: String, default: Int, errors: MutableList<String>, tag: String): Int {
        val raw = attr(el, name) ?: return default
        val parsed = parseColor(raw)
        if (parsed == null) {
            errors += "$tag: invalid color '$raw' for $name; using default"
            return default
        }
        return parsed
    }

    private fun parseColor(raw: String): Int? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        return try {
            when {
                s.startsWith("0x", ignoreCase = true) -> s.substring(2).toLong(16).toInt()
                s.startsWith("#") -> {
                    val hex = s.substring(1)
                    when (hex.length) {
                        6 -> (0xFF000000L or hex.toLong(16)).toInt()
                        8 -> hex.toLong(16).toInt()
                        else -> null
                    }
                }
                else -> s.toLongOrNull()?.toInt() ?: s.toLong(16).toInt()
            }
        } catch (t: Throwable) {
            null
        }
    }

    private fun listAttr(el: Element, name: String, errors: MutableList<String>, tag: String): List<Double> {
        val raw = attr(el, name) ?: return emptyList()
        val out = ArrayList<Double>()
        for (part in raw.split(';')) {
            val p = part.trim()
            if (p.isEmpty()) continue
            val d = p.toDoubleOrNull()
            if (d == null || !d.isFinite()) {
                errors += "$tag: invalid number '$p' in $name; skipped"
            } else {
                out += d
            }
        }
        return out
    }
}
