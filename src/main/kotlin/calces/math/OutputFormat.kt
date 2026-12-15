package calces.math

import kotlinx.serialization.Serializable

/**
 * Result presentation mode. Mirrors the EvaluateConfig output format enum
 * (NORMAL, COMPLEX, POLAR_COORDINATES, DMS, MIXED_FRACTION, PERCENT,
 * FACTOR_INTEGER, DIV_MOD) from PRE_BUILD_SPEC.md §1.2.
 */
@Serializable
enum class OutputFormat(val label: String, val description: String) {
    NORMAL("Normal", "Standard result"),
    COMPLEX("Complex", "Complex number in a+bi form"),
    POLAR_COORDINATES("Polar", "Polar coordinates: modulus and angle"),
    DMS("DMS", "Degrees, minutes and seconds"),
    MIXED_FRACTION("Mixed", "Mixed fraction"),
    PERCENT("Percent", "Percentage"),
    FACTOR_INTEGER("Factors", "Prime factorization"),
    DIV_MOD("Quotient R", "Integer quotient and remainder"),
}
