package calcwin.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import calcwin.platform.LatexRender
import calcwin.platform.LatexRenderer
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

// ---------------------------------------------------------------- theme

val DarkColors = darkColorScheme(
    primary = Color(0xFF8FD3FF),
    onPrimary = Color(0xFF00344B),
    primaryContainer = Color(0xFF00506F),
    onPrimaryContainer = Color(0xFFC8E7FF),
    secondary = Color(0xFFB6C9DB),
    onSecondary = Color(0xFF21323F),
    secondaryContainer = Color(0xFF34495A),
    onSecondaryContainer = Color(0xFFD2E4F7),
    tertiary = Color(0xFFFFCF7A),
    onTertiary = Color(0xFF402D00),
    background = Color(0xFF0F1418),
    onBackground = Color(0xFFE1E7EC),
    surface = Color(0xFF161D23),
    onSurface = Color(0xFFE1E7EC),
    surfaceVariant = Color(0xFF26323B),
    onSurfaceVariant = Color(0xFFB9C6D0),
    outline = Color(0xFF7F8D98),
    outlineVariant = Color(0xFF3A4852),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

val LightColors = lightColorScheme(
    primary = Color(0xFF00658C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC5E7FF),
    onPrimaryContainer = Color(0xFF001E2D),
    secondary = Color(0xFF4F616F),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD2E4F4),
    onSecondaryContainer = Color(0xFF0B1D29),
    tertiary = Color(0xFF795900),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF6F9FC),
    onBackground = Color(0xFF171C20),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF171C20),
    surfaceVariant = Color(0xFFE4EBF1),
    onSurfaceVariant = Color(0xFF43515B),
    outline = Color(0xFF6E7B86),
    outlineVariant = Color(0xFFC3CED7),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
)

/** Amber used for SHIFT secondary legends. */
val ShiftAmber = Color(0xFFF5B942)
/** Cyan used for ALPHA secondary legends. */
val AlphaCyan = Color(0xFF43C8E8)

// ---------------------------------------------------------------- primitives

@Composable
fun Chip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) colors.primary else colors.surfaceVariant,
        contentColor = when {
            !enabled -> colors.onSurfaceVariant.copy(alpha = 0.5f)
            selected -> colors.onPrimary
            else -> colors.onSurfaceVariant
        },
        modifier = modifier.clickable(enabled = enabled, onClick = onClick),
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/** Small bordered/tinted action button used inside Phase 2 panels. */
@Composable
fun ActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = when {
            !enabled -> colors.surfaceVariant.copy(alpha = 0.45f)
            accent -> colors.primaryContainer
            else -> colors.surfaceVariant
        },
        contentColor = when {
            !enabled -> colors.onSurfaceVariant.copy(alpha = 0.5f)
            accent -> colors.onPrimaryContainer
            else -> colors.onSurface
        },
        modifier = modifier.clickable(enabled = enabled, onClick = onClick),
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier,
    )
}

@Composable
fun LabeledValue(label: String, value: String, modifier: Modifier = Modifier, mono: Boolean = false) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(150.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = if (mono) FontFamily.Monospace else null,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Renders a LaTeX string offscreen via [LatexRenderer] and displays the bitmap
 * scaled to dp using the current screen density. Falls back to plain text while
 * loading or when JLaTeXMath cannot parse the formula.
 */
@Composable
fun LatexView(
    latex: String,
    fallbackText: String,
    renderer: LatexRenderer,
    fontSizeSp: Float,
    color: Color,
    modifier: Modifier = Modifier,
    horizontalScroll: Boolean = true,
) {
    val density = LocalDensity.current.density
    val argb = color.toArgb()
    var rendered by remember(latex, fontSizeSp, argb, density) { mutableStateOf<LatexRender?>(null) }
    LaunchedEffect(latex, fontSizeSp, argb, density) {
        rendered = renderer.render(latex, fontSizeSp, argb, density, fallbackText)
    }
    val base = if (horizontalScroll) modifier.horizontalScroll(rememberScrollState()) else modifier
    when (val r = rendered) {
        is LatexRender.Bitmap -> Box(modifier = base) {
            Image(
                bitmap = r.image,
                contentDescription = latex,
                modifier = Modifier.size(
                    width = (r.widthPx / density).dp,
                    height = (r.heightPx / density).dp,
                ),
            )
        }
        is LatexRender.Fallback -> Text(
            r.text.ifBlank { fallbackText },
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodyLarge,
            color = color,
            modifier = modifier,
        )
        null -> Text(
            fallbackText,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodyLarge,
            color = color.copy(alpha = 0.6f),
            modifier = modifier,
        )
    }
}

/**
 * Large modal overlay card (used for Expression Details, Units, Constants and
 * Functions). Clicking the dimmed backdrop or Close dismisses it; clicks inside
 * the card are consumed.
 */
@Composable
fun OverlayDialog(
    title: String,
    subtitle: String? = null,
    onClose: () -> Unit,
    width: Dp = 980.dp,
    height: Dp = 850.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.surface,
            tonalElevation = 8.dp,
            modifier = Modifier
                .width(width)
                .height(height)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        ) {
            Column(Modifier.fillMaxSize().padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = onClose) { Text("Close ✕") }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.outlineVariant.copy(alpha = 0.6f))
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
            }
        }
    }
}

/** Copies text to the Windows clipboard; returns false if the clipboard is unavailable. */
fun copyToClipboard(text: String): Boolean = runCatching {
    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
}.isSuccess
