package calcwin.input

/** Converts editable 2D trees to and from calculator ASTs and linear expressions. */
internal object TwoDTreeCodec {
    fun toText(node: TwoDNode): String = when (node) {
        is TwoDSlotNode -> node.text
        is TwoDStructureNode -> when (node.kind) {
            TwoDStructureKind.FRACTION -> "(${toText(node.children[0])})/(${toText(node.children[1])})"
            TwoDStructureKind.SQRT -> "sqrt(${toText(node.children[0])})"
            TwoDStructureKind.NTH_ROOT ->
                "nthroot(${toText(node.children[0])}, ${toText(node.children[1])})"
            TwoDStructureKind.POWER -> "(${toText(node.children[0])})^(${toText(node.children[1])})"
            TwoDStructureKind.ABS -> "abs(${toText(node.children[0])})"
            TwoDStructureKind.INTEGRAL -> "integrate(${toText(node.children[0])}, ${node.varName})"
            TwoDStructureKind.DEFINITE_INTEGRAL ->
                "integrate(${toText(node.children[2])}, ${node.varName}, " +
                    "${toText(node.children[0])}, ${toText(node.children[1])})"
            TwoDStructureKind.SUM ->
                "sum(${toText(node.children[2])}, ${node.varName}, " +
                    "${toText(node.children[0])}, ${toText(node.children[1])})"
            TwoDStructureKind.PRODUCT ->
                "product(${toText(node.children[2])}, ${node.varName}, " +
                    "${toText(node.children[0])}, ${toText(node.children[1])})"
            TwoDStructureKind.LIMIT ->
                "limit(${toText(node.children[1])}, ${node.varName}, ${toText(node.children[0])})"
            TwoDStructureKind.MATRIX -> {
                val rows = node.children.chunked(node.cols)
                rows.joinToString(", ", prefix = "{", postfix = "}") { row ->
                    row.joinToString(", ", prefix = "{", postfix = "}") { toText(it) }
                }
            }
        }
    }

    fun toAst(node: TwoDNode): MathNode? {
        if (validationError(node) != null) return null
        return astOrNull(node)
    }

    fun validationError(node: TwoDNode): String? {
        val slots = slotsInOrder(node)
        if (slots.any { it.text.isBlank() }) return "Fill in all placeholders"
        for (slot in slots) {
            try {
                Parser.parse(slot.text)
            } catch (e: Exception) {
                return "Invalid expression in slot: '${slot.text}' (${e.message ?: "parse error"})"
            }
        }
        return null
    }

    fun fromText(raw: String, newSlot: (String) -> TwoDSlotNode): TwoDNode {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return newSlot("")
        val ast = try {
            Parser.parse(trimmed)
        } catch (_: Exception) {
            return newSlot(trimmed)
        }
        return buildNode(ast, newSlot)
    }

    private fun astOrNull(node: TwoDNode): MathNode? = when (node) {
        is TwoDSlotNode -> parseSlot(node.text)
        is TwoDStructureNode -> when (node.kind) {
            TwoDStructureKind.FRACTION -> {
                val numerator = astOrNull(node.children[0]) ?: return null
                val denominator = astOrNull(node.children[1]) ?: return null
                MathNode.Binary(BinaryOp.DIV, numerator, denominator)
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
                val expression = astOrNull(node.children[1]) ?: return null
                MathNode.Call("limit", listOf(expression, MathNode.Symbol(node.varName), target))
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
        } catch (_: Exception) {
            null
        }
    }

    private fun buildNode(ast: MathNode, newSlot: (String) -> TwoDSlotNode): TwoDNode = when (ast) {
        is MathNode.Binary -> when (ast.op) {
            BinaryOp.DIV -> TwoDStructureNode(
                TwoDStructureKind.FRACTION,
                listOf(buildNode(ast.left, newSlot), buildNode(ast.right, newSlot)),
            )
            BinaryOp.POW -> TwoDStructureNode(
                TwoDStructureKind.POWER,
                listOf(buildNode(ast.left, newSlot), buildNode(ast.right, newSlot)),
            )
            else -> newSlot(TreeText.print(ast))
        }
        is MathNode.Call -> buildCall(ast, newSlot) ?: newSlot(TreeText.print(ast))
        is MathNode.Matrix -> buildMatrixNode(ast, newSlot) ?: newSlot(TreeText.print(ast))
        else -> newSlot(TreeText.print(ast))
    }

    private fun buildCall(call: MathNode.Call, newSlot: (String) -> TwoDSlotNode): TwoDNode? = when (call.name) {
        "sqrt" -> if (call.args.size == 1) {
            TwoDStructureNode(TwoDStructureKind.SQRT, listOf(buildNode(call.args[0], newSlot)))
        } else {
            null
        }
        "nthroot" -> if (call.args.size == 2) {
            TwoDStructureNode(
                TwoDStructureKind.NTH_ROOT,
                listOf(buildNode(call.args[0], newSlot), buildNode(call.args[1], newSlot)),
            )
        } else {
            null
        }
        "abs" -> if (call.args.size == 1) {
            TwoDStructureNode(TwoDStructureKind.ABS, listOf(buildNode(call.args[0], newSlot)))
        } else {
            null
        }
        "integrate" -> {
            val variable = call.args.getOrNull(1) as? MathNode.Symbol
            when {
                call.args.size == 2 && variable != null ->
                    TwoDStructureNode(
                        TwoDStructureKind.INTEGRAL,
                        listOf(buildNode(call.args[0], newSlot)),
                        varName = variable.name,
                    )
                call.args.size == 4 && variable != null ->
                    TwoDStructureNode(
                        TwoDStructureKind.DEFINITE_INTEGRAL,
                        listOf(
                            buildNode(call.args[2], newSlot),
                            buildNode(call.args[3], newSlot),
                            buildNode(call.args[0], newSlot),
                        ),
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
                    listOf(
                        buildNode(call.args[2], newSlot),
                        buildNode(call.args[3], newSlot),
                        buildNode(call.args[0], newSlot),
                    ),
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
                    listOf(buildNode(call.args[2], newSlot), buildNode(call.args[0], newSlot)),
                    varName = variable.name,
                )
            } else {
                null
            }
        }
        else -> null
    }

    private fun buildMatrixNode(
        matrix: MathNode.Matrix,
        newSlot: (String) -> TwoDSlotNode,
    ): TwoDNode? {
        val rows = matrix.rows
        if (rows.isEmpty()) return null
        val cols = rows[0].size
        if (cols == 0 || rows.any { it.size != cols }) return null
        val cells = rows.flatten().map { buildNode(it, newSlot) }
        return TwoDStructureNode(TwoDStructureKind.MATRIX, cells, rows = rows.size, cols = cols)
    }
}
