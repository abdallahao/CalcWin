package calces.input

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
        rootNode = if (initialText == null) newSlot() else buildFromText(initialText)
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
        val replacement: TwoDNode
        val nextFocus: TwoDSlotNode
        when (template) {
            TwoDTemplate.FRACTION -> {
                val denominator = newSlot()
                replacement = TwoDStructureNode(TwoDStructureKind.FRACTION, listOf(content, denominator))
                nextFocus = denominator
            }
            TwoDTemplate.SQRT -> {
                replacement = TwoDStructureNode(TwoDStructureKind.SQRT, listOf(content))
                nextFocus = content
            }
            TwoDTemplate.NTH_ROOT -> {
                val index = newSlot()
                replacement = TwoDStructureNode(TwoDStructureKind.NTH_ROOT, listOf(index, content))
                nextFocus = index
            }
            TwoDTemplate.POWER -> {
                val exponent = newSlot()
                replacement = TwoDStructureNode(TwoDStructureKind.POWER, listOf(content, exponent))
                nextFocus = exponent
            }
            TwoDTemplate.ABS -> {
                replacement = TwoDStructureNode(TwoDStructureKind.ABS, listOf(content))
                nextFocus = content
            }
            TwoDTemplate.INTEGRAL -> {
                replacement = TwoDStructureNode(TwoDStructureKind.INTEGRAL, listOf(content), varName = "x")
                nextFocus = content
            }
            TwoDTemplate.DEFINITE_INTEGRAL -> {
                val lower = newSlot()
                val upper = newSlot()
                // Navigation (fill) order: lower → upper → integrand.
                replacement = TwoDStructureNode(
                    TwoDStructureKind.DEFINITE_INTEGRAL,
                    listOf(lower, upper, content),
                    varName = "x",
                )
                nextFocus = lower
            }
            TwoDTemplate.SUM -> {
                val lower = newSlot()
                val upper = newSlot()
                // Navigation (fill) order: lower → upper → integrand.
                replacement = TwoDStructureNode(
                    TwoDStructureKind.SUM,
                    listOf(lower, upper, content),
                    varName = "k",
                )
                nextFocus = lower
            }
            TwoDTemplate.PRODUCT -> {
                val lower = newSlot()
                val upper = newSlot()
                // Navigation (fill) order: lower → upper → integrand.
                replacement = TwoDStructureNode(
                    TwoDStructureKind.PRODUCT,
                    listOf(lower, upper, content),
                    varName = "k",
                )
                nextFocus = lower
            }
            TwoDTemplate.LIMIT -> {
                val target = newSlot()
                // Navigation (fill) order: target → expression.
                replacement = TwoDStructureNode(
                    TwoDStructureKind.LIMIT,
                    listOf(target, content),
                    varName = "x",
                )
                nextFocus = target
            }
            TwoDTemplate.MATRIX_2X2 -> {
                replacement = matrixTemplate(2, 2, content)
                nextFocus = content
            }
            TwoDTemplate.MATRIX_3X3 -> {
                replacement = matrixTemplate(3, 3, content)
                nextFocus = content
            }
        }
        rootNode = replaceSlot(rootNode, focused.id, replacement)
        focusedId = nextFocus.id
        caret = if (nextFocus.id == content.id) content.text.length else 0
        revision++
    }

    /** Builds a rows×cols matrix with [firstCell] at (0, 0) and fresh empty cells elsewhere. */
    private fun matrixTemplate(rows: Int, cols: Int, firstCell: TwoDSlotNode): TwoDStructureNode {
        val cells = ArrayList<TwoDNode>(rows * cols)
        cells += firstCell
        repeat(rows * cols - 1) { cells += newSlot() }
        return TwoDStructureNode(TwoDStructureKind.MATRIX, cells, rows = rows, cols = cols)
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
    fun toText(): String = serialize(rootNode)

    private fun serialize(node: TwoDNode): String = when (node) {
        is TwoDSlotNode -> node.text
        is TwoDStructureNode -> when (node.kind) {
            TwoDStructureKind.FRACTION -> "(${serialize(node.children[0])})/(${serialize(node.children[1])})"
            TwoDStructureKind.SQRT -> "sqrt(${serialize(node.children[0])})"
            TwoDStructureKind.NTH_ROOT ->
                "nthroot(${serialize(node.children[0])}, ${serialize(node.children[1])})"
            TwoDStructureKind.POWER -> "(${serialize(node.children[0])})^(${serialize(node.children[1])})"
            TwoDStructureKind.ABS -> "abs(${serialize(node.children[0])})"
            TwoDStructureKind.INTEGRAL ->
                "integrate(${serialize(node.children[0])}, ${node.varName})"
            TwoDStructureKind.DEFINITE_INTEGRAL ->
                "integrate(${serialize(node.children[2])}, ${node.varName}, " +
                    "${serialize(node.children[0])}, ${serialize(node.children[1])})"
            TwoDStructureKind.SUM ->
                "sum(${serialize(node.children[2])}, ${node.varName}, " +
                    "${serialize(node.children[0])}, ${serialize(node.children[1])})"
            TwoDStructureKind.PRODUCT ->
                "product(${serialize(node.children[2])}, ${node.varName}, " +
                    "${serialize(node.children[0])}, ${serialize(node.children[1])})"
            TwoDStructureKind.LIMIT ->
                "limit(${serialize(node.children[1])}, ${node.varName}, ${serialize(node.children[0])})"
            TwoDStructureKind.MATRIX -> {
                val rows = node.children.chunked(node.cols)
                rows.joinToString(", ", prefix = "{", postfix = "}") { row ->
                    row.joinToString(", ", prefix = "{", postfix = "}") { serialize(it) }
                }
            }
        }
    }

    /**
     * Materializes the editable tree as a [MathNode], parsing each slot with [Parser].
     * Returns null when any placeholder is blank, any slot text fails to parse, or the
     * tree is otherwise invalid (call [validationError] for the human-readable reason).
     *
     * For every state with `validationError() == null`:
     * `Parser.parse(toText()) == toAst()`.
     */
    fun toAst(): MathNode? {
        if (validationError() != null) return null
        return astOrNull(rootNode)
    }

    private fun astOrNull(node: TwoDNode): MathNode? = when (node) {
        is TwoDSlotNode -> parseSlot(node.text)
        is TwoDStructureNode -> when (node.kind) {
            TwoDStructureKind.FRACTION -> {
                val num = astOrNull(node.children[0]) ?: return null
                val den = astOrNull(node.children[1]) ?: return null
                MathNode.Binary(BinaryOp.DIV, num, den)
            }
            TwoDStructureKind.SQRT -> {
                val radicand = astOrNull(node.children[0]) ?: return null
                MathNode.Call("sqrt", listOf(radicand))
            }
            TwoDStructureKind.NTH_ROOT -> {
                val index = astOrNull(node.children[0]) ?: return null
                val radicand = astOrNull(node.children[1]) ?: return null
                MathNode.Call("nthroot", listOf(index, radicand))
            }
            TwoDStructureKind.POWER -> {
                val base = astOrNull(node.children[0]) ?: return null
                val exponent = astOrNull(node.children[1]) ?: return null
                MathNode.Binary(BinaryOp.POW, base, exponent)
            }
            TwoDStructureKind.ABS -> {
                val inner = astOrNull(node.children[0]) ?: return null
                MathNode.Call("abs", listOf(inner))
            }
            TwoDStructureKind.INTEGRAL -> {
                val integrand = astOrNull(node.children[0]) ?: return null
                MathNode.Call("integrate", listOf(integrand, MathNode.Symbol(node.varName)))
            }
            TwoDStructureKind.DEFINITE_INTEGRAL -> {
                val lower = astOrNull(node.children[0]) ?: return null
                val upper = astOrNull(node.children[1]) ?: return null
                val integrand = astOrNull(node.children[2]) ?: return null
                MathNode.Call(
                    "integrate",
                    listOf(integrand, MathNode.Symbol(node.varName), lower, upper),
                )
            }
            TwoDStructureKind.SUM -> {
                val lower = astOrNull(node.children[0]) ?: return null
                val upper = astOrNull(node.children[1]) ?: return null
                val integrand = astOrNull(node.children[2]) ?: return null
                MathNode.Call("sum", listOf(integrand, MathNode.Symbol(node.varName), lower, upper))
            }
            TwoDStructureKind.PRODUCT -> {
                val lower = astOrNull(node.children[0]) ?: return null
                val upper = astOrNull(node.children[1]) ?: return null
                val integrand = astOrNull(node.children[2]) ?: return null
                MathNode.Call("product", listOf(integrand, MathNode.Symbol(node.varName), lower, upper))
            }
            TwoDStructureKind.LIMIT -> {
                val target = astOrNull(node.children[0]) ?: return null
                val expr = astOrNull(node.children[1]) ?: return null
                MathNode.Call("limit", listOf(expr, MathNode.Symbol(node.varName), target))
            }
            TwoDStructureKind.MATRIX -> {
                val rows = node.children.chunked(node.cols).map { row ->
                    row.map { cell -> astOrNull(cell) ?: return null }
                }
                MathNode.Matrix(rows)
            }
        }
    }

    private fun parseSlot(text: String): MathNode? {
        if (text.isBlank()) return null
        return try {
            Parser.parse(text)
        } catch (e: ParseException) {
            null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Human-readable description of the first problem that prevents evaluation, or
     * null when the expression is ready:
     *  - `"Fill in all placeholders"` when any slot is blank (checked in navigation order);
     *  - `"Invalid expression in slot: '…' (…)"` for the first slot whose text the
     *    linear parser rejects (with the parser's own message).
     */
    fun validationError(): String? {
        val order = slotsInOrder(rootNode)
        if (order.any { it.text.isBlank() }) return "Fill in all placeholders"
        for (slot in order) {
            try {
                Parser.parse(slot.text)
            } catch (e: ParseException) {
                return "Invalid expression in slot: '${slot.text}' (${e.message ?: "parse error"})"
            } catch (e: Exception) {
                return "Invalid expression in slot: '${slot.text}' (${e.message ?: "parse error"})"
            }
        }
        return null
    }

    // ------------------------------------------------------------ load from text

    /**
     * Parses [text] and rebuilds the 2D tree from the AST, focusing the first slot.
     *
     * Recognized structures: division → fraction; `sqrt`, `nthroot`, `abs`; power;
     * `integrate` (2 or 4 args, variable must be a symbol), `sum`, `product` (4 args),
     * `limit` (3 args), and matrix literals. Nested recognized structures become
     * nested 2D structures. Every unrecognized subtree becomes one editable slot
     * containing its canonical text ([TreeText]); this includes e.g. `x^2+1`,
     * `sin(30)`, `solve(...)`, so text↔2D sync never loses information.
     *
     * Empty or unparsable text yields a single root slot with the trimmed raw text.
     * [revision] is bumped.
     */
    fun loadFromText(text: String) {
        nextSlotId = 1
        rootNode = buildFromText(text)
        val first = slotsInOrder(rootNode).first()
        focusedId = first.id
        caret = first.text.length
        revision++
    }

    private fun buildFromText(raw: String): TwoDNode {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return newSlot()
        val ast = try {
            Parser.parse(trimmed)
        } catch (e: ParseException) {
            return newSlot(trimmed)
        } catch (e: Exception) {
            return newSlot(trimmed)
        }
        return buildNode(ast)
    }

    private fun buildNode(ast: MathNode): TwoDNode = when (ast) {
        is MathNode.Binary -> when (ast.op) {
            BinaryOp.DIV -> TwoDStructureNode(
                TwoDStructureKind.FRACTION,
                listOf(buildNode(ast.left), buildNode(ast.right)),
            )
            BinaryOp.POW -> TwoDStructureNode(
                TwoDStructureKind.POWER,
                listOf(buildNode(ast.left), buildNode(ast.right)),
            )
            else -> newSlot(TreeText.print(ast))
        }
        is MathNode.Call -> buildCall(ast) ?: newSlot(TreeText.print(ast))
        is MathNode.Matrix -> buildMatrixNode(ast) ?: newSlot(TreeText.print(ast))
        else -> newSlot(TreeText.print(ast))
    }

    private fun buildCall(call: MathNode.Call): TwoDNode? = when (call.name) {
        "sqrt" -> if (call.args.size == 1) {
            TwoDStructureNode(TwoDStructureKind.SQRT, listOf(buildNode(call.args[0])))
        } else {
            null
        }
        "nthroot" -> if (call.args.size == 2) {
            TwoDStructureNode(
                TwoDStructureKind.NTH_ROOT,
                listOf(buildNode(call.args[0]), buildNode(call.args[1])),
            )
        } else {
            null
        }
        "abs" -> if (call.args.size == 1) {
            TwoDStructureNode(TwoDStructureKind.ABS, listOf(buildNode(call.args[0])))
        } else {
            null
        }
        "integrate" -> {
            val variable = call.args.getOrNull(1) as? MathNode.Symbol
            when {
                call.args.size == 2 && variable != null ->
                    TwoDStructureNode(
                        TwoDStructureKind.INTEGRAL,
                        listOf(buildNode(call.args[0])),
                        varName = variable.name,
                    )
                call.args.size == 4 && variable != null ->
                    TwoDStructureNode(
                        TwoDStructureKind.DEFINITE_INTEGRAL,
                        // Navigation order: lower → upper → integrand.
                        listOf(buildNode(call.args[2]), buildNode(call.args[3]), buildNode(call.args[0])),
                        varName = variable.name,
                    )
                else -> null
            }
        }
        "sum", "product" -> {
            val variable = call.args.getOrNull(1) as? MathNode.Symbol
            if (call.args.size == 4 && variable != null) {
                val kind = if (call.name == "sum") TwoDStructureKind.SUM else TwoDStructureKind.PRODUCT
                TwoDStructureNode(
                    kind,
                    // Navigation order: lower → upper → integrand.
                    listOf(buildNode(call.args[2]), buildNode(call.args[3]), buildNode(call.args[0])),
                    varName = variable.name,
                )
            } else {
                null
            }
        }
        "limit" -> {
            val variable = call.args.getOrNull(1) as? MathNode.Symbol
            if (call.args.size == 3 && variable != null) {
                TwoDStructureNode(
                    TwoDStructureKind.LIMIT,
                    // Navigation order: target → expression.
                    listOf(buildNode(call.args[2]), buildNode(call.args[0])),
                    varName = variable.name,
                )
            } else {
                null
            }
        }
        else -> null
    }

    private fun buildMatrixNode(matrix: MathNode.Matrix): TwoDNode? {
        val rows = matrix.rows
        if (rows.isEmpty()) return null
        val cols = rows[0].size
        if (cols == 0 || rows.any { it.size != cols }) return null
        val cells = rows.flatten().map { buildNode(it) }
        return TwoDStructureNode(TwoDStructureKind.MATRIX, cells, rows = rows.size, cols = cols)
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

// ============================================================ tree model

/** 2D template buttons offered by the editor toolbar. */
enum class TwoDTemplate(val label: String) {
    FRACTION("a/b"),
    SQRT("√"),
    NTH_ROOT("ⁿ√"),
    POWER("xⁿ"),
    ABS("|x|"),
    INTEGRAL("∫"),
    DEFINITE_INTEGRAL("∫ₐᵇ"),
    SUM("∑"),
    PRODUCT("∏"),
    LIMIT("lim"),
    MATRIX_2X2("Matrix 2×2"),
    MATRIX_3X3("Matrix 3×3"),
    ;

    /** Short label for the compact toolbar (`2×2` / `3×3` for matrices, else [label]). */
    val toolbarLabel: String
        get() = when (this) {
            MATRIX_2X2 -> "2×2"
            MATRIX_3X3 -> "3×3"
            else -> label
        }
}

/** Structural kinds stored in the 2D tree. Matrices carry arbitrary [TwoDStructureNode.rows]/[cols]. */
enum class TwoDStructureKind {
    FRACTION,
    SQRT,
    NTH_ROOT,
    POWER,
    ABS,
    INTEGRAL,
    DEFINITE_INTEGRAL,
    SUM,
    PRODUCT,
    LIMIT,
    MATRIX,
}

/** A node of the editable 2D tree: either an editable [TwoDSlotNode] or a [TwoDStructureNode]. */
sealed interface TwoDNode

/** Editable text slot; [id] is unique within one [TwoDEditor] and stable across edits. */
data class TwoDSlotNode(val id: Int, val text: String) : TwoDNode

/**
 * A 2D template node.
 *
 * [children] are always in navigation ("fill") order:
 *  - FRACTION: `[numerator, denominator]`
 *  - SQRT: `[radicand]`
 *  - NTH_ROOT: `[index, radicand]` (radicand is the content child; focus starts on index)
 *  - POWER: `[base, exponent]`
 *  - ABS: `[child]`
 *  - INTEGRAL: `[integrand]` (no bounds; the variable is fixed, `x` for templates)
 *  - DEFINITE_INTEGRAL / SUM / PRODUCT: `[lower, upper, integrand]` — bounds are
 *    filled first, then Tab/Right moves into the integrand (the content child)
 *  - LIMIT: `[target, expression]` — the target is filled first, then Tab/Right
 *    moves into the expression (the content child)
 *  - MATRIX: `rows * cols` cells in row-major order (see [rows], [cols])
 *
 * [varName] is the fixed variable symbol of integrals/sums/products/limits (`x` or
 * `k` for templates; whatever symbol the parsed text used for [TwoDEditor.loadFromText]).
 */
data class TwoDStructureNode(
    val kind: TwoDStructureKind,
    val children: List<TwoDNode>,
    val varName: String = "",
    val rows: Int = 0,
    val cols: Int = 0,
) : TwoDNode

/** All slots of [node] in navigation (reading) order. */
internal fun slotsInOrder(node: TwoDNode): List<TwoDSlotNode> {
    val out = ArrayList<TwoDSlotNode>()
    fun walk(n: TwoDNode) {
        when (n) {
            is TwoDSlotNode -> out += n
            is TwoDStructureNode -> n.children.forEach { walk(it) }
        }
    }
    walk(node)
    return out
}

// ============================================================ TreeText

/**
 * Canonical-ish, parser-compatible text for an arbitrary [MathNode] tree.
 *
 * Used by [TwoDEditor.loadFromText] to turn an unrecognized subtree into one editable
 * slot. Parentheses are emitted only where precedence requires them, so the output is
 * readable (`x^2 + 1`, `solve(x^2 = 4, x)`, `det({{1, 2}, {3, 4}})`); powers are
 * printed without spaces (`x^2`, `2^3^2`), all other operators with spaces.
 *
 * Round-trip: for a node produced by [Parser], `Parser.parse(TreeText.print(node))`
 * yields an equal tree, except that implicit multiplication `2x` is printed as the
 * explicit `2 * x` (and therefore re-parses as [BinaryOp.MUL]). `toText()`/`toAst()`
 * still agree because both go through the same parsed slot text.
 */
object TreeText {
    private const val P_EQUAL = 5
    private const val P_BIT = 7
    private const val P_ADD = 10
    private const val P_POLAR = 15
    private const val P_MUL = 20
    private const val P_UNARY = 25
    private const val P_POW = 30
    private const val P_POSTFIX = 40
    private const val P_ATOM = 100

    /** Prints [node] as parser-compatible text. */
    fun print(node: MathNode): String = render(node, 0)

    private fun wrap(text: String, nodePrec: Int, parentPrec: Int): String =
        if (nodePrec < parentPrec) "($text)" else text

    private fun render(node: MathNode, parentPrec: Int): String = when (node) {
        is MathNode.Number -> node.raw
        is MathNode.Symbol -> symbolText(node.name)
        is MathNode.Unary -> {
            // Unary prefixes bind at P_UNARY (25): `-a^b` is -(a^b), `-a!` is -(a!).
            val inner = render(node.operand, P_UNARY)
            val body = when (node.op) {
                UnaryOp.NEG -> "-$inner"
                UnaryOp.NOT -> "NOT $inner"
            }
            wrap(body, P_UNARY, parentPrec)
        }
        is MathNode.Postfix -> {
            val inner = render(node.operand, P_POSTFIX)
            val symbol = when (node.op) {
                PostfixOp.FACTORIAL -> "!"
                PostfixOp.PERCENT -> "%"
            }
            wrap("$inner$symbol", P_POSTFIX, parentPrec)
        }
        is MathNode.Binary -> {
            val prec = when (node.op) {
                BinaryOp.EQUAL -> P_EQUAL
                BinaryOp.AND, BinaryOp.OR, BinaryOp.XOR, BinaryOp.NAND, BinaryOp.NOR -> P_BIT
                BinaryOp.ADD, BinaryOp.SUB -> P_ADD
                BinaryOp.POLAR -> P_POLAR
                BinaryOp.MUL, BinaryOp.IMPLICIT_MUL, BinaryOp.DIV, BinaryOp.DIVMOD -> P_MUL
                BinaryOp.POW -> P_POW
            }
            val left: String
            val right: String
            if (node.op == BinaryOp.POW) {
                // Right associative: `a^b^c` = a^(b^c); a power base needs parentheses.
                left = render(node.left, P_POW + 1)
                right = render(node.right, P_POW)
            } else {
                // Left associative: the right child needs parentheses at equal precedence.
                left = render(node.left, prec)
                right = render(node.right, prec + 1)
            }
            val op = when (node.op) {
                BinaryOp.IMPLICIT_MUL -> "*"
                else -> node.op.symbol
            }
            // Powers read best without spaces (`x^2`, `2^3^2`); all other infix
            // operators get spaces so `x + 1`, `x = 1` and `a AND b` stay readable.
            val body = if (node.op == BinaryOp.POW) "$left^$right" else "$left $op $right"
            wrap(body, prec, parentPrec)
        }
        is MathNode.Call -> {
            val args = node.args.joinToString(", ") { render(it, 0) }
            "${node.name}($args)"
        }
        is MathNode.Matrix -> {
            val rows = node.rows.joinToString(", ") { row ->
                row.joinToString(", ", prefix = "{", postfix = "}") { render(it, 0) }
            }
            wrap("{$rows}", P_ATOM, parentPrec)
        }
    }

    private fun symbolText(name: String): String = when (name) {
        NodeNames.PI -> "pi"
        NodeNames.INFINITY -> "∞"
        else -> name
    }
}
