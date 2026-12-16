package calcwin.math

/** A result rendered both as plain text (history/copy) and LaTeX (JLaTeXMath). */
data class FormattedResult(
    val text: String,
    val latex: String,
    val rawSymja: String? = null,
)

/** Outcome of one evaluation. Never throws for user-facing errors. */
data class EvalOutcome(
    val ok: Boolean,
    val result: FormattedResult? = null,
    val error: String? = null,
    val timedOut: Boolean = false,
    val cancelled: Boolean = false,
) {
    companion object {
        fun success(result: FormattedResult): EvalOutcome = EvalOutcome(ok = true, result = result)

        fun failure(
            message: String,
            timedOut: Boolean = false,
            cancelled: Boolean = false,
        ): EvalOutcome = EvalOutcome(
            ok = false,
            error = message,
            timedOut = timedOut,
            cancelled = cancelled,
        )
    }
}
