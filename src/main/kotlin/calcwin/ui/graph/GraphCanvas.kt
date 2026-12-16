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

// ================================================================ canvas plotter

@Composable
internal fun GraphCanvas(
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
    theme: calcwin.graph.GraphTheme,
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
