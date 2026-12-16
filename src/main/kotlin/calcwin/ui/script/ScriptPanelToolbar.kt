package calcwin.ui.script

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import calcwin.script.ScriptEngine
import calcwin.script.ScriptPalette

@Composable
internal fun ScriptPanelToolbar(
    fileName: String,
    dirty: Boolean,
    running: Boolean,
    iterationLimit: Int,
    palette: ScriptPalette,
    engineReady: Boolean,
    engineError: Boolean,
    onRun: () -> Unit,
    onStop: () -> Unit,
    onOpen: () -> Unit,
    onSave: () -> Unit,
    onLoadSample: () -> Unit,
    onNew: () -> Unit,
    onIterationLimitChange: (Int) -> Unit,
    onPaletteChange: (String) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.weight(1f).padding(start = 2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (running) palette.accent else palette.success),
                )
                Text(
                    "Script Editor",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.foreground,
                    maxLines = 1,
                )
                Text(
                    "· $fileName" + if (dirty) " ●" else "",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = if (dirty) palette.accent else palette.consoleMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                "Mathematica / Symja language · one statement per line · ; hides a result",
                style = MaterialTheme.typography.labelSmall,
                color = palette.consoleMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        PaletteButton(
            label = if (running) "Running…" else "▶  Run",
            onClick = onRun,
            palette = palette,
            enabled = !running,
            style = ScriptButtonStyle.PRIMARY,
        )
        PaletteButton(
            label = "■  Stop",
            onClick = onStop,
            palette = palette,
            enabled = running,
            style = if (running) ScriptButtonStyle.DANGER else ScriptButtonStyle.GHOST,
        )
        Box(Modifier.width(1.dp).height(22.dp).background(palette.border))
        PaletteButton("Open", onClick = onOpen, palette = palette, enabled = !running)
        PaletteButton("Save", onClick = onSave, palette = palette, enabled = !running)
        PaletteButton("Sample", onClick = onLoadSample, palette = palette, enabled = !running)
        PaletteButton("New", onClick = onNew, palette = palette, enabled = !running)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            "ITERATION LIMIT",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = palette.consoleMuted,
            maxLines = 1,
        )
        ScriptEngine.ITERATION_LIMIT_CHOICES.forEach { choice ->
            PaletteChip(
                label = ScriptEngine.formatIterationLimit(choice),
                selected = iterationLimit == choice,
                onClick = { onIterationLimitChange(choice) },
                palette = palette,
                enabled = !running,
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            "THEME",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = palette.consoleMuted,
            maxLines = 1,
        )
        ScriptPalette.ALL.forEach { option ->
            PaletteChip(
                label = option.name,
                selected = palette.name == option.name,
                onClick = { onPaletteChange(option.name) },
                palette = palette,
            )
        }
        Spacer(Modifier.weight(1f))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            engineError -> palette.error
                            engineReady -> palette.success
                            else -> palette.accent
                        },
                    ),
            )
            Text(
                if (engineReady) {
                    "Recursion ${ScriptEngine.RECURSION_LIMIT} · Timeout ${ScriptEngine.formatDuration(ScriptEngine.TIMEOUT_MS)}"
                } else {
                    "Recursion ${ScriptEngine.RECURSION_LIMIT} · Timeout ${ScriptEngine.formatDuration(ScriptEngine.TIMEOUT_MS)} · engine starting…"
                },
                style = MaterialTheme.typography.labelSmall,
                color = palette.consoleMuted,
                maxLines = 1,
            )
        }
    }
}
