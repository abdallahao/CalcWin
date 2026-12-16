package calcwin.math

/** Configuration for a single evaluation. */
data class EvalConfig(
    val angleMode: AngleMode = AngleMode.DEG,
    val calcType: CalcType = CalcType.SYMBOLIC,
    val outputFormat: OutputFormat = OutputFormat.NORMAL,
    /** Non-null only in BASE-N mode: integer results are formatted in this base/bit width. */
    val baseN: BaseNConfig? = null,
)
