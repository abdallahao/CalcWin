package calcwin.input

/** Renders a MathNode tree as readable, parser-compatible text. */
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

    fun print(node: MathNode): String = render(node, 0)

    private fun wrap(text: String, nodePrec: Int, parentPrec: Int): String =
        if (nodePrec < parentPrec) "($text)" else text

    private fun render(node: MathNode, parentPrec: Int): String = when (node) {
        is MathNode.Number -> node.raw
        is MathNode.Symbol -> symbolText(node.name)
        is MathNode.Unary -> {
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
            val precedence = when (node.op) {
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
                left = render(node.left, P_POW + 1)
                right = render(node.right, P_POW)
            } else {
                left = render(node.left, precedence)
                right = render(node.right, precedence + 1)
            }
            val operator = if (node.op == BinaryOp.IMPLICIT_MUL) "*" else node.op.symbol
            val body = if (node.op == BinaryOp.POW) "$left^$right" else "$left $operator $right"
            wrap(body, precedence, parentPrec)
        }
        is MathNode.Call -> "${node.name}(${node.args.joinToString(", ") { render(it, 0) }})"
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
