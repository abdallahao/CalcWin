package calces.math

import kotlinx.serialization.Serializable

/** Angle unit selected by the user. */
@Serializable
enum class AngleMode(val label: String) {
    DEG("DEG"),
    RAD("RAD"),
    GRAD("GRAD"),
}

/**
 * Maps canonical trig / inverse-trig / angle function names to the app's Symja
 * degree and gradian wrappers (see analysis/logic/symja_custom_definitions.txt).
 *
 * In DEG/GRAD mode the lowered Symja expression calls e.g. `SinDegree[30]`
 * instead of `Sin[30]`; the custom definitions convert the argument and the
 * result so that the rest of the pipeline never has to multiply by Pi/180.
 */
object AngleFunctionMap {
    data class Entry(
        val base: String,
        val degree: String,
        val gradian: String,
        val inverse: Boolean,
    )

    val entries: List<Entry> = listOf(
        Entry("Sin", "SinDegree", "SinGradian", false),
        Entry("Cos", "CosDegree", "CosGradian", false),
        Entry("Tan", "TanDegree", "TanGradian", false),
        Entry("Cot", "CotDegree", "CotGradian", false),
        Entry("Sec", "SecDegree", "SecGradian", false),
        Entry("Csc", "CscDegree", "CscGradian", false),
        Entry("ArcSin", "ArcSinDegree", "ArcSinGradian", true),
        Entry("ArcCos", "ArcCosDegree", "ArcCosGradian", true),
        Entry("ArcTan", "ArcTanDegree", "ArcTanGradian", true),
        Entry("ArcCot", "ArcCotDegree", "ArcCotGradian", true),
        Entry("ArcSec", "ArcSecDegree", "ArcSecGradian", true),
        Entry("ArcCsc", "ArcCscDegree", "ArcCscGradian", true),
        Entry("Arg", "ArgDegree", "ArgGradian", true),
        Entry("VectorAngle", "VectorAngleDegree", "VectorAngleGradian", true),
    )

    private val byBase: Map<String, Entry> = entries.associateBy { it.base }

    /** All Symja base names that have degree/gradian wrappers. */
    val angleFunctionBases: Set<String> = byBase.keys

    fun contains(base: String): Boolean = byBase.containsKey(base)

    /** Symja function name to emit for [base] in the given [mode]. */
    fun symjaName(base: String, mode: AngleMode): String {
        val entry = byBase[base] ?: return base
        return when (mode) {
            AngleMode.DEG -> entry.degree
            AngleMode.GRAD -> entry.gradian
            AngleMode.RAD -> base
        }
    }

    fun isInverse(base: String): Boolean = byBase[base]?.inverse == true

    /** Name of the function that returns the complex argument in [mode]. */
    fun argFunction(mode: AngleMode): String = symjaName("Arg", mode)

    /** Unit suffix used when printing polar angles. */
    fun angleUnitSuffix(mode: AngleMode): String = when (mode) {
        AngleMode.DEG -> "°"
        AngleMode.GRAD -> " grad"
        AngleMode.RAD -> ""
    }

    /** LaTeX suffix used when printing polar angles. */
    fun angleUnitLatexSuffix(mode: AngleMode): String = when (mode) {
        AngleMode.DEG -> "^{\\circ}"
        AngleMode.GRAD -> "\\,\\mathrm{grad}"
        AngleMode.RAD -> ""
    }
}
