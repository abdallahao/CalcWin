package calcwin.data

import calcwin.math.AngleMode
import calcwin.math.CalcType
import calcwin.math.OutputFormat
import kotlinx.serialization.Serializable

/**
 * Persistent user settings (stored as JSON in `%APPDATA%\CalcWin\settings.json`).
 * Defaults mirror the Android app's preferences: DEG, symbolic/fraction output,
 * normal format, dark theme, history limit 1000.
 */
@Serializable
data class AppSettings(
    val angleMode: AngleMode = AngleMode.DEG,
    val calcType: CalcType = CalcType.SYMBOLIC,
    val outputFormat: OutputFormat = OutputFormat.NORMAL,
    val darkTheme: Boolean = true,
    val historyLimit: Int = DEFAULT_HISTORY_LIMIT,
) {
    fun sanitized(): AppSettings = copy(
        historyLimit = historyLimit.coerceIn(1, MAX_HISTORY_LIMIT),
    )

    companion object {
        const val DEFAULT_HISTORY_LIMIT: Int = 1000
        const val MAX_HISTORY_LIMIT: Int = 10_000
    }
}
