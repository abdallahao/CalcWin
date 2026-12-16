package calcwin.ui

/** Top mode bar entries (Phase 2). */
enum class CalculatorMode(val label: String) {
    COMPUTE("COMPUTE"),
    COMPLEX("COMPLEX"),
    MATRIX("MATRIX"),
    VECTOR("VECTOR"),
    STAT("STAT"),
    BASE_N("BASE-N"),
    TABLE("TABLE"),
    GRAPH("GRAPH"),
    SCRIPT("SCRIPT"),
}

/** Quick tool dialogs available from the top bar. */
enum class ToolPanel(val label: String) {
    UNITS("Units"),
    CONSTANTS("Constants"),
    FUNCTIONS("Functions"),
}

/** Input surface for COMPUTE/COMPLEX: the fast linear text editor or the interactive 2D canvas. */
enum class InputMode(val label: String) {
    TEXT("Text"),
    TWO_D("2D"),
}
