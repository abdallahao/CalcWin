package calcwin.input

/**
 * Phase 3 interactive 2D math editor: pure model (no Compose / AWT dependencies).
 *
 * The editor holds a small editable tree of [TwoDNode]s:
 *  - [TwoDSlotNode] — an editable text slot with a caret (leaf). Slot text may be any
 *    calculator expression the linear [Parser] accepts (e.g. `x+1`, `2*pi`, `sin(30)`).
 *  - [TwoDStructureNode] — a 2D template (fraction, radical, power, abs, integral, sum,
 *    product, limit, matrix) whose children are slots or nested structures. Fixed
 *    labels (`x`, `k`, `lim`, `∫`, `∑`, `∏`, `d…`) are not editable; variables of
 *    integrals/sums/products/limits are fixed symbols stored on the structure.
 *
 * Focus is always on exactly one slot; [focusedSlotId] + [focusedCaretIndex] describe
 * the caret. Every mutation bumps [revision] so a Compose view can key recomposition
 * and layout on it.
 *
 * Serialization:
 *  - [toText] produces parser-compatible linear text (fraction `(a)/(b)`, `sqrt(x)`,
 *    `nthroot(n, x)`, `(a)^(b)`, `abs(x)`, `integrate(expr, x[, a, b])`,
 *    `sum(expr, k, a, b)`, `product(...)`, `limit(expr, x, target)`,
 *    matrix `{{a, b}, {c, d}}`). Empty slots serialize as empty text; only call it
 *    after [validationError] reports no problem.
 *  - [toAst] parses every slot with [Parser] and rebuilds the structural [MathNode]
 *    (`Binary(DIV)`, `Call("sqrt")`, `Call("nthroot")`, `Binary(POW)`, `Call("abs")`,
 *    `Call("integrate")`, `Call("sum")`, `Call("product")`, `Call("limit")`,
 *    [MathNode.Matrix]). It guarantees `Parser.parse(toText()) == toAst()` for every
 *    valid state (see `TwoDEditorTest`).
 *  - [loadFromText] builds the 2D tree from a parsed AST for recognized structures;
 *    unrecognized subtrees become a single editable slot holding canonical text
 *    ([TreeText]). Empty / unparsable text becomes one root slot with the raw text.
 *
 * Navigation:
 *  - Left/Right move the caret inside the slot, then across slots in reading
 *    (navigation) order.
 *  - Up/Down use the geometric layout (default measurer, [DEFAULT_FONT_PX]) and move
 *    to the nearest slot above/below: fraction numerator ↔ denominator, matrix
 *    cells in the same column, power base ↔ exponent, nth-root index ↔ radicand,
 *    integral/sum/product bounds ↔ body, limit target ↔ expression.
 *  - Clicking goes through [focusAt], which hit-tests the slot boxes of a layout.
 *  - Tab / Right walk the slots in "fill order" (see [TwoDStructureNode.children]);
 *    for the templates with bounds this is the order the user fills them:
 *    lower bound → upper bound → integrand (sums, products, definite integrals) and
 *    limit target → expression (limits).
 *
 * Template insertion ([applyTemplate]) replaces the focused slot with the template;
 * the old slot (same id, same text) is kept as the content-carrying child and new
 * empty slots are created for the remaining placeholders:
 *
 * | Template           | Content child        | Focus after insert |
 * |--------------------|----------------------|--------------------|
 * | FRACTION           | numerator            | denominator        |
 * | SQRT               | radicand             | radicand           |
 * | NTH_ROOT           | radicand             | index              |
 * | POWER              | base                 | exponent           |
 * | ABS                | child                | child              |
 * | INTEGRAL           | integrand (var `x`)  | integrand          |
 * | DEFINITE_INTEGRAL  | integrand (var `x`)  | lower              |
 * | SUM                | integrand (var `k`)  | lower              |
 * | PRODUCT            | integrand (var `k`)  | lower              |
 * | LIMIT              | expression (var `x`) | target             |
 * | MATRIX_2X2 / 3X3   | first cell (row 0, col 0) | first cell    |
 *
 * Backspace/Delete at a slot boundary delete the enclosing template when every slot
 * in it is empty (the template collapses to one empty slot); otherwise they move to
 * the adjacent slot without deleting text across the boundary.
 */
class TwoDEditor(initialText: String? = null) {
    /** Bumped on every mutation (text, caret, focus, template, load, clear). */
    var revision: Long = 0L
        private set

    private var nextSlotId: Int = 1
    private var rootNode: TwoDNode
    private var focusedId: Int = 1
    private var caret: Int = 0

    init {
        rootNode = if (initialText == null) newSlot() else TwoDTreeCodec.fromText(initialText, ::newSlot)
        val first = slotsInOrder(rootNode).first()
        focusedId = first.id
        caret = first.text.length
    }

    // ------------------------------------------------------------ introspection

    /** Root of the editable tree. Never null; a lone slot until a template is applied. */
    val root: TwoDNode get() = rootNode

    /** Id of the slot that currently holds the caret. */
    val focusedSlotId: Int get() = focusedId

    /** Caret index (0..text.length) inside the focused slot. */
    val focusedCaretIndex: Int get() = caret

    /** The focused slot node, or null if the editor somehow lost its focus target. */
    val focusedSlot: TwoDSlotNode? get() = findSlot(rootNode, focusedId)

    /** Text of the focused slot (empty string if none). */
    val focusedSlotText: String get() = focusedSlot?.text ?: ""

    /** True when the expression is a lone, blank root slot (no templates, no text). */
    val isEmpty: Boolean
        get() = (rootNode as? TwoDSlotNode)?.text?.isBlank() ?: false

    /** All editable slots in navigation (reading) order. */
    fun slots(): List<TwoDSlotNode> = slotsInOrder(rootNode)

    /** Ids of all editable slots in navigation order. */
    fun slotIds(): List<Int> = slotsInOrder(rootNode).map { it.id }

    /** Text of the slot with [id], or null when no such slot exists. */
    fun slotText(id: Int): String? = findSlot(rootNode, id)?.text

    /** The slot node with [id], or null when no such slot exists. */
    fun slotNode(id: Int): TwoDSlotNode? = findSlot(rootNode, id)

    // ------------------------------------------------------------ text editing

    /**
     * Inserts [text] at the caret of the focused slot (digits, letters, operators,
     * parentheses, `.`, `,`, spaces, …). The caret advances past the inserted text.
     * Inserting an empty string is a no-op; it does not bump [revision].
     */
    fun insertText(text: String) {
        if (text.isEmpty()) return
        val focused = focusedSlot ?: return
        val at = caret.coerceIn(0, focused.text.length)
        val updated = focused.text.substring(0, at) + text + focused.text.substring(at)
        rootNode = replaceSlotText(rootNode, focused.id, updated)
        caret = at + text.length
        revision++
    }

    /**
     * Deletes the character before the caret, or — at the start of the slot — moves
     * to the previous slot. When the focused slot is empty and its enclosing template
     * is entirely empty, the template itself is deleted and replaced by one empty slot.
     */
    fun backspace() {
        val focused = focusedSlot ?: return
        val at = caret.coerceIn(0, focused.text.length)
        if (at > 0) {
            rootNode = replaceSlotText(rootNode, focused.id, focused.text.removeRange(at - 1, at))
            caret = at - 1
            revision++
            return
        }
        if (focused.text.isEmpty()) {
            val collapsed = collapseEmptyAncestor(rootNode, focused.id)
            if (collapsed != null) {
                rootNode = collapsed.first
                focusedId = collapsed.second.id
                caret = 0
                revision++
                return
            }
        }
        val order = slotsInOrder(rootNode)
        val pos = order.indexOfFirst { it.id == focused.id }
        if (pos > 0) {
            val prev = order[pos - 1]
            focusedId = prev.id
            caret = prev.text.length
            revision++
        }
    }

    /**
     * Deletes the character after the caret, or — at the end of the slot — moves to
     * the next slot. An empty slot inside an entirely empty template deletes that
     * template instead (like [backspace]).
     */
    fun deleteForward() {
        val focused = focusedSlot ?: return
        val at = caret.coerceIn(0, focused.text.length)
        if (at < focused.text.length) {
            rootNode = replaceSlotText(rootNode, focused.id, focused.text.removeRange(at, at + 1))
            revision++
            return
        }
        if (focused.text.isEmpty()) {
            val collapsed = collapseEmptyAncestor(rootNode, focused.id)
            if (collapsed != null) {
                rootNode = collapsed.first
                focusedId = collapsed.second.id
                caret = 0
                revision++
                return
            }
        }
        val order = slotsInOrder(rootNode)
        val pos = order.indexOfFirst { it.id == focused.id }
        if (pos >= 0 && pos + 1 < order.size) {
            focusedId = order[pos + 1].id
            caret = 0
            revision++
        }
    }

    // ------------------------------------------------------------ caret movement

    /** Moves the caret one character left; at the slot start, moves to the previous slot. */
    fun moveLeft() {
        val focused = focusedSlot ?: return
        val at = caret.coerceIn(0, focused.text.length)
        if (at > 0) {
            caret = at - 1
            revision++
            return
        }
        val order = slotsInOrder(rootNode)
        val pos = order.indexOfFirst { it.id == focused.id }
        if (pos > 0) {
            val prev = order[pos - 1]
            focusedId = prev.id
            caret = prev.text.length
            revision++
        }
    }

    /** Moves the caret one character right; at the slot end, moves to the next slot. */
    fun moveRight() {
        val focused = focusedSlot ?: return
        val at = caret.coerceIn(0, focused.text.length)
        if (at < focused.text.length) {
            caret = at + 1
            revision++
            return
        }
        val order = slotsInOrder(rootNode)
        val pos = order.indexOfFirst { it.id == focused.id }
        if (pos >= 0 && pos + 1 < order.size) {
            focusedId = order[pos + 1].id
            caret = 0
            revision++
        }
    }

    /**
     * Moves focus to the nearest slot geometrically above the caret (fraction
     * numerator from the denominator, matrix cell in the row above and same column,
     * power exponent from the base, …). Stays put when nothing is above.
     */
    fun moveUp() = moveVertical(up = true)

    /**
     * Moves focus to the nearest slot geometrically below the caret (the inverse of
     * [moveUp]). Stays put when nothing is below.
     */
    fun moveDown() = moveVertical(up = false)

    private fun moveVertical(up: Boolean) {
        val layout = layout(DEFAULT_MEASURE, DEFAULT_FONT_PX)
        val current = layout.slots.firstOrNull { it.id == focusedId } ?: return
        val curCenterX = current.x + current.width / 2f
        val curCenterY = current.y + current.height / 2f
        val curTop = current.y
        val curBottom = current.y + current.height

        data class Candidate(val box: TwoDSlotBox, val horizontalOverlap: Float, val dx: Float, val dy: Float)

        val candidates = layout.slots.mapNotNull { box ->
            if (box.id == current.id) return@mapNotNull null
            val centerY = box.y + box.height / 2f
            // A candidate must be strictly above (Up) or strictly below (Down); slots on
            // the same row share a vertical centre and are never candidates.
            val isCandidate = if (up) centerY < curCenterY - 0.5f else centerY > curCenterY + 0.5f
            if (!isCandidate) return@mapNotNull null
            val overlap = minOf(current.x + current.width, box.x + box.width) - maxOf(current.x, box.x)
            val dx = kotlin.math.abs((box.x + box.width / 2f) - curCenterX)
            val dy = if (up) curTop - (box.y + box.height) else box.y - curBottom
            Candidate(box, overlap, dx, dy)
        }
        // Prefer slots that overlap the current slot horizontally (same matrix column,
        // stacked fraction / bounds), then the closest horizontally, then vertically.
        val best = candidates.minWithOrNull(
            compareBy<Candidate> { if (it.horizontalOverlap > 0f) 0 else 1 }
                .thenBy { it.dx }
                .thenBy { it.dy }
                .thenBy { it.box.id },
        ) ?: return
        val target = best.box
        focusedId = target.id
        caret = nearestCaretIndex(target, current.cursorX)
        revision++
    }

    // ------------------------------------------------------------ templates

    /**
     * Replaces the focused slot with [template], keeping the focused slot's text as
     * the template's content child and creating new empty slots for the remaining
     * placeholders. Focus moves to the next slot the user is expected to fill (see
     * the table in the class KDoc). Applying a template to an empty root slot
     * behaves the same, with an empty content child.
     */
    fun applyTemplate(template: TwoDTemplate) {
        val focused = focusedSlot ?: return
        val content = TwoDSlotNode(focused.id, focused.text)
        val insertion = TwoDTemplateFactory.create(template, content, ::newSlot)
        rootNode = replaceSlot(rootNode, focused.id, insertion.replacement)
        val nextFocus = insertion.nextFocus
        focusedId = nextFocus.id
        caret = if (nextFocus.id == content.id) content.text.length else 0
        revision++
    }

    // ------------------------------------------------------------ serialization

    /**
     * Serializes the editor to parser-compatible linear text.
     *
     * Fractions become `(num)/(den)`, powers `(base)^(exp)`, roots `sqrt(x)` /
     * `nthroot(n, x)`, abs `abs(x)`, integrals `integrate(expr, var)` or
     * `integrate(expr, var, lower, upper)`, sums `sum(expr, k, lower, upper)`,
     * products `product(...)`, limits `limit(expr, x, target)` and matrices
     * `{{a, b}, {c, d}}` (nested braces, always row-enclosed). Empty slots serialize
     * as empty text, so call this only after [validationError] returned null.
     */
    fun toText(): String = TwoDTreeCodec.toText(rootNode)

    fun toAst(): MathNode? = TwoDTreeCodec.toAst(rootNode)

    fun validationError(): String? = TwoDTreeCodec.validationError(rootNode)

    /** Parses [text] into the editable tree and focuses its first slot. */
    fun loadFromText(text: String) {
        nextSlotId = 1
        rootNode = TwoDTreeCodec.fromText(text, ::newSlot)
        val first = slotsInOrder(rootNode).first()
        focusedId = first.id
        caret = first.text.length
        revision++
    }

    // ------------------------------------------------------------ focus & hit-testing

    /**
     * Focuses the slot under the point `(x, y)` in [layout]'s coordinate space and
     * places the caret at the nearest character boundary.
     *
     * Hit-testing prefers slots whose actual box contains the point (smallest box
     * first, so nested slots win over enclosing ones). If none does, boxes are
     * padded (`max(8, 0.35×font)` horizontally, `max(6, 0.25×font)` vertically) to
     * make small/empty slots easier to hit; clicking in a gap between padded boxes
     * picks the smallest. Returns true when a slot was focused (the revision only
     * bumps if focus or caret actually changed).
     */
    fun focusAt(layout: TwoDLayout, x: Float, y: Float): Boolean {
        if (layout.slots.isEmpty()) return false
        val padX = maxOf(8f, layout.fontSizePx * 0.35f)
        val padY = maxOf(6f, layout.fontSizePx * 0.25f)
        val exact = layout.slots.filter { box ->
            x >= box.x && x <= box.x + box.width && y >= box.y && y <= box.y + box.height
        }
        val hit = when {
            exact.isNotEmpty() -> exact.minByOrNull { it.width * it.height }
            else -> layout.slots.filter { box ->
                x >= box.x - padX && x <= box.x + box.width + padX &&
                    y >= box.y - padY && y <= box.y + box.height + padY
            }.minByOrNull { it.width * it.height }
        } ?: return false
        val newCaret = nearestCaretIndex(hit, x)
        if (focusedId != hit.id || caret != newCaret) {
            focusedId = hit.id
            caret = newCaret
            revision++
        }
        return true
    }

    /**
     * Focuses the slot with [id] and places the caret at the end of its text.
     * Returns false (no change, no revision bump) when the slot does not exist.
     */
    fun focusSlot(id: Int): Boolean {
        val slot = findSlot(rootNode, id) ?: return false
        val newCaret = slot.text.length
        if (focusedId != id || caret != newCaret) {
            focusedId = id
            caret = newCaret
            revision++
        }
        return true
    }

    private fun nearestCaretIndex(box: TwoDSlotBox, x: Float): Int {
        val positions = box.caretXs
        if (positions.isEmpty()) return 0
        var best = 0
        var bestDistance = Float.MAX_VALUE
        for (i in positions.indices) {
            val d = kotlin.math.abs(positions[i] - x)
            if (d < bestDistance) {
                bestDistance = d
                best = i
            }
        }
        return best.coerceIn(0, box.text.length)
    }

    // ------------------------------------------------------------ reset

    /** Resets the editor to one empty root slot (focused, caret at 0). Bumps [revision]. */
    fun clear() {
        nextSlotId = 1
        val slot = newSlot()
        rootNode = slot
        focusedId = slot.id
        caret = 0
        revision++
    }

    // ------------------------------------------------------------ layout & tree helpers

    /**
     * Computes the pure 2D layout of the current tree (see [TwoDLayoutEngine]).
     * [measure] returns `(widthPx, heightPx)` for a text at a font size; [fontSizePx]
     * is the base font size in the same logical pixel unit as the returned coordinates.
     */
    fun layout(
        measure: (String, Float) -> Pair<Float, Float>,
        fontSizePx: Float,
    ): TwoDLayout = TwoDLayoutEngine.layout(
        root = rootNode,
        focusedSlotId = focusedId,
        caretIndex = caret,
        measure = measure,
        fontSizePx = fontSizePx,
    )

    private fun newSlot(text: String = ""): TwoDSlotNode = TwoDSlotNode(nextSlotId++, text)

    private fun findSlot(node: TwoDNode, id: Int): TwoDSlotNode? = when (node) {
        is TwoDSlotNode -> if (node.id == id) node else null
        is TwoDStructureNode -> {
            var found: TwoDSlotNode? = null
            for (child in node.children) {
                found = findSlot(child, id)
                if (found != null) break
            }
            found
        }
    }

    private fun replaceSlotText(node: TwoDNode, id: Int, text: String): TwoDNode = when (node) {
        is TwoDSlotNode -> if (node.id == id) node.copy(text = text) else node
        is TwoDStructureNode -> node.copy(children = node.children.map { replaceSlotText(it, id, text) })
    }

    private fun replaceSlot(node: TwoDNode, id: Int, replacement: TwoDNode): TwoDNode = when (node) {
        is TwoDSlotNode -> if (node.id == id) replacement else node
        is TwoDStructureNode -> node.copy(children = node.children.map { replaceSlot(it, id, replacement) })
    }

    /**
     * Replaces the nearest enclosing structure of [targetSlotId] with a fresh empty
     * slot when that structure is entirely empty. Returns (new tree, new slot) or null
     * when the nearest enclosing structure still has content (or the slot is the root).
     */
    private fun collapseEmptyAncestor(node: TwoDNode, targetSlotId: Int): Pair<TwoDNode, TwoDSlotNode>? {
        if (node !is TwoDStructureNode) return null
        for ((i, child) in node.children.withIndex()) {
            if (child is TwoDSlotNode && child.id == targetSlotId) {
                if (!isAllEmpty(node)) return null
                val replacement = newSlot()
                return replacement to replacement
            }
            if (child is TwoDStructureNode) {
                val nested = collapseEmptyAncestor(child, targetSlotId)
                if (nested != null) {
                    val newChildren = node.children.toMutableList()
                    newChildren[i] = nested.first
                    return node.copy(children = newChildren) to nested.second
                }
                // The target was found deeper inside `child` but no ancestor was collapsible:
                // stop here instead of trying unrelated siblings.
                if (containsSlot(child, targetSlotId)) return null
            }
        }
        return null
    }

    private fun containsSlot(node: TwoDNode, id: Int): Boolean = when (node) {
        is TwoDSlotNode -> node.id == id
        is TwoDStructureNode -> node.children.any { containsSlot(it, id) }
    }

    private fun isAllEmpty(node: TwoDNode): Boolean = when (node) {
        is TwoDSlotNode -> node.text.isEmpty()
        is TwoDStructureNode -> node.children.all { isAllEmpty(it) }
    }

    companion object {
        /** Base font size used for the geometric up/down navigation layout. */
        const val DEFAULT_FONT_PX: Float = 20f

        /**
         * Deterministic measurer used by [moveUp]/[moveDown]: monospace-like glyphs
         * (0.55 × font per character) with a 1.25 × font line height. Tests can pass
         * the same function to [layout] to reproduce navigation geometry.
         */
        val DEFAULT_MEASURE: (String, Float) -> Pair<Float, Float> = { text, fontSizePx ->
            (text.length * 0.55f * fontSizePx) to (fontSizePx * 1.25f)
        }
    }
}
