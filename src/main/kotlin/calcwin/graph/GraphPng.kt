package calcwin.graph

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.Image
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Headless-safe PNG export for graph workspaces. Uses AWT `BufferedImage` /
 * `Graphics2D` (antialiased) and draws the same [GraphScene] as the Compose
 * canvas: theme background, grid, axes, ticks/labels, curves, dashed
 * derivatives, implicit contours, points/scatter/line, histogram, box plot,
 * collision-avoided analysis markers and the legend.
 *
 * [render] samples the workspace and returns PNG bytes; [save] writes them to a
 * file; [renderScene] renders an already-sampled scene (used by "Copy Graph")
 * and [copyImageToClipboard] puts it on the system clipboard (returns false in
 * headless environments).
 */
object GraphPng {
    // ------------------------------------------------------------ public API

    /** Renders [workspace] to PNG bytes at [widthPx]×[heightPx]. */
    fun render(
        workspace: GraphWorkspace,
        engine: GraphEngine,
        widthPx: Int = 1200,
        heightPx: Int = 760,
        darkTheme: Boolean? = null,
    ): ByteArray = encodePng(renderImage(workspace, engine, widthPx, heightPx, darkTheme))

    /** Renders [workspace] to a [BufferedImage]. */
    fun renderImage(
        workspace: GraphWorkspace,
        engine: GraphEngine,
        widthPx: Int = 1200,
        heightPx: Int = 760,
        darkTheme: Boolean? = null,
    ): BufferedImage {
        val scene = engine.sampleWorkspace(workspace, samples = GraphEngine.DEFAULT_SAMPLES)
        return renderScene(scene, widthPx, heightPx, darkTheme)
    }

    /** Writes the rendered PNG to [file]; returns true on success. */
    fun save(
        file: Path,
        workspace: GraphWorkspace,
        engine: GraphEngine,
        widthPx: Int = 1200,
        heightPx: Int = 760,
        darkTheme: Boolean? = null,
    ): Boolean = runCatching {
        val bytes = render(workspace, engine, widthPx, heightPx, darkTheme)
        file.toAbsolutePath().parent?.let { Files.createDirectories(it) }
        Files.write(file, bytes)
        true
    }.getOrDefault(false)

    /** Renders an already-sampled scene (no Symja calls). */
    fun renderScene(
        scene: GraphScene,
        widthPx: Int = 1200,
        heightPx: Int = 760,
        darkTheme: Boolean? = null,
    ): BufferedImage {
        val w = widthPx.coerceIn(160, 8000)
        val h = heightPx.coerceIn(120, 8000)
        val vp = scene.viewport.sanitized()
        val theme = graphTheme(darkTheme ?: vp.darkTheme)
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_COLOR_RENDERING, RenderingHints.VALUE_COLOR_RENDER_QUALITY)

            g.color = awt(theme.background)
            g.fillRect(0, 0, w, h)

            val scale = (h / 760f).coerceIn(0.7f, 2.0f)
            val rect = GraphLayout.plotRect(w.toFloat(), h.toFloat(), scale)
            g.color = awt(theme.plotBackground)
            g.fillRect(rect.left.roundToInt(), rect.top.roundToInt(), rect.width.roundToInt(), rect.height.roundToInt())

            val t = GraphTransform(vp, rect.width, rect.height)
            fun sx(x: Double): Float = rect.left + t.xToPx(x)
            fun sy(y: Double): Float = rect.top + t.yToPx(y)

            val xStep = GraphTicks.niceStep(vp.width, 10)
            val yStep = GraphTicks.niceStep(vp.height, 7)
            val xTicks = GraphTicks.ticks(vp.minX, vp.maxX, 10)
            val yTicks = GraphTicks.ticks(vp.minY, vp.maxY, 7)

            drawGridAndAxes(g, rect, theme, vp, xTicks, yTicks, xStep, yStep, scale, w, h, ::sx, ::sy)
            drawContent(g, rect, theme, scene, vp, scale, ::sx, ::sy)
            drawLegend(g, rect, theme, scene.legend, vp, scale)
        } finally {
            g.dispose()
        }
        return img
    }

    /** Encodes a [BufferedImage] as PNG bytes. */
    fun encodePng(image: BufferedImage): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val ok = ImageIO.write(image, "png", out)
        check(ok) { "No PNG image writer available" }
        return out.toByteArray()
    }

    /** Copies an image to the system clipboard; returns false when unavailable (e.g. headless). */
    fun copyImageToClipboard(image: Image): Boolean = runCatching {
        val clipboard = Toolkit.getDefaultToolkit().systemClipboard
        clipboard.setContents(ImageSelection(image), null)
        true
    }.getOrDefault(false)

    private class ImageSelection(private val image: Image) : Transferable {
        override fun getTransferDataFlavors(): Array<DataFlavor> = arrayOf(DataFlavor.imageFlavor)
        override fun isDataFlavorSupported(flavor: DataFlavor): Boolean = flavor == DataFlavor.imageFlavor
        override fun getTransferData(flavor: DataFlavor): Any {
            if (flavor != DataFlavor.imageFlavor) throw UnsupportedFlavorException(flavor)
            return image
        }
    }

    // ------------------------------------------------------------ grid / axes / ticks

    private fun drawGridAndAxes(
        g: Graphics2D,
        rect: GraphLayout.PlotRect,
        theme: GraphTheme,
        vp: GraphViewport,
        xTicks: List<Double>,
        yTicks: List<Double>,
        xStep: Double,
        yStep: Double,
        scale: Float,
        w: Int,
        h: Int,
        sx: (Double) -> Float,
        sy: (Double) -> Float,
    ) {
        val oldClip = g.clip
        g.clipRect(rect.left.roundToInt(), rect.top.roundToInt(), rect.width.roundToInt(), rect.height.roundToInt())
        // Grid
        if (vp.showGrid) {
            g.stroke = BasicStroke(max(1f, 1f * scale), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER)
            g.color = awt(theme.grid)
            for (x in xTicks) {
                val px = sx(x)
                g.draw(java.awt.geom.Line2D.Float(px, rect.top, px, rect.bottom))
            }
            for (y in yTicks) {
                val py = sy(y)
                g.draw(java.awt.geom.Line2D.Float(rect.left, py, rect.right, py))
            }
        }
        // Axes
        if (vp.showAxes) {
            g.stroke = BasicStroke(max(1.4f, 1.6f * scale), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.color = awt(theme.axis)
            if (vp.minY <= 0.0 && vp.maxY >= 0.0) g.draw(java.awt.geom.Line2D.Float(rect.left, sy(0.0), rect.right, sy(0.0)))
            if (vp.minX <= 0.0 && vp.maxX >= 0.0) g.draw(java.awt.geom.Line2D.Float(sx(0.0), rect.top, sx(0.0), rect.bottom))
        }
        // Border
        g.stroke = BasicStroke(1f)
        g.color = awt(theme.grid)
        g.draw(java.awt.geom.Line2D.Float(rect.left, rect.top, rect.right, rect.top))
        g.draw(java.awt.geom.Line2D.Float(rect.left, rect.bottom, rect.right, rect.bottom))
        g.draw(java.awt.geom.Line2D.Float(rect.left, rect.top, rect.left, rect.bottom))
        g.draw(java.awt.geom.Line2D.Float(rect.right, rect.top, rect.right, rect.bottom))
        g.clip = oldClip

        // Tick labels
        if (vp.showTicks) {
            val font = uiFont(11.5f * scale)
            g.font = font
            val fm = g.fontMetrics
            g.color = awt(theme.tickText)
            val baselineY = (rect.bottom + 6f * scale + fm.ascent).coerceAtMost(h - 2f)
            for (x in xTicks) {
                val text = GraphTicks.formatTick(x, xStep)
                val tw = fm.stringWidth(text)
                val tx = (sx(x) - tw / 2f).coerceIn(2f, max(2f, w - tw - 2f))
                g.drawString(text, tx, baselineY)
            }
            for (y in yTicks) {
                val text = GraphTicks.formatTick(y, yStep)
                val tw = fm.stringWidth(text)
                val tx = (rect.left - 7f * scale - tw).coerceAtLeast(2f)
                val ty = (sy(y) + (fm.ascent - fm.descent) / 2f).coerceIn(rect.top + fm.ascent, rect.bottom)
                g.drawString(text, tx, ty)
            }
        }
    }

    // ------------------------------------------------------------ plotted content

    private fun drawContent(
        g: Graphics2D,
        rect: GraphLayout.PlotRect,
        theme: GraphTheme,
        scene: GraphScene,
        vp: GraphViewport,
        scale: Float,
        sx: (Double) -> Float,
        sy: (Double) -> Float,
    ) {
        val oldClip = g.clip
        g.clipRect(rect.left.roundToInt(), rect.top.roundToInt(), rect.width.roundToInt(), rect.height.roundToInt())
        val xMin = rect.left - rect.width
        val xMax = rect.right + rect.width
        val yMin = rect.top - rect.height
        val yMax = rect.bottom + rect.height
        fun cx(v: Float): Float = v.coerceIn(xMin, xMax)
        fun cy(v: Float): Float = v.coerceIn(yMin, yMax)
        fun screenPath(points: List<PlotPoint>): Path2D.Float {
            val path = Path2D.Float()
            var started = false
            for (p in points) {
                if (!p.x.isFinite() || !p.y.isFinite()) continue
                val px = cx(sx(p.x))
                val py = cy(sy(p.y))
                if (!started) {
                    path.moveTo(px, py)
                    started = true
                } else {
                    path.lineTo(px, py)
                }
            }
            return path
        }
        fun strokePath(points: List<PlotPoint>, color: Int, width: Float, dashed: Boolean = false, alpha: Int = 255) {
            if (points.size < 2) return
            val path = screenPath(points)
            g.color = awt(color, alpha)
            g.stroke = if (dashed) {
                BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, floatArrayOf(7f * scale, 5f * scale), 0f)
            } else {
                BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            }
            g.draw(path)
        }

        // Implicit contours
        for (p in scene.implicit) {
            for (seg in p.segments) strokePath(seg, p.color, 2.1f * scale)
        }
        // Histogram bars
        for (h in scene.histograms) {
            for (bar in h.bars) {
                val x0 = cx(sx(min(bar.x0, bar.x1)))
                val x1 = cx(sx(max(bar.x0, bar.x1)))
                val top = cy(sy(max(bar.y0, bar.y1)))
                val bot = cy(sy(min(bar.y0, bar.y1)))
                val rw = max(1f, x1 - x0)
                val rh = max(1f, bot - top)
                g.color = awt(h.color, 70)
                g.fill(Rectangle2D.Float(x0, top, rw, rh))
                g.color = awt(h.color, 220)
                g.stroke = BasicStroke(1.6f * scale, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                g.draw(Rectangle2D.Float(x0, top, rw, rh))
            }
        }
        // Box plots (horizontal, between bottomY and topY)
        for (b in scene.boxplots) {
            val s = b.stats ?: continue
            val yTop = sy(b.topY).toFloat().let { cy(it) }
            val yBot = sy(b.bottomY).toFloat().let { cy(it) }
            val midY = (yTop + yBot) / 2f
            val q1x = cx(sx(s.q1))
            val q3x = cx(sx(s.q3))
            val medX = cx(sx(s.median))
            val loX = cx(sx(s.whiskerLow))
            val hiX = cx(sx(s.whiskerHigh))
            val boxW = max(1f, q3x - q1x)
            val boxH = max(2f, yBot - yTop)
            g.color = awt(b.color, 60)
            g.fill(Rectangle2D.Float(min(q1x, q3x), min(yTop, yBot), boxW, boxH))
            g.stroke = BasicStroke(1.8f * scale, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.color = awt(b.color)
            g.draw(Rectangle2D.Float(min(q1x, q3x), min(yTop, yBot), boxW, boxH))
            // Median
            g.stroke = BasicStroke(2.6f * scale, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(java.awt.geom.Line2D.Float(medX, yTop, medX, yBot))
            // Whiskers + caps
            g.stroke = BasicStroke(1.8f * scale, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(java.awt.geom.Line2D.Float(loX, midY, min(q1x, q3x), midY))
            g.draw(java.awt.geom.Line2D.Float(max(q1x, q3x), midY, hiX, midY))
            g.draw(java.awt.geom.Line2D.Float(loX, yTop, loX, yBot))
            g.draw(java.awt.geom.Line2D.Float(hiX, yTop, hiX, yBot))
            // Outliers
            for (o in s.outliers) {
                val ox = cx(sx(o))
                val r = 4.2f * scale
                g.color = awt(b.color)
                g.fill(Ellipse2D.Float(ox - r, midY - r, 2 * r, 2 * r))
                g.color = awt(theme.plotBackground)
                g.stroke = BasicStroke(1.2f * scale)
                g.draw(Ellipse2D.Float(ox - r, midY - r, 2 * r, 2 * r))
            }
        }
        // Lines
        for (l in scene.lines) {
            if (l.error != null) continue
            val p1 = PlotPoint(vp.minX, l.slope * vp.minX + l.yIntercept)
            val p2 = PlotPoint(vp.maxX, l.slope * vp.maxX + l.yIntercept)
            strokePath(listOf(p1, p2), l.color, 2.1f * scale)
        }
        // Scatter / connected points
        for (s in scene.scatter) {
            if (s.connected && s.points.size >= 2) strokePath(s.points, s.color, 1.9f * scale)
            if (s.showPoints) {
                for (p in s.points) {
                    val px = cx(sx(p.x))
                    val py = cy(sy(p.y))
                    val r = 4.2f * scale
                    g.color = awt(s.color)
                    g.fill(Ellipse2D.Float(px - r, py - r, 2 * r, 2 * r))
                    g.color = awt(theme.plotBackground)
                    g.stroke = BasicStroke(1.2f * scale)
                    g.draw(Ellipse2D.Float(px - r, py - r, 2 * r, 2 * r))
                }
            }
        }
        // Cartesian curves + derivatives
        for (c in scene.curves) {
            for (seg in c.derivativeSegments) {
                strokePath(seg, c.color, 1.7f * scale, dashed = true, alpha = theme.derivativeAlpha)
            }
            for (seg in c.segments) strokePath(seg, c.color, 2.2f * scale)
        }
        // Polar + parametric
        for (p in scene.polar) for (seg in p.segments) strokePath(seg, p.color, 2.1f * scale)
        for (p in scene.parametric) for (seg in p.segments) strokePath(seg, p.color, 2.1f * scale)
        // Points
        for (p in scene.points) {
            if (p.error != null) continue
            val px = cx(sx(p.x))
            val py = cy(sy(p.y))
            val r = 5.2f * scale
            g.color = awt(p.color)
            g.fill(Ellipse2D.Float(px - r, py - r, 2 * r, 2 * r))
            g.color = awt(theme.plotBackground)
            g.fill(Ellipse2D.Float(px - r * 0.45f, py - r * 0.45f, r * 0.9f, r * 0.9f))
        }
        // Analysis markers
        for (m in scene.markers) {
            val px = cx(sx(m.x))
            val py = cy(sy(m.y))
            drawMarker(g, theme, m.kind, px, py, 5.6f * scale)
        }
        // Marker labels (collision avoided)
        val placed = GraphMarkerLayout.layout(
            scene.markers,
            GraphTransform(vp, rect.width, rect.height),
            plotWidth = rect.width,
            plotHeight = rect.height,
            charWidth = 6.3f * scale,
            lineHeight = 15f * scale,
        )
        if (placed.isNotEmpty()) {
            val font = uiFont(10.5f * scale)
            g.font = font
            val fm = g.fontMetrics
            for (label in placed) {
                val tw = fm.stringWidth(label.text)
                val padX = 4f * scale
                val left = (rect.left + label.left).coerceIn(rect.left + 1f, max(rect.left + 1f, rect.right - tw - 2 * padX - 2f))
                val top = (rect.top + label.top).coerceIn(rect.top + 1f, max(rect.top + 1f, rect.bottom - label.height - 1f))
                val lw = tw + 2 * padX
                val rw = RoundRectangle2D.Float(left, top, lw, label.height, 5f * scale, 5f * scale)
                g.color = awt(theme.legendBackground, 235)
                g.fill(rw)
                g.color = awt(theme.legendBorder)
                g.stroke = BasicStroke(max(0.8f, 0.9f * scale))
                g.draw(rw)
                g.color = awt(theme.labelText)
                g.drawString(label.text, left + padX, top + (label.height + fm.ascent - fm.descent) / 2f)
            }
        }
        g.clip = oldClip
    }

    private fun drawMarker(g: Graphics2D, theme: GraphTheme, kind: MarkerKind, cx: Float, cy: Float, r: Float) {
        val shape: Shape = when (kind) {
            MarkerKind.ROOT -> Ellipse2D.Float(cx - r, cy - r, 2 * r, 2 * r)
            MarkerKind.MAX -> Path2D.Float().apply {
                moveTo(cx, cy - r * 1.15f)
                lineTo(cx + r * 1.1f, cy + r * 0.85f)
                lineTo(cx - r * 1.1f, cy + r * 0.85f)
                closePath()
            }
            MarkerKind.MIN -> Path2D.Float().apply {
                moveTo(cx, cy + r * 1.15f)
                lineTo(cx + r * 1.1f, cy - r * 0.85f)
                lineTo(cx - r * 1.1f, cy - r * 0.85f)
                closePath()
            }
            MarkerKind.INTERSECTION -> Path2D.Float().apply {
                moveTo(cx, cy - r * 1.15f)
                lineTo(cx + r * 1.15f, cy)
                lineTo(cx, cy + r * 1.15f)
                lineTo(cx - r * 1.15f, cy)
                closePath()
            }
            MarkerKind.INFLECTION -> Rectangle2D.Float(cx - r * 0.9f, cy - r * 0.9f, r * 1.8f, r * 1.8f)
        }
        g.color = awt(theme.colorOf(kind))
        g.fill(shape)
        g.color = awt(theme.markerOutline)
        g.stroke = BasicStroke(1.3f)
        g.draw(shape)
    }

    // ------------------------------------------------------------ legend

    private fun drawLegend(
        g: Graphics2D,
        rect: GraphLayout.PlotRect,
        theme: GraphTheme,
        entries: List<LegendEntry>,
        vp: GraphViewport,
        scale: Float,
    ) {
        if (!vp.showLegend || entries.isEmpty()) return
        val font = uiFont(11.5f * scale)
        g.font = font
        val fm = g.fontMetrics
        val rowH = 19f * scale
        val pad = 8f * scale
        val swatch = 18f * scale
        val gap = 7f * scale
        val textW = entries.maxOf { fm.stringWidth(it.label) }
        val boxW = pad * 2 + swatch + gap + textW
        val boxH = pad * 2 + entries.size * rowH
        val left = (rect.right - boxW - 10f * scale).coerceAtLeast(rect.left + 4f)
        val top = (rect.top + 10f * scale).coerceAtMost(max(rect.top + 4f, rect.bottom - boxH - 4f))
        val box = RoundRectangle2D.Float(left, top, boxW, boxH, 9f * scale, 9f * scale)
        g.color = awt(theme.legendBackground)
        g.fill(box)
        g.color = awt(theme.legendBorder)
        g.stroke = BasicStroke(max(0.8f, 1f * scale))
        g.draw(box)
        for ((i, e) in entries.withIndex()) {
            val rowY = top + pad + i * rowH
            val midY = rowY + rowH / 2f
            g.color = awt(e.color)
            g.stroke = if (e.dashed) {
                BasicStroke(1.9f * scale, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, floatArrayOf(6f * scale, 4f * scale), 0f)
            } else {
                BasicStroke(2.3f * scale, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            }
            g.draw(java.awt.geom.Line2D.Float(left + pad, midY, left + pad + swatch, midY))
            if (e.kind == GraphItemKind.POINT || e.kind == GraphItemKind.POINTS) {
                g.fill(Ellipse2D.Float(left + pad + swatch / 2f - 3.5f * scale, midY - 3.5f * scale, 7f * scale, 7f * scale))
            }
            g.color = awt(theme.labelText)
            val baseline = rowY + (rowH + fm.ascent - fm.descent) / 2f
            g.drawString(e.label, left + pad + swatch + gap, baseline)
        }
    }

    // ------------------------------------------------------------ AWT helpers

    private fun uiFont(size: Float): Font = Font("SansSerif", Font.PLAIN, size.roundToInt().coerceAtLeast(8))

    private fun awt(argb: Int, alphaOverride: Int? = null): Color {
        val a = (alphaOverride ?: ((argb ushr 24) and 0xFF)).coerceIn(0, 255)
        return Color((argb shr 16) and 0xFF, (argb shr 8) and 0xFF, argb and 0xFF, a)
    }
}
