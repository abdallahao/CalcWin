package calcwin.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import calcwin.input.TWO_D_BASELINE_RATIO
import calcwin.input.TwoDDrawOp
import calcwin.input.TwoDEditor
import calcwin.input.TwoDInk
import calcwin.input.TwoDLayout
import calcwin.input.TwoDTemplate
import calcwin.input.TwoDTextAnchor
import calcwin.platform.LatexRenderer
import kotlinx.coroutines.launch

/** Font used for 2D canvas text: a serif face keeps variables and digits math-like. */
private val TwoDMathFont = FontFamily.Serif

/** Height of the drawing canvas inside the display card (compact: fits a 1360×800 window). */
private val TwoDCanvasHeight = 116.dp

/**
 * Phase 3 interactive 2D math editor view.
 *
 * Layout: a compact horizontally scrollable [TwoDTemplate] toolbar (small template
 * buttons) above a focusable [Canvas] that paints [TwoDEditor.layout] — fraction bars,
 * radicals, integral/sum/product/limit glyphs and bounds, matrix brackets, slot texts,
 * dashed placeholders, a subtle focus highlight and a blinking caret. The layout is
 * scaled down to fit the canvas (never up) and vertically centred.
 *
 * Interaction:
 *  - click: the pointer position is mapped through the same scale/offset transform
 *    used for drawing and handed to [TwoDEditor.focusAt], which focuses the nearest
 *    slot and places the caret at the nearest character boundary;
 *  - keyboard (handled in `onPreviewKeyEvent` while the canvas is focused):
 *    printable characters are inserted into the focused slot (letters, digits,
 *    `+ - * / ^ ( ) . , = ! %`, spaces, braces, `_`, `π ∞ ∠ × · ÷ −`); Backspace /
 *    Delete edit text (and collapse an entirely empty template); Left/Right/Up/Down
 *    navigate slots; Tab moves to the next slot (Shift+Tab previous); Enter /
 *    numpad Enter calls [onEvaluate]. `Escape` is intentionally NOT handled here so
 *    the app root can keep its AC binding, and Ctrl/Alt combinations are left to the
 *    root's shortcut handling;
 *  - template buttons call [TwoDEditor.applyTemplate] on the focused slot and return
 *    keyboard focus to the canvas;
 *  - after every handled mutation [onMutated] is invoked so the caller can bump its
 *    revision state and re-run evaluation; the view recomputes the layout whenever
 *    [revision] (or [TwoDEditor.revision]) changes, so external mutations made by the
 *    keypad / AC / history are reflected immediately.
 *
 * The view owns no calculator state and does not touch `CalcApp` internals: the
 * caller creates the [TwoDEditor], the revision state and the [FocusRequester], and
 * decides how to evaluate (typically `editor.toAst()` or `editor.toText()`).
 *
 * @param renderer accepted for signature compatibility with the app's other preview
 *   surfaces; the 2D canvas paints glyphs directly and does not use JLaTeXMath.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun TwoDEditorView(
    editor: TwoDEditor,
    revision: Long,
    renderer: LatexRenderer,
    focusRequester: FocusRequester,
    onMutated: () -> Unit,
    onEvaluate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val textMeasurer = rememberTextMeasurer()
    val baseFontPx = with(density) { 21.sp.toPx() }

    // Text layout cache shared by the measurer and the canvas painter. Layout results
    // are measured at pixel font sizes so the canvas can draw them unscaled inside the
    // fit transform.
    val textLayouts = remember(textMeasurer, density) { HashMap<Pair<String, Float>, TextLayoutResult>() }
    fun layoutFor(text: String, fontPx: Float): TextLayoutResult =
        textLayouts.getOrPut(text to fontPx) {
            textMeasurer.measure(
                text = text,
                style = TextStyle(
                    fontFamily = TwoDMathFont,
                    fontSize = with(density) { fontPx.toSp() },
                    color = Color.Black,
                ),
                maxLines = 1,
                softWrap = false,
            )
        }

    // The layout engine expects `measure(text, fontPx) = (widthPx, heightPx)` and assumes
    // a line box whose baseline is at 0.65 × height. Real font metrics give us the true
    // baseline, so derive the height from it: baseline / 0.65. That makes the layout's
    // baselineY match the painted glyph baseline exactly (fixed labels, bars, bounds).
    val measure: (String, Float) -> Pair<Float, Float> = { text, fontPx ->
        val probe = layoutFor("x", fontPx)
        val baseline = probe.firstBaseline
        val height = if (baseline.isFinite() && baseline > 0f) {
            maxOf(baseline / TWO_D_BASELINE_RATIO, fontPx * 0.8f)
        } else {
            maxOf(probe.size.height.toFloat(), fontPx * 1.25f)
        }
        val width = if (text.isEmpty()) 0f else layoutFor(text, fontPx).size.width.toFloat()
        width to height
    }

    // Re-layout whenever the caller's revision, the editor's own revision, the view's
    // own mutation tick or the font size changes. Reading `editor.revision` keeps the
    // view correct if the caller's `revision` lags behind an external mutation, and
    // the internal tick keeps typing/clicking responsive even if `onMutated` only
    // bumps the caller's revision asynchronously.
    var localRevision by remember { mutableStateOf(0L) }
    val layout = remember(revision, editor.revision, localRevision, baseFontPx) {
        editor.layout(measure, baseFontPx)
    }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    // Blinking caret: opaque ↔ transparent, ~1 Hz.
    val blink = rememberInfiniteTransition(label = "twoDCaretBlink")
    val caretAlpha by blink.animateFloat(
        initialValue = 1f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 530, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "twoDCaretAlpha",
    )

    fun focusCanvas() {
        scope.launch { runCatching { focusRequester.requestFocus() } }
    }

    /** Bumps the internal layout tick and tells the caller the editor changed. */
    fun notifyMutated() {
        localRevision++
        onMutated()
    }

    fun handleKey(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        // Leave Ctrl/Alt combinations (copy/paste, AC, shortcuts) to the app root.
        if (event.isCtrlPressed || event.isAltPressed) return false
        when (event.key) {
            Key.Enter, Key.NumPadEnter -> {
                onEvaluate()
                notifyMutated()
                return true
            }
            Key.Backspace -> {
                editor.backspace()
                notifyMutated()
                return true
            }
            Key.Delete, Key.NumPadDelete -> {
                editor.deleteForward()
                notifyMutated()
                return true
            }
            Key.DirectionLeft, Key.NumPadDirectionLeft -> {
                editor.moveLeft()
                notifyMutated()
                return true
            }
            Key.DirectionRight, Key.NumPadDirectionRight -> {
                editor.moveRight()
                notifyMutated()
                return true
            }
            Key.DirectionUp, Key.NumPadDirectionUp -> {
                editor.moveUp()
                notifyMutated()
                return true
            }
            Key.DirectionDown, Key.NumPadDirectionDown -> {
                editor.moveDown()
                notifyMutated()
                return true
            }
            Key.Tab -> {
                // Tab moves to the next slot; Shift+Tab moves back.
                if (event.isShiftPressed) editor.moveLeft() else editor.moveRight()
                notifyMutated()
                return true
            }
            Key.Escape -> return false // the app root handles AC
            else -> Unit
        }
        var codePoint = event.utf16CodePoint
        // Some AWT backends report the unshifted keyChar together with the shift flag
        // for digits/symbols. Normalize to the shifted character when that happens;
        // backends that already report the shifted char are left untouched.
        if (event.isShiftPressed) {
            codePoint = when {
                codePoint in '0'.code..'9'.code -> ")!@#$%^&*("[codePoint - '0'.code].code
                codePoint == '='.code -> '+'.code
                codePoint in 'a'.code..'z'.code -> codePoint - ('a'.code - 'A'.code)
                else -> codePoint
            }
        }
        if (!isTwoDInsertable(codePoint)) return false
        editor.insertText(String(Character.toChars(codePoint)))
        notifyMutated()
        return true
    }

    fun onTemplate(template: TwoDTemplate) {
        editor.applyTemplate(template)
        notifyMutated()
        focusCanvas()
    }

    // Bring keyboard focus to the canvas when 2D mode first appears.
    LaunchedEffect(focusRequester) {
        runCatching { focusRequester.requestFocus() }
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TwoDTemplateBar(onTemplate = ::onTemplate)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(TwoDCanvasHeight)
                .background(colors.surface.copy(alpha = 0.55f), RoundedCornerShape(9.dp))
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { event -> handleKey(event) }
                .onSizeChanged { canvasSize = it }
                .pointerInput(layout, canvasSize) {
                    detectTapGestures { position ->
                        val widthPx = canvasSize.width.toFloat()
                        val heightPx = canvasSize.height.toFloat()
                        val (scale, offsetY) = fitTransform(layout, widthPx, heightPx)
                        if (scale > 0f && widthPx > 0f && heightPx > 0f) {
                            val layoutX = position.x / scale
                            val layoutY = (position.y - offsetY) / scale
                            if (editor.focusAt(layout, layoutX, layoutY)) {
                                notifyMutated()
                            }
                        }
                        runCatching { focusRequester.requestFocus() }
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val widthPx = size.width
                val heightPx = size.height
                val (scale, offsetY) = fitTransform(layout, widthPx, heightPx)
                if (scale <= 0f || widthPx <= 0f || heightPx <= 0f) return@Canvas

                val mainColor = colors.onSurface
                val mutedColor = colors.onSurfaceVariant
                val slotColor = colors.onSurface
                val caretColor = colors.primary
                val highlightColor = colors.primary.copy(alpha = 0.12f)
                val placeholderColor = colors.onSurfaceVariant.copy(alpha = 0.55f)
                val focusedBox = layout.slots.firstOrNull { it.focused }

                withTransform({
                    translate(left = 0f, top = offsetY)
                    scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
                }) {
                    // 1. Subtle highlight behind the focused slot.
                    if (focusedBox != null) {
                        drawRoundRect(
                            color = highlightColor,
                            topLeft = Offset(focusedBox.x - 3f, focusedBox.y - 1.5f),
                            size = Size(focusedBox.width + 6f, focusedBox.height + 3f),
                            cornerRadius = CornerRadius(4f, 4f),
                        )
                    }

                    // 2. Non-editable visuals: fraction bars, radicals, bars, brackets,
                    //    glyphs (∫ ∑ ∏ lim) and fixed labels (dx, k=, x→).
                    for (op in layout.drawOps) {
                        when (op) {
                            is TwoDDrawOp.Line -> drawLine(
                                color = if (op.ink == TwoDInk.MUTED) mutedColor else mainColor,
                                start = Offset(op.x1, op.y1),
                                end = Offset(op.x2, op.y2),
                                strokeWidth = op.thickness,
                                cap = StrokeCap.Round,
                            )

                            is TwoDDrawOp.Text -> {
                                val textLayout = layoutFor(op.text, op.fontSizePx)
                                val width = textLayout.size.width.toFloat()
                                val left = when (op.anchor) {
                                    TwoDTextAnchor.START -> op.x
                                    TwoDTextAnchor.CENTER -> op.x - width / 2f
                                    TwoDTextAnchor.END -> op.x - width
                                }
                                drawText(
                                    textLayoutResult = textLayout,
                                    color = if (op.ink == TwoDInk.MUTED) mutedColor else mainColor,
                                    topLeft = Offset(left, op.y - textLayout.firstBaseline),
                                )
                            }

                            is TwoDDrawOp.Rect -> {
                                val color = if (op.ink == TwoDInk.MUTED) mutedColor else mainColor
                                val corner = CornerRadius(op.cornerRadius, op.cornerRadius)
                                if (op.filled) {
                                    drawRoundRect(
                                        color = color,
                                        topLeft = Offset(op.x, op.y),
                                        size = Size(op.width, op.height),
                                        cornerRadius = corner,
                                    )
                                } else {
                                    drawRoundRect(
                                        color = color,
                                        topLeft = Offset(op.x, op.y),
                                        size = Size(op.width, op.height),
                                        cornerRadius = corner,
                                        style = Stroke(width = 1f),
                                    )
                                }
                            }
                        }
                    }

                    // 3. Slot texts and dashed placeholders for empty/blank slots.
                    for (slot in layout.slots) {
                        if (slot.empty) {
                            val inset = 3f
                            val boxWidth = maxOf(4f, slot.width - inset * 2f)
                            val boxHeight = slot.height * 0.72f
                            drawRoundRect(
                                color = placeholderColor,
                                topLeft = Offset(slot.x + inset, slot.y + (slot.height - boxHeight) / 2f),
                                size = Size(boxWidth, boxHeight),
                                cornerRadius = CornerRadius(3f, 3f),
                                style = Stroke(
                                    width = 1f,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 2.5f), 0f),
                                ),
                            )
                        }
                        if (slot.text.isNotEmpty()) {
                            val textLayout = layoutFor(slot.text, slot.fontSizePx)
                            drawText(
                                textLayoutResult = textLayout,
                                color = slotColor,
                                topLeft = Offset(slot.x, slot.baselineY - textLayout.firstBaseline),
                            )
                        }
                    }

                    // 4. Blinking caret across the text line of the focused slot.
                    if (focusedBox != null && caretAlpha > 0.02f) {
                        val x = focusedBox.cursorX.coerceIn(
                            focusedBox.x - 1f,
                            focusedBox.x + focusedBox.width + 1f,
                        )
                        val top = focusedBox.baselineY - 0.78f * focusedBox.fontSizePx
                        val bottom = focusedBox.baselineY + 0.24f * focusedBox.fontSizePx
                        drawLine(
                            color = caretColor.copy(alpha = caretAlpha),
                            start = Offset(x, top),
                            end = Offset(x, bottom),
                            strokeWidth = 1.8f,
                            cap = StrokeCap.Round,
                        )
                    }
                }

                // 5. Empty-state hint in canvas pixels, below the (small) empty layout.
                if (editor.isEmpty) {
                    val hintPx = 11f * density.density
                    val hintLayout = layoutFor("Type or tap a template  ·  Enter evaluates", hintPx)
                    val hintTop = heightPx - hintLayout.size.height - 5f * density.density
                    if (hintTop > offsetY + layout.height * scale + 2f) {
                        drawText(
                            textLayoutResult = hintLayout,
                            color = colors.onSurfaceVariant.copy(alpha = 0.7f),
                            topLeft = Offset(9f * density.density, hintTop),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Scales a [TwoDLayout] to fit the canvas: never upscales (scale ≤ 1), shrinks when the
 * expression is wider/taller than the canvas, and vertically centres the result.
 * Horizontally the layout stays left-aligned (the root padding supplies the inset).
 *
 * @return `(scale, offsetY)`; drawing uses `translate(0, offsetY)` then `scale`, and
 *   pointer input maps back with `x / scale` and `(y - offsetY) / scale`.
 */
private fun fitTransform(layout: TwoDLayout, viewWidth: Float, viewHeight: Float): Pair<Float, Float> {
    if (viewWidth <= 0f || viewHeight <= 0f || layout.width <= 0f || layout.height <= 0f) {
        return 0f to 0f
    }
    val scale = minOf(1f, viewWidth / layout.width, viewHeight / layout.height).coerceAtLeast(0.05f)
    val offsetY = ((viewHeight - layout.height * scale) / 2f).coerceAtLeast(0f)
    return scale to offsetY
}

/** Characters the 2D canvas accepts from the physical keyboard (anything else is ignored). */
private val TwoDInsertableSymbols: Set<Int> = setOf(
    '+', '-', '*', '/', '^', '(', ')', '.', ',', '=', '!', '%', ' ', '{', '}', '_',
    'π', '∞', '∠', '×', '·', '÷', '−',
).map { it.code }.toSet()

/**
 * True when [codePoint] can be inserted into a slot: ASCII letters/digits and the
 * calculator operators the linear parser understands (`+ - * / ^ ( ) . , = ! %`),
 * spaces, braces for matrix literals, `_` and the common Unicode math operators.
 * Brackets `[ ]`, `;`, `|` and other punctuation are rejected because the parser
 * cannot represent them.
 */
private fun isTwoDInsertable(codePoint: Int): Boolean {
    if (codePoint < 0x20 || codePoint == 0x7F) return false
    if (codePoint in '0'.code..'9'.code || codePoint in 'a'.code..'z'.code || codePoint in 'A'.code..'Z'.code) {
        return true
    }
    return codePoint in TwoDInsertableSymbols
}

/** Compact horizontally scrollable template toolbar: one small button per [TwoDTemplate]. */
@Composable
private fun TwoDTemplateBar(onTemplate: (TwoDTemplate) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = "Templates",
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(end = 2.dp),
        )
        TwoDTemplate.entries.forEach { template ->
            TwoDTemplateButton(label = template.toolbarLabel, onClick = { onTemplate(template) })
        }
    }
}

@Composable
private fun TwoDTemplateButton(label: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = colors.surfaceVariant,
        contentColor = colors.onSurface,
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = colors.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}
