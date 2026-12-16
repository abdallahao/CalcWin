package calcwin.tests

import calcwin.input.BinaryOp
import calcwin.input.MathNode
import calcwin.input.Parser
import calcwin.input.PostfixOp
import calcwin.input.TreeText
import calcwin.input.TwoDEditor
import calcwin.input.TwoDLayout
import calcwin.input.TwoDNode
import calcwin.input.TwoDSlotNode
import calcwin.input.TwoDStructureKind
import calcwin.input.TwoDStructureNode
import calcwin.input.TwoDTemplate
import calcwin.input.UnaryOp
import calcwin.math.EvalConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Phase 3 interactive 2D editor model tests: editing, caret movement, geometric
 * navigation, template insertion (all 12 templates), nesting, validation, text↔AST
 * round-trips, `loadFromText`, `focusAt`, `clear` and engine evaluation of
 * materialized ASTs.
 */
class TwoDEditorTest {
    // ------------------------------------------------------------ helpers

    private val fakeMeasure: (String, Float) -> Pair<Float, Float> = { text, font ->
        (text.length * 0.55f * font) to (font * 1.25f)
    }

    private fun ed() = TwoDEditor()

    private fun TwoDEditor.lay(fontPx: Float = 20f): TwoDLayout = layout(fakeMeasure, fontPx)

    /** Focuses the slot at [index] in navigation order and appends [text] (caret at end). */
    private fun TwoDEditor.put(index: Int, text: String) {
        val id = slotIds()[index]
        assertTrue(focusSlot(id), "slot index $index (id $id) must exist")
        insertText(text)
    }

    private fun num(raw: String) = MathNode.Number(raw)
    private fun sym(name: String) = MathNode.Symbol(name)
    private fun call(name: String, vararg args: MathNode) = MathNode.Call(name, args.toList())
    private fun bin(op: BinaryOp, left: MathNode, right: MathNode) = MathNode.Binary(op, left, right)
    private fun neg(x: MathNode) = MathNode.Unary(UnaryOp.NEG, x)
    private fun mat(vararg rows: List<MathNode>) = MathNode.Matrix(rows.toList())

    private fun structure(editor: TwoDEditor): TwoDStructureNode {
        val root = editor.root
        assertTrue(root is TwoDStructureNode, "expected a structure root, got $root")
        return root as TwoDStructureNode
    }

    private fun assertRoundTrip(editor: TwoDEditor, message: String = "") {
        val ast = editor.toAst()
        assertNotNull(ast, "$message: toAst() returned null (validation: ${editor.validationError()})")
        val text = editor.toText()
        assertEquals(ast, Parser.parse(text), "$message: Parser.parse(toText()) must equal toAst() for '$text'")
    }

    // ------------------------------------------------------------ initial state

    @Test
    fun `fresh editor is a single empty focused root slot`() {
        val e = ed()
        assertEquals(0L, e.revision)
        assertTrue(e.isEmpty)
        val root = e.root
        assertTrue(root is TwoDSlotNode, "root should be a slot")
        root as TwoDSlotNode
        assertEquals("", root.text)
        assertEquals(listOf(root.id), e.slotIds())
        assertEquals(root.id, e.focusedSlotId)
        assertEquals(0, e.focusedCaretIndex)
        assertEquals("", e.focusedSlotText)
        assertEquals("", e.toText())
        assertNull(e.toAst())
        assertEquals("Fill in all placeholders", e.validationError())
        assertEquals(1, e.slots().size)
    }

    @Test
    fun `initialText builds the tree without bumping revision`() {
        val fraction = TwoDEditor("1/2")
        assertEquals(0L, fraction.revision)
        assertEquals(TwoDStructureKind.FRACTION, structure(fraction).kind)
        assertEquals(listOf("1", "2"), fraction.slots().map { it.text })
        assertEquals(listOf("1", "2"), fraction.slotIds().map { fraction.slotText(it) })
        assertEquals(fraction.slotIds()[0], fraction.focusedSlotId)
        assertEquals(1, fraction.focusedCaretIndex)
        assertEquals("(1)/(2)", fraction.toText())
        assertEquals(bin(BinaryOp.DIV, num("1"), num("2")), fraction.toAst())
        assertFalse(fraction.isEmpty)

        val complex = TwoDEditor("x^2 + 1")
        assertFalse(complex.isEmpty)
        assertEquals("x^2 + 1", complex.focusedSlotText)
        assertEquals(7, complex.focusedCaretIndex)
        assertEquals(bin(BinaryOp.ADD, bin(BinaryOp.POW, sym("x"), num("2")), num("1")), complex.toAst())
        assertRoundTrip(complex, "initialText complex")

        val blank = TwoDEditor("   ")
        assertTrue(blank.isEmpty)
        assertEquals("", blank.toText())
        assertNull(blank.toAst())

        val broken = TwoDEditor("1++")
        assertFalse(broken.isEmpty)
        assertEquals("1++", broken.focusedSlotText)
        assertNull(broken.toAst())
        assertTrue(broken.validationError()!!.startsWith("Invalid expression in slot"))
        assertRoundTripSafe(broken)

        val sum = TwoDEditor("sum(k^2, k, 1, 5)")
        assertEquals(TwoDStructureKind.SUM, structure(sum).kind)
        assertEquals("k", structure(sum).varName)
        assertEquals("1", sum.focusedSlotText) // lower bound is first in fill order
        assertEquals(1, sum.focusedCaretIndex)
        assertRoundTrip(sum, "initialText sum")
    }

    /** For an invalid editor: toAst is null and toText keeps the raw text. */
    private fun assertRoundTripSafe(editor: TwoDEditor) {
        assertNull(editor.toAst())
        assertNotNull(editor.validationError())
    }

    // ------------------------------------------------------------ typing & caret

    @Test
    fun `insertText builds slot text at the caret`() {
        val e = ed()
        e.insertText("12")
        e.insertText("+")
        e.insertText("3")
        assertEquals("12+3", e.focusedSlotText)
        assertEquals(4, e.focusedCaretIndex)
        assertEquals(bin(BinaryOp.ADD, num("12"), num("3")), e.toAst())
        assertNull(e.validationError())
        assertEquals(3L, e.revision)

        // Digits, letters, operators, parentheses, '.', spaces and 'π' all insert verbatim.
        val f = ed()
        f.insertText("x*(y+1)")
        assertEquals("x*(y+1)", f.focusedSlotText)
        assertEquals(bin(BinaryOp.MUL, sym("x"), bin(BinaryOp.ADD, sym("y"), num("1"))), f.toAst())

        val g = ed()
        g.insertText("1.5")
        assertEquals(num("1.5"), g.toAst())
        g.insertText(" + 2π")
        assertEquals(bin(BinaryOp.ADD, num("1.5"), bin(BinaryOp.IMPLICIT_MUL, num("2"), sym("pi"))), g.toAst())
        assertRoundTrip(g, "unicode/space input")

        // A comma is valid inside a matrix literal slot (the parser handles the braces).
        val h = ed()
        h.insertText("{1, 2}")
        assertEquals(mat(listOf(num("1"), num("2"))), h.toAst())
        assertRoundTrip(h, "matrix literal in slot")
    }

    @Test
    fun `insertText inserts in the middle of the slot`() {
        val e = ed()
        e.insertText("12")
        e.moveLeft() // caret 1
        assertEquals(1, e.focusedCaretIndex)
        e.insertText("+")
        assertEquals("1+2", e.focusedSlotText)
        assertEquals(2, e.focusedCaretIndex)
        assertEquals(bin(BinaryOp.ADD, num("1"), num("2")), e.toAst())
        // Empty text is a no-op and does not bump revision.
        val rev = e.revision
        e.insertText("")
        assertEquals(rev, e.revision)
        assertEquals("1+2", e.focusedSlotText)
    }

    @Test
    fun `caret moves within the slot and stops at its ends`() {
        val e = ed()
        e.insertText("abc")
        assertEquals(3, e.focusedCaretIndex)
        e.moveLeft()
        assertEquals(2, e.focusedCaretIndex)
        e.moveLeft()
        assertEquals(1, e.focusedCaretIndex)
        e.moveLeft()
        assertEquals(0, e.focusedCaretIndex)
        // At the start of the only slot: stays put, no revision bump.
        val atStart = e.revision
        e.moveLeft()
        assertEquals(0, e.focusedCaretIndex)
        assertEquals(atStart, e.revision)
        e.moveRight()
        assertEquals(1, e.focusedCaretIndex)
        e.moveRight()
        assertEquals(2, e.focusedCaretIndex)
        e.moveRight()
        assertEquals(3, e.focusedCaretIndex)
        val atEnd = e.revision
        e.moveRight()
        assertEquals(3, e.focusedCaretIndex)
        assertEquals(atEnd, e.revision)
    }

    @Test
    fun `backspace and deleteForward edit text and delete at the caret`() {
        val e = ed()
        e.insertText("123")
        e.backspace()
        assertEquals("12", e.focusedSlotText)
        assertEquals(2, e.focusedCaretIndex)
        e.moveLeft() // caret 1, between '1' and '2'
        e.backspace() // deletes '1' before the caret
        assertEquals("2", e.focusedSlotText)
        assertEquals(0, e.focusedCaretIndex)
        e.deleteForward() // deletes the remaining '2'
        assertEquals("", e.focusedSlotText)
        assertEquals(0, e.focusedCaretIndex)

        // Delete forward in the middle.
        e.insertText("abc")
        e.moveLeft()
        e.moveLeft()
        e.moveLeft()
        e.insertText("X") // "Xabc", caret 1
        assertEquals("Xabc", e.focusedSlotText)
        e.deleteForward()
        assertEquals("Xbc", e.focusedSlotText)
        assertEquals(1, e.focusedCaretIndex)

        // No-ops at the boundaries of a lone non-empty slot.
        val f = ed()
        f.insertText("abc")
        val rev = f.revision
        f.deleteForward() // caret 3 == length, no next slot
        assertEquals("abc", f.focusedSlotText)
        assertEquals(rev, f.revision)
        f.moveLeft()
        f.moveLeft()
        f.moveLeft()
        val revStart = f.revision
        f.backspace() // caret 0, text non-empty, no previous slot
        assertEquals("abc", f.focusedSlotText)
        assertEquals(revStart, f.revision)

        val empty = ed()
        val emptyRev = empty.revision
        empty.backspace()
        empty.deleteForward()
        assertEquals(emptyRev, empty.revision)
    }

    @Test
    fun `left and right cross slot boundaries in fill order`() {
        val e = ed()
        e.insertText("12")
        e.applyTemplate(TwoDTemplate.FRACTION) // num "12", den "", focus den
        val ids = e.slotIds()
        val numId = ids[0]
        val denId = ids[1]
        assertEquals(denId, e.focusedSlotId)
        e.insertText("3") // den "3", caret 1
        e.moveLeft() // caret 0 within den
        assertEquals(denId, e.focusedSlotId)
        assertEquals(0, e.focusedCaretIndex)
        e.moveLeft() // to numerator, caret at end
        assertEquals(numId, e.focusedSlotId)
        assertEquals(2, e.focusedCaretIndex)
        assertEquals("12", e.focusedSlotText)
        e.moveRight() // at end of numerator → denominator, caret 0
        assertEquals(denId, e.focusedSlotId)
        assertEquals(0, e.focusedCaretIndex)
        e.moveRight() // inside "3" → caret 1
        assertEquals(1, e.focusedCaretIndex)
        e.moveRight() // at end, last slot → stays
        assertEquals(denId, e.focusedSlotId)
        assertEquals(1, e.focusedCaretIndex)

        // Sum fill order: lower → upper → integrand.
        val s = ed()
        s.applyTemplate(TwoDTemplate.SUM)
        val sumIds = s.slotIds()
        assertEquals(3, sumIds.size)
        assertEquals(sumIds[0], s.focusedSlotId) // lower
        s.moveRight()
        assertEquals(sumIds[1], s.focusedSlotId) // upper
        s.moveRight()
        assertEquals(sumIds[2], s.focusedSlotId) // integrand
        s.moveLeft()
        assertEquals(sumIds[1], s.focusedSlotId)
        s.moveLeft()
        assertEquals(sumIds[0], s.focusedSlotId)

        // Limit fill order: target → expression.
        val l = ed()
        l.applyTemplate(TwoDTemplate.LIMIT)
        val limIds = l.slotIds()
        assertEquals(limIds[0], l.focusedSlotId) // target
        l.moveRight()
        assertEquals(limIds[1], l.focusedSlotId) // expression
        l.moveLeft()
        assertEquals(limIds[0], l.focusedSlotId)
    }

    // ------------------------------------------------------------ template insertion

    private data class TemplateSample(
        val template: TwoDTemplate,
        val kind: TwoDStructureKind,
        val slotCount: Int,
        val contentIndex: Int,
        val focusIndex: Int,
        val varName: String,
        val rows: Int,
        val cols: Int,
        val fills: List<String>,
        val expectedText: String,
        val expectedAst: MathNode,
    )

    private val samples: List<TemplateSample> = listOf(
        TemplateSample(
            TwoDTemplate.FRACTION, TwoDStructureKind.FRACTION, 2, 0, 1, "", 0, 0,
            listOf("1", "2"), "(1)/(2)", bin(BinaryOp.DIV, num("1"), num("2")),
        ),
        TemplateSample(
            TwoDTemplate.SQRT, TwoDStructureKind.SQRT, 1, 0, 0, "", 0, 0,
            listOf("x + 1"), "sqrt(x + 1)", call("sqrt", bin(BinaryOp.ADD, sym("x"), num("1"))),
        ),
        TemplateSample(
            TwoDTemplate.NTH_ROOT, TwoDStructureKind.NTH_ROOT, 2, 1, 0, "", 0, 0,
            listOf("3", "8"), "nthroot(3, 8)", call("nthroot", num("3"), num("8")),
        ),
        TemplateSample(
            TwoDTemplate.POWER, TwoDStructureKind.POWER, 2, 0, 1, "", 0, 0,
            listOf("x", "2"), "(x)^(2)", bin(BinaryOp.POW, sym("x"), num("2")),
        ),
        TemplateSample(
            TwoDTemplate.ABS, TwoDStructureKind.ABS, 1, 0, 0, "", 0, 0,
            listOf("-3"), "abs(-3)", call("abs", neg(num("3"))),
        ),
        TemplateSample(
            TwoDTemplate.INTEGRAL, TwoDStructureKind.INTEGRAL, 1, 0, 0, "x", 0, 0,
            listOf("x^2"), "integrate(x^2, x)", call("integrate", bin(BinaryOp.POW, sym("x"), num("2")), sym("x")),
        ),
        TemplateSample(
            TwoDTemplate.DEFINITE_INTEGRAL, TwoDStructureKind.DEFINITE_INTEGRAL, 3, 2, 0, "x", 0, 0,
            listOf("0", "3", "x^2"), "integrate(x^2, x, 0, 3)",
            call("integrate", bin(BinaryOp.POW, sym("x"), num("2")), sym("x"), num("0"), num("3")),
        ),
        TemplateSample(
            TwoDTemplate.SUM, TwoDStructureKind.SUM, 3, 2, 0, "k", 0, 0,
            listOf("1", "5", "k^2"), "sum(k^2, k, 1, 5)",
            call("sum", bin(BinaryOp.POW, sym("k"), num("2")), sym("k"), num("1"), num("5")),
        ),
        TemplateSample(
            TwoDTemplate.PRODUCT, TwoDStructureKind.PRODUCT, 3, 2, 0, "k", 0, 0,
            listOf("1", "5", "k"), "product(k, k, 1, 5)",
            call("product", sym("k"), sym("k"), num("1"), num("5")),
        ),
        TemplateSample(
            TwoDTemplate.LIMIT, TwoDStructureKind.LIMIT, 2, 1, 0, "x", 0, 0,
            listOf("0", "1/x"), "limit(1/x, x, 0)",
            call("limit", bin(BinaryOp.DIV, num("1"), sym("x")), sym("x"), num("0")),
        ),
        TemplateSample(
            TwoDTemplate.MATRIX_2X2, TwoDStructureKind.MATRIX, 4, 0, 0, "", 2, 2,
            listOf("1", "2", "3", "4"), "{{1, 2}, {3, 4}}",
            mat(listOf(num("1"), num("2")), listOf(num("3"), num("4"))),
        ),
        TemplateSample(
            TwoDTemplate.MATRIX_3X3, TwoDStructureKind.MATRIX, 9, 0, 0, "", 3, 3,
            listOf("1", "2", "3", "4", "5", "6", "7", "8", "9"), "{{1, 2, 3}, {4, 5, 6}, {7, 8, 9}}",
            mat(
                listOf(num("1"), num("2"), num("3")),
                listOf(num("4"), num("5"), num("6")),
                listOf(num("7"), num("8"), num("9")),
            ),
        ),
    )

    @Test
    fun `every template creates its structure and round-trips through the parser`() {
        assertEquals(TwoDTemplate.entries.size, samples.size, "every template must be covered")
        assertEquals(TwoDTemplate.entries.toSet(), samples.map { it.template }.toSet())
        for (s in samples) {
            val e = ed()
            assertEquals(1, e.slotIds().size)
            e.applyTemplate(s.template)
            val root = structure(e)
            assertEquals(s.kind, root.kind, "kind for ${s.template}")
            assertEquals(s.slotCount, e.slotIds().size, "slot count for ${s.template}")
            assertEquals(s.slotCount, root.children.size, "child count for ${s.template}")
            if (s.kind == TwoDStructureKind.MATRIX) {
                assertEquals(s.rows, root.rows, "rows for ${s.template}")
                assertEquals(s.cols, root.cols, "cols for ${s.template}")
            }
            if (s.varName.isNotEmpty()) {
                assertEquals(s.varName, root.varName, "fixed variable for ${s.template}")
            }
            // The pre-existing root slot keeps its id and becomes the content child.
            assertEquals(1, e.slotIds()[s.contentIndex], "content child id for ${s.template}")
            // Focus moves to the documented slot.
            assertEquals(e.slotIds()[s.focusIndex], e.focusedSlotId, "focus after ${s.template}")
            // Template on an empty root slot leaves every placeholder empty.
            assertTrue(e.slots().all { it.text.isEmpty() }, "all placeholders are empty right after ${s.template}")
            assertEquals("Fill in all placeholders", e.validationError(), "validation before filling ${s.template}")
            assertNull(e.toAst(), "toAst must be null while placeholders are empty for ${s.template}")
            // Fill slots in navigation order.
            s.fills.forEachIndexed { i, text -> e.put(i, text) }
            assertNull(e.validationError(), "validation after filling ${s.template}: ${e.validationError()}")
            assertEquals(s.expectedText, e.toText(), "toText for ${s.template}")
            assertEquals(s.expectedAst, e.toAst(), "toAst for ${s.template}")
            assertEquals(s.expectedAst, Parser.parse(e.toText()), "parse(toText()) for ${s.template}")
            assertRoundTrip(e, "template ${s.template}")
            // Every template is non-empty once applied.
            assertFalse(e.isEmpty, "isEmpty for ${s.template}")
        }
    }

    @Test
    fun `template insertion preserves the focused text as the content child`() {
        data class AfterSeven(
            val template: TwoDTemplate,
            val contentIndex: Int,
            val focusIndex: Int,
            val expectedText: String,
            val expectedValidation: String?,
        )

        val cases = listOf(
            AfterSeven(TwoDTemplate.FRACTION, 0, 1, "(7)/()", "Fill in all placeholders"),
            // sqrt, abs and the indefinite integral have a single editable slot (their
            // other parts are fixed), so carrying "7" over makes them complete.
            AfterSeven(TwoDTemplate.SQRT, 0, 0, "sqrt(7)", null),
            AfterSeven(TwoDTemplate.NTH_ROOT, 1, 0, "nthroot(, 7)", "Fill in all placeholders"),
            AfterSeven(TwoDTemplate.POWER, 0, 1, "(7)^()", "Fill in all placeholders"),
            AfterSeven(TwoDTemplate.ABS, 0, 0, "abs(7)", null),
            AfterSeven(TwoDTemplate.INTEGRAL, 0, 0, "integrate(7, x)", null),
            AfterSeven(TwoDTemplate.DEFINITE_INTEGRAL, 2, 0, "integrate(7, x, , )", "Fill in all placeholders"),
            AfterSeven(TwoDTemplate.SUM, 2, 0, "sum(7, k, , )", "Fill in all placeholders"),
            AfterSeven(TwoDTemplate.PRODUCT, 2, 0, "product(7, k, , )", "Fill in all placeholders"),
            AfterSeven(TwoDTemplate.LIMIT, 1, 0, "limit(7, x, )", "Fill in all placeholders"),
            AfterSeven(TwoDTemplate.MATRIX_2X2, 0, 0, "{{7, }, {, }}", "Fill in all placeholders"),
            AfterSeven(TwoDTemplate.MATRIX_3X3, 0, 0, "{{7, , }, {, , }, {, , }}", "Fill in all placeholders"),
        )
        assertEquals(TwoDTemplate.entries.toSet(), cases.map { it.template }.toSet())
        for (c in cases) {
            val e = ed()
            e.insertText("7")
            e.applyTemplate(c.template)
            val root = structure(e)
            val ids = e.slotIds()
            assertEquals(1, ids[c.contentIndex], "content slot id for ${c.template}")
            assertEquals("7", e.slotText(ids[c.contentIndex]), "content text for ${c.template}")
            assertEquals(ids[c.focusIndex], e.focusedSlotId, "focus for ${c.template}")
            assertEquals("7", e.slotText(1), "old slot text for ${c.template}")
            if (c.focusIndex == c.contentIndex) {
                assertEquals("7", e.focusedSlotText, "focused text for ${c.template}")
                assertEquals(1, e.focusedCaretIndex, "caret after ${c.template}")
            } else {
                assertEquals("", e.focusedSlotText, "focused text for ${c.template}")
                assertEquals(0, e.focusedCaretIndex, "caret after ${c.template}")
            }
            assertEquals(c.expectedText, e.toText(), "toText for ${c.template}")
            assertEquals(c.expectedValidation, e.validationError(), "validation for ${c.template}")
            if (c.expectedValidation == null) {
                assertNotNull(e.toAst(), "toAst for ${c.template}")
                assertRoundTrip(e, "after-seven ${c.template}")
            } else {
                assertNull(e.toAst(), "toAst for ${c.template}")
            }
            // The template root replaced the old root slot; the old slot id survives inside it.
            assertTrue(root.children.any { it is TwoDSlotNode && it.id == 1 } || root.kind == TwoDStructureKind.FRACTION)
        }
    }

    @Test
    fun `applying a template on a nested slot keeps siblings intact`() {
        val e = ed()
        e.put(0, "1") // root "1"
        e.applyTemplate(TwoDTemplate.FRACTION) // num "1", focus den
        e.put(1, "2")
        // Focus numerator and wrap it in abs(...).
        e.focusSlot(e.slotIds()[0])
        e.applyTemplate(TwoDTemplate.ABS)
        val root = structure(e)
        assertEquals(TwoDStructureKind.FRACTION, root.kind)
        assertEquals(TwoDStructureKind.ABS, (root.children[0] as TwoDStructureNode).kind)
        assertEquals("(abs(1))/(2)", e.toText())
        assertEquals(bin(BinaryOp.DIV, call("abs", num("1")), num("2")), e.toAst())
        assertEquals(listOf("1", "2"), e.slots().map { it.text })
        // Focus stays on the abs child (the content slot).
        assertEquals(e.slotIds()[0], e.focusedSlotId)
        assertRoundTrip(e, "nested abs in fraction")
    }

    // ------------------------------------------------------------ nesting

    @Test
    fun `repeated nesting builds nested structures and serializes correctly`() {
        // sqrt((x+1)/(2)) → power in the numerator.
        val e = ed()
        e.insertText("x")
        e.applyTemplate(TwoDTemplate.SQRT) // radicand = old slot "x", focus radicand
        assertEquals(1, e.slotIds().size)
        e.applyTemplate(TwoDTemplate.FRACTION) // radicand becomes numerator, focus denominator
        assertEquals(2, e.slotIds().size)
        assertEquals(0, e.focusedCaretIndex)
        e.insertText("2") // denominator "2", caret 1
        e.moveLeft() // caret 0 in denominator
        e.moveLeft() // previous slot: numerator, caret 1 (end of "x")
        assertEquals(e.slotIds()[0], e.focusedSlotId)
        e.insertText("+1") // numerator "x+1"
        assertEquals("sqrt((x+1)/(2))", e.toText())
        assertEquals(
            call("sqrt", bin(BinaryOp.DIV, bin(BinaryOp.ADD, sym("x"), num("1")), num("2"))),
            e.toAst(),
        )
        assertRoundTrip(e, "sqrt of fraction")
        val sqrtNode = structure(e)
        assertEquals(TwoDStructureKind.SQRT, sqrtNode.kind)
        val fracNode = sqrtNode.children[0] as TwoDStructureNode
        assertEquals(TwoDStructureKind.FRACTION, fracNode.kind)
        assertEquals(listOf("x+1", "2"), e.slots().map { it.text })

        // Power inside the fraction numerator: ((x+1)^(2))/(2) under the root.
        e.applyTemplate(TwoDTemplate.POWER) // numerator "x+1" becomes base, focus exponent
        assertEquals(3, e.slotIds().size)
        e.insertText("2") // exponent "2"
        assertEquals("sqrt(((x+1)^(2))/(2))", e.toText())
        assertEquals(
            call(
                "sqrt",
                bin(
                    BinaryOp.DIV,
                    bin(BinaryOp.POW, bin(BinaryOp.ADD, sym("x"), num("1")), num("2")),
                    num("2"),
                ),
            ),
            e.toAst(),
        )
        assertRoundTrip(e, "power in fraction under sqrt")
        assertEquals(listOf("x+1", "2", "2"), e.slots().map { it.text })
        assertNull(e.validationError())
        // Moving left from the exponent (caret at end) goes to the base.
        e.moveLeft() // caret 1 → 0 inside exponent
        e.moveLeft() // base slot
        assertEquals("x+1", e.focusedSlotText)
        assertEquals(3, e.focusedCaretIndex)
    }

    @Test
    fun `integral with a power integrand and bounds`() {
        val e = ed()
        e.insertText("x^2")
        e.applyTemplate(TwoDTemplate.DEFINITE_INTEGRAL) // integrand keeps "x^2"; focus lower
        val ids = e.slotIds()
        assertEquals(3, ids.size)
        assertEquals(ids[0], e.focusedSlotId)
        e.insertText("0") // lower "0", caret 1
        e.moveRight() // end of lower → upper
        assertEquals(ids[1], e.focusedSlotId)
        assertEquals(0, e.focusedCaretIndex)
        e.insertText("1") // upper "1", caret 1
        e.moveRight() // end of upper → integrand
        assertEquals(ids[2], e.focusedSlotId)
        assertEquals(0, e.focusedCaretIndex)
        assertEquals("x^2", e.focusedSlotText)
        assertEquals("integrate(x^2, x, 0, 1)", e.toText())
        assertEquals(
            call("integrate", bin(BinaryOp.POW, sym("x"), num("2")), sym("x"), num("0"), num("1")),
            e.toAst(),
        )
        assertRoundTrip(e, "definite integral")
        assertNull(e.validationError())

        // Wrap the integrand in a power: integrate((x^2)^(3), x, 0, 1).
        e.applyTemplate(TwoDTemplate.POWER) // "x^2" becomes the base, focus exponent
        assertEquals(4, e.slotIds().size)
        e.insertText("3")
        assertEquals("integrate((x^2)^(3), x, 0, 1)", e.toText())
        assertEquals(
            call(
                "integrate",
                bin(BinaryOp.POW, bin(BinaryOp.POW, sym("x"), num("2")), num("3")),
                sym("x"),
                num("0"),
                num("1"),
            ),
            e.toAst(),
        )
        assertRoundTrip(e, "power integrand")
        assertNull(e.validationError())
        assertEquals(listOf("0", "1", "x^2", "3"), e.slots().map { it.text })
    }

    @Test
    fun `matrix cell can hold a nested fraction`() {
        val e = ed()
        e.applyTemplate(TwoDTemplate.MATRIX_2X2) // focus first cell (id 1, empty)
        e.applyTemplate(TwoDTemplate.FRACTION) // first cell becomes a fraction; focus denominator
        e.insertText("2") // denominator "2", caret 1
        e.moveLeft()
        e.moveLeft() // numerator (the old cell)
        e.insertText("1") // numerator "1"
        // Remaining cells: (0,1) "3", (1,0) "4", (1,1) "5".
        e.put(2, "3")
        e.put(3, "4")
        e.put(4, "5")
        val root = structure(e)
        assertEquals(TwoDStructureKind.MATRIX, root.kind)
        assertEquals(2, root.rows)
        assertEquals(2, root.cols)
        val firstCell = root.children[0] as TwoDStructureNode
        assertEquals(TwoDStructureKind.FRACTION, firstCell.kind)
        assertEquals("{{(1)/(2), 3}, {4, 5}}", e.toText())
        assertEquals(
            mat(
                listOf(bin(BinaryOp.DIV, num("1"), num("2")), num("3")),
                listOf(num("4"), num("5")),
            ),
            e.toAst(),
        )
        assertRoundTrip(e, "fraction in matrix cell")
        assertNull(e.validationError())
        assertEquals(listOf("1", "2", "3", "4", "5"), e.slots().map { it.text })
        // Up from the denominator moves to the numerator (nested fraction).
        e.focusSlot(e.slotIds()[1]) // denominator "2"
        e.moveUp()
        assertEquals(e.slotIds()[0], e.focusedSlotId)
        assertEquals("1", e.focusedSlotText)
    }

    // ------------------------------------------------------------ vertical navigation

    @Test
    fun `up and down move between fraction numerator and denominator`() {
        val e = ed()
        e.insertText("x")
        e.applyTemplate(TwoDTemplate.FRACTION) // focus denominator
        val ids = e.slotIds()
        assertEquals(ids[1], e.focusedSlotId)
        e.moveUp()
        assertEquals(ids[0], e.focusedSlotId)
        assertEquals("x", e.focusedSlotText)
        e.moveDown()
        assertEquals(ids[1], e.focusedSlotId)
        // Down from the denominator stays; up from the numerator stays.
        val rev = e.revision
        e.moveDown()
        assertEquals(ids[1], e.focusedSlotId)
        assertEquals(rev, e.revision)
        e.moveUp()
        assertEquals(ids[0], e.focusedSlotId)
        val revTop = e.revision
        e.moveUp()
        assertEquals(ids[0], e.focusedSlotId)
        assertEquals(revTop, e.revision)
    }

    @Test
    fun `up and down move between matrix rows in the same column`() {
        val e = ed()
        e.applyTemplate(TwoDTemplate.MATRIX_2X2)
        val ids = e.slotIds() // [c00, c01, c10, c11]
        e.put(0, "1")
        e.put(2, "345")
        // Focus c00 at the end of "1"; move down → c10, caret at the nearest boundary.
        e.focusSlot(ids[0])
        assertEquals(1, e.focusedCaretIndex)
        e.moveDown()
        assertEquals(ids[2], e.focusedSlotId)
        assertEquals("345", e.focusedSlotText)
        assertEquals(2, e.focusedCaretIndex)
        // Back up → c00, caret at the end of "1".
        e.moveUp()
        assertEquals(ids[0], e.focusedSlotId)
        assertEquals(1, e.focusedCaretIndex)
        // Up from the top row stays; down from the bottom row stays.
        val revTop = e.revision
        e.moveUp()
        assertEquals(ids[0], e.focusedSlotId)
        assertEquals(revTop, e.revision)
        e.moveDown()
        assertEquals(ids[2], e.focusedSlotId)
        val revBottom = e.revision
        e.moveDown()
        assertEquals(ids[2], e.focusedSlotId)
        assertEquals(revBottom, e.revision)
        // Second column behaves the same.
        e.focusSlot(ids[1])
        e.moveDown()
        assertEquals(ids[3], e.focusedSlotId)
        e.moveUp()
        assertEquals(ids[1], e.focusedSlotId)

        // 3×3: column 1 middle cell ↔ both neighbours.
        val m3 = ed()
        m3.applyTemplate(TwoDTemplate.MATRIX_3X3)
        val ids3 = m3.slotIds() // row-major: 0..8
        m3.focusSlot(ids3[4]) // row 1, col 1
        m3.moveUp()
        assertEquals(ids3[1], m3.focusedSlotId)
        m3.moveDown()
        assertEquals(ids3[4], m3.focusedSlotId)
        m3.moveDown()
        assertEquals(ids3[7], m3.focusedSlotId)
    }

    @Test
    fun `up and down navigate power nth root and single child templates`() {
        // Power: base ↔ exponent.
        val p = ed()
        p.applyTemplate(TwoDTemplate.POWER) // focus exponent
        val pIds = p.slotIds()
        assertEquals(pIds[1], p.focusedSlotId)
        p.focusSlot(pIds[0]) // base
        p.moveUp()
        assertEquals(pIds[1], p.focusedSlotId)
        assertEquals(0, p.focusedCaretIndex)
        p.moveDown()
        assertEquals(pIds[0], p.focusedSlotId)

        // nth root: index ↔ radicand.
        val n = ed()
        n.applyTemplate(TwoDTemplate.NTH_ROOT) // focus index
        val nIds = n.slotIds() // [index, radicand]
        assertEquals(nIds[0], n.focusedSlotId)
        n.moveDown()
        assertEquals(nIds[1], n.focusedSlotId)
        n.moveUp()
        assertEquals(nIds[0], n.focusedSlotId)
        val revIndex = n.revision
        n.moveUp()
        assertEquals(nIds[0], n.focusedSlotId)
        assertEquals(revIndex, n.revision)

        // sqrt and abs have a single slot: vertical arrows are no-ops.
        for (t in listOf(TwoDTemplate.SQRT, TwoDTemplate.ABS)) {
            val s = ed()
            s.applyTemplate(t)
            val id = s.slotIds().single()
            val rev = s.revision
            s.moveUp()
            s.moveDown()
            assertEquals(id, s.focusedSlotId, "vertical arrows for $t")
            assertEquals(rev, s.revision, "vertical arrows must not mutate for $t")
        }
        // Lone root slot: no-ops too.
        val root = ed()
        val rootRev = root.revision
        root.moveUp()
        root.moveDown()
        assertEquals(rootRev, root.revision)
    }

    @Test
    fun `up and down navigate integral sum product and limit bounds`() {
        // Definite integral: lower ↔ upper; integrand up→upper, down→lower.
        val i = ed()
        i.applyTemplate(TwoDTemplate.DEFINITE_INTEGRAL)
        val iIds = i.slotIds() // [lower, upper, integrand]
        assertEquals(iIds[0], i.focusedSlotId)
        i.moveUp()
        assertEquals(iIds[1], i.focusedSlotId)
        i.moveDown()
        assertEquals(iIds[0], i.focusedSlotId)
        i.focusSlot(iIds[2]) // integrand
        i.moveUp()
        assertEquals(iIds[1], i.focusedSlotId)
        i.focusSlot(iIds[2])
        i.moveDown()
        assertEquals(iIds[0], i.focusedSlotId)
        val revLower = i.revision
        i.focusSlot(iIds[0])
        val revAfterFocus = i.revision
        i.moveDown() // nothing below the lower bound
        assertEquals(iIds[0], i.focusedSlotId)
        assertEquals(revAfterFocus, i.revision)
        assertTrue(revLower > 0)

        // Sum and product: same geometry.
        for (t in listOf(TwoDTemplate.SUM, TwoDTemplate.PRODUCT)) {
            val s = ed()
            s.applyTemplate(t)
            val ids = s.slotIds() // [lower, upper, integrand]
            s.moveUp()
            assertEquals(ids[1], s.focusedSlotId, "upper bound from lower for $t")
            s.moveDown()
            assertEquals(ids[0], s.focusedSlotId, "lower bound from upper for $t")
            s.focusSlot(ids[2])
            s.moveUp()
            assertEquals(ids[1], s.focusedSlotId, "upper bound from integrand for $t")
            s.focusSlot(ids[2])
            s.moveDown()
            assertEquals(ids[0], s.focusedSlotId, "lower bound from integrand for $t")
        }

        // Limit: target ↔ expression.
        val l = ed()
        l.applyTemplate(TwoDTemplate.LIMIT)
        val lIds = l.slotIds() // [target, expression]
        assertEquals(lIds[0], l.focusedSlotId)
        l.moveUp()
        assertEquals(lIds[1], l.focusedSlotId)
        l.moveDown()
        assertEquals(lIds[0], l.focusedSlotId)
        l.focusSlot(lIds[1])
        val revExpr = l.revision
        l.moveUp() // nothing above the expression
        assertEquals(lIds[1], l.focusedSlotId)
        assertEquals(revExpr, l.revision)
        l.moveDown()
        assertEquals(lIds[0], l.focusedSlotId)
    }

    // ------------------------------------------------------------ deleting templates

    @Test
    fun `backspace deletes an entirely empty template`() {
        val e = ed()
        e.applyTemplate(TwoDTemplate.FRACTION) // focus denominator (empty)
        assertEquals(2, e.slotIds().size)
        val rev = e.revision
        e.backspace() // empty slot in an entirely empty template → collapse
        assertEquals(1, e.slotIds().size)
        assertTrue(e.root is TwoDSlotNode)
        assertTrue(e.isEmpty)
        assertEquals(e.slotIds()[0], e.focusedSlotId)
        assertEquals(0, e.focusedCaretIndex)
        assertEquals(rev + 1, e.revision)
        // Backspace on the empty root slot: no-op.
        val rev2 = e.revision
        e.backspace()
        assertEquals(rev2, e.revision)

        // Nested collapse: sqrt inside a fraction collapses first, then the fraction.
        val n = ed()
        n.applyTemplate(TwoDTemplate.FRACTION)
        n.focusSlot(n.slotIds()[0]) // numerator
        n.applyTemplate(TwoDTemplate.SQRT) // numerator = sqrt(empty), focus radicand
        assertEquals(2, n.slotIds().size) // sqrt radicand + fraction denominator
        assertEquals(TwoDStructureKind.SQRT, (structure(n).children[0] as TwoDStructureNode).kind)
        n.backspace() // removes the empty sqrt → empty slot in the fraction numerator
        val rootAfterSqrt = structure(n)
        assertEquals(TwoDStructureKind.FRACTION, rootAfterSqrt.kind)
        assertEquals(2, n.slotIds().size)
        assertTrue(rootAfterSqrt.children[0] is TwoDSlotNode)
        assertEquals(n.slotIds()[0], n.focusedSlotId)
        n.backspace() // removes the empty fraction → lone root slot
        assertTrue(n.root is TwoDSlotNode)
        assertTrue(n.isEmpty)
        assertEquals(1, n.slotIds().size)

        // An empty matrix cell deletes the whole empty matrix.
        val m = ed()
        m.applyTemplate(TwoDTemplate.MATRIX_2X2)
        val mIds = m.slotIds()
        m.focusSlot(mIds[2])
        m.backspace()
        assertTrue(m.root is TwoDSlotNode)
        assertTrue(m.isEmpty)
        assertEquals(1, m.slotIds().size)

        // deleteForward on an empty placeholder also collapses the template.
        val lim = ed()
        lim.applyTemplate(TwoDTemplate.LIMIT)
        lim.deleteForward() // target empty, whole limit empty → collapse
        assertTrue(lim.root is TwoDSlotNode)
        assertTrue(lim.isEmpty)
        val sqrt = ed()
        sqrt.applyTemplate(TwoDTemplate.SQRT)
        sqrt.deleteForward() // radicand empty → collapse the sqrt
        assertTrue(sqrt.root is TwoDSlotNode)
        assertTrue(sqrt.isEmpty)
    }

    @Test
    fun `backspace and delete do not delete a template that still has content`() {
        val e = ed()
        e.insertText("1")
        e.applyTemplate(TwoDTemplate.FRACTION) // num "1", focus den (empty)
        e.backspace() // parent has content → move to previous slot (numerator)
        val root = structure(e)
        assertEquals(TwoDStructureKind.FRACTION, root.kind)
        assertEquals(e.slotIds()[0], e.focusedSlotId)
        assertEquals("1", e.focusedSlotText)
        assertEquals(1, e.focusedCaretIndex)
        assertEquals("(1)/()", e.toText())
        // Caret at the start of "1": parent not all empty/boundary → no previous slot → no-op.
        e.focusSlot(e.slotIds()[0])
        e.moveLeft()
        e.moveLeft() // caret 0
        assertEquals(0, e.focusedCaretIndex)
        val rev = e.revision
        e.backspace()
        assertEquals(rev, e.revision)
        assertEquals("1", e.focusedSlotText)
        // deleteForward at the end of a non-empty slot moves to the next slot.
        e.moveRight() // caret 0 → 1 (end of "1")
        assertEquals(e.slotIds()[0], e.focusedSlotId)
        assertEquals(1, e.focusedCaretIndex)
        e.deleteForward() // end of a non-empty slot → next slot (denominator)
        assertEquals(e.slotIds()[1], e.focusedSlotId)
        assertEquals(0, e.focusedCaretIndex)
        // From the empty denominator, deleteForward has nowhere to go: the template
        // still has content, so it is not collapsed and the revision is unchanged.
        val revDen = e.revision
        e.deleteForward()
        assertEquals(revDen, e.revision)
        // Left/Right still cross the slot boundary.
        e.moveLeft() // caret 0 in denominator → numerator at end
        assertEquals(e.slotIds()[0], e.focusedSlotId)
        assertEquals(1, e.focusedCaretIndex)
        e.moveRight() // end of numerator → denominator
        assertEquals(e.slotIds()[1], e.focusedSlotId)
        assertEquals(0, e.focusedCaretIndex)
    }

    // ------------------------------------------------------------ validation

    @Test
    fun `validation reports empty placeholders and invalid slot expressions`() {
        // Empty root.
        val empty = ed()
        assertEquals("Fill in all placeholders", empty.validationError())
        assertNull(empty.toAst())

        // Fraction with only the numerator filled.
        val fraction = ed()
        fraction.insertText("1")
        fraction.applyTemplate(TwoDTemplate.FRACTION) // focus denominator
        assertEquals("Fill in all placeholders", fraction.validationError())
        assertNull(fraction.toAst())

        // Invalid numerator: blanks are reported before parse errors.
        val bad = ed()
        bad.applyTemplate(TwoDTemplate.FRACTION)
        bad.put(0, "1+")
        assertEquals("Fill in all placeholders", bad.validationError()) // denominator still empty
        bad.put(1, "2")
        val err = bad.validationError()
        assertNotNull(err)
        assertTrue(err!!.startsWith("Invalid expression in slot:"), "validation message: $err")
        assertTrue(err.contains("1+"), "validation message should quote the slot: $err")
        assertNull(bad.toAst())
        assertEquals("(1+)/(2)", bad.toText())
        // Fixing the numerator clears the error: "1+" → "1".
        bad.focusSlot(bad.slotIds()[0])
        assertEquals(2, bad.focusedCaretIndex)
        bad.backspace()
        assertEquals("1", bad.focusedSlotText)
        assertNull(bad.validationError())
        assertEquals(bin(BinaryOp.DIV, num("1"), num("2")), bad.toAst())
        assertEquals("(1)/(2)", bad.toText())
        assertRoundTrip(bad, "fixed fraction")

        // Matrix cell invalid; message names the slot text.
        val matrix = ed()
        matrix.applyTemplate(TwoDTemplate.MATRIX_2X2)
        matrix.put(0, "2*")
        matrix.put(1, "2")
        matrix.put(2, "3")
        matrix.put(3, "4")
        val mErr = matrix.validationError()
        assertNotNull(mErr)
        assertTrue(mErr!!.startsWith("Invalid expression in slot:"), "validation message: $mErr")
        assertTrue(mErr.contains("2*"), "validation message should quote the slot: $mErr")
        assertNull(matrix.toAst())

        // Whitespace-only slot counts as an empty placeholder.
        val blank = ed()
        blank.insertText("1")
        blank.applyTemplate(TwoDTemplate.FRACTION)
        blank.put(1, " ") // denominator is blank, not empty
        assertEquals("Fill in all placeholders", blank.validationError())
        assertNull(blank.toAst())

        // Lone unparsable root slot.
        for (bad in listOf("1++", "sin(", "(1+2", "[1]", "x^", "2 2 +")) {
            val e = ed()
            e.insertText(bad)
            val message = e.validationError()
            assertNotNull(message, "expected validation error for '$bad'")
            assertTrue(message!!.startsWith("Invalid expression in slot:"), "message for '$bad': $message")
            assertNull(e.toAst(), "toAst for '$bad'")
        }
    }

    // ------------------------------------------------------------ loadFromText

    @Test
    fun `loadFromText recognizes fractions roots powers and abs`() {
        val fraction = TwoDEditor()
        fraction.loadFromText("1/2")
        assertEquals(1L, fraction.revision)
        assertEquals(TwoDStructureKind.FRACTION, structure(fraction).kind)
        assertEquals(listOf("1", "2"), fraction.slots().map { it.text })
        assertEquals(fraction.slotIds()[0], fraction.focusedSlotId)
        assertEquals(1, fraction.focusedCaretIndex)
        assertEquals("(1)/(2)", fraction.toText())
        assertEquals(Parser.parse("1/2"), fraction.toAst())
        assertRoundTrip(fraction, "load 1/2")

        // Spaces/newlines in the input are tolerated.
        val spaced = TwoDEditor()
        spaced.loadFromText(" 1 / 2 ")
        assertEquals("(1)/(2)", spaced.toText())
        assertEquals(Parser.parse("1/2"), spaced.toAst())

        val sqrt = TwoDEditor()
        sqrt.loadFromText("sqrt(x+1)")
        val sqrtRoot = structure(sqrt)
        assertEquals(TwoDStructureKind.SQRT, sqrtRoot.kind)
        assertEquals(listOf("x + 1"), sqrt.slots().map { it.text })
        assertEquals(5, sqrt.focusedCaretIndex)
        assertEquals("sqrt(x + 1)", sqrt.toText())
        assertEquals(Parser.parse("sqrt(x+1)"), sqrt.toAst())
        assertRoundTrip(sqrt, "load sqrt")

        val power = TwoDEditor()
        power.loadFromText("x^2")
        assertEquals(TwoDStructureKind.POWER, structure(power).kind)
        assertEquals(listOf("x", "2"), power.slots().map { it.text })
        assertEquals(Parser.parse("x^2"), power.toAst())
        assertRoundTrip(power, "load x^2")

        val abs = TwoDEditor()
        abs.loadFromText("abs(x-1)")
        assertEquals(TwoDStructureKind.ABS, structure(abs).kind)
        assertEquals(listOf("x - 1"), abs.slots().map { it.text })
        assertEquals("abs(x - 1)", abs.toText())
        assertEquals(Parser.parse("abs(x-1)"), abs.toAst())
        assertRoundTrip(abs, "load abs")

        val nth = TwoDEditor()
        nth.loadFromText("nthroot(3, 8)")
        assertEquals(TwoDStructureKind.NTH_ROOT, structure(nth).kind)
        assertEquals(listOf("3", "8"), nth.slots().map { it.text })
        assertEquals("nthroot(3, 8)", nth.toText())
        assertEquals(Parser.parse("nthroot(3, 8)"), nth.toAst())
        assertRoundTrip(nth, "load nthroot")

        // Fraction nested in a root: sqrt(1/2).
        val nested = TwoDEditor()
        nested.loadFromText("sqrt(1/2)")
        val nestedRoot = structure(nested)
        assertEquals(TwoDStructureKind.SQRT, nestedRoot.kind)
        assertEquals(TwoDStructureKind.FRACTION, (nestedRoot.children[0] as TwoDStructureNode).kind)
        assertEquals(listOf("1", "2"), nested.slots().map { it.text })
        assertEquals(Parser.parse("sqrt(1/2)"), nested.toAst())
        assertRoundTrip(nested, "load sqrt(1/2)")
    }

    @Test
    fun `loadFromText recognizes integrals sums products and limits`() {
        // Definite integral: integrate(x^2, x, 0, 3) → integrand x^2 is a power.
        val definite = TwoDEditor()
        definite.loadFromText("integrate(x^2, x, 0, 3)")
        val dRoot = structure(definite)
        assertEquals(TwoDStructureKind.DEFINITE_INTEGRAL, dRoot.kind)
        assertEquals("x", dRoot.varName)
        assertEquals(4, definite.slotIds().size)
        assertEquals(listOf("0", "3", "x", "2"), definite.slots().map { it.text })
        assertEquals(TwoDStructureKind.POWER, (dRoot.children[2] as TwoDStructureNode).kind)
        assertEquals("integrate((x)^(2), x, 0, 3)", definite.toText())
        assertEquals(Parser.parse("integrate(x^2, x, 0, 3)"), definite.toAst())
        assertRoundTrip(definite, "load definite integral")
        // Focus starts on the lower bound.
        assertEquals("0", definite.focusedSlotText)
        assertEquals(1, definite.focusedCaretIndex)

        // Variable symbol is preserved (t instead of x).
        val inT = TwoDEditor()
        inT.loadFromText("integrate(t^2, t, 0, 1)")
        assertEquals("t", structure(inT).varName)
        assertEquals(listOf("0", "1", "t", "2"), inT.slots().map { it.text })
        assertEquals("integrate((t)^(2), t, 0, 1)", inT.toText())
        assertEquals(Parser.parse("integrate(t^2, t, 0, 1)"), inT.toAst())
        assertRoundTrip(inT, "load integral in t")

        // Indefinite integral: integrate(x^2, x).
        val indefinite = TwoDEditor()
        indefinite.loadFromText("integrate(x^2, x)")
        val iRoot = structure(indefinite)
        assertEquals(TwoDStructureKind.INTEGRAL, iRoot.kind)
        assertEquals("x", iRoot.varName)
        assertEquals(listOf("x", "2"), indefinite.slots().map { it.text })
        assertEquals("integrate((x)^(2), x)", indefinite.toText())
        assertEquals(Parser.parse("integrate(x^2, x)"), indefinite.toAst())
        assertRoundTrip(indefinite, "load indefinite integral")

        // Sum: sum(k^2, k, 1, 5) → fill order [lower=1, upper=5, integrand=k^2].
        val sum = TwoDEditor()
        sum.loadFromText("sum(k^2, k, 1, 5)")
        val sRoot = structure(sum)
        assertEquals(TwoDStructureKind.SUM, sRoot.kind)
        assertEquals("k", sRoot.varName)
        assertEquals(listOf("1", "5", "k", "2"), sum.slots().map { it.text })
        assertEquals(TwoDStructureKind.POWER, (sRoot.children[2] as TwoDStructureNode).kind)
        assertEquals("sum((k)^(2), k, 1, 5)", sum.toText())
        assertEquals(Parser.parse("sum(k^2, k, 1, 5)"), sum.toAst())
        assertRoundTrip(sum, "load sum")
        assertEquals("1", sum.focusedSlotText) // lower bound first

        // Product: product(k, k, 1, 5).
        val product = TwoDEditor()
        product.loadFromText("product(k, k, 1, 5)")
        val pRoot = structure(product)
        assertEquals(TwoDStructureKind.PRODUCT, pRoot.kind)
        assertEquals("k", pRoot.varName)
        assertEquals(listOf("1", "5", "k"), product.slots().map { it.text })
        assertEquals("product(k, k, 1, 5)", product.toText())
        assertEquals(Parser.parse("product(k, k, 1, 5)"), product.toAst())
        assertRoundTrip(product, "load product")

        // Limit: limit(1/x, x, ∞) → target "∞" first, expression is a fraction.
        val limit = TwoDEditor()
        limit.loadFromText("limit(1/x, x, ∞)")
        val lRoot = structure(limit)
        assertEquals(TwoDStructureKind.LIMIT, lRoot.kind)
        assertEquals("x", lRoot.varName)
        assertEquals(listOf("∞", "1", "x"), limit.slots().map { it.text })
        assertEquals(TwoDStructureKind.FRACTION, (lRoot.children[1] as TwoDStructureNode).kind)
        assertEquals("limit((1)/(x), x, ∞)", limit.toText())
        assertEquals(Parser.parse("limit(1/x, x, ∞)"), limit.toAst())
        assertRoundTrip(limit, "load limit")
        assertEquals("∞", limit.focusedSlotText)
    }

    @Test
    fun `loadFromText recognizes matrix literals`() {
        val matrix = TwoDEditor()
        matrix.loadFromText("{{1, 2}, {3, 4}}")
        val root = structure(matrix)
        assertEquals(TwoDStructureKind.MATRIX, root.kind)
        assertEquals(2, root.rows)
        assertEquals(2, root.cols)
        assertEquals(listOf("1", "2", "3", "4"), matrix.slots().map { it.text })
        assertEquals("{{1, 2}, {3, 4}}", matrix.toText())
        assertEquals(Parser.parse("{{1, 2}, {3, 4}}"), matrix.toAst())
        assertRoundTrip(matrix, "load 2x2 matrix")
        assertEquals(matrix.slotIds()[0], matrix.focusedSlotId)
        assertEquals(1, matrix.focusedCaretIndex)

        // Single-row form is normalized to nested rows but remains parser-equal.
        val row = TwoDEditor()
        row.loadFromText("{1, 2}")
        val rowRoot = structure(row)
        assertEquals(1, rowRoot.rows)
        assertEquals(2, rowRoot.cols)
        assertEquals("{{1, 2}}", row.toText())
        assertEquals(Parser.parse("{1, 2}"), row.toAst())
        assertRoundTrip(row, "load row matrix")

        // Cells with rich expressions become nested structures where recognized.
        val rich = TwoDEditor()
        rich.loadFromText("{{1/2, x + 1}, {2^3, sqrt(4)}}")
        val richRoot = structure(rich)
        assertEquals(2, richRoot.rows)
        assertEquals(2, richRoot.cols)
        assertEquals(TwoDStructureKind.FRACTION, (richRoot.children[0] as TwoDStructureNode).kind)
        assertEquals(TwoDStructureKind.POWER, (richRoot.children[2] as TwoDStructureNode).kind)
        assertEquals(TwoDStructureKind.SQRT, (richRoot.children[3] as TwoDStructureNode).kind)
        assertEquals(listOf("1", "2", "x + 1", "2", "3", "4"), rich.slots().map { it.text })
        assertEquals(Parser.parse("{{1/2, x + 1}, {2^3, sqrt(4)}}"), rich.toAst())
        assertRoundTrip(rich, "load rich matrix")
        assertEquals("{{(1)/(2), x + 1}, {(2)^(3), sqrt(4)}}", rich.toText())

        // 3×2 matrix.
        val wide = TwoDEditor()
        wide.loadFromText("{{1, 2}, {3, 4}, {5, 6}}")
        val wideRoot = structure(wide)
        assertEquals(3, wideRoot.rows)
        assertEquals(2, wideRoot.cols)
        assertEquals(Parser.parse("{{1, 2}, {3, 4}, {5, 6}}"), wide.toAst())
        assertRoundTrip(wide, "load 3x2 matrix")

        // Text ↔ 2D sync: typing in the focused cell updates the tree.
        matrix.insertText("0") // focused cell is "1" with caret at end → "10"
        assertEquals("{{10, 2}, {3, 4}}", matrix.toText())
        assertEquals(Parser.parse("{{10, 2}, {3, 4}}"), matrix.toAst())
        assertRoundTrip(matrix, "edited loaded matrix")
    }

    @Test
    fun `loadFromText falls back to a raw slot for unknown or complex text`() {
        // Unrecognized top-level expression → one editable slot with canonical text.
        val complex = TwoDEditor()
        complex.loadFromText("x^2+1")
        assertEquals(1, complex.slotIds().size)
        val root = complex.root as TwoDSlotNode
        assertEquals("x^2 + 1", root.text)
        assertEquals("x^2 + 1", complex.toText())
        assertEquals(Parser.parse("x^2+1"), complex.toAst())
        assertRoundTrip(complex, "load x^2+1")

        val cases = linkedMapOf(
            "2 + 3" to "2 + 3",
            "sin(30) + 1" to "sin(30) + 1",
            "det({{1, 2}, {3, 4}})" to "det({{1, 2}, {3, 4}})",
            "solve(x^2 = 4, x)" to "solve(x^2 = 4, x)",
            "integrate(x^2, x, 0, 3) + 1" to "integrate(x^2, x, 0, 3) + 1",
            "-x" to "-x",
            "(x+1)*(x-1)" to "(x + 1) * (x - 1)",
            // A power is a recognized structure; only the surrounding sum falls back.
            "2^3^2 + 1" to "2^3^2 + 1",
            "x^2=4" to "x^2 = 4",
            "50%" to "50%",
            "3!" to "3!",
            "2 ∠ 30" to "2 ∠ 30",
            "12 AND 10 OR 3" to "12 AND 10 OR 3",
        )
        for ((input, expectedText) in cases) {
            val e = TwoDEditor()
            e.loadFromText(input)
            assertEquals(1, e.slotIds().size, "fallback slot count for '$input'")
            assertEquals(expectedText, e.focusedSlotText, "fallback text for '$input'")
            assertEquals(expectedText, e.toText(), "toText for '$input'")
            assertNull(e.validationError(), "validation for '$input'")
            val ast = e.toAst()
            assertNotNull(ast, "toAst for '$input'")
            assertEquals(Parser.parse(input), ast, "toAst equals parser AST for '$input'")
            assertEquals(ast, Parser.parse(e.toText()), "Parser.parse(toText()) for '$input'")
        }

        // Implicit multiplication is canonicalized to explicit `*`; the slot still
        // round-trips through the parser and evaluates identically.
        val implicit = TwoDEditor()
        implicit.loadFromText("2x")
        assertEquals("2 * x", implicit.focusedSlotText)
        assertEquals(bin(BinaryOp.MUL, num("2"), sym("x")), implicit.toAst())
        assertRoundTrip(implicit, "load 2x")
        val explicit = TwoDEditor()
        explicit.loadFromText("2*x")
        assertEquals("2 * x", explicit.focusedSlotText)

        // Unparsable input keeps the raw (trimmed) text in one slot.
        val broken = TwoDEditor()
        broken.loadFromText("  1++  ")
        assertFalse(broken.isEmpty)
        assertEquals("1++", broken.focusedSlotText)
        assertEquals("1++", broken.toText())
        assertNull(broken.toAst())
        assertTrue(broken.validationError()!!.startsWith("Invalid expression in slot:"))
        assertEquals(1, broken.slotIds().size)
        assertEquals(3, broken.focusedCaretIndex)

        // Empty / whitespace input → one empty root slot.
        for (blank in listOf("", "   ", "\n\t")) {
            val e = TwoDEditor()
            e.insertText("junk")
            e.loadFromText(blank)
            assertTrue(e.isEmpty, "isEmpty for blank load '$blank'")
            assertEquals(1, e.slotIds().size)
            assertEquals("", e.toText())
            assertEquals("Fill in all placeholders", e.validationError())
            assertEquals(0, e.focusedCaretIndex)
        }
    }

    @Test
    fun `loadFromText replaces the previous editor state and round-trips its own output`() {
        val e = TwoDEditor()
        e.insertText("old")
        e.applyTemplate(TwoDTemplate.FRACTION)
        val before = e.revision
        e.loadFromText("sum(k^2, k, 1, 5)")
        assertTrue(e.revision > before)
        assertEquals(4, e.slotIds().size)
        assertEquals("1", e.focusedSlotText)
        val text = e.toText()
        val ast = e.toAst()
        assertNotNull(ast)

        // Loading the editor's own serialization is stable.
        val again = TwoDEditor()
        again.loadFromText(text)
        assertEquals(text, again.toText())
        assertEquals(ast, again.toAst())
        assertRoundTrip(again, "reload sum")
        assertEquals(4, again.slotIds().size)
        assertEquals(TwoDStructureKind.SUM, structure(again).kind)

        // Same for a matrix and a nested fraction.
        for (sample in listOf("{{1, 2}, {3, 4}}", "sqrt((x+1)/(2))", "limit((1)/(x), x, ∞)")) {
            val first = TwoDEditor()
            first.loadFromText(sample)
            val serialized = first.toText()
            val second = TwoDEditor()
            second.loadFromText(serialized)
            assertEquals(serialized, second.toText(), "stable serialization for '$sample'")
            assertEquals(first.toAst(), second.toAst(), "stable AST for '$sample'")
            assertRoundTrip(second, "reload '$sample'")
        }
    }

    // ------------------------------------------------------------ TreeText

    @Test
    fun `TreeText prints minimal-parentheses parser-compatible text`() {
        val cases = linkedMapOf(
            "2x" to "2 * x",
            "x + 1" to "x + 1",
            "(x+1)*(x-1)" to "(x + 1) * (x - 1)",
            "x - (y + z)" to "x - (y + z)",
            "x - y - z" to "x - y - z",
            "x - (y - z)" to "x - (y - z)",
            "2^3^2" to "2^3^2",
            "(2^3)^2" to "(2^3)^2",
            "-2^2" to "-2^2",
            "(-2)^2" to "(-2)^2",
            "1/2" to "1 / 2",
            "x/(y*z)" to "x / (y * z)",
            "x/y*z" to "x / y * z",
            "2 ∠ 30" to "2 ∠ 30",
            "2*3 ∠ 30" to "2 * 3 ∠ 30",
            "2 ∠ (30 + 1)" to "2 ∠ (30 + 1)",
            "NOT x AND y" to "NOT x AND y",
            "NOT (x AND y)" to "NOT (x AND y)",
            "50%" to "50%",
            "3!" to "3!",
            "(-3)!" to "(-3)!",
            "3!!" to "3!!",
            "sqrt(2)" to "sqrt(2)",
            "abs(-3)" to "abs(-3)",
            "log(8, 2)" to "log(8, 2)",
            "solve(x^2=4, x)" to "solve(x^2 = 4, x)",
            "integrate(x^2, x, 0, 3)" to "integrate(x^2, x, 0, 3)",
            "sum(k^2, k, 1, 5)" to "sum(k^2, k, 1, 5)",
            "limit(1/x, x, ∞)" to "limit(1 / x, x, ∞)",
            "det({{1, 2}, {3, 4}})" to "det({{1, 2}, {3, 4}})",
            "{1, 2}" to "{{1, 2}}",
            "{{1/2, x+1}, {2^3, sqrt(4)}}" to "{{1 / 2, x + 1}, {2^3, sqrt(4)}}",
            "x^2=4" to "x^2 = 4",
            "2=3" to "2 = 3",
            "atan2(1,1)" to "atan2(1, 1)",
            "x*y" to "x * y",
            "x + -y" to "x + -y",
            "2*-3" to "2 * -3",
            "-(x+1)" to "-(x + 1)",
            "x^-2" to "x^(-2)",
            "12 AND 10" to "12 AND 10",
            "12 AND 10 OR 3" to "12 AND 10 OR 3",
            "7 div 2" to "7 div 2",
        )
        for ((input, expected) in cases) {
            assertEquals(expected, TreeText.print(Parser.parse(input)), "TreeText for '$input'")
        }
        // Every printed tree re-parses to the same AST (implicit mul becomes explicit).
        val roundTripInputs = cases.keys.filter { it != "2x" }
        for (input in roundTripInputs) {
            val ast = Parser.parse(input)
            assertEquals(ast, Parser.parse(TreeText.print(ast)), "TreeText round-trip for '$input'")
        }
        // Implicit multiplication prints as an explicit `*` (and so re-parses as MUL);
        // this is what makes slots holding mixed text evaluate identically.
        assertEquals("2 * x", TreeText.print(Parser.parse("2x")))
        assertEquals(Parser.parse("2 * x"), Parser.parse(TreeText.print(Parser.parse("2x"))))
        assertEquals("2 * x^2", TreeText.print(Parser.parse("2x^2")))
        assertEquals(Parser.parse("2 * x^2"), Parser.parse(TreeText.print(Parser.parse("2x^2"))))
        assertEquals("x * (x + 1)", TreeText.print(Parser.parse("x(x+1)")))
        assertEquals(Parser.parse("x * (x + 1)"), Parser.parse(TreeText.print(Parser.parse("x(x+1)"))))
    }

    // ------------------------------------------------------------ focus & hit-testing

    @Test
    fun `focusAt focuses slots and places the caret at the nearest character boundary`() {
        // Empty root: click inside the placeholder.
        val empty = ed()
        val emptyLayout = empty.lay()
        val box = emptyLayout.slots.single()
        assertTrue(empty.focusAt(emptyLayout, box.x + box.width / 2f, box.y + box.height / 2f))
        assertEquals(box.id, empty.focusedSlotId)
        assertEquals(0, empty.focusedCaretIndex)

        // Root slot with text "12345": 5 characters, 11px each at font 20.
        val e = ed()
        e.insertText("12345")
        val layout = e.lay()
        val rootBox = layout.slots.single()
        assertEquals(rootBox.x + rootBox.width, rootBox.cursorX, "caret at end of text")
        // Click 32px into the text → boundary 3 (x = 33).
        assertTrue(e.focusAt(layout, rootBox.x + 32f, rootBox.y + rootBox.height / 2f))
        assertEquals(3, e.focusedCaretIndex)
        assertEquals(rootBox.x + 33f, rootBox.caretXs[3])
        // Click near the left edge → caret 0.
        assertTrue(e.focusAt(layout, rootBox.x + 2f, rootBox.y + 10f))
        assertEquals(0, e.focusedCaretIndex)
        // Click just past the right edge (within padding) → caret 5 (end).
        assertTrue(e.focusAt(layout, rootBox.x + rootBox.width + 6f, rootBox.y + 10f))
        assertEquals(5, e.focusedCaretIndex)

        // Padding: 5px left of the box still hits; 30px away misses.
        assertTrue(e.focusAt(layout, rootBox.x - 5f, rootBox.y + 10f))
        assertEquals(0, e.focusedCaretIndex)
        val focusBefore = e.focusedCaretIndex
        val revBefore = e.revision
        assertFalse(e.focusAt(layout, rootBox.x - 30f, rootBox.y + 10f))
        assertFalse(e.focusAt(layout, rootBox.x + rootBox.width / 2f, rootBox.y - 40f))
        assertFalse(e.focusAt(layout, -500f, -500f))
        assertEquals(focusBefore, e.focusedCaretIndex)
        assertEquals(revBefore, e.revision)
    }

    @Test
    fun `focusAt hit-tests fraction and matrix slots`() {
        // Fraction: numerator "12", denominator "2".
        val f = ed()
        f.insertText("12")
        f.applyTemplate(TwoDTemplate.FRACTION) // focus denominator
        f.insertText("2")
        val fIds = f.slotIds()
        val fLayout = f.lay()
        val numBox = fLayout.slots.first { it.id == fIds[0] }
        val denBox = fLayout.slots.first { it.id == fIds[1] }
        // Click 6px into the numerator → caret 1 (boundaries at 0, 5.5, 11).
        assertTrue(f.focusAt(fLayout, numBox.x + 6f, numBox.y + numBox.height / 2f))
        assertEquals(fIds[0], f.focusedSlotId)
        assertEquals(1, f.focusedCaretIndex)
        // Click the denominator → focus back, caret at its end (box center = right edge for "2").
        assertTrue(f.focusAt(fLayout, denBox.x + denBox.width / 2f + 1f, denBox.y + denBox.height / 2f))
        assertEquals(fIds[1], f.focusedSlotId)
        assertEquals(1, f.focusedCaretIndex)

        // Matrix: click each cell's box → that slot is focused.
        val m = ed()
        m.applyTemplate(TwoDTemplate.MATRIX_3X3)
        val mIds = m.slotIds()
        for (i in 1..8) m.put(i, (i + 1).toString()) // fill 9 cells? cell 0 gets "2", cell 8 gets "9"
        val mLayout = m.lay()
        for (i in 0 until 9) {
            val cellBox = mLayout.slots.first { it.id == mIds[i] }
            assertTrue(
                m.focusAt(mLayout, cellBox.x + cellBox.width / 2f, cellBox.y + cellBox.height / 2f),
                "click cell $i",
            )
            assertEquals(mIds[i], m.focusedSlotId, "focused cell $i")
        }
        // Clicking in the gap between two cells still selects one of them (padded hit boxes).
        val c0 = mLayout.slots.first { it.id == mIds[0] }
        val c1 = mLayout.slots.first { it.id == mIds[1] }
        val gapX = (c0.x + c0.width + c1.x) / 2f
        assertTrue(m.focusAt(mLayout, gapX, c0.y + c0.height / 2f))
        assertTrue(m.focusedSlotId == mIds[0] || m.focusedSlotId == mIds[1])
        // Click far below the matrix → miss.
        assertFalse(m.focusAt(mLayout, mLayout.width / 2f, mLayout.height + 100f))
    }

    @Test
    fun `focusSlot focuses by id and rejects unknown ids`() {
        val e = ed()
        e.insertText("1")
        e.applyTemplate(TwoDTemplate.FRACTION)
        val ids = e.slotIds()
        assertEquals(ids[1], e.focusedSlotId)
        val rev = e.revision
        assertTrue(e.focusSlot(ids[0]))
        assertEquals(ids[0], e.focusedSlotId)
        assertEquals(1, e.focusedCaretIndex) // caret at end of numerator "1"
        assertEquals(rev + 1, e.revision)
        // Re-focusing with the same caret does not bump revision.
        val revAgain = e.revision
        assertTrue(e.focusSlot(ids[0]))
        assertEquals(revAgain, e.revision)
        // Unknown ids are rejected without side effects.
        val revUnknown = e.revision
        assertFalse(e.focusSlot(9999))
        assertFalse(e.focusSlot(-1))
        assertEquals(revUnknown, e.revision)
        assertEquals(ids[0], e.focusedSlotId)
        // Focus denominator: caret at end (empty → 0).
        assertTrue(e.focusSlot(ids[1]))
        assertEquals(0, e.focusedCaretIndex)
    }

    @Test
    fun `focusAt bump only happens when focus or caret changes`() {
        val e = ed()
        e.insertText("12345")
        val layout = e.lay()
        val box = layout.slots.single()
        // Click at the end (same as current caret) → returns true, no revision bump.
        val rev = e.revision
        assertTrue(e.focusAt(layout, box.x + box.width, box.y + 10f))
        assertEquals(5, e.focusedCaretIndex)
        assertEquals(rev, e.revision)
        // Click in the middle → caret changes → revision bumps.
        assertTrue(e.focusAt(layout, box.x + 32f, box.y + 10f))
        assertEquals(3, e.focusedCaretIndex)
        assertEquals(rev + 1, e.revision)
    }

    // ------------------------------------------------------------ revision & clear

    @Test
    fun `revision increments on every mutation and not on no-ops`() {
        val e = ed()
        assertEquals(0L, e.revision)
        e.insertText("1")
        assertEquals(1L, e.revision)
        e.insertText("+")
        assertEquals(2L, e.revision)
        e.insertText("")
        assertEquals(2L, e.revision)
        e.moveLeft()
        assertEquals(3L, e.revision)
        e.moveRight()
        assertEquals(4L, e.revision)
        e.moveRight() // caret at end, single slot → no-op
        assertEquals(4L, e.revision)
        e.backspace() // deletes '+'
        assertEquals(5L, e.revision)
        e.deleteForward() // at end, no next slot → no-op
        assertEquals(5L, e.revision)
        assertFalse(e.focusSlot(123456))
        assertEquals(5L, e.revision)
        e.applyTemplate(TwoDTemplate.FRACTION) // "1" → numerator, focus denominator
        assertEquals(6L, e.revision)
        e.backspace() // parent has content → focus numerator
        assertEquals(7L, e.revision)
        e.backspace() // deletes "1"
        assertEquals(8L, e.revision)
        e.backspace() // empty fraction collapses to root slot
        assertEquals(9L, e.revision)
        assertEquals(1, e.slotIds().size)
        e.backspace() // empty root: no-op
        assertEquals(9L, e.revision)
        e.loadFromText("1/2")
        assertEquals(10L, e.revision)
        e.clear()
        assertEquals(11L, e.revision)
        e.clear() // clear always resets & bumps
        assertEquals(12L, e.revision)
        // focusAt that changes the caret bumps; a miss does not.
        val layout = e.lay()
        val box = layout.slots.single()
        val rev = e.revision
        assertFalse(e.focusAt(layout, -100f, -100f))
        assertEquals(rev, e.revision)
    }

    @Test
    fun `clear resets to one empty root slot`() {
        val e = ed()
        e.insertText("1")
        e.applyTemplate(TwoDTemplate.MATRIX_2X2)
        e.put(1, "2")
        e.put(2, "3")
        e.put(3, "4")
        assertFalse(e.isEmpty)
        val rev = e.revision
        e.clear()
        assertTrue(e.isEmpty)
        assertEquals(rev + 1, e.revision)
        assertEquals(1, e.slotIds().size)
        assertTrue(e.root is TwoDSlotNode)
        assertEquals("", e.root.let { (it as TwoDSlotNode).text })
        assertEquals(0, e.focusedCaretIndex)
        assertEquals("", e.toText())
        assertEquals("Fill in all placeholders", e.validationError())
        assertNull(e.toAst())
        // The editor is fully usable again.
        e.insertText("2+2")
        assertEquals(bin(BinaryOp.ADD, num("2"), num("2")), e.toAst())
    }

    // ------------------------------------------------------------ engine evaluation

    private fun builtEditor(template: TwoDTemplate, vararg fills: String): TwoDEditor {
        val e = ed()
        e.applyTemplate(template)
        fills.forEachIndexed { i, text -> e.put(i, text) }
        assertNull(e.validationError(), "template $template must be complete: ${e.validationError()}")
        assertTrue(e.toText().isNotEmpty())
        return e
    }

    /** Evaluates the materialized AST and checks the text pipeline produces the same result. */
    private fun evalBuilt(template: TwoDTemplate, vararg fills: String): String {
        val e = builtEditor(template, *fills)
        val ast = e.toAst()
        assertNotNull(ast, "toAst for ${e.toText()}")
        val outcome = TestSupport.engine.evaluate(ast!!, EvalConfig())
        assertTrue(outcome.ok, "eval failed for ${e.toText()}: ${outcome.error}")
        val viaText = TestSupport.engine.evaluate(Parser.parse(e.toText()), EvalConfig())
        assertTrue(viaText.ok, "text pipeline failed for ${e.toText()}: ${viaText.error}")
        assertEquals(
            outcome.result?.text,
            viaText.result?.text,
            "materialized AST and parser text must agree for ${e.toText()}",
        )
        return outcome.result?.text ?: error("no result for ${e.toText()}")
    }

    private fun evalLoaded(input: String): String {
        val e = TwoDEditor()
        e.loadFromText(input)
        assertNull(e.validationError(), "validation for '$input'")
        val ast = e.toAst()
        assertNotNull(ast, "toAst for '$input'")
        val outcome = TestSupport.engine.evaluate(ast!!, EvalConfig())
        assertTrue(outcome.ok, "eval failed for loaded '$input': ${outcome.error}")
        val viaText = TestSupport.engine.evaluate(Parser.parse(e.toText()), EvalConfig())
        assertTrue(viaText.ok, "text pipeline failed for loaded '$input': ${viaText.error}")
        assertEquals(outcome.result?.text, viaText.result?.text, "AST/text agreement for '$input'")
        return outcome.result?.text ?: error("no result for '$input'")
    }

    @Test
    fun `materialized template ASTs evaluate through the engine`() {
        assertEquals("1/2", evalBuilt(TwoDTemplate.FRACTION, "1", "2"))
        assertEquals("7/3", evalBuilt(TwoDTemplate.FRACTION, "7", "3"))
        assertEquals("sqrt(2)", evalBuilt(TwoDTemplate.SQRT, "2"))
        assertEquals("2", evalBuilt(TwoDTemplate.SQRT, "4"))
        assertEquals("8", evalBuilt(TwoDTemplate.POWER, "2", "3"))
        assertEquals("x^2", evalBuilt(TwoDTemplate.POWER, "x", "2"))
        assertEquals("3", evalBuilt(TwoDTemplate.ABS, "-3"))
        assertEquals("2", evalBuilt(TwoDTemplate.NTH_ROOT, "3", "8"))
        assertEquals("x^3/3", evalBuilt(TwoDTemplate.INTEGRAL, "x^2"))
        assertEquals("9", evalBuilt(TwoDTemplate.DEFINITE_INTEGRAL, "0", "3", "x^2"))
        assertEquals("55", evalBuilt(TwoDTemplate.SUM, "1", "5", "k^2"))
        assertEquals("120", evalBuilt(TwoDTemplate.PRODUCT, "1", "5", "k"))
        assertEquals("0", evalBuilt(TwoDTemplate.LIMIT, "∞", "1/x"))
        assertEquals("{{1, 2}, {3, 4}}", evalBuilt(TwoDTemplate.MATRIX_2X2, "1", "2", "3", "4"))
        assertEquals(
            "{{1, 2, 3}, {4, 5, 6}, {7, 8, 9}}",
            evalBuilt(TwoDTemplate.MATRIX_3X3, "1", "2", "3", "4", "5", "6", "7", "8", "9"),
        )
    }

    @Test
    fun `loaded 2D expressions evaluate through the engine`() {
        assertEquals("1/2", evalLoaded("1/2"))
        assertEquals("sqrt(2)", evalLoaded("sqrt(2)"))
        assertEquals("x^2", evalLoaded("x^2"))
        assertEquals("1 + x^2", evalLoaded("x^2+1")) // Symja prints the constant first
        assertEquals("x^3/3", evalLoaded("integrate(x^2, x)"))
        assertEquals("9", evalLoaded("integrate(x^2, x, 0, 3)"))
        assertEquals("55", evalLoaded("sum(k^2, k, 1, 5)"))
        assertEquals("120", evalLoaded("product(k, k, 1, 5)"))
        assertEquals("0", evalLoaded("limit(1/x, x, ∞)"))
        assertEquals("{{1, 2}, {3, 4}}", evalLoaded("{{1, 2}, {3, 4}}"))
        assertEquals("-2", evalLoaded("det({{1, 2}, {3, 4}})"))
        assertEquals("{{1, 3}, {2, 4}}", evalLoaded("transpose({{1, 2}, {3, 4}})"))
        assertEquals("3", evalLoaded("abs(-3)"))
        assertEquals("2", evalLoaded("nthroot(3, 8)"))
    }
}
