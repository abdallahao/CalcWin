package calcwin.math

import kotlinx.serialization.Serializable

/**
 * Calculation output type: exact/symbolic (FRAC) or numeric (DEC).
 * Mirrors EvaluateConfig.calculateType (DECIMAL / SYMBOLIC) in the Android app.
 */
@Serializable
enum class CalcType(val label: String) {
    SYMBOLIC("FRAC"),
    DECIMAL("DEC"),
}
