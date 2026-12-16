package calcwin.tests

import calcwin.input.KeyAction
import calcwin.input.KeyCommand
import calcwin.input.KeypadKey
import calcwin.input.KeypadLayer
import calcwin.input.KeypadModel
import calcwin.input.Keymap
import calcwin.input.Parser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KeymapAndKeypadTest {
    private fun key(id: String): KeypadKey = KeypadModel.keys.first { it.id == id }

    private fun insertText(id: String, layer: KeypadLayer): String =
        (KeypadModel.actionFor(key(id), layer) as KeyAction.Insert).text

    @Test
    fun `physical keyboard bindings`() {
        assertEquals(KeyCommand.EVALUATE, Keymap.resolve("Enter")?.command)
        assertEquals(KeyCommand.EVALUATE, Keymap.resolve("NumPadEnter")?.command)
        // Phase 2: '=' types an equation equals sign in the editor (Shift+= types '+'); Enter/EXE evaluates.
        assertNull(Keymap.resolve("Equals"))
        assertNull(Keymap.resolve("Equals", shift = true))
        assertEquals(KeyCommand.CLEAR_ALL, Keymap.resolve("Escape")?.command)
        assertEquals(KeyCommand.BACKSPACE, Keymap.resolve("Backspace")?.command)
        assertEquals(KeyCommand.DELETE, Keymap.resolve("Delete")?.command)
        assertEquals(KeyCommand.HISTORY_PREV, Keymap.resolve("DirectionUp")?.command)
        assertEquals(KeyCommand.HISTORY_NEXT, Keymap.resolve("DirectionDown")?.command)
        assertEquals(KeyCommand.COPY, Keymap.resolve("C", ctrl = true)?.command)
        assertEquals(KeyCommand.PASTE, Keymap.resolve("V", ctrl = true)?.command)
        assertEquals(KeyCommand.CUT, Keymap.resolve("X", ctrl = true)?.command)
        assertEquals(KeyCommand.SELECT_ALL, Keymap.resolve("A", ctrl = true)?.command)
        assertEquals(KeyCommand.UNDO, Keymap.resolve("Z", ctrl = true)?.command)
        assertEquals(KeyCommand.REDO, Keymap.resolve("Y", ctrl = true)?.command)
        assertEquals(KeyCommand.TOGGLE_HISTORY, Keymap.resolve("F2")?.command)
        assertEquals(KeyCommand.TOGGLE_THEME, Keymap.resolve("F3")?.command)
        assertEquals(KeyCommand.OPEN_DETAILS, Keymap.resolve("F9")?.command)
        assertEquals(KeyCommand.TOGGLE_CALC_TYPE, (KeypadModel.actionFor(key("s2d"), KeypadLayer.MAIN) as KeyAction.Command).command)
        assertNull(Keymap.resolve("Enter", ctrl = true))
        assertNull(Keymap.resolve("Q"))
    }

    @Test
    fun `direct text characters cover digits operators and letters`() {
        "0123456789".forEach { assertTrue(Keymap.isDirectText(it), "digit $it") }
        "+-*/^()!,.".forEach { assertTrue(Keymap.isDirectText(it), "operator $it") }
        ('a'..'z').forEach { assertTrue(Keymap.isDirectText(it), "letter $it") }
        ('A'..'Z').forEach { assertTrue(Keymap.isDirectText(it), "letter $it") }
        assertTrue(Keymap.isDirectText('%'))
        assertTrue(Keymap.isDirectText('='))
        assertTrue(Keymap.isDirectText('∠'))
        assertTrue(!Keymap.isDirectText('?'))
    }

    @Test
    fun `editor native clipboard commands are delegated to the text field`() {
        assertTrue(Keymap.editorNativeCommands.contains(KeyCommand.COPY))
        assertTrue(Keymap.editorNativeCommands.contains(KeyCommand.PASTE))
        assertTrue(Keymap.editorNativeCommands.contains(KeyCommand.CUT))
        assertTrue(Keymap.editorNativeCommands.contains(KeyCommand.SELECT_ALL))
        assertTrue(Keymap.editorNativeCommands.contains(KeyCommand.UNDO))
        assertTrue(Keymap.editorNativeCommands.contains(KeyCommand.REDO))
        assertTrue(!Keymap.editorNativeCommands.contains(KeyCommand.EVALUATE))
    }

    @Test
    fun `keypad grid shape and layers`() {
        assertEquals(8, KeypadModel.rows.size)
        KeypadModel.rows.forEach { row -> assertEquals(6, row.size) }
        assertEquals(48, KeypadModel.keys.size)
        assertEquals(48, KeypadModel.keys.map { it.id }.toSet().size)
        KeypadLayer.entries.forEach { layer ->
            KeypadModel.keys.forEach { k -> assertTrue(KeypadModel.labelFor(k, layer).isNotBlank(), "empty label for ${k.id} in $layer") }
        }
        assertEquals("SHIFT", KeypadModel.labelFor(key("shift"), KeypadLayer.SHIFT))
        assertEquals(KeyCommand.TOGGLE_SHIFT, (KeypadModel.actionFor(key("shift"), KeypadLayer.MAIN) as KeyAction.Command).command)
        assertEquals(KeyCommand.TOGGLE_ALPHA, (KeypadModel.actionFor(key("alpha"), KeypadLayer.MAIN) as KeyAction.Command).command)
    }

    @Test
    fun `keypad action mapping per layer`() {
        assertEquals("sin(", insertText("sin", KeypadLayer.MAIN))
        assertEquals("asin(", insertText("sin", KeypadLayer.SHIFT))
        assertEquals("a", insertText("sin", KeypadLayer.ALPHA))
        assertEquals("cos(", insertText("cos", KeypadLayer.MAIN))
        assertEquals("acos(", insertText("cos", KeypadLayer.SHIFT))
        assertEquals("b", insertText("cos", KeypadLayer.ALPHA))
        assertEquals("sqrt(", insertText("sqrt", KeypadLayer.MAIN))
        assertEquals("cbrt(", insertText("sqrt", KeypadLayer.SHIFT))
        assertEquals("^2", insertText("pow2", KeypadLayer.MAIN))
        assertEquals("^3", insertText("pow2", KeypadLayer.SHIFT))
        assertEquals("/", insertText("divide", KeypadLayer.MAIN))
        assertEquals(" div ", insertText("divide", KeypadLayer.SHIFT))
        assertEquals("7", insertText("7", KeypadLayer.MAIN))
        assertEquals("o", insertText("7", KeypadLayer.ALPHA))
        assertEquals("Ans", insertText("ans", KeypadLayer.MAIN))
        assertEquals("y", insertText("ans", KeypadLayer.ALPHA))
        assertEquals("PreAns", insertText("preans", KeypadLayer.MAIN))
        assertEquals("z", insertText("preans", KeypadLayer.ALPHA))
        assertEquals("e", insertText("euler", KeypadLayer.MAIN))
        assertEquals("i", insertText("euler", KeypadLayer.SHIFT))
        assertEquals("π", KeypadModel.labelFor(key("pi"), KeypadLayer.MAIN))
        assertEquals("pi", insertText("pi", KeypadLayer.MAIN))
        assertEquals("∞", insertText("pi", KeypadLayer.SHIFT))
        // Phase 2 keypad polish: '=' inserts an equation equals sign, EXE evaluates, ',' inserts an argument separator.
        assertEquals("=", insertText("equals", KeypadLayer.MAIN))
        assertEquals("=", insertText("equals", KeypadLayer.SHIFT))
        assertEquals("=", insertText("equals", KeypadLayer.ALPHA))
        assertEquals(",", insertText("comma", KeypadLayer.MAIN))
        assertEquals(KeyCommand.EVALUATE, (KeypadModel.actionFor(key("execute"), KeypadLayer.MAIN) as KeyAction.Command).command)
        assertEquals(KeyCommand.EVALUATE, (KeypadModel.actionFor(key("execute"), KeypadLayer.SHIFT) as KeyAction.Command).command)
        assertEquals(KeyCommand.EVALUATE, (KeypadModel.actionFor(key("execute"), KeypadLayer.ALPHA) as KeyAction.Command).command)
        assertEquals(KeyCommand.TOGGLE_CALC_TYPE, (KeypadModel.actionFor(key("s2d"), KeypadLayer.MAIN) as KeyAction.Command).command)
        assertEquals(KeyCommand.CLEAR_ALL, (KeypadModel.actionFor(key("ac"), KeypadLayer.MAIN) as KeyAction.Command).command)
        assertEquals(KeyCommand.BACKSPACE, (KeypadModel.actionFor(key("del"), KeypadLayer.MAIN) as KeyAction.Command).command)
        // The old duplicate History/Theme keys were replaced by ',' and S⇌D.
        assertTrue(KeypadModel.keys.none { it.id == "history" || it.id == "theme" || it.id == "imaginary" })
        assertTrue(KeypadModel.keys.any { it.id == "comma" })
        assertTrue(KeypadModel.keys.any { it.id == "s2d" })
        assertTrue(KeypadModel.keys.any { it.id == "execute" })
    }

    @Test
    fun `secondary legends are declared for shift and alpha`() {
        val sin = key("sin")
        assertEquals("sin", sin.mainLabel)
        assertEquals("sin(", insertText("sin", KeypadLayer.MAIN))
        assertEquals("sin⁻¹", sin.shiftLabel)
        assertEquals("a", sin.alphaLabel)
        val euler = key("euler")
        assertEquals("e", euler.mainLabel)
        assertEquals("i", euler.shiftLabel)
        assertEquals("n", euler.alphaLabel)
        val divide = key("divide")
        assertEquals("÷", divide.mainLabel)
        assertEquals("div", divide.shiftLabel)
        assertEquals("r", divide.alphaLabel)
        // Keys without secondary legends keep the main label in both layers (rendered as blank legend slots).
        val seven = key("7")
        assertEquals("7", seven.mainLabel)
        assertEquals("gcd(", seven.shiftLabel)
        assertEquals("o", seven.alphaLabel)
        val plus = key("plus")
        assertEquals("+", plus.mainLabel)
        assertEquals("+", plus.shiftLabel)
        assertEquals("+", plus.alphaLabel)
    }

    @Test
    fun `alpha layer covers variables a to z except constants e and i`() {
        val alphaLetters = KeypadModel.keys
            .filter { it.toggle == null }
            .mapNotNull { k ->
                val label = k.alphaLabel
                if (label.length == 1 && label[0] in 'a'..'z' && label != k.mainLabel) label[0] else null
            }
            .toSet()
        val expected = (('a'..'z').toSet() - setOf('e', 'i'))
        assertEquals(expected, alphaLetters)
        assertEquals(24, alphaLetters.size)
        assertTrue(KeypadModel.allInsertTexts().isNotEmpty())
    }

    @Test
    fun `keypad sequences build parseable expressions`() {
        fun seq(vararg parts: Pair<String, KeypadLayer>): String = parts.joinToString("") { (id, layer) -> insertText(id, layer) }

        val expressions = listOf(
            seq("2" to KeypadLayer.MAIN, "multiply" to KeypadLayer.MAIN, "3" to KeypadLayer.MAIN),
            seq("sin" to KeypadLayer.MAIN, "3" to KeypadLayer.MAIN, "0" to KeypadLayer.MAIN, "rparen" to KeypadLayer.MAIN),
            seq("7" to KeypadLayer.MAIN, "divide" to KeypadLayer.SHIFT, "2" to KeypadLayer.MAIN),
            seq("7" to KeypadLayer.MAIN, "divide" to KeypadLayer.MAIN, "2" to KeypadLayer.MAIN),
            seq("sqrt" to KeypadLayer.MAIN, "2" to KeypadLayer.MAIN, "rparen" to KeypadLayer.MAIN),
            seq("sqrt" to KeypadLayer.SHIFT, "2" to KeypadLayer.MAIN, "7" to KeypadLayer.MAIN, "rparen" to KeypadLayer.MAIN),
            seq("5" to KeypadLayer.MAIN, "0" to KeypadLayer.MAIN, "percent" to KeypadLayer.MAIN),
            seq("3" to KeypadLayer.MAIN, "factorial" to KeypadLayer.MAIN),
            seq("x" to KeypadLayer.MAIN, "pow2" to KeypadLayer.MAIN),
            seq("sin" to KeypadLayer.MAIN, "3" to KeypadLayer.MAIN, "0" to KeypadLayer.MAIN, "rparen" to KeypadLayer.MAIN, "pow2" to KeypadLayer.MAIN),
            seq("sin" to KeypadLayer.ALPHA, "plus" to KeypadLayer.MAIN, "cos" to KeypadLayer.ALPHA),
            seq("pi" to KeypadLayer.MAIN),
            seq("ans" to KeypadLayer.MAIN, "plus" to KeypadLayer.MAIN, "1" to KeypadLayer.MAIN),
            seq("euler" to KeypadLayer.MAIN, "pow" to KeypadLayer.MAIN, "2" to KeypadLayer.MAIN),
            seq("abs" to KeypadLayer.MAIN, "minus" to KeypadLayer.MAIN, "3" to KeypadLayer.MAIN, "rparen" to KeypadLayer.MAIN),
        )
        expressions.forEach { expr ->
            assertNotNull(Parser.parse(expr), "should parse: $expr")
        }
        // A recognizable one builds the intended expression tree.
        assertEquals("sin(30)", seq("sin" to KeypadLayer.MAIN, "3" to KeypadLayer.MAIN, "0" to KeypadLayer.MAIN, "rparen" to KeypadLayer.MAIN))
        assertEquals("7 div 2", seq("7" to KeypadLayer.MAIN, "divide" to KeypadLayer.SHIFT, "2" to KeypadLayer.MAIN))
        assertEquals("50%", seq("5" to KeypadLayer.MAIN, "0" to KeypadLayer.MAIN, "percent" to KeypadLayer.MAIN))
    }
}
