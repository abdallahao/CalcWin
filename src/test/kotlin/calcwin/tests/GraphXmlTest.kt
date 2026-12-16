package calcwin.tests

import calcwin.graph.GraphAnalysisSettings
import calcwin.graph.GraphDefaults
import calcwin.graph.GraphItem
import calcwin.graph.GraphItemKind
import calcwin.graph.GraphViewport
import calcwin.graph.GraphWorkspace
import calcwin.graph.GraphXml
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Workspace XML: `<document>` structure, app tag/attribute names, round-trips, tolerant import, legacy `starT`. */
class GraphXmlTest {
    private fun richWorkspace(): GraphWorkspace = GraphWorkspace(
        name = "All & Everything <\"quoted\">",
        view = GraphViewport(
            minX = -7.0, maxX = 7.0, minY = -4.0, maxY = 4.0,
            independentZoom = false, showGrid = false, showAxes = true, showTicks = false,
            showLegend = false, showTrace = false, darkTheme = false,
            parameterValue = 2.5, parameterName = "a",
        ),
        items = listOf(
            GraphItem(
                id = "c1", kind = GraphItemKind.CARTESIAN, name = "Cubic & Co", expression = "a*x^3 - 2*x",
                color = 0xFF4FC3F7.toInt(), min = -2.5, max = 3.5, showDerivative = true,
                derivativeExpression = "3*a*x^2 - 2", showRoot = false, showExtrema = true,
                showIntersections = false, showInflection = true,
            ),
            GraphItem(id = "p1", kind = GraphItemKind.POLAR, name = "Rose", expression = "2*cos(3t)", active = false, startPolar = 0.25, endPolar = 5.5, color = 0xFF81C784.toInt()),
            GraphItem(id = "pa1", kind = GraphItemKind.PARAMETRIC, name = "Loop", expression = "cos(u)", expression2 = "sin(u)", variable = "u", startT = -1.0, endT = 4.0, color = 0xFFF06292.toInt()),
            GraphItem(id = "i1", kind = GraphItemKind.IMPLICIT, name = "Circle", expression = "x^2+y^2-4", color = 0xFF4FC3F7.toInt()),
            GraphItem(id = "pt1", kind = GraphItemKind.POINT, name = "P & Q", x = -1.25, y = 2.5, color = 0xFFBA68C8.toInt()),
            GraphItem(
                id = "ps1", kind = GraphItemKind.POINTS, name = "Scatter", xValues = listOf(0.5, 1.5, 2.5),
                yValues = listOf(-1.0, 2.0, 3.5), connected = true, showPoints = false,
                xPrefix = "x & y", yPrefix = "<y>", plotStart = 0.5, plotStep = 0.25, color = 0xFF4DB6AC.toInt(),
            ),
            GraphItem(id = "ln1", kind = GraphItemKind.LINE, name = "Line", slope = -0.75, yIntersect = 1.25, color = 0xFFE57373.toInt()),
            GraphItem(id = "h1", kind = GraphItemKind.HISTOGRAM, name = "Hist", values = listOf(1.0, 2.0, 2.0, 3.5), freqs = listOf(2.0, 1.0, 1.0, 1.0), scale = 2.0, topY = 3.0, bottomY = -1.0, color = 0xFFDCE775.toInt()),
            GraphItem(id = "b1", kind = GraphItemKind.BOXPLOT, name = "Box", values = listOf(1.0, 2.0, 3.0, 10.0), freqs = listOf(1.0, 2.0, 1.0, 1.0), topY = 2.0, bottomY = -2.0, color = 0xFF7986CB.toInt()),
            GraphItem(
                id = "settings", kind = GraphItemKind.SETTINGS, name = "Analysis", color = 0xFF4FC3F7.toInt(),
                showIntersections = false, showRoot = true, showExtrema = false, showInflection = true,
            ),
        ),
    ).normalized()

    // ------------------------------------------------------------ export structure

    @Test
    fun `export writes a document root with bounds items and settings`() {
        val xml = GraphXml.export(GraphDefaults.graph1())
        assertTrue(xml.startsWith("<?xml"), "XML declaration: ${xml.take(40)}")
        assertTrue(xml.contains("<document name=\"Graph1\">"), "root: ${xml.lineSequence().first { it.contains("document") }}")
        assertTrue(xml.contains("<bounds "), "bounds element")
        assertTrue(xml.contains("minX=\"-10\"") && xml.contains("maxX=\"10\"") && xml.contains("minY=\"-6\"") && xml.contains("maxY=\"6\""), "bounds values")
        // app attribute names
        assertTrue(xml.contains("<cartesian "), "cartesian element")
        assertTrue(xml.contains("function=\"x^2\""), "cartesian function attr")
        assertTrue(xml.contains("function=\"2*sin(x)\""), "second cartesian function attr")
        assertTrue(xml.contains("showDerivative=\"true\""), "derivative flag")
        assertTrue(xml.contains("color=\"${0xFF4FC3F7.toInt()}\""), "ARGB color as decimal: ${0xFF4FC3F7.toInt()}")
        assertTrue(xml.contains("showRoot=\"false\""), "per-item analysis flag")
        assertTrue(xml.contains("<settings "), "settings element")
        assertTrue(
            xml.contains("showIntersect=\"true\"") && xml.contains("showRoot=\"true\"") &&
                xml.contains("showExtrema=\"true\"") && xml.contains("showInflection=\"true\""),
            "settings flags",
        )
        assertEquals(2, Regex("<cartesian ").findAll(xml).count(), "two cartesian elements")
        assertEquals(1, Regex("<settings ").findAll(xml).count())
        // order: bounds < first cartesian < settings
        assertTrue(xml.indexOf("<bounds ") < xml.indexOf("<cartesian "))
        assertTrue(xml.indexOf("<cartesian ") < xml.indexOf("<settings "))
        // no derivativeExpression stored on Graph1's x^2: no empty derivative attr
        assertFalse(xml.contains("derivative=\"\""))
    }

    @Test
    fun `export uses app attribute names for every item kind`() {
        val xml = GraphXml.export(richWorkspace())
        for (needle in listOf(
            "<cartesian ", "function=\"a*x^3 - 2*x\"", "min=\"-2.5\"", "max=\"3.5\"", "derivative=\"3*a*x^2 - 2\"",
            "<polar ", "startPolar=\"0.25\"", "endPolar=\"5.5\"", "active=\"false\"",
            "<parametric ", "functionX=\"cos(u)\"", "functionY=\"sin(u)\"", "variable=\"u\"", "startT=\"-1\"", "endT=\"4\"",
            "<implicit ", "function=\"x^2+y^2-4\"",
            "<point ", "x=\"-1.25\"", "y=\"2.5\"",
            "<points ", "xValues=\"0.5;1.5;2.5\"", "yValues=\"-1;2;3.5\"", "connected=\"true\"", "showPoints=\"false\"",
            "xPrefix=\"x &amp; y\"", "yPrefix=\"&lt;y&gt;\"", "plotStart=\"0.5\"", "plotStep=\"0.25\"",
            "<line ", "slope=\"-0.75\"", "yIntersect=\"1.25\"",
            "<histogram ", "value=\"1;2;2;3.5\"", "freq=\"2;1;1;1\"", "scale=\"2\"",
            "<boxplot ", "topY=\"2\"", "bottomY=\"-2\"",
            "<settings ", "showIntersect=\"false\"", "showExtrema=\"false\"", "showInflection=\"true\"",
            "independentZoom=\"false\"", "showGrid=\"false\"", "showTicks=\"false\"", "showLegend=\"false\"",
            "showTrace=\"false\"", "darkTheme=\"false\"", "parameterValue=\"2.5\"", "parameterName=\"a\"",
        )) {
            assertTrue(xml.contains(needle), "missing '$needle' in exported XML:\n$xml")
        }
        // special characters are XML-escaped, not emitted raw
        assertTrue(xml.contains("All &amp; Everything &lt;"), "document name escaping")
        assertTrue(xml.contains("Cubic &amp; Co"), "item name escaping")
        assertFalse(xml.contains("P & Q"), "raw ampersand must be escaped")
        // one of each element, in order
        val order = listOf("bounds", "cartesian", "polar", "parametric", "implicit", "point", "points", "line", "histogram", "boxplot", "settings")
            .map { tag -> xml.indexOf("<$tag ") }
        assertTrue(order.all { it >= 0 }, "all elements present: $order")
        assertEquals(order.sorted(), order, "elements in order: $order")
    }

    // ------------------------------------------------------------ round-trips

    @Test
    fun `import of exported XML round-trips view settings and items exactly`() {
        val original = GraphDefaults.graph1().copy(name = "My Graph")
        val xml = GraphXml.export(original)
        val result = GraphXml.import(xml)
        assertTrue(result.ok, "errors: ${result.errors}")
        assertTrue(result.errors.isEmpty(), "errors: ${result.errors}")
        val back = result.workspace ?: error("no workspace")
        assertEquals("My Graph", back.name)
        assertEquals(original.view.sanitized(), back.view)
        assertEquals(original.normalized().items, back.items)
        assertEquals(original.analysis, back.analysis)
        assertNull(back.id, "imported workspaces are unsaved")
        // double round-trip is stable
        val twice = GraphXml.import(GraphXml.export(back))
        assertTrue(twice.ok)
        assertEquals(back.items, twice.workspace?.items)
        assertEquals(back.view, twice.workspace?.view)
        assertEquals(GraphXml.export(back), GraphXml.export(twice.workspace!!))
    }

    @Test
    fun `all item kinds and custom fields survive a round-trip`() {
        val original = richWorkspace()
        val xml = GraphXml.export(original)
        val back = GraphXml.import(xml).workspace ?: error("import failed")
        assertEquals(original.name, back.name)
        assertEquals(original.view, back.view)
        assertEquals(original.items, back.items, "items mismatch:\norig=${original.items}\nback=${back.items}")
        assertEquals(original.items.map { it.id }, back.items.map { it.id }, "order preserved")
        assertEquals(original.analysis, back.analysis)
        // spot-check a few fields that are easy to lose
        val cubic = back.item("c1")!!
        assertEquals(-2.5, cubic.min)
        assertEquals(3.5, cubic.max)
        assertEquals("3*a*x^2 - 2", cubic.derivativeExpression)
        assertFalse(cubic.showRoot)
        assertTrue(cubic.showDerivative)
        assertTrue(cubic.showInflection)
        val polar = back.item("p1")!!
        assertFalse(polar.active)
        assertEquals(0.25, polar.startPolar)
        assertEquals(5.5, polar.endPolar)
        val parametric = back.item("pa1")!!
        assertEquals("u", parametric.variable)
        assertEquals(-1.0, parametric.startT)
        assertEquals(4.0, parametric.endT)
        val points = back.item("ps1")!!
        assertEquals("x & y", points.xPrefix)
        assertEquals("<y>", points.yPrefix)
        assertTrue(points.connected)
        assertFalse(points.showPoints)
        val histogram = back.item("h1")!!
        assertEquals(2.0, histogram.scale)
        assertEquals(3.0, histogram.topY)
        assertEquals(-1.0, histogram.bottomY)
        val box = back.item("b1")!!
        assertEquals(2.0, box.topY)
        assertEquals(-2.0, box.bottomY)
        val settings = back.settingsItem()!!
        assertFalse(settings.showIntersections)
        assertFalse(settings.showExtrema)
        assertTrue(settings.showRoot)
        assertTrue(settings.showInflection)
    }

    @Test
    fun `workspace without settings gains a default settings item on export`() {
        val ws = GraphWorkspace(name = "Simple", items = listOf(GraphItem(id = "c", kind = GraphItemKind.CARTESIAN, expression = "x^2")))
        val xml = GraphXml.export(ws)
        assertTrue(xml.contains("<settings "), "settings appended")
        val back = GraphXml.import(xml).workspace ?: error("import failed")
        assertEquals(listOf("c", "settings"), back.items.map { it.id })
        assertEquals(GraphAnalysisSettings(), back.analysis)
        assertEquals(true, back.items.last().showRoot && back.items.last().showExtrema && back.items.last().showIntersections)
    }

    // ------------------------------------------------------------ tolerant import

    @Test
    fun `legacy starT attribute is accepted and missing attributes get defaults`() {
        val xml = """
            <document>
              <bounds minX="-5" maxX="5" minY="-3" maxY="3"/>
              <parametric functionX="cos(t)" functionY="sin(t)" starT="-2" endT="3" color="-1"/>
              <cartesian function="x^2" min="-2" max="2" color="16711680"/>
            </document>
        """.trimIndent()
        val result = GraphXml.import(xml)
        assertTrue(result.ok, "errors: ${result.errors}")
        assertTrue(result.errors.isEmpty(), "legacy starT should not produce errors: ${result.errors}")
        val ws = result.workspace ?: error("no workspace")
        assertEquals(GraphViewport(minX = -5.0, maxX = 5.0, minY = -3.0, maxY = 3.0), ws.view)
        assertTrue(ws.view.independentZoom && ws.view.showGrid && ws.view.showAxes && ws.view.showTicks && ws.view.showLegend && ws.view.darkTheme)
        assertEquals("a", ws.view.parameterName)
        assertEquals(1.0, ws.view.parameterValue)
        assertEquals(3, ws.items.size, "two legacy items + a default settings item: ${ws.items.map { it.id }}")
        val param = ws.items[0]
        assertEquals(GraphItemKind.PARAMETRIC, param.kind)
        assertEquals("cos(t)", param.expression)
        assertEquals("sin(t)", param.expression2)
        assertEquals(-2.0, param.startT, "legacy starT")
        assertEquals(3.0, param.endT)
        assertEquals("t", param.variable)
        assertEquals("item-1", param.id)
        assertEquals(-1, param.color)
        assertTrue(param.active)
        val cart = ws.items[1]
        assertEquals(GraphItemKind.CARTESIAN, cart.kind)
        assertEquals("x^2", cart.expression)
        assertEquals(-2.0, cart.min)
        assertEquals(2.0, cart.max)
        assertEquals(16711680, cart.color)
        assertEquals("item-2", cart.id)
        assertFalse(cart.showDerivative)
        assertEquals("settings", ws.items[2].id)
        assertTrue(ws.items[2].showRoot && ws.items[2].showExtrema && ws.items[2].showIntersections && ws.items[2].showInflection)
        assertEquals(0xFF4FC3F7.toInt(), ws.items[2].color, "default settings colour")
        // export uses startT (not starT) going forward
        val reExport = GraphXml.export(ws)
        assertTrue(reExport.contains("startT=\"-2\""), "re-export uses startT")
        assertFalse(reExport.contains("starT="))
    }

    @Test
    fun `hand-written app-style XML with every tag parses into items`() {
        val xml = """
            <document>
              <bounds minX="-8" maxX="8" minY="-5" maxY="5"/>
              <cartesian function="x^2" color="-16711681" min="-3" max="3" name="Para" active="true"/>
              <polar function="2*cos(3t)" startPolar="0.5" endPolar="6.0" color="255"/>
              <parametric functionX="cos(t)" functionY="sin(t)" startT="0" endT="6.28" variable="t" color="65280"/>
              <implicit function="x^2+y^2-4" color="16776960"/>
              <point x="1.5" y="-2.5" color="16711935"/>
              <points xValues="1;2;3" yValues="4;5;6" connected="true" showPoints="false" xPrefix="X" yPrefix="Y" plotStart="0.5" plotStep="0.25" color="255"/>
              <line slope="0.5" yIntersect="1.5" color="65535"/>
              <histogram value="1;2;2;3" freq="2;1;1;1" scale="2" color="16744448"/>
              <boxplot value="1;2;3;10" freq="1;2;1;1" topY="2" bottomY="-2" color="8388736"/>
              <settings showIntersect="false" showRoot="true" showExtrema="false" showInflection="true"/>
            </document>
        """.trimIndent()
        val result = GraphXml.import(xml)
        assertTrue(result.ok, "errors: ${result.errors}")
        assertTrue(result.errors.isEmpty(), "errors: ${result.errors}")
        val ws = result.workspace ?: error("no workspace")
        assertTrue(ws.name.isEmpty(), "no document name")
        assertEquals(10, ws.items.size, "9 drawable + settings: ${ws.items.map { it.kind }}")
        val items = ws.drawableItems()
        assertEquals(
            listOf(
                GraphItemKind.CARTESIAN, GraphItemKind.POLAR, GraphItemKind.PARAMETRIC, GraphItemKind.IMPLICIT,
                GraphItemKind.POINT, GraphItemKind.POINTS, GraphItemKind.LINE, GraphItemKind.HISTOGRAM, GraphItemKind.BOXPLOT,
            ),
            items.map { it.kind },
        )
        assertEquals("x^2", items[0].expression)
        assertEquals("Para", items[0].name)
        assertEquals(-3.0, items[0].min)
        assertEquals(3.0, items[0].max)
        assertEquals(-16711681, items[0].color)
        assertEquals(0.5, items[1].startPolar)
        assertEquals(6.0, items[1].endPolar)
        assertEquals("cos(t)", items[2].expression)
        assertEquals("sin(t)", items[2].expression2)
        assertEquals(6.28, items[2].endT)
        assertEquals("x^2+y^2-4", items[3].expression)
        assertEquals(16776960, items[3].color)
        assertEquals(1.5, items[4].x)
        assertEquals(-2.5, items[4].y)
        val pts = items[5]
        assertEquals(listOf(1.0, 2.0, 3.0), pts.xValues)
        assertEquals(listOf(4.0, 5.0, 6.0), pts.yValues)
        assertTrue(pts.connected)
        assertFalse(pts.showPoints)
        assertEquals("X", pts.xPrefix)
        assertEquals("Y", pts.yPrefix)
        assertEquals(0.5, pts.plotStart)
        assertEquals(0.25, pts.plotStep)
        assertEquals(0.5, items[6].slope)
        assertEquals(1.5, items[6].yIntersect)
        val hist = items[7]
        assertEquals(listOf(1.0, 2.0, 2.0, 3.0), hist.values)
        assertEquals(listOf(2.0, 1.0, 1.0, 1.0), hist.freqs)
        assertEquals(2.0, hist.scale)
        val box = items[8]
        assertEquals(listOf(1.0, 2.0, 3.0, 10.0), box.values)
        assertEquals(listOf(1.0, 2.0, 1.0, 1.0), box.freqs)
        assertEquals(2.0, box.topY)
        assertEquals(-2.0, box.bottomY)
        assertEquals(GraphAnalysisSettings(showIntersect = false, showRoot = true, showExtrema = false, showInflection = true), ws.analysis)
        assertEquals("settings", ws.items.last().id)
        assertTrue(ws.items.all { it.id.isNotBlank() }, "generated ids: ${ws.items.map { it.id }}")
    }

    @Test
    fun `unknown elements and attributes are ignored without errors`() {
        val xml = """
            <document version="9" generator="test">
              <bounds minX="-5" maxX="5" minY="-3" maxY="3" mystery="yes"/>
              <annotation foo="bar">hello</annotation>
              <cartesian function="x^2" bogus="1" color="-1"/>
              <whatever><nested><deep/></nested></whatever>
              <point x="1" y="2" extra="ignored"/>
              <settings showRoot="false"/>
            </document>
        """.trimIndent()
        val result = GraphXml.import(xml)
        assertTrue(result.ok, "errors: ${result.errors}")
        assertTrue(result.errors.isEmpty(), "unknown elements/attrs are ignored silently: ${result.errors}")
        val ws = result.workspace ?: error("no workspace")
        assertEquals(3, ws.items.size, "cartesian + point + settings only: ${ws.items.map { it.kind }}")
        assertEquals("x^2", ws.items[0].expression)
        assertEquals(-1, ws.items[0].color)
        assertEquals(1.0, ws.items[1].x)
        assertEquals(2.0, ws.items[1].y)
        assertEquals(GraphAnalysisSettings(showIntersect = true, showRoot = false, showExtrema = true, showInflection = true), ws.analysis)
        assertEquals(-5.0, ws.view.minX)
    }

    @Test
    fun `malformed xml and non-document roots are fatal errors`() {
        val cases = listOf(
            "<document><cartesian" to "Malformed XML",
            "" to "Empty",
            "not xml at all" to "Malformed XML",
            "<root><bounds minX=\"-1\" maxX=\"1\"/></root>" to "document",
            "<workspace/>" to "document",
            "<?xml version=\"1.0\"?><document><bounds></document>" to "Malformed XML",
        )
        for ((xml, expected) in cases) {
            val result = GraphXml.import(xml)
            assertNull(result.workspace, "should reject: $xml")
            assertFalse(result.ok)
            assertTrue(result.errors.isNotEmpty(), "errors expected for: $xml")
            assertTrue(result.errors.first().contains(expected, ignoreCase = true), "error '${result.errors.first()}' should mention '$expected'")
        }
        // valid XML with an XML declaration + whitespace still parses
        val ok = GraphXml.import("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<document>\n  <bounds minX=\"-1\" maxX=\"1\" minY=\"-1\" maxY=\"1\"/>\n</document>\n")
        assertTrue(ok.ok)
        assertEquals(1, ok.workspace?.items?.size, "default settings appended")
    }

    @Test
    fun `malformed values are reported as non-fatal errors and replaced by defaults`() {
        val xml = """
            <document>
              <bounds minX="abc" maxX="10" minY="-6" maxY="6" independentZoom="maybe" showGrid="1"/>
              <cartesian function="x^2" color="notacolor" active="maybe" min="oops" max="2" showDerivative="perhaps"/>
              <point x="1" y="2" color="#FF00FF"/>
              <points xValues="1;oops;3" yValues="4;5"/>
            </document>
        """.trimIndent()
        val result = GraphXml.import(xml)
        assertTrue(result.ok, "tolerant import still returns a workspace")
        val ws = result.workspace ?: error("no workspace")
        assertTrue(result.errors.size >= 6, "expected several non-fatal errors, got: ${result.errors}")
        assertTrue(result.errors.any { it.contains("minX") }, "errors: ${result.errors}")
        assertTrue(result.errors.any { it.contains("independentZoom") }, "errors: ${result.errors}")
        assertTrue(result.errors.any { it.contains("notacolor") }, "errors: ${result.errors}")
        assertTrue(result.errors.any { it.contains("active") }, "errors: ${result.errors}")
        assertTrue(result.errors.any { it.contains("oops") }, "errors: ${result.errors}")
        // defaults applied
        assertEquals(-10.0, ws.view.minX)
        assertEquals(10.0, ws.view.maxX)
        assertTrue(ws.view.independentZoom, "invalid bool -> default true")
        assertTrue(ws.view.showGrid, "'1' parses as true")
        val cart = ws.items.first { it.kind == GraphItemKind.CARTESIAN }
        assertEquals(0xFF4FC3F7.toInt(), cart.color, "invalid color -> default")
        assertTrue(cart.active, "invalid active -> default true")
        assertNull(cart.min, "invalid min -> null")
        assertEquals(2.0, cart.max)
        assertFalse(cart.showDerivative)
        val point = ws.items.first { it.kind == GraphItemKind.POINT }
        assertEquals(0xFFFF00FF.toInt(), point.color, "hex colour accepted")
        val pts = ws.items.first { it.kind == GraphItemKind.POINTS }
        assertEquals(listOf(1.0, 3.0), pts.xValues, "invalid list entry skipped")
        assertEquals(listOf(4.0, 5.0), pts.yValues)
    }

    @Test
    fun `colour formats and boolean spellings are tolerated`() {
        val xml = """
            <document>
              <cartesian function="x" color="0xFF00FF00"/>
              <cartesian function="x+1" color="#112233"/>
              <cartesian function="x+2" color="#FF112233"/>
              <cartesian function="x+3" color="-16777216"/>
              <cartesian function="x+4" color="16777215" active="yes" showDerivative="1"/>
              <cartesian function="x+5" color="0" active="no"/>
              <settings showRoot="0" showExtrema="yes" showIntersect="NO" showInflection="on"/>
            </document>
        """.trimIndent()
        val result = GraphXml.import(xml)
        assertTrue(result.ok, "errors: ${result.errors}")
        assertTrue(result.errors.isEmpty(), "errors: ${result.errors}")
        val items = result.workspace!!.drawableItems()
        assertEquals(0xFF00FF00.toInt(), items[0].color)
        assertEquals(0xFF112233.toInt(), items[1].color, "#RRGGBB gains full alpha")
        assertEquals(0xFF112233.toInt(), items[2].color)
        assertEquals(-16777216, items[3].color)
        assertEquals(16777215, items[4].color)
        assertTrue(items[4].active)
        assertTrue(items[4].showDerivative)
        assertFalse(items[5].active)
        assertEquals(0, items[5].color)
        val s = result.workspace!!.analysis
        assertFalse(s.showRoot)
        assertTrue(s.showExtrema)
        assertFalse(s.showIntersect)
        assertTrue(s.showInflection)
    }
}
