package calcwin.ui.script

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import calcwin.script.ScriptOutput
import calcwin.script.ScriptPalette
import java.util.Locale

@Composable
internal fun CheatSheetLine(text: String, palette: ScriptPalette) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        fontFamily = FontFamily.Monospace,
        color = palette.consoleMuted,
        lineHeight = 16.sp,
    )
}

internal enum class ScriptButtonStyle { GHOST, PRIMARY, DANGER }

@Composable
internal fun PaletteButton(
    label: String,
    onClick: () -> Unit,
    palette: ScriptPalette,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: ScriptButtonStyle = ScriptButtonStyle.GHOST,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val filled = enabled && style != ScriptButtonStyle.GHOST
    val background = when {
        !enabled -> Color.Transparent
        style == ScriptButtonStyle.PRIMARY -> if (hovered) palette.success.copy(alpha = 0.86f) else palette.success
        style == ScriptButtonStyle.DANGER -> if (hovered) palette.error.copy(alpha = 0.86f) else palette.error
        else -> if (hovered) palette.selection else palette.editorBackground
    }
    val contentColor = when {
        !enabled -> palette.consoleMuted.copy(alpha = 0.55f)
        filled -> palette.onAccent
        else -> palette.foreground
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = background,
        contentColor = contentColor,
        border = if (style == ScriptButtonStyle.GHOST) {
            BorderStroke(1.dp, if (enabled) palette.border else palette.border.copy(alpha = 0.45f))
        } else {
            null
        },
        modifier = modifier
            .hoverable(interaction, enabled = enabled)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
internal fun PaletteChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    palette: ScriptPalette,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val background = when {
        selected -> palette.accent
        hovered && enabled -> palette.selection
        else -> palette.editorBackground
    }
    val contentColor = when {
        selected -> palette.onAccent
        !enabled -> palette.consoleMuted.copy(alpha = 0.55f)
        else -> palette.foreground
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = background,
        contentColor = contentColor,
        border = if (selected) null else BorderStroke(1.dp, palette.border),
        modifier = modifier
            .hoverable(interaction, enabled = enabled)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
internal fun MiniTextButton(
    label: String,
    onClick: () -> Unit,
    palette: ScriptPalette,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (hovered && enabled) palette.selection else Color.Transparent)
            .hoverable(interaction, enabled = enabled)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = if (enabled) palette.consoleMuted else palette.consoleMuted.copy(alpha = 0.45f),
            maxLines = 1,
        )
    }
}

internal fun scriptScrollbarStyle(palette: ScriptPalette) = androidx.compose.foundation.ScrollbarStyle(
    minimalHeight = 24.dp,
    thickness = 8.dp,
    shape = RoundedCornerShape(4.dp),
    hoverDurationMillis = 200,
    unhoverColor = palette.gutter.copy(alpha = 0.35f),
    hoverColor = palette.gutter.copy(alpha = 0.75f),
)

internal fun lineStartOffsets(text: String): List<Int> {
    val starts = ArrayList<Int>()
    starts += 0
    for (index in text.indices) {
        if (text[index] == '\n') starts += index + 1
    }
    return starts
}

internal fun lineAndColumn(text: String, offset: Int): Pair<Int, Int> {
    val safe = offset.coerceIn(0, text.length)
    var line = 1
    var column = 1
    for (index in 0 until safe) {
        if (text[index] == '\n') {
            line++
            column = 1
        } else {
            column++
        }
    }
    return line to column
}

internal fun lineCountOf(text: String): Int = text.count { it == '\n' } + 1

internal fun plural(count: Int, noun: String): String = if (count == 1) "1 $noun" else "$count ${noun}s"

internal fun formatElapsed(ms: Long): String =
    if (ms < 1_000L) "$ms ms" else String.format(Locale.ROOT, "%.2f s", ms / 1_000.0)

internal fun buildTranscript(outputs: List<ScriptOutput>): String = outputs.joinToString("\n") { output ->
    when (output.kind) {
        ScriptOutput.Kind.RESULT -> "Out[${output.statementIndex + 1}] = ${output.text}"
        ScriptOutput.Kind.PRINT -> output.text
        ScriptOutput.Kind.ERROR -> "ERROR: ${output.text}"
        ScriptOutput.Kind.INFO -> output.text
    }
}
