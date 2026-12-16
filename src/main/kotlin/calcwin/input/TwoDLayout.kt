package calcwin.input

/**
 * Phase 3 pure 2D layout for the interactive math editor.
 *
 * [TwoDLayoutEngine.layout] walks the editable tree ([TwoDEditor.root] or any
 * [TwoDNode]) and produces a [TwoDLayout]: total size, root bounds, every editable
 * slot as a [TwoDSlotBox], and non-editable visuals as [TwoDDrawOp]s (fraction
 * bars, radical signs/overlines, absolute-value bars, integral/sum/product/limit
 * glyphs and their limits, `d…` labels, `k=`/`x→` labels, matrix brackets).
 *
 * Coordinate system and units are arbitrary logical pixels shared by the measured
 * text, the slot boxes and the op coordinates; the Compose view scales the whole
 * layout to fit its canvas. `y` grows downward. Text ops and slots are aligned on a
 * common **baseline**: a line of text at font size `f` has height `h = measure("x", f).height`
 * and baseline at `top + [TWO_D_BASELINE_RATIO] * h`. The Compose view's measurer
 * returns `height = firstBaseline / TWO_D_BASELINE_RATIO` so this ratio matches the
 * real font metrics exactly; the deterministic test measurer (`font * 1.25`) gives a
 * representative monospace baseline.
 *
 * The layout is a pure function of (tree, focus, caret, measure, font size): calling
 * it twice with the same inputs yields equal [TwoDLayout] values.
 */
enum class TwoDInk {
    /** Structural ink: bars, brackets, radical, big glyphs, `dx`, `lim`. */
    MAIN,

    /** Secondary ink: bound/limit prefixes such as `k=`, `x→`. */
    MUTED,
}

/** Horizontal anchor of a [TwoDDrawOp.Text]; the text baseline is always `y`. */
enum class TwoDTextAnchor { START, CENTER, END }

/** A non-editable visual emitted by the layout engine. */
sealed interface TwoDDrawOp {
    /** A straight stroke (fraction bar, radical, abs bar, matrix bracket, bracket tick). */
    data class Line(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val thickness: Float = 1.6f,
        val ink: TwoDInk = TwoDInk.MAIN,
    ) : TwoDDrawOp

    /**
     * Fixed text (integral sign, Σ, Π, `lim`, `dx`, `k=`, `x→`, …).
     * `(x, y)` is the anchor on the **baseline**: `y` is the text baseline and the
     * horizontal anchor is chosen by [anchor].
     */
    data class Text(
        val text: String,
        val x: Float,
        val y: Float,
        val fontSizePx: Float,
        val anchor: TwoDTextAnchor = TwoDTextAnchor.START,
        val ink: TwoDInk = TwoDInk.MAIN,
    ) : TwoDDrawOp

    /** A filled or stroked rectangle in layout coordinates (reserved for view extras). */
    data class Rect(
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        val cornerRadius: Float = 2f,
        val filled: Boolean = false,
        val ink: TwoDInk = TwoDInk.MUTED,
    ) : TwoDDrawOp
}

/** Axis-aligned rectangle in layout coordinates. */
data class TwoDRect(val x: Float, val y: Float, val width: Float, val height: Float) {
    val right: Float get() = x + width
    val bottom: Float get() = y + height
    fun contains(px: Float, py: Float): Boolean = px >= x && px <= right && py >= y && py <= bottom
}

/**
 * An editable slot box in layout coordinates.
 *
 * [y]/[height] are the slot's line box; [baselineY] is the text baseline. When the
 * slot is [focused], [cursorIndex] is the caret index (clamped to the text length)
 * and [cursorX] is the caret's absolute x coordinate. [caretXs] holds the absolute x
 * of every character boundary: size `text.length + 1`, `caretXs[0] == x`, and for
 * non-empty text the last entry is the right edge (`x + width`); an empty slot has
 * `caretXs == [x]`. [TwoDEditor.focusAt] uses these boundaries to place the caret
 * at the nearest one. Empty/blank slots have [empty] = true and a minimum width so
 * the placeholder and caret stay visible.
 */
data class TwoDSlotBox(
    val id: Int,
    val text: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val baselineY: Float,
    val fontSizePx: Float,
    val focused: Boolean,
    val cursorIndex: Int,
    val cursorX: Float,
    val empty: Boolean,
    val caretXs: List<Float>,
)

/**
 * Result of laying out a 2D expression.
 *
 * @property width total layout width (positive; equals [root]'s width).
 * @property height total layout height (positive; equals [root]'s height).
 * @property root root bounds `(0, 0, width, height)`; every slot box and draw op lies
 *   inside it, with at least the root padding of margin.
 * @property slots all editable slots in **navigation order** (same order as
 *   `TwoDEditor.slots()`), with their boxes in layout coordinates.
 * @property drawOps non-editable visuals in paint order: lines and fixed labels are
 *   emitted before the slots are drawn by the view (slot text/caret are drawn from
 *   [slots]).
 * @property fontSizePx the base font size the layout was computed for.
 * @property focusedSlotId the focused slot id at layout time.
 */
data class TwoDLayout(
    val width: Float,
    val height: Float,
    val root: TwoDRect,
    val slots: List<TwoDSlotBox>,
    val drawOps: List<TwoDDrawOp>,
    val fontSizePx: Float,
    val focusedSlotId: Int,
)

/** Fraction of a text line's height that lies above the baseline. */
const val TWO_D_BASELINE_RATIO: Float = 0.65f

/** Pure layout engine; see the file KDoc for the coordinate model. */
object TwoDLayoutEngine {
    /** Minimum width of an empty slot, scaled with the font (0.8×font, at least 16px). */
    fun emptySlotWidth(fontSizePx: Float): Float = maxOf(16f, 0.8f * fontSizePx)

    /**
     * Lays out [root].
     *
     * @param focusedSlotId slot that shows the caret; [caretIndex] is its caret index.
     * @param measure returns `(widthPx, heightPx)` for a text and font size. For a
     *   font size `f`, the line height is `measure("x", f).second`; see the file KDoc
     *   for the baseline convention.
     * @param fontSizePx base font size in the same logical pixels as the returned layout.
     */
    fun layout(
        root: TwoDNode,
        focusedSlotId: Int,
        caretIndex: Int,
        measure: (String, Float) -> Pair<Float, Float>,
        fontSizePx: Float,
    ): TwoDLayout {
        val font = if (fontSizePx.isFinite() && fontSizePx > 0f) fontSizePx else 20f
        val ctx = LayoutContext(measure, focusedSlotId, caretIndex)
        val rootMetric = layoutNode(ctx, root, 0f, 0f, font, emit = false)
        val pad = maxOf(4f, 0.20f * font)
        val width = rootMetric.width + 2f * pad
        val height = rootMetric.height + 2f * pad
        val baseline = pad + rootMetric.ascent
        layoutNode(ctx, root, pad, baseline, font, emit = true)
        val orderedSlots = slotsInOrder(root).map { slot ->
            ctx.boxes[slot.id] ?: error("TwoDLayoutEngine: slot ${slot.id} was not laid out")
        }
        return TwoDLayout(
            width = width,
            height = height,
            root = TwoDRect(0f, 0f, width, height),
            slots = orderedSlots,
            drawOps = ctx.ops.toList(),
            fontSizePx = font,
            focusedSlotId = focusedSlotId,
        )
    }

    // ------------------------------------------------------------ layout context

    private data class Metric(val width: Float, val ascent: Float, val descent: Float) {
        val height: Float get() = ascent + descent
    }

    private class LayoutContext(
        private val rawMeasure: (String, Float) -> Pair<Float, Float>,
        val focusedSlotId: Int,
        val caretIndex: Int,
    ) {
        val ops = ArrayList<TwoDDrawOp>()
        val boxes = HashMap<Int, TwoDSlotBox>()
        private val cache = HashMap<Pair<String, Float>, Pair<Float, Float>>()

        /** Memoized, sanitized measure: finite non-negative width, positive height. */
        fun measure(text: String, fontPx: Float): Pair<Float, Float> {
            val key = text to fontPx
            cache[key]?.let { return it }
            val raw = try {
                rawMeasure(text, fontPx)
            } catch (e: Exception) {
                0f to 0f
            }
            val w = if (raw.first.isFinite() && raw.first > 0f) raw.first else 0f
            val h = if (raw.second.isFinite() && raw.second > 0f) raw.second else fontPx * 1.25f
            val result = w to h
            cache[key] = result
            return result
        }

        fun lineHeight(fontPx: Float): Float = measure("x", fontPx).second

        fun textWidth(text: String, fontPx: Float): Float =
            if (text.isEmpty()) 0f else measure(text, fontPx).first

        fun glyphWidth(text: String, fontPx: Float): Float {
            val w = textWidth(text, fontPx)
            return if (w > 0f) w else text.length * 0.55f * fontPx
        }
    }

    // ------------------------------------------------------------ slots

    private fun slotMetric(ctx: LayoutContext, node: TwoDSlotNode, font: Float): Metric {
        val h = ctx.lineHeight(font)
        val minW = emptySlotWidth(font)
        val blank = node.text.isBlank()
        val width = if (blank) minW else maxOf(ctx.measure(node.text, font).first, 1f)
        val ascent = TWO_D_BASELINE_RATIO * h
        return Metric(width, ascent, h - ascent)
    }

    private fun emitSlot(
        ctx: LayoutContext,
        node: TwoDSlotNode,
        x: Float,
        baseline: Float,
        font: Float,
        metric: Metric,
    ) {
        val text = node.text
        val width = metric.width
        val height = metric.height
        val focused = node.id == ctx.focusedSlotId
        val caretIdx = if (focused) ctx.caretIndex.coerceIn(0, text.length) else 0
        val caretXs: List<Float> = if (text.isEmpty()) {
            listOf(x)
        } else {
            val positions = ArrayList<Float>(text.length + 1)
            positions += x
            var last = x
            for (i in 1..text.length) {
                val prefixWidth = if (i == text.length) width else ctx.measure(text.substring(0, i), font).first
                val absolute = x + prefixWidth.coerceIn(0f, width)
                last = maxOf(last, absolute)
                positions += last
            }
            positions[positions.size - 1] = x + width
            positions
        }
        val cursorX = caretXs.getOrElse(caretIdx) { x + width }
        ctx.boxes[node.id] = TwoDSlotBox(
            id = node.id,
            text = text,
            x = x,
            y = baseline - metric.ascent,
            width = width,
            height = height,
            baselineY = baseline,
            fontSizePx = font,
            focused = focused,
            cursorIndex = caretIdx,
            cursorX = cursorX,
            empty = text.isBlank(),
            caretXs = caretXs,
        )
    }

    // ------------------------------------------------------------ recursive layout

    /**
     * Computes the metric of [node] when [emit] is false; when [emit] is true, also
     * emits the node's slot boxes / draw ops at `(x, baseline)` and returns the same
     * metric. Placement and metric formulas live together so they cannot drift.
     */
    private fun layoutNode(
        ctx: LayoutContext,
        node: TwoDNode,
        x: Float,
        baseline: Float,
        font: Float,
        emit: Boolean,
    ): Metric = when (node) {
        is TwoDSlotNode -> {
            val m = slotMetric(ctx, node, font)
            if (emit) emitSlot(ctx, node, x, baseline, font, m)
            m
        }
        is TwoDStructureNode -> when (node.kind) {
            TwoDStructureKind.FRACTION -> layoutFraction(ctx, node, x, baseline, font, emit)
            TwoDStructureKind.SQRT -> layoutSqrt(ctx, node, x, baseline, font, emit)
            TwoDStructureKind.NTH_ROOT -> layoutNthRoot(ctx, node, x, baseline, font, emit)
            TwoDStructureKind.POWER -> layoutPower(ctx, node, x, baseline, font, emit)
            TwoDStructureKind.ABS -> layoutAbs(ctx, node, x, baseline, font, emit)
            TwoDStructureKind.INTEGRAL -> layoutIntegral(ctx, node, x, baseline, font, emit)
            TwoDStructureKind.DEFINITE_INTEGRAL -> layoutDefiniteIntegral(ctx, node, x, baseline, font, emit)
            TwoDStructureKind.SUM, TwoDStructureKind.PRODUCT ->
                layoutSumProduct(ctx, node, x, baseline, font, emit)
            TwoDStructureKind.LIMIT -> layoutLimit(ctx, node, x, baseline, font, emit)
            TwoDStructureKind.MATRIX -> layoutMatrix(ctx, node, x, baseline, font, emit)
        }
    }

    private fun barThickness(font: Float): Float = maxOf(1.6f, 0.08f * font)

    private fun radicalThickness(font: Float): Float = maxOf(1.5f, 0.075f * font)

    private fun childMetric(ctx: LayoutContext, node: TwoDNode, font: Float): Metric =
        layoutNode(ctx, node, 0f, 0f, font, emit = false)

    private fun place(ctx: LayoutContext, node: TwoDNode, x: Float, baseline: Float, font: Float) {
        layoutNode(ctx, node, x, baseline, font, emit = true)
    }

    // ------------------------------------------------------------ fraction

    private fun layoutFraction(
        ctx: LayoutContext,
        node: TwoDStructureNode,
        x: Float,
        baseline: Float,
        font: Float,
        emit: Boolean,
    ): Metric {
        val num = childMetric(ctx, node.children[0], font)
        val den = childMetric(ctx, node.children[1], font)
        val gap = 0.26f * font
        val bar = barThickness(font)
        val side = 0.14f * font
        val width = maxOf(num.width, den.width) + 2f * side
        val ascent = gap + bar / 2f + num.ascent
        val descent = gap + bar / 2f + den.ascent + den.descent
        if (emit) {
            ctx.ops += TwoDDrawOp.Line(x, baseline, x + width, baseline, bar, TwoDInk.MAIN)
            val numX = x + (width - num.width) / 2f
            place(ctx, node.children[0], numX, baseline - (gap + bar / 2f), font)
            val denX = x + (width - den.width) / 2f
            place(ctx, node.children[1], denX, baseline + gap + bar / 2f + den.ascent, font)
        }
        return Metric(width, ascent, descent)
    }

    // ------------------------------------------------------------ square root

    private fun layoutSqrt(
        ctx: LayoutContext,
        node: TwoDStructureNode,
        x: Float,
        baseline: Float,
        font: Float,
        emit: Boolean,
    ): Metric {
        val content = childMetric(ctx, node.children[0], font)
        val radW = 0.72f * font
        val contentGap = 0.14f * font
        val overlinePad = 0.12f * font
        val lift = 0.18f * font
        val tail = 0.04f * font
        val ascent = content.ascent + lift
        val descent = maxOf(content.descent, 0.20f * font) + tail
        val width = radW + contentGap + content.width + overlinePad
        if (emit) {
            emitRadical(ctx, x, baseline, radW, ascent, descent, font, width)
            place(ctx, node.children[0], x + radW + contentGap, baseline, font)
        }
        return Metric(width, ascent, descent)
    }

    /**
     * Emits the radical strokes for a radicand whose sign starts at [x] and whose
     * overline extends to `x + width`; the content baseline is [baseline], the
     * radical occupies `[baseline - ascent, baseline + descent]`.
     */
    private fun emitRadical(
        ctx: LayoutContext,
        x: Float,
        baseline: Float,
        radW: Float,
        ascent: Float,
        descent: Float,
        font: Float,
        width: Float,
    ) {
        val thickness = radicalThickness(font)
        val top = baseline - ascent
        val bottom = baseline + descent
        val p0x = x
        val p0y = bottom - 0.42f * (ascent + descent)
        val p1x = x + 0.28f * radW
        val p1y = bottom
        val p2x = x + 0.58f * radW
        val p2y = top
        ctx.ops += TwoDDrawOp.Line(p0x, p0y, p1x, p1y, thickness, TwoDInk.MAIN)
        ctx.ops += TwoDDrawOp.Line(p1x, p1y, p2x, p2y, thickness, TwoDInk.MAIN)
        ctx.ops += TwoDDrawOp.Line(p2x, p2y, x + width, top, thickness, TwoDInk.MAIN)
    }

    // ------------------------------------------------------------ nth root

    private fun layoutNthRoot(
        ctx: LayoutContext,
        node: TwoDStructureNode,
        x: Float,
        baseline: Float,
        font: Float,
        emit: Boolean,
    ): Metric {
        val indexFont = 0.62f * font
        val index = childMetric(ctx, node.children[0], indexFont)
        val radicand = childMetric(ctx, node.children[1], font)
        val radW = 0.72f * font
        val contentGap = 0.14f * font
        val overlinePad = 0.12f * font
        val lift = 0.18f * font
        val tail = 0.04f * font
        val rootAscent = radicand.ascent + lift
        val rootDescent = maxOf(radicand.descent, 0.20f * font) + tail
        val rootWidth = radW + contentGap + radicand.width + overlinePad
        val rootX = index.width + 0.06f * font
        val indexBaseline = -rootAscent + 0.32f * font
        val indexTop = indexBaseline - index.ascent
        val indexBottom = indexBaseline + index.descent
        val ascent = maxOf(rootAscent, -indexTop)
        val descent = maxOf(rootDescent, indexBottom)
        val width = rootX + rootWidth
        if (emit) {
            emitRadical(ctx, x + rootX, baseline, radW, rootAscent, rootDescent, font, rootWidth)
            place(ctx, node.children[0], x, baseline + indexBaseline, indexFont)
            place(ctx, node.children[1], x + rootX + radW + contentGap, baseline, font)
        }
        return Metric(width, ascent, descent)
    }

    // ------------------------------------------------------------ power

    private fun layoutPower(
        ctx: LayoutContext,
        node: TwoDStructureNode,
        x: Float,
        baseline: Float,
        font: Float,
        emit: Boolean,
    ): Metric {
        val expFont = 0.68f * font
        val base = childMetric(ctx, node.children[0], font)
        val exponent = childMetric(ctx, node.children[1], expFont)
        val gap = 0.05f * font
        val expX = base.width + gap
        // Plain bases raise the exponent by 0.42×font; tall bases (fractions, roots)
        // raise it relative to the top so the exponent stays a superscript.
        val expBaseline = -maxOf(0.42f * font, base.ascent - 0.50f * font)
        val ascent = maxOf(base.ascent, -(expBaseline - exponent.ascent))
        val descent = maxOf(base.descent, expBaseline + exponent.descent)
        val width = expX + exponent.width
        if (emit) {
            place(ctx, node.children[0], x, baseline, font)
            place(ctx, node.children[1], x + expX, baseline + expBaseline, expFont)
        }
        return Metric(width, ascent, descent)
    }

    // ------------------------------------------------------------ absolute value

    private fun layoutAbs(
        ctx: LayoutContext,
        node: TwoDStructureNode,
        x: Float,
        baseline: Float,
        font: Float,
        emit: Boolean,
    ): Metric {
        val child = childMetric(ctx, node.children[0], font)
        val barT = barThickness(font)
        val gap = 0.14f * font
        val endPad = 0.08f * font
        val pad = 0.08f * font
        val leftBarX = x + endPad + barT / 2f
        val childX = x + endPad + barT + gap
        val rightBarX = childX + child.width + gap + barT / 2f
        val width = (rightBarX - x) + barT / 2f + endPad
        val ascent = child.ascent + pad
        val descent = child.descent + pad
        if (emit) {
            val top = baseline - child.ascent - pad
            val bottom = baseline + child.descent + pad
            ctx.ops += TwoDDrawOp.Line(leftBarX, top, leftBarX, bottom, barT, TwoDInk.MAIN)
            ctx.ops += TwoDDrawOp.Line(rightBarX, top, rightBarX, bottom, barT, TwoDInk.MAIN)
            place(ctx, node.children[0], childX, baseline, font)
        }
        return Metric(width, ascent, descent)
    }

    // ------------------------------------------------------------ integrals

    private fun layoutIntegral(
        ctx: LayoutContext,
        node: TwoDStructureNode,
        x: Float,
        baseline: Float,
        font: Float,
        emit: Boolean,
    ): Metric {
        val body = childMetric(ctx, node.children[0], font)
        val signFont = 1.6f * font
        val signW = ctx.glyphWidth("∫", signFont)
        val signH = ctx.measure("∫", signFont).second
        val bodyCenter = (body.descent - body.ascent) / 2f
        val signTop = bodyCenter - signH / 2f
        val signBottom = signTop + signH
        val signBaseline = signTop + TWO_D_BASELINE_RATIO * signH
        val bodyX = x + signW + 0.10f * font
        val dFont = 0.95f * font
        val dLabel = "d${node.varName}"
        val dW = ctx.glyphWidth(dLabel, dFont)
        val dX = bodyX + body.width + 0.16f * font
        val ascent = maxOf(body.ascent, -signTop)
        val descent = maxOf(body.descent, signBottom)
        val width = (dX - x) + dW
        if (emit) {
            ctx.ops += TwoDDrawOp.Text("∫", x, baseline + signBaseline, signFont, TwoDTextAnchor.START, TwoDInk.MAIN)
            place(ctx, node.children[0], bodyX, baseline, font)
            ctx.ops += TwoDDrawOp.Text(dLabel, dX, baseline, dFont, TwoDTextAnchor.START, TwoDInk.MAIN)
        }
        return Metric(width, ascent, descent)
    }

    private fun layoutDefiniteIntegral(
        ctx: LayoutContext,
        node: TwoDStructureNode,
        x: Float,
        baseline: Float,
        font: Float,
        emit: Boolean,
    ): Metric {
        // Children order: [lower, upper, integrand].
        val body = childMetric(ctx, node.children[2], font)
        val boundFont = 0.62f * font
        val lower = childMetric(ctx, node.children[0], boundFont)
        val upper = childMetric(ctx, node.children[1], boundFont)
        val boundPad = 0.04f * font
        val need = upper.height + lower.height + 2f * boundPad + 0.04f * font
        // Grow the integral sign when the bounds do not fit beside a 1.6×font glyph.
        var signFont = 1.6f * font
        repeat(4) {
            val h = ctx.measure("∫", signFont).second
            if (h < need && h > 0f) signFont *= (need / h) * 1.02f
        }
        val signW = ctx.glyphWidth("∫", signFont)
        val signH = ctx.measure("∫", signFont).second
        val bodyCenter = (body.descent - body.ascent) / 2f
        val signTop = bodyCenter - signH / 2f
        val signBottom = signTop + signH
        val signBaseline = signTop + TWO_D_BASELINE_RATIO * signH
        val boundsX = x + signW + 0.04f * font
        val boundW = maxOf(lower.width, upper.width)
        val upperX = boundsX + (boundW - upper.width) / 2f
        val upperBaseline = signTop + boundPad + upper.ascent
        val lowerX = boundsX + (boundW - lower.width) / 2f
        val lowerBaseline = signBottom - boundPad - lower.descent
        val bodyX = boundsX + boundW + 0.14f * font
        val dFont = 0.95f * font
        val dLabel = "d${node.varName}"
        val dW = ctx.glyphWidth(dLabel, dFont)
        val dX = bodyX + body.width + 0.16f * font
        val ascent = maxOf(body.ascent, -signTop)
        val descent = maxOf(body.descent, signBottom)
        val width = (dX - x) + dW
        if (emit) {
            ctx.ops += TwoDDrawOp.Text("∫", x, baseline + signBaseline, signFont, TwoDTextAnchor.START, TwoDInk.MAIN)
            place(ctx, node.children[1], upperX, baseline + upperBaseline, boundFont)
            place(ctx, node.children[0], lowerX, baseline + lowerBaseline, boundFont)
            place(ctx, node.children[2], bodyX, baseline, font)
            ctx.ops += TwoDDrawOp.Text(dLabel, dX, baseline, dFont, TwoDTextAnchor.START, TwoDInk.MAIN)
        }
        return Metric(width, ascent, descent)
    }

    // ------------------------------------------------------------ sums & products

    private fun layoutSumProduct(
        ctx: LayoutContext,
        node: TwoDStructureNode,
        x: Float,
        baseline: Float,
        font: Float,
        emit: Boolean,
    ): Metric {
        val glyph = if (node.kind == TwoDStructureKind.SUM) "∑" else "∏"
        // Children order: [lower, upper, integrand].
        val body = childMetric(ctx, node.children[2], font)
        val boundFont = 0.62f * font
        val lower = childMetric(ctx, node.children[0], boundFont)
        val upper = childMetric(ctx, node.children[1], boundFont)
        val glyphFont = 1.55f * font
        val glyphW = ctx.glyphWidth(glyph, glyphFont)
        val glyphH = ctx.measure(glyph, glyphFont).second
        val label = "${node.varName}="
        val labelW = ctx.glyphWidth(label, boundFont)
        val labelH = ctx.lineHeight(boundFont)
        val upperRowW = upper.width
        val lowerRowW = labelW + 0.02f * font + lower.width
        val upperRowH = upper.height
        val lowerRowH = maxOf(lower.height, labelH)
        val rowGap = 0.06f * font
        val bodyGap = 0.16f * font
        val columnH = upperRowH + rowGap + glyphH + rowGap + lowerRowH
        val bodyCenter = (body.descent - body.ascent) / 2f
        val columnTop = bodyCenter - columnH / 2f
        val upperRowTop = columnTop
        val upperBaseline = upperRowTop + upper.ascent
        val glyphTop = upperRowTop + upperRowH + rowGap
        val glyphBaseline = glyphTop + TWO_D_BASELINE_RATIO * glyphH
        val lowerRowTop = glyphTop + glyphH + rowGap
        val lowerBaseline = lowerRowTop + (lowerRowH - lower.height) / 2f + lower.ascent
        val columnBottom = lowerRowTop + lowerRowH
        val columnW = maxOf(glyphW, upperRowW, lowerRowW)
        val glyphX = x + (columnW - glyphW) / 2f
        val upperX = x + (columnW - upperRowW) / 2f
        val lowerRowX = x + (columnW - lowerRowW) / 2f
        val labelX = lowerRowX
        val lowerX = lowerRowX + labelW + 0.02f * font
        val bodyX = x + columnW + bodyGap
        val ascent = maxOf(body.ascent, -columnTop)
        val descent = maxOf(body.descent, columnBottom)
        val width = (bodyX - x) + body.width
        if (emit) {
            ctx.ops += TwoDDrawOp.Text(glyph, glyphX, baseline + glyphBaseline, glyphFont, TwoDTextAnchor.START, TwoDInk.MAIN)
            ctx.ops += TwoDDrawOp.Text(label, labelX, baseline + lowerBaseline, boundFont, TwoDTextAnchor.START, TwoDInk.MUTED)
            place(ctx, node.children[1], upperX, baseline + upperBaseline, boundFont)
            place(ctx, node.children[0], lowerX, baseline + lowerBaseline, boundFont)
            place(ctx, node.children[2], bodyX, baseline, font)
        }
        return Metric(width, ascent, descent)
    }

    // ------------------------------------------------------------ limits

    private fun layoutLimit(
        ctx: LayoutContext,
        node: TwoDStructureNode,
        x: Float,
        baseline: Float,
        font: Float,
        emit: Boolean,
    ): Metric {
        // Children order: [target, expression].
        val body = childMetric(ctx, node.children[1], font)
        val boundFont = 0.62f * font
        val target = childMetric(ctx, node.children[0], boundFont)
        val limFont = font
        val limW = ctx.glyphWidth("lim", limFont)
        val limH = ctx.lineHeight(limFont)
        val label = "${node.varName}→"
        val labelW = ctx.glyphWidth(label, boundFont)
        val labelH = ctx.lineHeight(boundFont)
        val rowW = labelW + 0.02f * font + target.width
        val rowH = maxOf(target.height, labelH)
        val bodyCenter = (body.descent - body.ascent) / 2f
        val limBaseline = bodyCenter + 0.28f * font
        val limTop = limBaseline - TWO_D_BASELINE_RATIO * limH
        val limBottom = limBaseline + (1f - TWO_D_BASELINE_RATIO) * limH
        val targetRowTop = limBaseline + 0.34f * font
        val targetTop = targetRowTop + (rowH - target.height) / 2f
        val targetBaseline = targetTop + target.ascent
        val columnW = maxOf(limW, rowW)
        val limX = x + (columnW - limW) / 2f
        val rowX = x + (columnW - rowW) / 2f
        val labelX = rowX
        val targetX = rowX + labelW + 0.02f * font
        val bodyX = x + columnW + 0.16f * font
        val ascent = maxOf(body.ascent, -limTop)
        val descent = maxOf(body.descent, limBottom, targetRowTop + rowH)
        val width = (bodyX - x) + body.width
        if (emit) {
            ctx.ops += TwoDDrawOp.Text("lim", limX, baseline + limBaseline, limFont, TwoDTextAnchor.START, TwoDInk.MAIN)
            ctx.ops += TwoDDrawOp.Text(label, labelX, baseline + targetBaseline, boundFont, TwoDTextAnchor.START, TwoDInk.MUTED)
            place(ctx, node.children[0], targetX, baseline + targetBaseline, boundFont)
            place(ctx, node.children[1], bodyX, baseline, font)
        }
        return Metric(width, ascent, descent)
    }

    // ------------------------------------------------------------ matrices

    private fun layoutMatrix(
        ctx: LayoutContext,
        node: TwoDStructureNode,
        x: Float,
        baseline: Float,
        font: Float,
        emit: Boolean,
    ): Metric {
        val rows = node.rows
        val cols = node.cols
        if (rows <= 0 || cols <= 0 || node.children.size != rows * cols) return Metric(0f, 0f, 0f)
        val cells = node.children.map { childMetric(ctx, it, font) }
        val colWidths = FloatArray(cols)
        val rowAscents = FloatArray(rows)
        val rowDescents = FloatArray(rows)
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val m = cells[r * cols + c]
                colWidths[c] = maxOf(colWidths[c], m.width)
                rowAscents[r] = maxOf(rowAscents[r], m.ascent)
                rowDescents[r] = maxOf(rowDescents[r], m.descent)
            }
        }
        val gapX = 0.55f * font
        val gapY = 0.35f * font
        val bracketPad = 0.10f * font
        val arm = 0.32f * font
        val bracketGap = 0.10f * font
        val bracketT = barThickness(font)
        val rowHeights = FloatArray(rows) { rowAscents[it] + rowDescents[it] }
        val gridW = colWidths.sum() + (cols - 1) * gapX
        val rowTops = FloatArray(rows)
        val rowBaselines = FloatArray(rows)
        rowTops[0] = -rowAscents[0]
        rowBaselines[0] = 0f
        for (r in 1 until rows) {
            rowTops[r] = rowTops[r - 1] + rowHeights[r - 1] + gapY
            rowBaselines[r] = rowTops[r] + rowAscents[r]
        }
        val gridTop = rowTops[0]
        val gridBottom = rowTops[rows - 1] + rowHeights[rows - 1]
        val bracketTop = gridTop - bracketPad
        val bracketBottom = gridBottom + bracketPad
        val leftX = x + bracketPad
        val gridX = leftX + arm + bracketGap
        val rightX = gridX + gridW + bracketGap + arm
        val width = (rightX - x) + bracketPad
        val ascent = -bracketTop
        val descent = bracketBottom
        if (emit) {
            val topY = baseline + bracketTop
            val bottomY = baseline + bracketBottom
            // Left bracket: vertical + top & bottom ticks pointing inward.
            ctx.ops += TwoDDrawOp.Line(leftX, topY, leftX, bottomY, bracketT, TwoDInk.MAIN)
            ctx.ops += TwoDDrawOp.Line(leftX, topY, leftX + arm, topY, bracketT, TwoDInk.MAIN)
            ctx.ops += TwoDDrawOp.Line(leftX, bottomY, leftX + arm, bottomY, bracketT, TwoDInk.MAIN)
            // Right bracket: mirror image.
            ctx.ops += TwoDDrawOp.Line(rightX, topY, rightX, bottomY, bracketT, TwoDInk.MAIN)
            ctx.ops += TwoDDrawOp.Line(rightX - arm, topY, rightX, topY, bracketT, TwoDInk.MAIN)
            ctx.ops += TwoDDrawOp.Line(rightX - arm, bottomY, rightX, bottomY, bracketT, TwoDInk.MAIN)
            val colX = FloatArray(cols)
            var cursor = gridX
            for (c in 0 until cols) {
                colX[c] = cursor
                cursor += colWidths[c] + gapX
            }
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val index = r * cols + c
                    val m = cells[index]
                    val cellX = colX[c] + (colWidths[c] - m.width) / 2f
                    place(ctx, node.children[index], cellX, baseline + rowBaselines[r], font)
                }
            }
        }
        return Metric(width, ascent, descent)
    }
}
