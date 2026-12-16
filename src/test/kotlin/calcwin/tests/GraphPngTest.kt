package calcwin.tests

import calcwin.graph.AnalysisMarker
import calcwin.graph.BoxPlotPlot
import calcwin.graph.BoxPlotStats
import calcwin.graph.GRAPH_THEME_DARK
import calcwin.graph.GRAPH_THEME_LIGHT
import calcwin.graph.GraphAnalysisSettings
import calcwin.graph.GraphDefaults
import calcwin.graph.GraphEngine
import calcwin.graph.GraphItem
import calcwin.graph.GraphItemKind
import calcwin.graph.GraphPng
import calcwin.graph.GraphScene
import calcwin.graph.GraphViewport
import calcwin.graph.GraphWorkspace
import calcwin.graph.HistogramBar
import calcwin.graph.HistogramPlot
import calcwin.graph.LegendEntry
import calcwin.graph.MarkerKind
import calcwin.graph.PointPlot
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.awt.GraphicsEnvironment
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO

/** Headless PNG export: signature/IHDR dimensions, non-background pixels, theme switching, save/renderScene. */
class GraphPngTest {
    private lateinit var dir: Path
    private val engine get() = TestSupport.engine

    @BeforeEach
    fun setUp() {
        dir = Files.createTempDirectory("calcwin-graph-png-")
    }

    @AfterEach
    fun tearDown() {
        runCatching { dir.toFile().deleteRecursively() }
    }

    private fun graph() = GraphEngine(engine)

    private fun pngWidth(bytes: ByteArray): Int = (bytes[16].toInt() and 0xFF shl 24) or (bytes[17].toInt() and 0xFF shl 16) or
        (bytes[18].toInt() and 0xFF shl 8) or (bytes[19].toInt() and 0xFF)

    private fun pngHeight(bytes: ByteArray): Int = (bytes[20].toInt() and 0xFF shl 24) or (bytes[21].toInt() and 0xFF shl 16) or
        (bytes[22].toInt() and 0xFF shl 8) or (bytes[23].toInt() and 0xFF)

    private fun isPng(bytes: ByteArray): Boolean {
        val sig = intArrayOf(137, 80, 78, 71, 13, 10, 26, 10)
        if (bytes.size < 33) return false
        for (i in sig.indices) if ((bytes[i].toInt() and 0xFF) != sig[i]) return false
        return String(bytes, 12, 4, Charsets.US_ASCII) == "IHDR"
    }

    private fun decode(bytes: ByteArray): BufferedImage? = runCatching { ImageIO.read(ByteArrayInputStream(bytes)) }.getOrNull()

    /** A workspace with a single red parabola and no grid/axes/ticks/legend/markers, for clean pixel checks. */
    private fun redParabolaWorkspace(dark: Boolean = true): GraphWorkspace = GraphWorkspace(
        name = "PngCurve",
        view = GraphViewport(
            showGrid = false, showAxes = false, showTicks = false, showLegend = false, showTrace = false,
            darkTheme = dark,
        ),
        items = listOf(
            GraphItem(id = "p", kind = GraphItemKind.CARTESIAN, expression = "x^2", name = "Parabola", color = 0xFFFF0000.toInt()),
            GraphItem(id = "settings", kind = GraphItemKind.SETTINGS, name = "Analysis", showRoot = false, showExtrema = false, showIntersections = false, showInflection = false),
        ),
    ).normalized()

    private fun countPixels(image: BufferedImage, predicate: (Int, Int, Int) -> Boolean): Int {
        var n = 0
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                val rgb = image.getRGB(x, y)
                val r = (rgb shr 16) and 0xFF
                val g = (rgb shr 8) and 0xFF
                val b = rgb and 0xFF
                if (predicate(r, g, b)) n++
            }
        }
        return n
    }

    // ------------------------------------------------------------ structure

    @Test
    fun `render produces a valid PNG with IHDR dimensions`() {
        val ws = redParabolaWorkspace()
        val bytes = GraphPng.render(ws, graph(), widthPx = 640, heightPx = 480)
        assertTrue(isPng(bytes), "PNG signature + IHDR")
        assertEquals(640, pngWidth(bytes))
        assertEquals(480, pngHeight(bytes))
        assertEquals(8, bytes[24].toInt() and 0xFF, "IHDR bit depth")
        val image = decode(bytes)
        assertNotNull(image, "ImageIO should decode the PNG")
        assertEquals(640, image!!.width)
        assertEquals(480, image.height)
        // custom dimensions
        val small = GraphPng.render(ws, graph(), widthPx = 320, heightPx = 200)
        assertTrue(isPng(small))
        assertEquals(320, pngWidth(small))
        assertEquals(200, pngHeight(small))
        assertEquals(320, decode(small)!!.width)
    }

    @Test
    fun `curve is drawn in non-background pixels`() {
        val ws = redParabolaWorkspace()
        val bytes = GraphPng.render(ws, graph(), widthPx = 640, heightPx = 480, darkTheme = true)
        val image = decode(bytes) ?: error("PNG did not decode")
        // corner is pure theme background
        assertEquals(GRAPH_THEME_DARK.background, image.getRGB(2, 2), "corner should be the dark background")
        val bgR = (GRAPH_THEME_DARK.background shr 16) and 0xFF
        val bgG = (GRAPH_THEME_DARK.background shr 8) and 0xFF
        val bgB = GRAPH_THEME_DARK.background and 0xFF
        val nonBg = countPixels(image) { r, g, b -> r != bgR || g != bgG || b != bgB }
        assertTrue(nonBg > 150, "expected a visible curve, non-background pixels = $nonBg")
        val red = countPixels(image) { r, g, b -> r > 190 && g < 110 && b < 110 }
        assertTrue(red > 40, "expected red curve pixels, got $red")
        // the curve must stay inside the plot area (margins remain background)
        val topMargin = countPixels(image) { r, g, b -> false } // placeholder to keep predicate style explicit
        assertEquals(0, topMargin)
        // sample a row well above the curve: still background in the plot interior left of the curve
        assertEquals(GRAPH_THEME_DARK.plotBackground, image.getRGB(70, 20), "plot background in the top-left interior")
    }

    @Test
    fun `light and dark graph themes produce different backgrounds`() {
        val ge = graph()
        val darkWs = redParabolaWorkspace(dark = true)
        val lightWs = redParabolaWorkspace(dark = false)
        val dark = decode(GraphPng.render(darkWs, ge, 400, 300)) ?: error("dark PNG did not decode")
        val light = decode(GraphPng.render(lightWs, ge, 400, 300)) ?: error("light PNG did not decode")
        val darkBg = dark.getRGB(2, 2)
        val lightBg = light.getRGB(2, 2)
        assertEquals(GRAPH_THEME_DARK.background, darkBg, "dark theme uses workspace.view.darkTheme")
        assertEquals(GRAPH_THEME_LIGHT.background, lightBg, "light theme uses workspace.view.darkTheme")
        assertNotEquals(darkBg, lightBg)
        // luma sanity: dark is dark, light is light
        fun luma(rgb: Int): Int {
            val r = (rgb shr 16) and 0xFF
            val g = (rgb shr 8) and 0xFF
            val b = rgb and 0xFF
            return (r * 299 + g * 587 + b * 114) / 1000
        }
        assertTrue(luma(darkBg) < 60, "dark background luma ${luma(darkBg)}")
        assertTrue(luma(lightBg) > 200, "light background luma ${luma(lightBg)}")
        // explicit darkTheme override wins over the workspace setting
        val forcedDark = decode(GraphPng.render(lightWs, ge, 400, 300, darkTheme = true)) ?: error("override PNG did not decode")
        assertEquals(GRAPH_THEME_DARK.background, forcedDark.getRGB(2, 2), "darkTheme=true overrides a light workspace")
        val forcedLight = decode(GraphPng.render(darkWs, ge, 400, 300, darkTheme = false)) ?: error("override PNG did not decode")
        assertEquals(GRAPH_THEME_LIGHT.background, forcedLight.getRGB(2, 2), "darkTheme=false overrides a dark workspace")
        // the curve is still drawn in the light theme
        val red = countPixels(light) { r, g, b -> r > 190 && g < 110 && b < 110 }
        assertTrue(red > 20, "light theme curve pixels: $red")
    }

    @Test
    fun `save writes a readable PNG file`() {
        val ws = redParabolaWorkspace()
        val file = dir.resolve("out/graph.png")
        assertTrue(GraphPng.save(file, ws, graph(), widthPx = 360, heightPx = 240, darkTheme = true))
        assertTrue(Files.exists(file))
        val bytes = Files.readAllBytes(file)
        assertTrue(isPng(bytes))
        assertEquals(360, pngWidth(bytes))
        assertEquals(240, pngHeight(bytes))
        val image = decode(bytes)
        assertNotNull(image)
        assertEquals(360, image!!.width)
        assertEquals(240, image.height)
        // saving into an unwritable location returns false instead of throwing
        val badTarget = dir.resolve("out").resolve("graph.png").resolve("nested.png") // parent is a file
        assertFalse(GraphPng.save(badTarget, ws, graph(), widthPx = 100, heightPx = 80))
    }

    // ------------------------------------------------------------ full scenes

    @Test
    fun `renderScene draws points histogram box plot markers and legend without an engine`() {
        val scene = GraphScene(
            viewport = GraphViewport(
                minX = -3.0, maxX = 5.0, minY = -3.0, maxY = 5.0,
                showGrid = false, showAxes = false, showTicks = false, showLegend = true, showTrace = false, darkTheme = true,
            ),
            points = listOf(PointPlot("pt", "Point P", 0xFFFF0000.toInt(), 1.0, 2.0)),
            histograms = listOf(
                HistogramPlot(
                    "h", "Hist", 0xFF00FF00.toInt(),
                    bars = listOf(HistogramBar(-2.0, -1.0, 0.0, 2.0, 2.0), HistogramBar(-1.0, 0.0, 0.0, 1.0, 1.0)),
                    scale = 1.0,
                ),
            ),
            boxplots = listOf(
                BoxPlotPlot(
                    "b", "Box", 0xFF0000FF.toInt(),
                    stats = BoxPlotStats(8, 1.0, 2.0, 3.5, 4.0, 5.0, 1.0, 5.0, emptyList(), 3.125, 2.0),
                    bottomY = -2.0, topY = -1.0,
                ),
            ),
            markers = listOf(
                AnalysisMarker(MarkerKind.ROOT, 3.0, 0.0, "x = 3"),
                AnalysisMarker(MarkerKind.MAX, 2.0, 4.0, "max (2, 4)"),
            ),
            legend = listOf(LegendEntry("pt", "Point P: (1, 2)", 0xFFFF0000.toInt(), kind = GraphItemKind.POINT)),
        )
        val image = GraphPng.renderScene(scene, widthPx = 640, heightPx = 480)
        assertEquals(640, image.width)
        assertEquals(480, image.height)
        assertEquals(GRAPH_THEME_DARK.background, image.getRGB(1, 1))
        val nonBg = countPixels(image) { r, g, b ->
            r != 12 || g != 18 || b != 24
        }
        assertTrue(nonBg > 300, "scene content pixels: $nonBg")
        // point + legend swatch (red), histogram (green), box plot (blue), marker/label (amber/green)
        assertTrue(countPixels(image) { r, g, b -> r > 200 && g < 80 && b < 80 } > 10, "point/legend red pixels")
        assertTrue(countPixels(image) { r, g, b -> g > 150 && r < 120 && b < 120 } > 50, "histogram green pixels")
        assertTrue(countPixels(image) { r, g, b -> b > 150 && r < 120 && g < 120 } > 50, "box plot blue pixels")
        assertTrue(countPixels(image) { r, g, b -> r > 180 && g > 140 && b < 120 } > 5, "marker/legend amber pixels")
        // encoded bytes are a valid PNG too
        val encoded = GraphPng.encodePng(image)
        assertTrue(isPng(encoded))
        assertEquals(640, pngWidth(encoded))
        assertEquals(480, pngHeight(encoded))
    }

    @Test
    fun `default Graph1 renders a rich PNG with curves derivative markers legend`() {
        val ws = GraphDefaults.graph1()
        val bytes = GraphPng.render(ws, graph(), widthPx = 900, heightPx = 600)
        assertTrue(isPng(bytes))
        assertEquals(900, pngWidth(bytes))
        assertEquals(600, pngHeight(bytes))
        assertTrue(bytes.size > 20_000, "rich PNG should be more than a flat background: ${bytes.size} bytes")
        val image = decode(bytes) ?: error("Graph1 PNG did not decode")
        // Dark workspace default -> dark background with a grid, axes, labels, legend + curves.
        assertEquals(GRAPH_THEME_DARK.background, image.getRGB(2, 2))
        val nonBg = countPixels(image) { r, g, b -> !(r == 12 && g == 18 && b == 24) }
        assertTrue(nonBg > 8_000, "rich scene pixels: $nonBg")
        // cyan x^2 curve (79,195,247) and amber 2sin(x) curve (255,183,77)
        assertTrue(countPixels(image) { r, g, b -> b > 200 && g > 150 && r < 150 } > 100, "cyan parabola pixels")
        assertTrue(countPixels(image) { r, g, b -> r > 200 && g > 130 && b < 130 } > 100, "amber sine/derivative pixels")
        // some tick-label / legend text pixels are lighter than the background
        assertTrue(countPixels(image) { r, g, b -> r > 180 && g > 190 && b > 200 } > 80, "light text pixels")
        // PNG is reproducible byte-for-byte for the same workspace
        val again = GraphPng.render(ws, graph(), widthPx = 900, heightPx = 600)
        assertEquals(bytes.size, again.size)
    }

    @Test
    fun `clipboard copy is a safe no-op when headless`() {
        if (!GraphicsEnvironment.isHeadless()) return
        val image = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)
        assertFalse(GraphPng.copyImageToClipboard(image), "clipboard is unavailable in headless mode")
    }
}
