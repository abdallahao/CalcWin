package calcwin.ui.graph

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import calcwin.graph.AnalysisMarker
import calcwin.graph.MarkerKind

internal fun DrawScope.drawAnalysisMarker(
    theme: calcwin.graph.GraphTheme,
    marker: AnalysisMarker,
    centerX: Float,
    centerY: Float,
    density: Float,
) {
    val radius = 5.6f * density
    val color = Color(theme.colorOf(marker.kind))
    val outline = Color(theme.markerOutline)
    when (marker.kind) {
        MarkerKind.ROOT -> {
            drawCircle(color, radius = radius, center = Offset(centerX, centerY))
            drawCircle(outline, radius = radius, center = Offset(centerX, centerY), style = Stroke(1.3f * density))
        }
        MarkerKind.MAX, MarkerKind.MIN -> {
            val path = Path()
            if (marker.kind == MarkerKind.MAX) {
                path.moveTo(centerX, centerY - radius * 1.15f)
                path.lineTo(centerX + radius * 1.1f, centerY + radius * 0.85f)
                path.lineTo(centerX - radius * 1.1f, centerY + radius * 0.85f)
            } else {
                path.moveTo(centerX, centerY + radius * 1.15f)
                path.lineTo(centerX + radius * 1.1f, centerY - radius * 0.85f)
                path.lineTo(centerX - radius * 1.1f, centerY - radius * 0.85f)
            }
            path.close()
            drawPath(path, color)
            drawPath(path, outline, style = Stroke(1.3f * density))
        }
        MarkerKind.INTERSECTION -> {
            val path = Path()
            path.moveTo(centerX, centerY - radius * 1.15f)
            path.lineTo(centerX + radius * 1.15f, centerY)
            path.lineTo(centerX, centerY + radius * 1.15f)
            path.lineTo(centerX - radius * 1.15f, centerY)
            path.close()
            drawPath(path, color)
            drawPath(path, outline, style = Stroke(1.3f * density))
        }
        MarkerKind.INFLECTION -> {
            drawRect(
                color,
                topLeft = Offset(centerX - radius * 0.9f, centerY - radius * 0.9f),
                size = Size(radius * 1.8f, radius * 1.8f),
            )
            drawRect(
                outline,
                topLeft = Offset(centerX - radius * 0.9f, centerY - radius * 0.9f),
                size = Size(radius * 1.8f, radius * 1.8f),
                style = Stroke(1.3f * density),
            )
        }
    }
}
