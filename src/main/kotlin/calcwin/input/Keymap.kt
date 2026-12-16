package calcwin.input

/** Keyboard layers on the on-screen keypad (main / SHIFT / ALPHA). */
enum class KeypadLayer(val label: String) {
    MAIN("Main"),
    SHIFT("Shift"),
    ALPHA("Alpha"),
}

enum class KeyCommand {
    EVALUATE,
    CLEAR_ALL,
    BACKSPACE,
    DELETE,
    CURSOR_LEFT,
    CURSOR_RIGHT,
    HISTORY_PREV,
    HISTORY_NEXT,
    COPY,
    PASTE,
    CUT,
    SELECT_ALL,
    UNDO,
    REDO,
    TOGGLE_HISTORY,
    TOGGLE_THEME,
    TOGGLE_SHIFT,
    TOGGLE_ALPHA,
    TOGGLE_CALC_TYPE,
    OPEN_DETAILS,
}

sealed interface KeyAction {
    data class Insert(val text: String) : KeyAction
    data class Command(val command: KeyCommand) : KeyAction
}

/**
 * Physical Windows keyboard bindings.
 *
 * Printable characters (digits, operators, parentheses, letters, and '=') are
 * handled by the focused text editor and are listed in [directTextCharacters];
 * the bindings below are the command keys intercepted by the window key handler.
 * Phase 2: '=' inserts an equation equals sign (Enter still evaluates); the
 * on-screen keypad therefore has separate '=' (insert) and EXE (evaluate) keys.
 */
data class PhysicalBinding(
    val key: String,
    val ctrl: Boolean = false,
    val shift: Boolean = false,
    val alt: Boolean = false,
    val command: KeyCommand,
    val description: String,
)

object Keymap {
    /** Characters typed directly into the expression editor on the physical keyboard. */
    val directTextCharacters: Set<Char> = buildSet {
        addAll("0123456789.+-*/^()!%=∠,".toList())
        addAll(('a'..'z').toList())
        addAll(('A'..'Z').toList())
    }

    val physicalBindings: List<PhysicalBinding> = listOf(
        PhysicalBinding("Enter", command = KeyCommand.EVALUATE, description = "Evaluate expression"),
        PhysicalBinding("NumPadEnter", command = KeyCommand.EVALUATE, description = "Evaluate expression (numpad)"),
        PhysicalBinding("Escape", command = KeyCommand.CLEAR_ALL, description = "Clear input and result (AC)"),
        PhysicalBinding("Backspace", command = KeyCommand.BACKSPACE, description = "Delete character before cursor"),
        PhysicalBinding("Delete", command = KeyCommand.DELETE, description = "Delete character after cursor"),
        PhysicalBinding("DirectionUp", command = KeyCommand.HISTORY_PREV, description = "Recall previous history entry"),
        PhysicalBinding("DirectionDown", command = KeyCommand.HISTORY_NEXT, description = "Recall next history entry"),
        PhysicalBinding("DirectionLeft", command = KeyCommand.CURSOR_LEFT, description = "Move cursor left"),
        PhysicalBinding("DirectionRight", command = KeyCommand.CURSOR_RIGHT, description = "Move cursor right"),
        PhysicalBinding("C", ctrl = true, command = KeyCommand.COPY, description = "Copy selection"),
        PhysicalBinding("V", ctrl = true, command = KeyCommand.PASTE, description = "Paste"),
        PhysicalBinding("X", ctrl = true, command = KeyCommand.CUT, description = "Cut selection"),
        PhysicalBinding("A", ctrl = true, command = KeyCommand.SELECT_ALL, description = "Select all input"),
        PhysicalBinding("Z", ctrl = true, command = KeyCommand.UNDO, description = "Undo text edit"),
        PhysicalBinding("Y", ctrl = true, command = KeyCommand.REDO, description = "Redo text edit"),
        PhysicalBinding("F2", command = KeyCommand.TOGGLE_HISTORY, description = "Show/hide history panel"),
        PhysicalBinding("F3", command = KeyCommand.TOGGLE_THEME, description = "Toggle dark/light theme"),
        PhysicalBinding("F9", command = KeyCommand.OPEN_DETAILS, description = "Open expression details"),
    )

    fun resolve(
        key: String,
        ctrl: Boolean = false,
        shift: Boolean = false,
        alt: Boolean = false,
    ): PhysicalBinding? = physicalBindings.firstOrNull {
        it.key == key && it.ctrl == ctrl && it.shift == shift && it.alt == alt
    }

    fun isDirectText(character: Char): Boolean = character in directTextCharacters

    /** Bindings that the text editor itself handles (copy/paste/cut/select-all/undo/redo). */
    val editorNativeCommands: Set<KeyCommand> = setOf(
        KeyCommand.COPY,
        KeyCommand.PASTE,
        KeyCommand.CUT,
        KeyCommand.SELECT_ALL,
        KeyCommand.UNDO,
        KeyCommand.REDO,
    )
}

/**
 * A key on the on-screen keypad. Each key carries a main, Shift and Alpha
 * legend/action; layer toggle keys keep the same action in every layer.
 */
data class KeypadKey(
    val id: String,
    val mainLabel: String,
    val shiftLabel: String = mainLabel,
    val alphaLabel: String = mainLabel,
    val mainAction: KeyAction,
    val shiftAction: KeyAction = mainAction,
    val alphaAction: KeyAction = mainAction,
    val toggle: KeyCommand? = null,
)

/**
 * On-screen keypad layout: 8 rows × 6 columns, Main / Shift / Alpha layers.
 * Shift is one-shot (UI resets it after one key); Alpha is latching.
 * In the Alpha layer, function keys and the top digit keys produce variables
 * a–z; e and i stay constants (Euler / imaginary unit).
 */
object KeypadModel {
    private fun ins(
        id: String,
        label: String,
        text: String,
        shiftLabel: String = label,
        shiftText: String = text,
        alphaLabel: String = label,
        alphaText: String = text,
    ): KeypadKey = KeypadKey(
        id = id,
        mainLabel = label,
        shiftLabel = shiftLabel,
        alphaLabel = alphaLabel,
        mainAction = KeyAction.Insert(text),
        shiftAction = KeyAction.Insert(shiftText),
        alphaAction = KeyAction.Insert(alphaText),
    )

    private fun cmd(
        id: String,
        label: String,
        command: KeyCommand,
        shiftLabel: String = label,
        alphaLabel: String = label,
    ): KeypadKey = KeypadKey(
        id = id,
        mainLabel = label,
        shiftLabel = shiftLabel,
        alphaLabel = alphaLabel,
        mainAction = KeyAction.Command(command),
        shiftAction = KeyAction.Command(command),
        alphaAction = KeyAction.Command(command),
    )

    private fun toggle(id: String, label: String, command: KeyCommand): KeypadKey = KeypadKey(
        id = id,
        mainLabel = label,
        shiftLabel = label,
        alphaLabel = label,
        mainAction = KeyAction.Command(command),
        shiftAction = KeyAction.Command(command),
        alphaAction = KeyAction.Command(command),
        toggle = command,
    )

    val rows: List<List<KeypadKey>> = listOf(
        listOf(
            toggle("shift", "SHIFT", KeyCommand.TOGGLE_SHIFT),
            toggle("alpha", "ALPHA", KeyCommand.TOGGLE_ALPHA),
            ins("lparen", "(", "(", shiftLabel = ")", shiftText = ")"),
            ins("rparen", ")", ")", shiftLabel = "(", shiftText = "("),
            cmd("del", "DEL", KeyCommand.BACKSPACE),
            cmd("ac", "AC", KeyCommand.CLEAR_ALL),
        ),
        listOf(
            ins("sin", "sin", "sin(", "sin⁻¹", "asin(", "a", "a"),
            ins("cos", "cos", "cos(", "cos⁻¹", "acos(", "b", "b"),
            ins("tan", "tan", "tan(", "tan⁻¹", "atan(", "c", "c"),
            ins("ln", "ln", "ln(", "eˣ", "exp(", "d", "d"),
            ins("log", "log", "log(", "10ˣ", "10^(", "f", "f"),
            ins("sqrt", "√", "sqrt(", "∛", "cbrt(", "g", "g"),
        ),
        listOf(
            ins("pow2", "x²", "^2", "x³", "^3", "h", "h"),
            ins("pow", "xʸ", "^", "ʸ√", "^(1/", "j", "j"),
            ins("recip", "1/x", "1/(", "x⁻¹", "^-1", "k", "k"),
            ins("abs", "|x|", "abs(", "x!", "!", "l", "l"),
            ins("pi", "π", "pi", "∞", "∞", "m", "m"),
            ins("euler", "e", "e", "i", "i", "n", "n"),
        ),
        listOf(
            ins("7", "7", "7", "gcd(", "gcd(", "o", "o"),
            ins("8", "8", "8", "lcm(", "lcm(", "p", "p"),
            ins("9", "9", "9", "mod(", "mod(", "q", "q"),
            ins("divide", "÷", "/", "div", " div ", "r", "r"),
            ins("percent", "%", "%", "%", "%", "s", "s"),
            ins("factorial", "!", "!", "n!", "factorial(", "t", "t"),
        ),
        listOf(
            ins("4", "4", "4", "nCr(", "nCr(", "u", "u"),
            ins("5", "5", "5", "nPr(", "nPr(", "v", "v"),
            ins("6", "6", "6", "round(", "round(", "w", "w"),
            ins("multiply", "×", "*", "×", "*", "x", "x"),
            ins("ans", "Ans", "Ans", "Ans", "Ans", "y", "y"),
            ins("preans", "PreAns", "PreAns", "PreAns", "PreAns", "z", "z"),
        ),
        listOf(
            ins("1", "1", "1", "min(", "min(", "1", "1"),
            ins("2", "2", "2", "max(", "max(", "2", "2"),
            ins("3", "3", "3", "floor(", "floor(", "3", "3"),
            ins("minus", "−", "-", "−", "-", "−", "-"),
            ins("x", "x", "x", "x", "x", "x", "x"),
            ins("y", "y", "y", "y", "y", "y", "y"),
        ),
        listOf(
            ins("0", "0", "0", "0", "0", "0", "0"),
            ins("dot", ".", ".", ".", ".", ".", "."),
            ins("equals", "=", "="),
            ins("plus", "+", "+", "+", "+", "+", "+"),
            ins("z", "z", "z", "z", "z", "z", "z"),
            cmd("execute", "EXE", KeyCommand.EVALUATE),
        ),
        listOf(
            cmd("left", "←", KeyCommand.CURSOR_LEFT),
            cmd("right", "→", KeyCommand.CURSOR_RIGHT),
            cmd("up", "↑", KeyCommand.HISTORY_PREV),
            cmd("down", "↓", KeyCommand.HISTORY_NEXT),
            ins("comma", ",", ","),
            cmd("s2d", "S⇌D", KeyCommand.TOGGLE_CALC_TYPE),
        ),
    )

    val keys: List<KeypadKey> = rows.flatten()

    fun labelFor(key: KeypadKey, layer: KeypadLayer): String = when (layer) {
        KeypadLayer.MAIN -> key.mainLabel
        KeypadLayer.SHIFT -> key.shiftLabel
        KeypadLayer.ALPHA -> key.alphaLabel
    }

    fun actionFor(key: KeypadKey, layer: KeypadLayer): KeyAction {
        val toggle = key.toggle
        if (toggle != null) return KeyAction.Command(toggle)
        return when (layer) {
            KeypadLayer.MAIN -> key.mainAction
            KeypadLayer.SHIFT -> key.shiftAction
            KeypadLayer.ALPHA -> key.alphaAction
        }
    }

    /** All insertable text snippets across layers (useful for parser sanity tests). */
    fun allInsertTexts(): List<String> = keys.flatMap { key ->
        listOf(key.mainAction, key.shiftAction, key.alphaAction)
            .filterIsInstance<KeyAction.Insert>()
            .map { it.text }
    }
}
