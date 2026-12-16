package calcwin.input

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Clean expression AST for the Windows port (Phase 1, linear input model).
 *
 * The Android app keeps a flat token stream with nested child token lists; this
 * port uses an equivalent recursive tree. Phase 2's interactive 2D canvas will
 * render this same tree; for Phase 1 the tree is serialized to canonical JSON,
 * printed to LaTeX for the live preview, and lowered to Symja input.
 */
@Serializable
sealed interface MathNode {
    @Serializable
    @SerialName("num")
    data class Number(val raw: String) : MathNode

    /** Symbol: variable name, or one of [NodeNames] constants / special symbols. */
    @Serializable
    @SerialName("sym")
    data class Symbol(val name: String) : MathNode

    /** Function call; [name] is the canonical parser name (e.g. "sin", "sqrt", "atan2"). */
    @Serializable
    @SerialName("call")
    data class Call(val name: String, val args: List<MathNode>) : MathNode

    @Serializable
    @SerialName("unary")
    data class Unary(val op: UnaryOp, val operand: MathNode) : MathNode

    @Serializable
    @SerialName("binary")
    data class Binary(val op: BinaryOp, val left: MathNode, val right: MathNode) : MathNode

    @Serializable
    @SerialName("postfix")
    data class Postfix(val op: PostfixOp, val operand: MathNode) : MathNode

    /**
     * Inline matrix / list literal introduced in Phase 3 (2D editor & inline syntax).
     *
     * `{1, 2}` is a 1×2 matrix, `{{1, 2}, {3, 4}}` is a 2×2 matrix. [rows] is
     * non-empty and rectangular for every tree produced by [Parser]; cells may be
     * arbitrary expressions (including nested matrix literals). Lowered to a nested
     * Symja list (`{{1, 2}, {3, 4}}`), printed to LaTeX as a `pmatrix`.
     */
    @Serializable
    @SerialName("matrix")
    data class Matrix(val rows: List<List<MathNode>>) : MathNode
}

@Serializable
enum class UnaryOp {
    NEG,
    /** Bitwise NOT (prefix `NOT`). */
    NOT,
}

@Serializable
enum class BinaryOp(val symbol: String) {
    ADD("+"),
    SUB("-"),
    MUL("*"),
    /** Implicit multiplication: 2x, 2(3), 2pi, (x+1)(x-1). */
    IMPLICIT_MUL(""),
    DIV("/"),
    POW("^"),
    /** Quotient/remainder operator: 7 div 2 or 7 ÷R 2. */
    DIVMOD("div"),
    /** Equation / equality: x^2 = 4. */
    EQUAL("="),
    /** Polar complex constructor: 2 ∠ 30 (r ∠ θ, θ in the active angle unit). */
    POLAR("∠"),
    AND("AND"),
    OR("OR"),
    XOR("XOR"),
    NAND("NAND"),
    NOR("NOR"),
}

@Serializable
enum class PostfixOp(val symbol: String) {
    FACTORIAL("!"),
    PERCENT("%"),
}

/** Canonical symbol names shared by the parser, lowerer and printers. */
object NodeNames {
    const val PI = "pi"
    const val E = "e"
    const val I = "i"
    const val INFINITY = "∞"
    const val ANS = "Ans"
    const val PRE_ANS = "PreAns"
}
