package calcwin.input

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

/** Structural kinds stored in the editable 2D tree. */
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

/** Template node with children in navigation order. */
data class TwoDStructureNode(
        val kind: TwoDStructureKind,
        val children: List<TwoDNode>,
        val varName: String = "",
        val rows: Int = 0,
        val cols: Int = 0,
) : TwoDNode

internal fun slotsInOrder(node: TwoDNode): List<TwoDSlotNode> {
        val out = ArrayList<TwoDSlotNode>()
        fun walk(current: TwoDNode) {
            when (current) {
                is TwoDSlotNode -> out += current
                is TwoDStructureNode -> current.children.forEach(::walk)
            }
        }
        walk(node)
        return out
}

internal data class TwoDTemplateInsertion(
        val replacement: TwoDNode,
        val nextFocus: TwoDSlotNode,
)

internal object TwoDTemplateFactory {
        fun create(
            template: TwoDTemplate,
            content: TwoDSlotNode,
            newSlot: () -> TwoDSlotNode,
        ): TwoDTemplateInsertion {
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
                    replacement = TwoDStructureNode(
                        TwoDStructureKind.PRODUCT,
                        listOf(lower, upper, content),
                        varName = "k",
                    )
                    nextFocus = lower
                }
                TwoDTemplate.LIMIT -> {
                    val target = newSlot()
                    replacement = TwoDStructureNode(
                        TwoDStructureKind.LIMIT,
                        listOf(target, content),
                        varName = "x",
                    )
                    nextFocus = target
                }
                TwoDTemplate.MATRIX_2X2 -> {
                    replacement = matrixTemplate(2, 2, content, newSlot)
                    nextFocus = content
                }
                TwoDTemplate.MATRIX_3X3 -> {
                    replacement = matrixTemplate(3, 3, content, newSlot)
                    nextFocus = content
                }
            }
            return TwoDTemplateInsertion(replacement, nextFocus)
        }

        private fun matrixTemplate(
            rows: Int,
            cols: Int,
            firstCell: TwoDSlotNode,
            newSlot: () -> TwoDSlotNode,
        ): TwoDStructureNode {
            val cells = ArrayList<TwoDNode>(rows * cols)
            cells += firstCell
            repeat(rows * cols - 1) { cells += newSlot() }
            return TwoDStructureNode(TwoDStructureKind.MATRIX, cells, rows = rows, cols = cols)
        }
}
