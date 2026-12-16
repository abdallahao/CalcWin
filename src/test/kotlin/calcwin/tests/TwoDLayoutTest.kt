package calcwin.tests

import calcwin.input.TwoDDrawOp
import calcwin.input.TwoDEditor
import calcwin.input.TwoDInk
import calcwin.input.TwoDLayout
import calcwin.input.TwoDSlotBox
import calcwin.input.TwoDTemplate
import calcwin.input.TwoDTextAnchor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

/**
 * Phase 3 pure 2D layout tests.
 *
 * A deterministic fake measurer is used: `width = chars * 0.55 * fontPx`,
 * `height = fontPx * 1.25` (so at font 20: 11px per character, 25px line box,
 * 16.25px ascent, 8.75px descent). The layout is verified for every template and for
 * nested expressions: positive size, root bounds, slot boxes inside the root,
 * pairwise non-overlapping slots, a single focused slot with caret geometry,
 * draw-op glyphs/labels/bars inside the root, geometric relations (numerator above
 * denominator, matrix grid, superscript, bounds), hit-testing through `focusAt`,
 * content growth, font scaling and idempotence.
 */
class TwoDLayoutTest {
    private val fakeMeasure: (String, Float) -> Pair<Float, Float> = { text, font ->
        (text.length * 0.55f * font) to (font * 1.25f)
    }

    private fun TwoDEditor.lay(fontPx: Float = 20f): TwoDLayout = layout(fakeMeasure, fontPx)

    private fun TwoDEditor.put(index: Int, text: String) {
        val id = slotIds()[index]
        assertTrue(focusSlot(id), "slot index $index (id $id) must exist")
        insertText(text)
    }

    private fun filled(template: TwoDTemplate, vararg fills: String): TwoDEditor {
        val e = TwoDEditor()
        e.applyTemplate(template)
        fills.forEachIndexed { i, text -> e.put(i, text) }
        return e
    }

    private fun TwoDLayout.lines(): List<TwoDDrawOp.Line> = drawOps.filterIsInstance<TwoDDrawOp.Line>()
    private fun TwoDLayout.texts(): List<TwoDDrawOp.Text> = drawOps.filterIsInstance<TwoDDrawOp.Text>()
    private fun TwoDLayout.textValues(): List<String> = texts().map { it.text }

    private fun TwoDSlotBox.centerX(): Float = x + width / 2f
    private fun TwoDSlotBox.centerY(): Float = y + height / 2f

    private fun boxesOverlap(a: TwoDSlotBox, b: TwoDSlotBox, eps: Float = 0.01f): Boolean {
        val overlapX = minOf(a.x + a.width, b.x + b.width) - maxOf(a.x, b.x)
        val overlapY = minOf(a.y + a.height, b.y + b.height) - maxOf(a.y, b.y)
        return overlapX > eps && overlapY > eps
    }

    /**
     * Full invariant check for one editor at one font size: root/slot geometry,
     * caret bookkeeping, pairwise non-overlap, draw ops inside root, idempotence.
     */
    private fun assertLayoutInvariants(e: TwoDEditor, font: Float = 20f, label: String = "") {
        val layout = e.lay(font)
        val root = layout.root
        val tag = if (label.isEmpty()) "layout" else label

        // Total size and root bounds.
        assertTrue(layout.width > 0f, "$tag: total width must be positive")
        assertTrue(layout.height > 0f, "$tag: total height must be positive")
        assertEquals(0f, root.x, 0.001f, "$tag: root x")
        assertEquals(0f, root.y, 0.001f, "$tag: root y")
        assertEquals(layout.width, root.width, 0.001f, "$tag: root width == total width")
        assertEquals(layout.height, root.height, 0.001f, "$tag: root height == total height")
        assertEquals(font, layout.fontSizePx, 0.001f, "$tag: font size echoed")
        assertEquals(e.focusedSlotId, layout.focusedSlotId, "$tag: focused id echoed")

        // Slots: order, text and count match the editor's navigation order.
        assertEquals(e.slotIds(), layout.slots.map { it.id }, "$tag: slots in navigation order")
        assertEquals(e.slots().map { it.text }, layout.slots.map { it.text }, "$tag: slot texts")
        val focused = layout.slots.filter { it.focused }
        assertEquals(1, focused.size, "$tag: exactly one focused slot")
        val focusedBox = focused.single()
        assertEquals(e.focusedSlotId, focusedBox.id, "$tag: focused box id")
        assertEquals(
            e.focusedCaretIndex.coerceIn(0, focusedBox.text.length),
            focusedBox.cursorIndex,
            "$tag: focused caret index",
        )

        for (box in layout.slots) {
            val boxTag = "$tag slot ${box.id} '${box.text}'"
            assertTrue(box.width >= 1f, "$boxTag: width ${box.width} must be positive")
            assertTrue(box.height > 0f, "$boxTag: height ${box.height} must be positive")
            assertTrue(box.x >= root.x - 0.01f, "$boxTag: left inside root (${box.x} < ${root.x})")
            assertTrue(box.y >= root.y - 0.01f, "$boxTag: top inside root (${box.y} < ${root.y})")
            assertTrue(
                box.x + box.width <= root.right + 0.01f,
                "$boxTag: right inside root (${box.x + box.width} > ${root.right})",
            )
            assertTrue(
                box.y + box.height <= root.bottom + 0.01f,
                "$boxTag: bottom inside root (${box.y + box.height} > ${root.bottom})",
            )
            assertTrue(box.baselineY > box.y && box.baselineY < box.y + box.height, "$boxTag: baseline inside line box")
            assertEquals(box.text.isBlank(), box.empty, "$boxTag: empty flag")
            if (box.empty) {
                assertTrue(box.width >= 16f - 0.01f, "$boxTag: empty slot keeps minimum width (${box.width})")
            }

            // Caret geometry: one boundary per character, plus the start.
            assertEquals(box.text.length + 1, box.caretXs.size, "$boxTag: caretXs size")
            assertEquals(box.x, box.caretXs.first(), 0.001f, "$boxTag: first caret at slot left")
            if (box.text.isEmpty()) {
                assertEquals(listOf(box.x), box.caretXs, "$boxTag: empty slot has a single caret boundary")
            } else {
                assertEquals(box.x + box.width, box.caretXs.last(), 0.001f, "$boxTag: last caret at slot right")
            }
            for (i in 1 until box.caretXs.size) {
                assertTrue(
                    box.caretXs[i] >= box.caretXs[i - 1] - 0.001f,
                    "$boxTag: caret positions must be non-decreasing: ${box.caretXs}",
                )
            }
            if (box.focused) {
                assertEquals(
                    box.caretXs[box.cursorIndex],
                    box.cursorX,
                    0.01f,
                    "$boxTag: cursorX must equal the caret boundary",
                )
            } else {
                assertEquals(0, box.cursorIndex, "$boxTag: unfocused cursor index")
                assertEquals(box.x, box.cursorX, 0.001f, "$boxTag: unfocused cursorX at slot left")
            }
        }

        // All slot boxes are pairwise non-overlapping (stronger than siblings only).
        for (i in layout.slots.indices) {
            for (j in i + 1 until layout.slots.size) {
                val a = layout.slots[i]
                val b = layout.slots[j]
                assertFalse(
                    boxesOverlap(a, b),
                    "$tag: slots ${a.id} '${a.text}' and ${b.id} '${b.text}' overlap: $a vs $b",
                )
            }
        }

        // Draw ops stay inside the root and are finite.
        for (op in layout.drawOps) {
            when (op) {
                is TwoDDrawOp.Line -> {
                    assertTrue(op.thickness > 0f, "$tag: line thickness: $op")
                    assertTrue(
                        minOf(op.x1, op.x2) >= root.x - 0.01f && maxOf(op.x1, op.x2) <= root.right + 0.01f,
                        "$tag: line x outside root: $op (root $root)",
                    )
                    assertTrue(
                        minOf(op.y1, op.y2) >= root.y - 0.01f && maxOf(op.y1, op.y2) <= root.bottom + 0.01f,
                        "$tag: line y outside root: $op (root $root)",
                    )
                }
                is TwoDDrawOp.Text -> {
                    assertTrue(op.fontSizePx > 0f, "$tag: text font size: $op")
                    assertTrue(op.text.isNotEmpty(), "$tag: text op must not be empty")
                    assertTrue(op.x >= root.x - 0.01f && op.x <= root.right + 0.01f, "$tag: text x outside root: $op")
                    assertTrue(op.y >= root.y - 0.01f && op.y <= root.bottom + 0.01f, "$tag: text y outside root: $op")
                }
                is TwoDDrawOp.Rect -> {
                    assertTrue(op.width > 0f && op.height > 0f, "$tag: rect size: $op")
                }
            }
        }

        // Purity: laying out again yields an equal layout and does not mutate the editor.
        val revisionBefore = e.revision
        assertEquals(layout, e.lay(font), "$tag: layout must be idempotent")
        assertEquals(revisionBefore, e.revision, "$tag: layout must not mutate the editor")
    }

    private val invariantEditors: List<Pair<String, TwoDEditor>> = listOf(
        "empty root" to TwoDEditor(),
        "root text" to TwoDEditor().apply { insertText("12+3") },
        "fraction" to filled(TwoDTemplate.FRACTION, "1", "2"),
        "fraction long" to TwoDEditor("12345/678"),
        "sqrt" to filled(TwoDTemplate.SQRT, "x + 1"),
        "nth root" to filled(TwoDTemplate.NTH_ROOT, "3", "8"),
        "power" to filled(TwoDTemplate.POWER, "x", "2"),
        "abs" to filled(TwoDTemplate.ABS, "-3"),
        "integral" to filled(TwoDTemplate.INTEGRAL, "x^2"),
        "definite integral" to filled(TwoDTemplate.DEFINITE_INTEGRAL, "0", "3", "x^2"),
        "sum" to filled(TwoDTemplate.SUM, "1", "5", "k^2"),
        "product" to filled(TwoDTemplate.PRODUCT, "1", "5", "k"),
        "limit" to filled(TwoDTemplate.LIMIT, "∞", "1/x"),
        "matrix 2x2" to filled(TwoDTemplate.MATRIX_2X2, "1", "2", "3", "4"),
        "matrix 3x3" to filled(TwoDTemplate.MATRIX_3X3, "1", "2", "3", "4", "5", "6", "7", "8", "9"),
        "sqrt of fraction" to TwoDEditor("sqrt((x+1)/(2))"),
        "power of fraction" to TwoDEditor("(1/2)^3"),
        "fraction in matrix" to TwoDEditor("{{(1)/(2), 3}, {4, 5}}"),
        "rich matrix" to TwoDEditor("{{1/2, x + 1}, {2^3, sqrt(4)}}"),
        "row matrix" to TwoDEditor("{1, 2, 3, 4, 5}"),
        "column matrix" to TwoDEditor("{{1}, {2}, {3}}"),
        "definite integral with power" to TwoDEditor("integrate((x^2)^(3), x, 0, 1)"),
        "sum with power" to TwoDEditor("sum((k)^(2), k, 1, 5)"),
        "product with power" to TwoDEditor("product((k)^(2), k, 1, 4)"),
        "limit of fraction" to TwoDEditor("limit((1)/(x), x, ∞)"),
        "nth root of fraction" to TwoDEditor("nthroot(3, (1)/(2))"),
        "abs of fraction" to TwoDEditor("abs((1)/(2))"),
        "empty matrix template" to TwoDEditor().apply { applyTemplate(TwoDTemplate.MATRIX_2X2) },
        "nested sqrt/fraction/power" to TwoDEditor().apply {
            insertText("x")
            applyTemplate(TwoDTemplate.SQRT)
            applyTemplate(TwoDTemplate.FRACTION)
            insertText("2")
            moveLeft()
            moveLeft()
            insertText("+1")
            applyTemplate(TwoDTemplate.POWER)
            insertText("2")
        },
    )

    // ------------------------------------------------------------ global invariants

    @Test
    fun `all templates and nested expressions satisfy layout invariants at several font sizes`() {
        // Every template is covered by the invariant editors (2x2/3x3 matrices and the
        // rest), plus the nested and loaded cases.
        val templatesCovered = setOf(
            TwoDTemplate.FRACTION, TwoDTemplate.SQRT, TwoDTemplate.NTH_ROOT, TwoDTemplate.POWER,
            TwoDTemplate.ABS, TwoDTemplate.INTEGRAL, TwoDTemplate.DEFINITE_INTEGRAL, TwoDTemplate.SUM,
            TwoDTemplate.PRODUCT, TwoDTemplate.LIMIT, TwoDTemplate.MATRIX_2X2, TwoDTemplate.MATRIX_3X3,
        )
        assertEquals(TwoDTemplate.entries.toSet(), templatesCovered)
        for ((label, e) in invariantEditors) {
            for (font in listOf(16f, 20f, 28f)) {
                assertLayoutInvariants(e, font, "$label @${font}px")
            }
        }
    }

    @Test
    fun `empty root layout has exact geometry`() {
        val e = TwoDEditor()
        val layout = e.lay(20f)
        val box = layout.slots.single()
        // Font 20: min width = max(16, 0.8*20) = 16; line height = 25; padding = 4.
        assertEquals(16f, box.width, 0.001f)
        assertEquals(25f, box.height, 0.001f)
        assertEquals(4f, box.x, 0.001f)
        assertEquals(4f, box.y, 0.001f)
        assertEquals(4f + 0.65f * 25f, box.baselineY, 0.01f)
        assertEquals(box.x, box.cursorX, 0.001f)
        assertEquals(0, box.cursorIndex)
        assertEquals(listOf(box.x), box.caretXs)
        assertTrue(box.empty)
        assertTrue(box.focused)
        assertEquals(16f + 8f, layout.width, 0.001f)
        assertEquals(25f + 8f, layout.height, 0.001f)
        assertEquals(0f, layout.root.x, 0.001f)
        assertEquals(0f, layout.root.y, 0.001f)
        assertEquals(layout.width, layout.root.width, 0.001f)
        assertEquals(layout.height, layout.root.height, 0.001f)
        assertTrue(layout.drawOps.isEmpty(), "an empty root slot has no draw ops")
    }

    // ------------------------------------------------------------ fraction

    @Test
    fun `fraction layout stacks numerator above the bar and denominator below it`() {
        // 1/2 at font 20: both slots are 11×25 with 16.25 ascent / 8.75 descent.
        val e = TwoDEditor("1/2")
        val layout = e.lay(20f)
        val (num, den) = layout.slots
        assertEquals("1", num.text)
        assertEquals("2", den.text)
        assertEquals(25f, num.height, 0.01f)
        assertEquals(11f, num.width, 0.01f)

        // Numerator above, denominator below, centered on the same axis.
        assertTrue(num.y + num.height < den.y, "numerator box must end above the denominator box")
        assertTrue(num.baselineY < den.baselineY)
        assertEquals(num.centerX(), den.centerX(), 0.01f, "both children are centered on the fraction axis")
        assertEquals(layout.root.x + layout.width / 2f, num.centerX(), 0.01f, "fraction centered in root")
        assertTrue(num.focused)
        assertFalse(den.focused)

        // Fraction bar: one horizontal line between the two slots, spanning the fraction.
        val lines = layout.lines()
        assertEquals(1, lines.size, "fraction emits exactly the bar")
        val bar = lines.single()
        assertEquals(bar.y1, bar.y2, 0.001f)
        assertTrue(abs(bar.x2 - bar.x1) > abs(bar.y2 - bar.y1), "bar is horizontal")
        assertEquals(4f, bar.x1, 0.05f) // root padding 4
        assertEquals(4f + maxOf(num.width, den.width) + 2 * 0.14f * 20f, bar.x2, 0.05f)
        assertTrue(bar.y1 > num.baselineY && bar.y1 < den.baselineY, "bar sits between the baselines")
        assertEquals(num.baselineY + 0.26f * 20f + 0.08f * 20f / 2f, bar.y1, 0.05f)
        assertTrue(bar.thickness > 0f)

        // Exact metrics from the formulas at font 20 (gap 5.2, bar 1.6, side 2.8, pad 4):
        // numerator top = pad; bar = num baseline + gap + bar/2; denominator top = bar + gap + bar/2.
        assertEquals(4f, num.y, 0.05f)
        assertEquals(4f + 22.25f + 5.2f + 0.8f, den.y, 0.05f)
        assertEquals(4f + 22.25f, bar.y1, 0.05f)
        // ascent = gap + bar/2 + num.ascent = 22.25; descent = gap + bar/2 + den.height = 31.
        val contentHeight = 5.2f + 0.8f + 16.25f + 5.2f + 0.8f + 16.25f + 8.75f // 53.25
        assertEquals(53.25f, contentHeight, 0.001f)
        assertEquals(4f + contentHeight + 4f, layout.height, 0.05f)
        assertEquals(4f + 11f + 5.6f + 4f, layout.width, 0.05f)
        // Deterministic / idempotent.
        assertEquals(layout, e.lay(20f))
    }

    @Test
    fun `root grows with content`() {
        val e = TwoDEditor()
        val empty = e.lay()
        e.insertText("12345")
        val text = e.lay()
        assertTrue(text.width > empty.width, "typing grows the root width")
        assertEquals(empty.height, text.height, 0.01f, "a single line keeps the same height")

        val fraction = TwoDEditor("1/2").lay()
        assertTrue(fraction.height > empty.height, "a fraction is taller than a single line")
        assertTrue(fraction.width > empty.width, "a fraction is wider than an empty slot")

        val longer = TwoDEditor("12345/2").lay()
        val short = TwoDEditor("1/2").lay()
        assertTrue(longer.width > short.width, "longer numerator grows the fraction width")
        assertEquals(longer.height, short.height, 0.01f, "single-line children keep the same fraction height")

        val nested = TwoDEditor("sqrt((x+1)/(2))").lay()
        assertTrue(nested.height > fraction.height, "nesting a fraction in a root adds height")
        assertTrue(nested.width > fraction.width, "nesting a fraction in a root adds width")

        val m2 = filled(TwoDTemplate.MATRIX_2X2, "1", "2", "3", "4").lay()
        val m3 = filled(TwoDTemplate.MATRIX_3X3, "1", "2", "3", "4", "5", "6", "7", "8", "9").lay()
        assertTrue(m3.height > m2.height, "3x3 matrix is taller than 2x2")
        assertTrue(m3.width > m2.width, "3x3 matrix is wider than 2x2")
        assertTrue(m2.height > empty.height)
    }

    // ------------------------------------------------------------ slots, caret & fonts

    @Test
    fun `slot text metrics caret positions and focus flags follow the editor`() {
        val e = TwoDEditor()
        e.insertText("abc")
        val layout = e.lay(20f)
        val box = layout.slots.single()
        assertEquals("abc", box.text)
        assertEquals(33f, box.width, 0.01f)
        assertEquals(25f, box.height, 0.01f)
        assertTrue(box.focused)
        assertFalse(box.empty)
        assertEquals(3, box.cursorIndex)
        assertEquals(box.x + 33f, box.cursorX, 0.01f)
        assertEquals(
            listOf(box.x, box.x + 11f, box.x + 22f, box.x + 33f),
            box.caretXs,
        )
        // Move the caret: the layout reflects the new cursor index and x.
        e.moveLeft()
        val moved = e.lay(20f).slots.single()
        assertEquals(2, moved.cursorIndex)
        assertEquals(moved.x + 22f, moved.cursorX, 0.01f)
        assertEquals(box.caretXs, moved.caretXs, "text geometry is unchanged by caret movement")

        // A non-focused slot reports cursor index 0 and cursorX at its left edge.
        val f = TwoDEditor("1/2")
        val fLayout = f.lay(20f)
        val numerator = fLayout.slots.first { it.focused }
        val denominator = fLayout.slots.first { !it.focused }
        assertEquals(numerator.id, f.focusedSlotId)
        assertEquals(0, denominator.cursorIndex)
        assertEquals(denominator.x, denominator.cursorX, 0.001f)
        assertEquals(numerator.x + numerator.width, numerator.cursorX, 0.001f)
    }

    @Test
    fun `font size scales the layout and empty slots keep a minimum width`() {
        val e = TwoDEditor("1/2")
        val small = e.lay(20f)
        val big = e.lay(40f)
        assertTrue(big.width > small.width)
        assertTrue(big.height > small.height)
        val sNum = small.slots[0]
        val bNum = big.slots[0]
        assertEquals(sNum.width * 2f, bNum.width, 0.01f, "text width scales linearly with font size")
        assertEquals(sNum.height * 2f, bNum.height, 0.01f, "line height scales linearly with font size")
        assertEquals(sNum.baselineY - sNum.y, (bNum.baselineY - bNum.y) / 2f, 0.05f)
        // Root padding also scales (0.20 × font, at least 4): 4 at 20, 8 at 40.
        assertEquals(8f, TwoDEditor().lay(40f).slots.single().x, 0.01f)
        assertEquals(4f, TwoDEditor().lay(20f).slots.single().x, 0.01f)
        assertEquals(0.14f * 40f, (big.width - 2f * 8f - bNum.width) / 2f, 0.1f)

        // Empty-slot minimum width: max(16, 0.8 × font).
        val empty = TwoDEditor()
        assertEquals(16f, empty.lay(10f).slots.single().width, 0.01f)
        assertEquals(16f, empty.lay(20f).slots.single().width, 0.01f)
        assertEquals(32f, empty.lay(40f).slots.single().width, 0.01f)
        // An invalid font size falls back to 20px instead of producing a degenerate layout.
        val fallback = empty.lay(0f)
        assertEquals(20f, fallback.fontSizePx, 0.001f)
        assertTrue(fallback.width > 0f && fallback.height > 0f)
    }

    // ------------------------------------------------------------ template geometry

    @Test
    fun `radicals emit a radical sign and overline above the radicand`() {
        // sqrt(x + 1): one slot, 3 radical strokes, overline above the slot.
        val e = filled(TwoDTemplate.SQRT, "x + 1")
        val layout = e.lay(20f)
        val radicand = layout.slots.single()
        val lines = layout.lines()
        assertEquals(3, lines.size, "down-tick, up-stroke and overline")
        val overline = lines.single { abs(it.y1 - it.y2) < 0.001f && abs(it.x1 - it.x2) > 1f }
        assertTrue(overline.y1 < radicand.y, "overline is above the radicand line box")
        assertTrue(overline.x1 <= radicand.x, "overline starts left of the radicand")
        assertTrue(overline.x2 >= radicand.x + radicand.width, "overline covers the radicand")
        assertTrue(lines.any { it.x1 < radicand.x }, "radical sign starts left of the radicand")
        assertTrue(lines.any { it.y2 > radicand.y + radicand.height / 2f }, "radical descends below the baseline")
        assertTrue(lines.all { abs(it.x1 - radicand.x) > 0.001f || abs(it.y1 - radicand.y) > 0.001f })
        assertTrue(layout.texts().isEmpty(), "no fixed text labels in a square root")
        // The slot is not overlapped by the radical strokes.
        for (line in lines) {
            val xOut = maxOf(line.x1, line.x2) <= radicand.x + 0.01f || minOf(line.x1, line.x2) >= radicand.x + radicand.width - 0.01f
            val yOut = maxOf(line.y1, line.y2) <= radicand.y + 0.01f || minOf(line.y1, line.y2) >= radicand.y + radicand.height - 0.01f
            assertTrue(xOut || yOut, "radical stroke must not cross the radicand box: $line vs $radicand")
        }

        // nthroot(3, 8): index is a smaller slot above-left of the radicand.
        val n = filled(TwoDTemplate.NTH_ROOT, "3", "8")
        val nLayout = n.lay(20f)
        val (index, radicand2) = nLayout.slots
        assertEquals(0.62f * 20f, index.fontSizePx, 0.01f, "index uses the smaller font")
        assertTrue(index.y < radicand2.y, "index top sits above the radicand top")
        assertTrue(index.baselineY < radicand2.baselineY, "index baseline is raised")
        assertTrue(index.x + index.width < radicand2.x, "index is left of the radicand (x-disjoint)")
        assertTrue(index.height < radicand2.height, "index is smaller than the radicand line")
        assertEquals(3, nLayout.lines().size)
        assertTrue(nLayout.lines().all { minOf(it.x1, it.x2) > index.x + index.width - 0.01f }, "radical starts right of the index")
        val nOverline = nLayout.lines().single { abs(it.y1 - it.y2) < 0.001f && abs(it.x1 - it.x2) > 1f }
        assertTrue(nOverline.y1 < radicand2.y, "overline above the radicand")
        assertTrue(nOverline.x2 >= radicand2.x + radicand2.width, "overline covers the radicand")
    }

    @Test
    fun `power layout raises and shrinks the exponent`() {
        val e = filled(TwoDTemplate.POWER, "x", "2")
        val layout = e.lay(20f)
        val (base, exponent) = layout.slots
        assertEquals(20f, base.fontSizePx, 0.01f)
        assertEquals(0.68f * 20f, exponent.fontSizePx, 0.01f)
        assertTrue(exponent.height < base.height, "exponent is smaller")
        assertTrue(exponent.baselineY < base.baselineY, "exponent baseline is raised")
        assertTrue(exponent.y < base.y, "exponent top is above the base top")
        assertTrue(exponent.x >= base.x + base.width, "exponent sits to the right of the base")
        assertTrue(layout.drawOps.isEmpty(), "plain power emits no op of its own")
        assertEquals(1f, exponent.x - (base.x + base.width), 0.05f, "0.05 × font gap between base and exponent")

        // A tall base (fraction) raises the exponent relative to the base top.
        val tall = TwoDEditor("(1/2)^3")
        val tallLayout = tall.lay(20f)
        val baseSlots = tallLayout.slots.take(2)
        val tallExp = tallLayout.slots[2]
        assertEquals(2, baseSlots.size)
        assertTrue(tallExp.y < baseSlots[0].y, "exponent rises above a tall base")
        assertTrue(tallExp.x >= maxOf(baseSlots[0].x + baseSlots[0].width, baseSlots[1].x + baseSlots[1].width), "exponent right of the fraction")
        assertTrue(tallExp.fontSizePx < 20f)
        assertEquals(3, tallLayout.slots.size)
    }

    @Test
    fun `absolute value bars flank the child and contain it vertically`() {
        val e = filled(TwoDTemplate.ABS, "-3")
        val layout = e.lay(20f)
        val child = layout.slots.single()
        val lines = layout.lines()
        assertEquals(2, lines.size)
        assertTrue(lines.all { abs(it.x1 - it.x2) < 0.001f }, "both bars are vertical")
        val left = lines.minByOrNull { it.x1 }!!
        val right = lines.maxByOrNull { it.x1 }!!
        assertTrue(left.x1 < child.x, "left bar is left of the child")
        assertTrue(right.x1 > child.x + child.width, "right bar is right of the child")
        assertTrue(left.y1 <= child.y && left.y2 >= child.y + child.height, "bars cover the child vertically")
        assertTrue(right.y1 <= child.y && right.y2 >= child.y + child.height)
        assertEquals(left.y1, right.y1, 0.001f)
        assertEquals(left.y2, right.y2, 0.001f)
        assertTrue(layout.texts().isEmpty())
        assertTrue(child.x >= left.x1 + left.thickness / 2f, "child does not overlap the left bar")
        assertTrue(child.x + child.width <= right.x1 - right.thickness / 2f, "child does not overlap the right bar")
    }

    @Test
    fun `integral layout places the sign before the bounds and the differential after the body`() {
        // Definite integral loaded from text: bounds are 0.62×font slots left of the body.
        val e = TwoDEditor("integrate(x^2, x, 0, 3)")
        val layout = e.lay(20f)
        val (lower, upper, base, exponent) = layout.slots
        assertEquals("0", lower.text)
        assertEquals("3", upper.text)
        assertEquals("x", base.text)
        assertEquals("2", exponent.text)
        assertEquals(0.62f * 20f, lower.fontSizePx, 0.01f)
        assertEquals(0.62f * 20f, upper.fontSizePx, 0.01f)
        assertTrue(upper.y + upper.height <= lower.y + 0.01f, "upper bound above lower bound")
        assertTrue(upper.baselineY < lower.baselineY)
        assertTrue(upper.x + upper.width <= base.x + 0.01f, "bounds are left of the integrand")
        assertTrue(lower.x + lower.width <= base.x + 0.01f)
        assertTrue(base.x + base.width <= exponent.x + 0.01f, "integrand is the power base + exponent")

        val texts = layout.texts()
        assertEquals(listOf("∫", "dx"), texts.map { it.text })
        val sign = texts.first { it.text == "∫" }
        val differential = texts.first { it.text == "dx" }
        assertTrue(sign.fontSizePx >= 1.5f * 20f, "integral sign is a large glyph")
        assertTrue(sign.x < upper.x, "integral sign is left of the bounds")
        // With the fake measurer a glyph advances 0.55 × font: the ∫ glyph ends before
        // the bounds column, which in turn ends before the integrand.
        val signAdvance = 0.55f * sign.fontSizePx
        assertTrue(sign.x + signAdvance <= upper.x + 0.01f, "integral glyph ends before the bounds")
        assertTrue(sign.x + signAdvance <= base.x + 0.01f, "integral sign is left of the integrand")
        assertTrue(differential.x > exponent.x + exponent.width, "dx follows the integrand")
        assertTrue(differential.x > base.x + base.width)
        assertTrue(differential.y > base.y && differential.y < base.y + base.height, "dx baseline aligns with the body")
        assertTrue(layout.lines().isEmpty(), "the integral sign is a glyph, not stroked lines")

        // Indefinite integral: one body slot, no bounds. (Filled by typing "x^2" into the
        // slot, so the body is a single plain slot rather than a nested power.)
        val indef = filled(TwoDTemplate.INTEGRAL, "x^2")
        val indefLayout = indef.lay(20f)
        val body = indefLayout.slots.single()
        assertEquals("x^2", body.text)
        assertEquals(listOf("∫", "dx"), indefLayout.textValues())
        val indefSign = indefLayout.texts().first { it.text == "∫" }
        val indefDx = indefLayout.texts().first { it.text == "dx" }
        assertTrue(indefSign.x + 0.55f * indefSign.fontSizePx <= body.x + 0.01f, "sign left of the body")
        assertTrue(indefDx.x > body.x + body.width, "dx follows the body")

        // Variable symbol flows into the differential label and is not an editable slot.
        val inT = TwoDEditor("integrate(t^2, t, 0, 1)")
        val tLayout = inT.lay(20f)
        assertEquals(listOf("∫", "dt"), tLayout.textValues())
        assertEquals(4, tLayout.slots.size, "bounds + power base/exponent only; no variable slot")
        assertTrue(tLayout.slots.any { it.text == "t" })
        assertFalse(tLayout.slots.any { it.text == "dt" })
    }

    @Test
    fun `sum product and limit layouts stack limits beside the glyphs`() {
        // Sum: k=1 above? No — upper "5" above the ∑, lower "k=1" below it; body right.
        val sum = TwoDEditor("sum(k^2, k, 1, 5)")
        val sLayout = sum.lay(20f)
        val (sLower, sUpper, sBase, sExp) = sLayout.slots
        assertEquals("1", sLower.text)
        assertEquals("5", sUpper.text)
        assertEquals(0.62f * 20f, sLower.fontSizePx, 0.01f)
        assertEquals(0.62f * 20f, sUpper.fontSizePx, 0.01f)
        assertEquals(listOf("∑", "k="), sLayout.textValues())
        val sigma = sLayout.texts().first { it.text == "∑" }
        val kLabel = sLayout.texts().first { it.text == "k=" }
        assertTrue(sigma.fontSizePx >= 1.5f * 20f, "sum glyph is large")
        assertTrue(sigma.x < sLower.x && sigma.x < sUpper.x, "glyph left of its limits")
        assertTrue(kLabel.x < sLower.x, "k= prefix precedes the lower limit slot")
        assertTrue(sUpper.y + sUpper.height <= sLower.y + 0.01f, "upper limit above lower limit")
        assertTrue(sUpper.baselineY < sLower.baselineY)
        assertTrue(sLower.x < sBase.x && sUpper.x < sBase.x, "limits are left of the body")
        assertTrue(sBase.x + sBase.width <= sExp.x + 0.01f, "body is the power base + exponent")

        // Product: same column structure with ∏.
        val product = TwoDEditor("product(k, k, 1, 5)")
        val pLayout = product.lay(20f)
        assertEquals(listOf("∏", "k="), pLayout.textValues())
        val pi = pLayout.texts().first { it.text == "∏" }
        assertTrue(pi.fontSizePx >= 1.5f * 20f)
        val pLower = pLayout.slots[0]
        val pUpper = pLayout.slots[1]
        val pBody = pLayout.slots[2]
        assertTrue(pUpper.y + pUpper.height <= pLower.y + 0.01f)
        assertTrue(pLower.x + pLower.width <= pBody.x + 0.01f)

        // Loaded sum with an explicit variable symbol j → "j=" label, j in the body.
        val inJ = TwoDEditor("sum(j^2, j, 1, 5)")
        assertEquals(listOf("∑", "j="), inJ.lay(20f).textValues())
        assertEquals(listOf("1", "5", "j", "2"), inJ.slots().map { it.text })

        // Limit: "lim" with "x→target" underneath; the expression is to the right.
        val limit = TwoDEditor("limit(1/x, x, ∞)")
        val lLayout = limit.lay(20f)
        val (target, fracNum, fracDen) = lLayout.slots
        assertEquals("∞", target.text)
        assertEquals(0.62f * 20f, target.fontSizePx, 0.01f)
        assertEquals(listOf("lim", "x→"), lLayout.textValues())
        val lim = lLayout.texts().first { it.text == "lim" }
        val arrow = lLayout.texts().first { it.text == "x→" }
        assertTrue(lim.x < target.x, "lim is left of its target row")
        assertTrue(arrow.x < target.x, "x→ prefix precedes the target slot")
        assertTrue(target.y > lim.y, "target row sits below the lim baseline")
        assertTrue(target.x + target.width <= fracNum.x + 0.01f, "target row is left of the expression")
        assertTrue(target.x + target.width <= fracDen.x + 0.01f)
        assertTrue(fracNum.y + fracNum.height <= fracDen.y + 0.01f, "expression is the fraction 1/x")

        // Limit target above/below relations still hold for a non-symbol variable.
        val inY = TwoDEditor("limit(1/x, y, 0)")
        assertEquals(listOf("lim", "y→"), inY.lay(20f).textValues())
        assertEquals(listOf("0", "1", "x"), inY.slots().map { it.text })
    }

    @Test
    fun `matrix cells form a grid with brackets around them`() {
        val e = TwoDEditor("{{1, 2}, {3, 4}}")
        val layout = e.lay(20f)
        val (c00, c01, c10, c11) = layout.slots
        // Row 0: same baseline; row 1: same baseline, below row 0.
        assertEquals(c00.baselineY, c01.baselineY, 0.01f, "row 0 shares a baseline")
        assertEquals(c10.baselineY, c11.baselineY, 0.01f, "row 1 shares a baseline")
        assertTrue(c10.baselineY > c00.baselineY, "row 1 is below row 0")
        assertTrue(c00.y + c00.height <= c10.y + 0.01f, "rows do not overlap")
        assertEquals(c00.y, c01.y, 0.01f, "cells in a row have the same box top (same font/slot height)")
        assertEquals(c10.y, c11.y, 0.01f)
        // Column alignment: cells in the same column share x (same text width here).
        assertEquals(c00.x, c10.x, 0.01f, "column 0 is aligned")
        assertEquals(c01.x, c11.x, 0.01f, "column 1 is aligned")
        assertTrue(c01.x >= c00.x + c00.width + 11f - 0.01f, "column gap is 0.55 × font (11px)")
        assertTrue(c10.y >= c00.y + c00.height + 7f - 0.01f, "row gap is 0.35 × font (7px)")
        assertEquals(c00.width, 11f, 0.01f)
        assertEquals(c00.height, 25f, 0.01f)

        // Brackets: 6 strokes, verticals outside the grid, spanning the grid height.
        val lines = layout.lines()
        assertEquals(6, lines.size)
        val verticals = lines.filter { abs(it.x1 - it.x2) < 0.001f }.sortedBy { it.x1 }
        assertEquals(2, verticals.size)
        val left = verticals[0]
        val right = verticals[1]
        assertTrue(left.x1 < c00.x, "left bracket is left of the first cell")
        assertTrue(right.x1 > c01.x + c01.width, "right bracket is right of the last cell")
        assertEquals(4f, left.y1, 0.05f, "bracket starts at the root padding")
        assertEquals(layout.height - 4f, left.y2, 0.05f, "bracket ends at the bottom root padding")
        assertEquals(left.y1, right.y1, 0.001f)
        assertEquals(left.y2, right.y2, 0.001f)
        assertTrue(left.y1 <= c00.y && left.y2 >= c10.y + c10.height, "bracket covers both rows")
        // Ticks point inward from each vertical.
        val topTicks = lines.filter { abs(it.y1 - it.y2) < 0.001f && abs(it.y1 - left.y1) < 0.01f }
        assertEquals(2, topTicks.size)
        assertTrue(topTicks.any { minOf(it.x1, it.x2) == left.x1 && maxOf(it.x1, it.x2) > left.x1 })
        assertTrue(topTicks.any { maxOf(it.x1, it.x2) == right.x1 && minOf(it.x1, it.x2) < right.x1 })
        assertTrue(layout.texts().isEmpty(), "matrix brackets are strokes, not labels")

        // 3x3: three distinct row baselines, three aligned columns.
        val m3 = filled(TwoDTemplate.MATRIX_3X3, "1", "2", "3", "4", "5", "6", "7", "8", "9")
        val l3 = m3.lay(20f)
        val rows = l3.slots.chunked(3)
        assertEquals(3, rows.size)
        val baselines = rows.map { it[0].baselineY }
        assertEquals(3, baselines.distinct().size, "three distinct row baselines")
        assertTrue(baselines[0] < baselines[1] && baselines[1] < baselines[2])
        for (row in rows) {
            assertEquals(row[0].baselineY, row[1].baselineY, 0.01f)
            assertEquals(row[1].baselineY, row[2].baselineY, 0.01f)
            assertTrue(row[0].x < row[1].x && row[1].x < row[2].x)
        }
        for (col in 0 until 3) {
            assertEquals(rows[0][col].x, rows[1][col].x, 0.01f, "column $col aligned")
            assertEquals(rows[1][col].x, rows[2][col].x, 0.01f, "column $col aligned")
        }
        assertEquals(6, l3.lines().size)
    }

    @Test
    fun `fixed labels and glyphs are emitted for every template`() {
        // Fraction: 1 bar, no labels. Sqrt: 3 strokes, no labels. Abs: 2 bars, no labels.
        assertEquals(1, filled(TwoDTemplate.FRACTION, "1", "2").lay().lines().size)
        assertTrue(filled(TwoDTemplate.FRACTION, "1", "2").lay().texts().isEmpty())
        assertEquals(3, filled(TwoDTemplate.SQRT, "2").lay().lines().size)
        assertTrue(filled(TwoDTemplate.SQRT, "2").lay().texts().isEmpty())
        assertEquals(3, filled(TwoDTemplate.NTH_ROOT, "3", "8").lay().lines().size)
        assertTrue(filled(TwoDTemplate.NTH_ROOT, "3", "8").lay().texts().isEmpty())
        assertEquals(2, filled(TwoDTemplate.ABS, "-3").lay().lines().size)
        assertTrue(filled(TwoDTemplate.ABS, "-3").lay().texts().isEmpty())
        assertTrue(filled(TwoDTemplate.POWER, "x", "2").lay().drawOps.isEmpty())

        // Glyphs / labels per template.
        assertEquals(listOf("∫", "dx"), filled(TwoDTemplate.INTEGRAL, "x^2").lay().textValues())
        assertEquals(listOf("∫", "dx"), filled(TwoDTemplate.DEFINITE_INTEGRAL, "0", "3", "x^2").lay().textValues())
        assertEquals(listOf("∑", "k="), filled(TwoDTemplate.SUM, "1", "5", "k^2").lay().textValues())
        assertEquals(listOf("∏", "k="), filled(TwoDTemplate.PRODUCT, "1", "5", "k").lay().textValues())
        assertEquals(listOf("lim", "x→"), filled(TwoDTemplate.LIMIT, "∞", "1/x").lay().textValues())
        assertEquals(6, filled(TwoDTemplate.MATRIX_2X2, "1", "2", "3", "4").lay().lines().size)
        assertTrue(filled(TwoDTemplate.MATRIX_2X2, "1", "2", "3", "4").lay().texts().isEmpty())
        assertEquals(6, filled(TwoDTemplate.MATRIX_3X3, "1", "2", "3", "4", "5", "6", "7", "8", "9").lay().lines().size)

        // Ink roles: big glyphs/structural ink is MAIN; bound prefixes are MUTED.
        val sumLayout = filled(TwoDTemplate.SUM, "1", "5", "k^2").lay()
        val sigma = sumLayout.texts().first { it.text == "∑" }
        val kLabel = sumLayout.texts().first { it.text == "k=" }
        assertEquals(TwoDInk.MAIN, sigma.ink)
        assertEquals(TwoDInk.MUTED, kLabel.ink)
        val limitLayout = filled(TwoDTemplate.LIMIT, "∞", "1/x").lay()
        assertEquals(TwoDInk.MAIN, limitLayout.texts().first { it.text == "lim" }.ink)
        assertEquals(TwoDInk.MUTED, limitLayout.texts().first { it.text == "x→" }.ink)
        assertTrue(sumLayout.lines().isEmpty(), "sum uses a glyph, not strokes")
        assertTrue(limitLayout.lines().isEmpty(), "limit uses glyphs, not strokes")
        // All text ops are baseline-anchored at their x anchor and use positive font sizes.
        for (op in sumLayout.drawOps.filterIsInstance<TwoDDrawOp.Text>()) {
            assertTrue(op.fontSizePx > 0f)
            assertEquals(TwoDTextAnchor.START, op.anchor)
        }
    }

    // ------------------------------------------------------------ hit-testing with layout

    @Test
    fun `hit-test mapping selects the slot under the pointer`() {
        // Empty root: click at the slot center.
        val empty = TwoDEditor()
        val emptyLayout = empty.lay()
        val emptyBox = emptyLayout.slots.single()
        assertTrue(empty.focusAt(emptyLayout, emptyBox.x + 4f, emptyBox.y + 8f))
        assertEquals(emptyBox.id, empty.focusedSlotId)

        // Fraction: clicking the numerator/denominator boxes focuses the right slot.
        val fraction = TwoDEditor("1/2")
        val fLayout = fraction.lay(20f)
        val numBox = fLayout.slots.first { it.text == "1" }
        val denBox = fLayout.slots.first { it.text == "2" }
        val numId = numBox.id
        val denId = denBox.id
        assertTrue(fraction.focusAt(fLayout, numBox.centerX(), numBox.centerY()))
        assertEquals(numId, fraction.focusedSlotId)
        assertTrue(fraction.focusAt(fLayout, denBox.centerX(), denBox.centerY()))
        assertEquals(denId, fraction.focusedSlotId)
        // Clicking just outside the root misses both slots.
        assertFalse(fraction.focusAt(fLayout, -50f, -50f))
        assertEquals(denId, fraction.focusedSlotId)

        // Matrix: every cell box maps to its own slot.
        val matrix = filled(TwoDTemplate.MATRIX_2X2, "1", "2", "3", "4")
        val mIds = matrix.slotIds()
        val mLayout = matrix.lay(20f)
        for (i in 0 until 4) {
            val box = mLayout.slots.first { it.id == mIds[i] }
            assertTrue(
                matrix.focusAt(mLayout, box.x + 2f, box.centerY()),
                "click inside matrix cell $i",
            )
            assertEquals(mIds[i], matrix.focusedSlotId, "focused matrix cell $i")
        }
        // Empty matrix cells use the minimum width, so their boxes remain clickable.
        val emptyMatrix = TwoDEditor().apply { applyTemplate(TwoDTemplate.MATRIX_2X2) }
        val emLayout = emptyMatrix.lay(20f)
        val emIds = emptyMatrix.slotIds()
        for (i in 0 until 4) {
            val box = emLayout.slots.first { it.id == emIds[i] }
            assertEquals(16f, box.width, 0.01f)
            assertTrue(emptyMatrix.focusAt(emLayout, box.centerX(), box.centerY()))
            assertEquals(emIds[i], emptyMatrix.focusedSlotId, "focused empty matrix cell $i")
        }

        // Sum: lower bound, upper bound and integrand are distinct hit targets.
        val sum = filled(TwoDTemplate.SUM, "1", "5", "k^2") // integrand is a plain slot here
        val sIds = sum.slotIds()
        assertEquals(3, sIds.size)
        val sLayout = sum.lay(20f)
        for (i in sIds.indices) {
            val box = sLayout.slots.first { it.id == sIds[i] }
            assertTrue(sum.focusAt(sLayout, box.centerX(), box.centerY()), "click sum slot $i")
            assertEquals(sIds[i], sum.focusedSlotId, "focused sum slot $i")
        }
        // Sum with a nested power integrand: the base and exponent are distinct hit targets.
        val sumPower = TwoDEditor("sum((k)^(2), k, 1, 5)")
        val spIds = sumPower.slotIds()
        assertEquals(4, spIds.size) // lower, upper, base, exponent
        val spLayout = sumPower.lay(20f)
        for (i in spIds.indices) {
            val box = spLayout.slots.first { it.id == spIds[i] }
            assertTrue(sumPower.focusAt(spLayout, box.centerX(), box.centerY()), "click sum-power slot $i")
            assertEquals(spIds[i], sumPower.focusedSlotId, "focused sum-power slot $i")
        }
        // Limit: target and integrand are distinct hit targets.
        val limit = filled(TwoDTemplate.LIMIT, "0", "1/x") // integrand is a plain slot here
        val lIds = limit.slotIds()
        assertEquals(2, lIds.size)
        val lLayout = limit.lay(20f)
        for (i in lIds.indices) {
            val box = lLayout.slots.first { it.id == lIds[i] }
            assertTrue(limit.focusAt(lLayout, box.centerX(), box.centerY()), "click limit slot $i")
            assertEquals(lIds[i], limit.focusedSlotId, "focused limit slot $i")
        }
        // Limit with a nested fraction: target, numerator and denominator are distinct targets.
        val limitFrac = TwoDEditor("limit((1)/(x), x, 0)")
        val lfIds = limitFrac.slotIds()
        assertEquals(3, lfIds.size)
        val lfLayout = limitFrac.lay(20f)
        for (i in lfIds.indices) {
            val box = lfLayout.slots.first { it.id == lfIds[i] }
            assertTrue(limitFrac.focusAt(lfLayout, box.centerX(), box.centerY()), "click limit-fraction slot $i")
            assertEquals(lfIds[i], limitFrac.focusedSlotId, "focused limit-fraction slot $i")
        }
        // A point inside the root but between slots may miss or hit a padded box;
        // a point far outside always misses.
        assertFalse(limit.focusAt(lLayout, lLayout.width + 200f, lLayout.height + 200f))
    }

    // ------------------------------------------------------------ proportional measurer / caret mapping

    @Test
    fun `caret boundaries follow the measurer for non-uniform character widths`() {
        // Width = 10px per char + 5px once the text has 3+ chars → "abcd" is 45px wide.
        val proportional: (String, Float) -> Pair<Float, Float> = { text, font ->
            val w = text.length * 10f + if (text.length >= 3) 5f else 0f
            w to (font * 1.25f)
        }
        val e = TwoDEditor()
        e.insertText("abcd")
        val layout = e.layout(proportional, 20f)
        val box = layout.slots.single()
        assertEquals(45f, box.width, 0.01f)
        // Prefix widths: a=10, ab=20, abc=35, abcd=45 → boundaries [x, x+10, x+20, x+35, x+45].
        assertEquals(
            listOf(box.x, box.x + 10f, box.x + 20f, box.x + 35f, box.x + 45f),
            box.caretXs,
        )
        assertEquals(box.x + 45f, box.cursorX, 0.01f)
        // Click at x+34 → nearest boundary is x+35 (caret 3).
        assertTrue(e.focusAt(layout, box.x + 34f, box.y + 10f))
        assertEquals(3, e.focusedCaretIndex)
        // Click at x+27 → distances: 20 (7), 35 (8) → caret 2.
        assertTrue(e.focusAt(layout, box.x + 27f, box.y + 10f))
        assertEquals(2, e.focusedCaretIndex)
        // The layout reflects the new caret x.
        assertEquals(box.x + 20f, e.layout(proportional, 20f).slots.single().cursorX, 0.01f)
        // Default measurer: "abcd" is 4 * 11 = 44px wide with boundaries every 11px.
        val uniform = e.layout(fakeMeasure, 20f).slots.single()
        assertEquals(44f, uniform.width, 0.01f)
        assertEquals(listOf(4f, 15f, 26f, 37f, 48f), uniform.caretXs)
    }

    // ------------------------------------------------------------ purity / measurer usage

    @Test
    fun `layout is deterministic pure and consumes the measurer deterministically`() {
        val e = TwoDEditor("sqrt((x+1)/(2))")
        val rev = e.revision
        val first = e.lay(20f)
        val second = e.lay(20f)
        assertEquals(first, second, "layout must be idempotent")
        assertEquals(rev, e.revision, "layout must not mutate the editor")
        assertEquals(first, e.layout(fakeMeasure, 20f))
        assertEquals(e.root, e.root, "root is untouched")

        var calls = 0
        val counting: (String, Float) -> Pair<Float, Float> = { text, font ->
            calls++
            (text.length * 0.55f * font) to (font * 1.25f)
        }
        val a = e.layout(counting, 20f)
        val firstCalls = calls
        val b = e.layout(counting, 20f)
        val secondCalls = calls - firstCalls
        assertEquals(firstCalls, secondCalls, "layout must call the measurer the same number of times each run")
        assertTrue(firstCalls > 0)
        assertEquals(a, b)
        assertEquals(first, a, "the counting measurer computes the same layout as the fake one")

        // A layout that throws from the measurer must not crash the engine.
        val hostile: (String, Float) -> Pair<Float, Float> = { _, _ -> throw IllegalStateException("boom") }
        val fallback = e.layout(hostile, 20f)
        assertTrue(fallback.width > 0f && fallback.height > 0f)
        assertEquals(e.slotIds(), fallback.slots.map { it.id })

        // Focus/caret changes are reflected on the next layout; the old layout is immutable.
        e.moveDown() // numerator → denominator
        assertEquals(e.slotIds()[1], e.focusedSlotId)
        e.insertText("7")
        val changed = e.lay(20f)
        assertNotEquals(first, changed)
        assertEquals(first.slots.size, changed.slots.size)
        assertTrue(changed.slots.any { it.text.endsWith("7") })
    }

    @Test
    fun `layout reflects external mutations and focus changes`() {
        // Editor mutation via insertText/applyTemplate is picked up by the next layout.
        val e = TwoDEditor()
        val empty = e.lay()
        e.insertText("12")
        val typed = e.lay()
        assertEquals(empty.slots.size, typed.slots.size)
        assertTrue(typed.width > empty.width, "typing beyond the placeholder width grows the root")
        assertEquals(e.focusedSlotId, typed.slots.single().id)
        assertEquals(2, typed.slots.single().cursorIndex)

        e.applyTemplate(TwoDTemplate.FRACTION)
        val fraction = e.lay()
        assertEquals(2, fraction.slots.size)
        val focused = fraction.slots.single { it.focused }
        assertEquals(e.focusedSlotId, focused.id)
        assertEquals(0, focused.cursorIndex)
        assertEquals("12", fraction.slots.first { !it.focused }.text)

        // focusSlot / focusAt move the focused flag to the new layout's focused box.
        val numId = e.slotIds()[0]
        assertTrue(e.focusSlot(numId))
        val afterFocus = e.lay()
        assertEquals(numId, afterFocus.slots.single { it.focused }.id)
        assertEquals(2, afterFocus.slots.single { it.focused }.cursorIndex)
        assertEquals(numId, afterFocus.focusedSlotId)

        // loadFromText rebuilds the slots and layout.
        e.loadFromText("{{1, 2}, {3, 4}}")
        val matrix = e.lay()
        assertEquals(4, matrix.slots.size)
        assertEquals(listOf("1", "2", "3", "4"), matrix.slots.map { it.text })
        assertEquals(6, matrix.lines().size)
        // clear() resets to the empty root layout.
        e.clear()
        assertEquals(empty, e.lay(), "clear() must restore the empty root layout")
    }
}
