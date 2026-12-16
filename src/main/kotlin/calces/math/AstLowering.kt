package calces.math

import calces.input.BinaryOp
import calces.input.MathNode
import calces.input.NodeNames
import calces.input.PostfixOp
import calces.input.UnaryOp
import java.math.BigDecimal
import java.math.BigInteger

/**
 * Lowers the clean [MathNode] tree to a Symja input expression string.
 *
 * Angle handling converts DEG/GRAD inputs through the matching Symja wrappers:
 * mode, trig, inverse-trig, Arg and VectorAngle calls are emitted with the
 * `…Degree` / `…Gradian` wrappers registered from symja_custom_definitions.txt,
 * and inverse functions return the result directly in the selected unit. The
 * polar constructor `r ∠ θ` is lowered to `r * (Cos[θ] + I*Sin[θ])` with the
 * same angle wrappers.
 *
 * Phase 2: equations (`Equal`), calculus/analysis functions (`Solve`, `D`,
 * `Integrate`, `Sum`, `Product`, `Limit`, `Surd`), matrix/vector operations,
 * bitwise operators (`BitAnd`/`BitOr`/`BitXor`/`BitNot`), base literals
 * (`0b`/`0o`/`0x`), variable substitution (matrices/vectors/table/constants)
 * and user-defined function calls (`Name[args]`).
 *
 * Phase 3: inline matrix literals ([MathNode.Matrix]) lower to nested Symja lists
 * `{{row}, {row}}` — `{1, 2}` → `{{1, 2}}`, `{{1, 2}, {3, 4}}` → `{{1, 2}, {3, 4}}` —
 * with every cell lowered normally (thus parenthesized where needed).
 *
 * The output is fully parenthesized (except function calls/numbers) so that
 * operator precedence in Symja can never change the meaning of the AST.
 */
object AstLowering {
    /** Canonical parser function name → Symja base function name. */
    private val FUNCTION_BASE: Map<String, String> = mapOf(
        "sin" to "Sin", "cos" to "Cos", "tan" to "Tan", "cot" to "Cot", "sec" to "Sec", "csc" to "Csc",
        "asin" to "ArcSin", "acos" to "ArcCos", "atan" to "ArcTan",
        "acot" to "ArcCot", "asec" to "ArcSec", "acsc" to "ArcCsc",
        "sinh" to "Sinh", "cosh" to "Cosh", "tanh" to "Tanh",
        "asinh" to "ArcSinh", "acosh" to "ArcCosh", "atanh" to "ArcTanh",
        "exp" to "Exp",
        "abs" to "Abs", "sign" to "Sign", "floor" to "Floor", "ceil" to "Ceiling", "round" to "Round",
        "min" to "Min", "max" to "Max", "gcd" to "GCD", "lcm" to "LCM",
    )

    private val MATRIX_OPS: Map<String, String> = mapOf(
        "det" to "Det",
        "inv" to "Inverse",
        "transpose" to "Transpose",
        "rank" to "MatrixRank",
        "rowreduce" to "RowReduce",
        "eigenvalues" to "Eigenvalues",
        "eigenvectors" to "Eigenvectors",
        "dot" to "Dot",
        "cross" to "Cross",
        "norm" to "Norm",
        "normalize" to "Normalize",
        "trace" to "Tr",
        "dimensions" to "Dimensions",
    )

    /**
     * @param ans / preAns canonical Symja input for the previous results; they
     *   replace the `Ans` / `PreAns` symbols (already evaluated, angle-independent).
     * @param variables canonical Symja input for named variables (MatA, VecA,
     *   table variable x, scientific constants, …); they replace symbols.
     */
    fun lower(
        node: MathNode,
        config: EvalConfig,
        ans: String? = null,
        preAns: String? = null,
        variables: Map<String, String> = emptyMap(),
    ): String = lowerNode(node, config, ans, preAns, variables)

    private fun lowerNode(
        node: MathNode,
        config: EvalConfig,
        ans: String?,
        preAns: String?,
        variables: Map<String, String>,
    ): String = when (node) {
        is MathNode.Number -> numberLiteral(node.raw, config.calcType)
        is MathNode.Symbol -> lowerSymbol(node.name, ans, preAns, variables)
        is MathNode.Unary -> when (node.op) {
            UnaryOp.NEG -> "(-${lowerNode(node.operand, config, ans, preAns, variables)})"
            UnaryOp.NOT -> "BitNot[${lowerNode(node.operand, config, ans, preAns, variables)}]"
        }
        is MathNode.Binary -> {
            val l = lowerNode(node.left, config, ans, preAns, variables)
            val r = lowerNode(node.right, config, ans, preAns, variables)
            when (node.op) {
                BinaryOp.ADD -> "($l + $r)"
                BinaryOp.SUB -> "($l - $r)"
                BinaryOp.MUL, BinaryOp.IMPLICIT_MUL -> "($l * $r)"
                BinaryOp.DIV -> "($l / $r)"
                BinaryOp.POW -> "($l ^ $r)"
                BinaryOp.DIVMOD -> "Quotient[$l, $r]"
                BinaryOp.EQUAL -> "Equal[$l, $r]"
                BinaryOp.POLAR -> "Expand[($l * (${AngleFunctionMap.symjaName("Cos", config.angleMode)}[$r] + " +
                    "(I * ${AngleFunctionMap.symjaName("Sin", config.angleMode)}[$r])))]"
                BinaryOp.AND -> "BitAnd[$l, $r]"
                BinaryOp.OR -> "BitOr[$l, $r]"
                BinaryOp.XOR -> "BitXor[$l, $r]"
                BinaryOp.NAND -> "BitNot[BitAnd[$l, $r]]"
                BinaryOp.NOR -> "BitNot[BitOr[$l, $r]]"
            }
        }
        is MathNode.Postfix -> {
            val inner = lowerNode(node.operand, config, ans, preAns, variables)
            when (node.op) {
                PostfixOp.FACTORIAL -> "Factorial[$inner]"
                PostfixOp.PERCENT -> "(($inner) / 100)"
            }
        }
        is MathNode.Call -> lowerCall(node, config, ans, preAns, variables)
        is MathNode.Matrix -> lowerMatrix(node, config, ans, preAns, variables)
    }

    /** Lowers an inline matrix literal to a nested Symja list: `{{cell, ...}, ...}`. */
    private fun lowerMatrix(
        node: MathNode.Matrix,
        config: EvalConfig,
        ans: String?,
        preAns: String?,
        variables: Map<String, String>,
    ): String {
        if (node.rows.isEmpty()) return "{}"
        return node.rows.joinToString(", ", prefix = "{", postfix = "}") { row ->
            row.joinToString(", ", prefix = "{", postfix = "}") { cell ->
                lowerNode(cell, config, ans, preAns, variables)
            }
        }
    }

    private fun lowerSymbol(name: String, ans: String?, preAns: String?, variables: Map<String, String>): String = when (name) {
        NodeNames.ANS -> ans?.let { "($it)" } ?: NodeNames.ANS
        NodeNames.PRE_ANS -> preAns?.let { "($it)" } ?: NodeNames.PRE_ANS
        NodeNames.PI -> "Pi"
        NodeNames.E -> "E"
        NodeNames.I -> "I"
        NodeNames.INFINITY -> "Infinity"
        else -> variables[name]?.let { "($it)" } ?: name
    }

    private fun lowerCall(
        node: MathNode.Call,
        config: EvalConfig,
        ans: String?,
        preAns: String?,
        variables: Map<String, String>,
    ): String {
        val args = node.args.map { lowerNode(it, config, ans, preAns, variables) }
        val mode = config.angleMode
        return when (node.name) {
            // ---- angle-sensitive / built-ins (Phase 1)
            "atan2" -> "${AngleFunctionMap.symjaName("ArcTan", mode)}[${args[1]}, ${args[0]}]"
            "vectorangle" -> "${AngleFunctionMap.symjaName("VectorAngle", mode)}[${args[0]}, ${args[1]}]"
            "arg" -> "${AngleFunctionMap.symjaName("Arg", mode)}[${args[0]}]"
            "log" -> if (args.size == 1) "Log10[${args[0]}]" else "Log[${args[1]}, ${args[0]}]"
            "ln" -> "Log[${args[0]}]"
            "sqrt" -> "Sqrt[${args[0]}]"
            "cbrt" -> "CubeRoot[${args[0]}]"
            "factorial" -> "Factorial[${args[0]}]"
            "ncr" -> "Binomial[${args[0]}, ${args[1]}]"
            "npr" -> "Permutation[${args[0]}, ${args[1]}]"
            "mod" -> "Mod[${args[0]}, ${args[1]}]"
            "conj" -> "Conjugate[${args[0]}]"
            "re" -> "Re[${args[0]}]"
            "im" -> "Im[${args[0]}]"
            // ---- Phase 2: calculus / analysis
            "solve" -> {
                val eq = if (node.args[0] is MathNode.Binary && (node.args[0] as MathNode.Binary).op == BinaryOp.EQUAL) {
                    args[0]
                } else {
                    "(${args[0]} == 0)"
                }
                "Solve[$eq, ${args[1]}]"
            }
            "diff" -> "D[${args[0]}, ${args[1]}]"
            "integrate" -> when (args.size) {
                2 -> "Integrate[${args[0]}, ${args[1]}]"
                4 -> "Integrate[${args[0]}, {${args[1]}, ${args[2]}, ${args[3]}}]"
                else -> throw IllegalArgumentException("integrate expects 2 or 4 arguments")
            }
            "sum" -> "Sum[${args[0]}, {${args[1]}, ${args[2]}, ${args[3]}}]"
            "product" -> "Product[${args[0]}, {${args[1]}, ${args[2]}, ${args[3]}}]"
            "limit" -> "Limit[${args[0]}, ${args[1]} -> ${args[2]}]"
            "nthroot" -> "Surd[${args[1]}, ${args[0]}]"
            // ---- Phase 2: matrix / vector operations
            "det", "inv", "transpose", "rank", "rowreduce", "eigenvalues", "eigenvectors",
            "norm", "normalize", "trace", "dimensions" -> {
                val fn = MATRIX_OPS.getValue(node.name)
                if (args.size == 1) "$fn[${args[0]}]" else "$fn[${args.joinToString(", ")}]"
            }
            "dot", "cross" -> "${MATRIX_OPS.getValue(node.name)}[${args[0]}, ${args[1]}]"
            // ---- Phase 2: bitwise function forms
            "and" -> "BitAnd[${args.joinToString(", ")}]"
            "or" -> "BitOr[${args.joinToString(", ")}]"
            "xor" -> "BitXor[${args.joinToString(", ")}]"
            "nand" -> "BitNot[BitAnd[${args.joinToString(", ")}]]"
            "nor" -> "BitNot[BitOr[${args.joinToString(", ")}]]"
            "not" -> "BitNot[${args[0]}]"
            else -> {
                val base = FUNCTION_BASE[node.name]
                if (base != null) {
                    val symjaName = AngleFunctionMap.symjaName(base, mode)
                    "$symjaName[${args.joinToString(", ")}]"
                } else {
                    // User-defined function (or unknown Symja function).
                    "${node.name}[${args.joinToString(", ")}]"
                }
            }
        }
    }

    /**
     * Normalizes a number literal from the parser to valid Symja input.
     *
     * Base literals (`0b`/`0o`/`0x`) become exact integers.
     * In SYMBOLIC mode decimal/scientific literals are converted to exact
     * rationals (0.5 → 1/2, 12.5 → 25/2, 2.5e-3 → 1/400), mirroring the app's
     * exact/fraction output: `arcsin(0.5)` in DEG is exactly 30, in RAD pi/6.
     * In DECIMAL mode the literal stays a real number and is evaluated through
     * `N[...]` by the engine.
     */
    private fun numberLiteral(raw: String, calcType: CalcType): String {
        baseLiteralToDecimal(raw)?.let { return it }
        if (calcType == CalcType.SYMBOLIC && (raw.contains('.') || raw.contains('e') || raw.contains('E'))) {
            exactDecimalToRational(raw)?.let { return it }
        }
        var s = raw
        if (s.startsWith(".")) s = "0$s"
        val eIdx = s.indexOfFirst { it == 'e' || it == 'E' }
        if (eIdx >= 0) {
            var mantissa = s.substring(0, eIdx)
            if (mantissa.endsWith(".")) mantissa += "0"
            val exponent = s.substring(eIdx + 1)
            return "($mantissa * 10^($exponent))"
        }
        if (s.endsWith(".")) s += "0"
        return s
    }

    /** Parses `0b1010`, `0o17`, `0xFF` into an exact decimal integer. */
    private fun baseLiteralToDecimal(raw: String): String? {
        if (raw.length < 3 || raw[0] != '0') return null
        val radix = when (raw[1]) {
            'b', 'B' -> 2
            'o', 'O' -> 8
            'x', 'X' -> 16
            else -> return null
        }
        val digits = raw.substring(2)
        val value = runCatching { BigInteger(digits, radix) }.getOrNull() ?: return null
        return "($value)"
    }

    /** Converts a terminating decimal literal to an exact Symja rational string. */
    private fun exactDecimalToRational(raw: String): String? {
        return try {
            val bd = BigDecimal(raw)
            if (bd.precision() > 120 || kotlin.math.abs(bd.scale()) > 120) return null
            val unscaled = bd.unscaledValue()
            val scale = bd.scale()
            if (scale <= 0) {
                val value = unscaled.multiply(BigInteger.TEN.pow(-scale))
                return "($value)"
            }
            val den = BigInteger.TEN.pow(scale)
            val g = unscaled.gcd(den)
            val n = unscaled.divide(g)
            val d = den.divide(g)
            if (d == BigInteger.ONE) "($n)" else "($n / $d)"
        } catch (e: Exception) {
            null
        }
    }
}
