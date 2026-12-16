package calcwin.input

/** Thrown for malformed user input; [position] is a zero-based character offset (or -1). */
class ParseException(message: String, val position: Int = -1) : Exception(
    if (position >= 0) "$message (at position ${position + 1})" else message,
)

/**
 * Hand-written Pratt parser for the calculator expression syntax.
 *
 * Phase 1: integers/decimals/scientific/base literals, + - * / ^, ! %, parentheses,
 * functions, constants pi/e/i/∞, Ans/PreAns, variables a–z, implicit multiplication.
 *
 * Phase 2 additions:
 *  - equations: `x^2 = 4` (also `==`); equality binds weaker than + -
 *  - complex polar constructor: `2 ∠ 30` (r ∠ θ, θ in the active angle unit)
 *  - bitwise operators: `AND`, `OR`, `XOR`, `NAND`, `NOR` (infix) and `NOT` (prefix);
 *    function forms `AND(a, b)`, `OR(...)`, `XOR(...)`, `NAND(...)`, `NOR(...)` are accepted too
 *  - base literals: `0b1010`, `0o17`, `0xFF`
 *  - calculus/analysis functions: `solve(expr, var)`, `d/dx(expr, var)` (alias `diff`),
 *    `integrate(expr, var)` / `integrate(expr, var, a, b)`, `sum(expr, var, a, b)`,
 *    `product(expr, var, a, b)`, `limit(expr, var, target)`, `nthroot(n, x)`, `log(x, base)`
 *  - matrix/vector operations: det, inv, transpose, rank, rowreduce, eigenvalues,
 *    eigenvectors, dot, cross, norm, normalize, trace, dimensions
 *  - user-defined functions (unknown names followed by `(` are call nodes) and
 *    identifier-like symbols (`MatA`, `VecA`, `0x`-style base literals, names supplied
 *    through [parse]'s `variables`/`userFunctions` sets)
 *
 * Phase 3 additions:
 *  - inline matrix / list literals with curly braces: `{1, 2}` is a 1×2 matrix and
 *    `{{1, 2}, {3, 4}}` is a 2×2 matrix ([MathNode.Matrix]). Rows are brace-enclosed
 *    and nested rows are tolerated (`{{1, 2}}` is 1×2); empty, mixed row/cell and
 *    ragged literals throw [ParseException]. `[` and `]` remain unsupported.
 *
 * Precedence (low → high):
 *   `=` (5) ; bitwise AND/OR/XOR/NAND/NOR (7) ; + - (10) ; ∠ (15) ;
 *   * / implicit-mul div (20) ; unary minus / NOT (25) ; ^ (30, right assoc) ; ! % (40).
 * `∠` binds looser than multiplication/division so polar angles may be written
 * naturally: `2 ∠ pi/2` means `2 ∠ (pi/2)`, while `2*3 ∠ 30` is `(2*3) ∠ 30`.
 * Implicit multiplication binds like explicit multiplication (left assoc), so
 * 1/2x == (1/2)*x; 2x^2 == 2*(x^2); -2^2 == -(2^2); 2^3^2 == 2^(3^2).
 */
object Parser {
    /** Known function name → allowed argument-count range. Unknown names are user functions. */
    val functionArity: Map<String, IntRange> = buildMap {
        listOf(
            "sin", "cos", "tan", "cot", "sec", "csc",
            "asin", "acos", "atan", "acot", "asec", "acsc",
            "sinh", "cosh", "tanh", "asinh", "acosh", "atanh",
            "ln", "exp", "sqrt", "cbrt", "abs", "sign", "floor", "ceil", "round",
            "factorial", "arg", "conj", "re", "im",
            "det", "inv", "transpose", "rank", "rowreduce", "eigenvalues", "eigenvectors",
            "norm", "normalize", "trace", "dimensions",
        ).forEach { put(it, 1..1) }
        listOf(
            "atan2", "vectorangle", "ncr", "npr", "mod", "solve", "diff", "nthroot", "dot", "cross",
        ).forEach { put(it, 2..2) }
        put("limit", 3..3)
        listOf("sum", "product").forEach { put(it, 4..4) }
        put("log", 1..2)
        listOf("min", "max", "gcd", "lcm").forEach { put(it, 1..Int.MAX_VALUE) }
        listOf("and", "or", "xor", "nand", "nor").forEach { put(it, 2..Int.MAX_VALUE) }
    }

    val functionNames: Set<String> = functionArity.keys + "integrate"

    fun parse(
        input: String,
        userFunctions: Set<String> = emptySet(),
        variables: Set<String> = emptySet(),
    ): MathNode {
        val tokens = Lexer(input, userFunctions, variables).tokenize()
        if (tokens.size == 1 && tokens[0].kind == TokKind.END) {
            throw ParseException("Empty expression", 0)
        }
        return ParserState(tokens).parseAll()
    }

    // ---------------------------------------------------------------- tokens

    private enum class TokKind { NUMBER, FUNC, SYM, OP, LPAREN, RPAREN, LBRACE, RBRACE, COMMA, END }

    private data class Tok(val kind: TokKind, val text: String, val pos: Int)

    private data class Infix(val op: BinaryOp, val lbp: Int, val rbp: Int)

    private const val BP_EQUAL = 5
    private const val BP_BIT = 7
    private const val BP_ADD = 10
    private const val BP_POLAR = 15
    private const val BP_MUL = 20
    private const val BP_UNARY = 25
    private const val BP_POW = 30
    private const val BP_POSTFIX = 40

    private val FUNCTION_ALIASES: Map<String, String> = mapOf(
        "sin" to "sin", "cos" to "cos", "tan" to "tan", "cot" to "cot", "sec" to "sec", "csc" to "csc",
        "asin" to "asin", "arcsin" to "asin",
        "acos" to "acos", "arccos" to "acos",
        "atan" to "atan", "arctan" to "atan",
        "acot" to "acot", "arccot" to "acot",
        "asec" to "asec", "arcsec" to "asec",
        "acsc" to "acsc", "arccsc" to "acsc",
        "sinh" to "sinh", "cosh" to "cosh", "tanh" to "tanh",
        "asinh" to "asinh", "arcsinh" to "asinh",
        "acosh" to "acosh", "arccosh" to "acosh",
        "atanh" to "atanh", "arctanh" to "atanh",
        "ln" to "ln", "log" to "log", "exp" to "exp",
        "sqrt" to "sqrt", "cbrt" to "cbrt",
        "abs" to "abs", "sign" to "sign", "floor" to "floor", "ceil" to "ceil", "round" to "round",
        "min" to "min", "max" to "max", "gcd" to "gcd", "lcm" to "lcm", "mod" to "mod",
        "ncr" to "ncr", "npr" to "npr", "factorial" to "factorial",
        "arg" to "arg", "conj" to "conj", "conjugate" to "conj", "re" to "re", "im" to "im",
        "atan2" to "atan2", "vectorangle" to "vectorangle",
        // Phase 2
        "solve" to "solve", "diff" to "diff", "integrate" to "integrate",
        "sum" to "sum", "product" to "product", "limit" to "limit", "nthroot" to "nthroot",
        "det" to "det", "inv" to "inv", "transpose" to "transpose", "rank" to "rank",
        "rowreduce" to "rowreduce", "eigenvalues" to "eigenvalues", "eigenvectors" to "eigenvectors",
        "dot" to "dot", "cross" to "cross", "norm" to "norm", "normalize" to "normalize",
        "trace" to "trace", "dimensions" to "dimensions",
        "and" to "and", "or" to "or", "xor" to "xor", "nand" to "nand", "nor" to "nor",
    )

    private val CONSTANT_ALIASES: Map<String, String> = mapOf(
        "pi" to NodeNames.PI,
        "inf" to NodeNames.INFINITY,
        "infinity" to NodeNames.INFINITY,
        "ans" to NodeNames.ANS,
        "preans" to NodeNames.PRE_ANS,
    )

    /** Longest-first matching of known function / constant names. */
    private val NAME_CANDIDATES: List<Pair<String, String>> = buildList {
        FUNCTION_ALIASES.keys.forEach { add(it to "func") }
        CONSTANT_ALIASES.keys.forEach { add(it to "sym") }
    }.sortedByDescending { it.first.length }

    private val KEYWORDS: List<String> = listOf("div", "nand", "nor", "xor", "and", "or", "not")

    private class Lexer(
        private val s: String,
        private val userFunctions: Set<String>,
        private val variables: Set<String>,
    ) {
        private var pos = 0
        private val out = ArrayList<Tok>()

        fun tokenize(): List<Tok> {
            while (pos < s.length) {
                val ch = s[pos]
                when {
                    ch.isWhitespace() -> pos++
                    ch.isDigit() || (ch == '.' && pos + 1 < s.length && s[pos + 1].isDigit()) -> lexNumber()
                    ch == 'π' -> emit(TokKind.SYM, NodeNames.PI, 1)
                    ch == '∞' -> emit(TokKind.SYM, NodeNames.INFINITY, 1)
                    ch.isLetter() || ch == '_' -> lexWord()
                    else -> lexOperator()
                }
            }
            out += Tok(TokKind.END, "", s.length)
            return out
        }

        private fun emit(kind: TokKind, text: String, length: Int) {
            out += Tok(kind, text, pos)
            pos += length
        }

        private fun nextNonSpace(from: Int): Int {
            var j = from
            while (j < s.length && s[j].isWhitespace()) j++
            return j
        }

        private fun lexNumber() {
            val start = pos
            if (s[pos] == '0' && pos + 1 < s.length && (s[pos + 1] == 'b' || s[pos + 1] == 'B' ||
                    s[pos + 1] == 'o' || s[pos + 1] == 'O' || s[pos + 1] == 'x' || s[pos + 1] == 'X')
            ) {
                val kindChar = s[pos + 1].lowercaseChar()
                val allowed = when (kindChar) {
                    'b' -> "01"
                    'o' -> "01234567"
                    else -> "0123456789abcdefABCDEF"
                }
                var j = pos + 2
                while (j < s.length && s[j] in allowed) j++
                if (j == pos + 2) throw ParseException("Invalid base literal", start)
                out += Tok(TokKind.NUMBER, s.substring(start, j), start)
                pos = j
                return
            }
            while (pos < s.length && s[pos].isDigit()) pos++
            if (pos < s.length && s[pos] == '.') {
                pos++
                while (pos < s.length && s[pos].isDigit()) pos++
            }
            // Scientific notation: [eE][+-]?digits — only if digits actually follow.
            if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
                var j = pos + 1
                if (j < s.length && (s[j] == '+' || s[j] == '-')) j++
                if (j < s.length && s[j].isDigit()) {
                    while (j < s.length && s[j].isDigit()) j++
                    pos = j
                }
            }
            out += Tok(TokKind.NUMBER, s.substring(start, pos), start)
        }

        private fun lexWord() {
            val start = pos
            val lower = s.substring(start).lowercase()

            // d/dx is a function-name token; it cannot be expressed as a normal identifier.
            if (lower.startsWith("d/dx")) {
                val k = nextNonSpace(start + 4)
                if (k < s.length && s[k] == '(') {
                    out += Tok(TokKind.FUNC, "diff", start)
                    pos = start + 4
                    return
                }
            }

            // Operator keywords (boundary-checked).
            for (kw in KEYWORDS) {
                if (!lower.startsWith(kw)) continue
                val after = start + kw.length
                if (after < s.length && (s[after].isLetter() || s[after] == '_')) continue
                if (kw == "not") {
                    out += Tok(TokKind.OP, "not", start)
                    pos = after
                    return
                }
                if (kw != "div") {
                    val k = nextNonSpace(after)
                    if (k < s.length && s[k] == '(') {
                        out += Tok(TokKind.FUNC, kw, start)
                        pos = after
                        return
                    }
                    out += Tok(TokKind.OP, kw, start)
                    pos = after
                    return
                }
                out += Tok(TokKind.OP, "div", start)
                pos = after
                return
            }

            // Longest matching known function (only if followed by '(') or constant.
            for ((name, kind) in NAME_CANDIDATES) {
                if (lower.startsWith(name)) {
                    if (kind == "func") {
                        val k = nextNonSpace(start + name.length)
                        if (k < s.length && s[k] == '(') {
                            out += Tok(TokKind.FUNC, FUNCTION_ALIASES.getValue(name), start)
                            pos = start + name.length
                            return
                        }
                    } else {
                        out += Tok(TokKind.SYM, CONSTANT_ALIASES.getValue(name), start)
                        pos = start + name.length
                        return
                    }
                }
            }

            // Unknown identifiers: function calls, user symbols, or split single-letter variables.
            var j = start
            while (j < s.length && (s[j].isLetterOrDigit() || s[j] == '_')) j++
            val ident = s.substring(start, j)
            if (ident.length > 1) {
                val k = nextNonSpace(j)
                if (k < s.length && s[k] == '(') {
                    // Unknown function call (user function or Symja function).
                    out += Tok(TokKind.FUNC, ident, start)
                    pos = j
                    return
                }
                // Uppercase/underscore identifiers (MatA, const_mp, N_A) are single symbols.
                // All-lowercase words — including digit-suffixed ones like `xy2` — split into
                // single-letter variables + numbers, preserving Phase 1 implicit multiplication
                // (`xy2` = x*y*2). Lowercase constants with digits (a0, c_0) arrive via `variables`.
                val containsNonLower = ident.any { it.isUpperCase() || it == '_' }
                if (ident in variables || containsNonLower) {
                    out += Tok(TokKind.SYM, ident, start)
                    pos = j
                    return
                }
                // All-lowercase unknown multi-letter word (e.g. `xy`): fall through to single letters.
            } else if (ident.length == 1 && ident in userFunctions) {
                val k = nextNonSpace(j)
                if (k < s.length && s[k] == '(') {
                    out += Tok(TokKind.FUNC, ident, start)
                    pos = j
                    return
                }
            }

            // Single-letter constants / variables.
            val c = s[start]
            when (c) {
                'e' -> emit(TokKind.SYM, NodeNames.E, 1)
                'i' -> emit(TokKind.SYM, NodeNames.I, 1)
                else -> emit(TokKind.SYM, c.toString(), 1)
            }
        }

        private fun lexOperator() {
            val start = pos
            when (s[pos]) {
                '+' -> emit(TokKind.OP, "+", 1)
                '-', '−' -> emit(TokKind.OP, "-", 1)
                '*' -> {
                    if (pos + 1 < s.length && s[pos + 1] == '*') emit(TokKind.OP, "^", 2)
                    else emit(TokKind.OP, "*", 1)
                }
                '×', '·' -> emit(TokKind.OP, "*", 1)
                '/' -> emit(TokKind.OP, "/", 1)
                '÷' -> {
                    if (pos + 1 < s.length && s[pos + 1] == 'R') emit(TokKind.OP, "div", 2)
                    else emit(TokKind.OP, "/", 1)
                }
                '^' -> emit(TokKind.OP, "^", 1)
                '!' -> emit(TokKind.OP, "!", 1)
                '%' -> emit(TokKind.OP, "%", 1)
                '=' -> {
                    if (pos + 1 < s.length && s[pos + 1] == '=') emit(TokKind.OP, "=", 2)
                    else emit(TokKind.OP, "=", 1)
                }
                '∠' -> emit(TokKind.OP, "∠", 1)
                '(' -> emit(TokKind.LPAREN, "(", 1)
                ')' -> emit(TokKind.RPAREN, ")", 1)
                '{' -> emit(TokKind.LBRACE, "{", 1)
                '}' -> emit(TokKind.RBRACE, "}", 1)
                ',' -> emit(TokKind.COMMA, ",", 1)
                '[', ']' -> throw ParseException("Unsupported bracket '${s[pos]}'; use parentheses or curly braces for matrices", start)
                '|' -> throw ParseException("Absolute value bars are not supported; use abs(...)", start)
                ';' -> throw ParseException("Statements separated by ';' are not supported", start)
                else -> throw ParseException("Unexpected character '${s[pos]}'", start)
            }
        }
    }

    // ---------------------------------------------------------------- parser

    private class ParserState(private val tokens: List<Tok>) {
        private var pos = 0

        private fun peek(): Tok = tokens[pos]
        private fun next(): Tok = tokens[pos++]

        fun parseAll(): MathNode {
            val node = parseExpr(0)
            val t = peek()
            if (t.kind != TokKind.END) {
                throw ParseException("Unexpected '${t.text}'", t.pos)
            }
            return node
        }

        private fun startsPrimary(t: Tok): Boolean = when (t.kind) {
            TokKind.NUMBER, TokKind.SYM, TokKind.FUNC, TokKind.LPAREN, TokKind.LBRACE -> true
            else -> false
        }

        private fun infixFor(t: Tok): Infix? {
            if (t.kind != TokKind.OP) return null
            return when (t.text) {
                "+" -> Infix(BinaryOp.ADD, BP_ADD, BP_ADD + 1)
                "-" -> Infix(BinaryOp.SUB, BP_ADD, BP_ADD + 1)
                "*" -> Infix(BinaryOp.MUL, BP_MUL, BP_MUL + 1)
                "/" -> Infix(BinaryOp.DIV, BP_MUL, BP_MUL + 1)
                "div" -> Infix(BinaryOp.DIVMOD, BP_MUL, BP_MUL + 1)
                "∠" -> Infix(BinaryOp.POLAR, BP_POLAR, BP_POLAR + 1)
                "^" -> Infix(BinaryOp.POW, BP_POW, BP_POW - 1)
                "=" -> Infix(BinaryOp.EQUAL, BP_EQUAL, BP_EQUAL + 1)
                "and" -> Infix(BinaryOp.AND, BP_BIT, BP_BIT + 1)
                "or" -> Infix(BinaryOp.OR, BP_BIT, BP_BIT + 1)
                "xor" -> Infix(BinaryOp.XOR, BP_BIT, BP_BIT + 1)
                "nand" -> Infix(BinaryOp.NAND, BP_BIT, BP_BIT + 1)
                "nor" -> Infix(BinaryOp.NOR, BP_BIT, BP_BIT + 1)
                else -> null
            }
        }

        private fun parseExpr(minBp: Int): MathNode {
            var left = parsePrefix()
            while (true) {
                val t = peek()
                // Postfix operators: factorial / percent.
                if (t.kind == TokKind.OP && (t.text == "!" || t.text == "%")) {
                    if (BP_POSTFIX < minBp) break
                    next()
                    val op = if (t.text == "!") PostfixOp.FACTORIAL else PostfixOp.PERCENT
                    left = MathNode.Postfix(op, left)
                    continue
                }
                // Explicit infix operators.
                val infix = infixFor(t)
                if (infix != null) {
                    if (infix.lbp < minBp) break
                    next()
                    val right = parseExpr(infix.rbp)
                    left = MathNode.Binary(infix.op, left, right)
                    continue
                }
                // Implicit multiplication (2x, 2(3), 2pi, 2sin(30), (x+1)(x-1)).
                if (startsPrimary(t)) {
                    if (BP_MUL < minBp) break
                    val right = parseExpr(BP_MUL + 1)
                    left = MathNode.Binary(BinaryOp.IMPLICIT_MUL, left, right)
                    continue
                }
                break
            }
            return left
        }

        private fun parsePrefix(): MathNode {
            val t = peek()
            return when (t.kind) {
                TokKind.NUMBER -> {
                    next()
                    MathNode.Number(t.text)
                }
                TokKind.SYM -> {
                    next()
                    MathNode.Symbol(t.text)
                }
                TokKind.FUNC -> {
                    next()
                    parseCall(t)
                }
                TokKind.LPAREN -> {
                    next()
                    val inner = parseExpr(0)
                    val close = peek()
                    if (close.kind != TokKind.RPAREN) {
                        throw ParseException("Missing closing parenthesis for '('", t.pos)
                    }
                    next()
                    inner
                }
                TokKind.LBRACE -> {
                    next()
                    parseMatrixLiteral(t)
                }
                TokKind.OP -> when (t.text) {
                    "-" -> {
                        next()
                        MathNode.Unary(UnaryOp.NEG, parseExpr(BP_UNARY))
                    }
                    "+" -> {
                        next()
                        parseExpr(BP_UNARY)
                    }
                    "not" -> {
                        next()
                        MathNode.Unary(UnaryOp.NOT, parseExpr(BP_UNARY))
                    }
                    else -> throw ParseException("Unexpected operator '${t.text}'", t.pos)
                }
                TokKind.END -> throw ParseException("Incomplete expression", t.pos)
                else -> throw ParseException("Unexpected '${t.text}'", t.pos)
            }
        }

        /**
         * Parses a brace-enclosed matrix/list literal; the opening `{` was already consumed.
         *
         * Grammar: `{ item (, item)* }` where an item is any expression. Interpretation:
         *  - no item is a brace literal  → a single row: `{1, 2}` = 1×2 matrix;
         *  - every item is a brace literal → each item contributes its rows:
         *    `{{1, 2}, {3, 4}}` = 2×2, `{{1, 2}}` = 1×2, nested blocks are flattened
         *    (`{{{1, 2}, {3, 4}}}` = 2×2), which "tolerates nested rows";
         *  - a mix of rows and plain cells → error;
         *  - empty, ragged or unclosed literals → [ParseException].
         */
        private fun parseMatrixLiteral(open: Tok): MathNode.Matrix {
            if (peek().kind == TokKind.RBRACE) {
                throw ParseException("Empty matrix literal '{}' is not allowed", open.pos)
            }
            val items = ArrayList<MathNode>()
            while (true) {
                if (peek().kind == TokKind.RBRACE) {
                    throw ParseException("Expected expression before '}'", peek().pos)
                }
                if (peek().kind == TokKind.END) {
                    throw ParseException("Missing closing '}' for matrix literal", open.pos)
                }
                items += parseExpr(0)
                val sep = peek()
                when (sep.kind) {
                    TokKind.COMMA -> {
                        next()
                        if (peek().kind == TokKind.RBRACE) {
                            throw ParseException("Expected expression after ','", sep.pos)
                        }
                    }
                    TokKind.RBRACE -> {
                        next()
                        break
                    }
                    TokKind.END -> throw ParseException("Missing closing '}' for matrix literal", open.pos)
                    else -> throw ParseException("Expected ',' or '}' in matrix literal", sep.pos)
                }
            }
            return buildMatrix(items, open.pos)
        }

        private fun buildMatrix(items: List<MathNode>, pos: Int): MathNode.Matrix {
            val braceItems = items.count { it is MathNode.Matrix }
            val rows: List<List<MathNode>> = when {
                braceItems == 0 -> listOf(items)
                braceItems == items.size -> items.flatMap { (it as MathNode.Matrix).rows }
                else -> throw ParseException(
                    "Matrix literal cannot mix rows and plain cells; wrap every row in '{ }'",
                    pos,
                )
            }
            if (rows.isEmpty() || rows.any { it.isEmpty() }) {
                throw ParseException("Empty matrix literal is not allowed", pos)
            }
            val cols = rows[0].size
            val ragged = rows.indexOfFirst { it.size != cols }
            if (ragged >= 0) {
                throw ParseException(
                    "Ragged matrix literal: row 1 has $cols columns but row ${ragged + 1} has ${rows[ragged].size}",
                    pos,
                )
            }
            return MathNode.Matrix(rows)
        }

        private fun parseCall(func: Tok): MathNode {
            val open = peek()
            if (open.kind != TokKind.LPAREN) {
                throw ParseException("Function '${func.text}' must be followed by '('", func.pos)
            }
            next()
            val args = ArrayList<MathNode>()
            if (peek().kind == TokKind.RPAREN) {
                throw ParseException("Function '${func.text}' requires at least one argument", func.pos)
            }
            while (true) {
                args += parseExpr(0)
                val sep = peek()
                if (sep.kind == TokKind.COMMA) {
                    next()
                    if (peek().kind == TokKind.RPAREN) {
                        throw ParseException("Expected argument after ','", sep.pos)
                    }
                    continue
                }
                if (sep.kind == TokKind.RPAREN) {
                    next()
                    break
                }
                throw ParseException(
                    if (sep.kind == TokKind.END) "Missing closing ')' for '${func.text}'" else "Expected ',' or ')' in '${func.text}' call",
                    sep.pos,
                )
            }
            validateArity(func, args.size)
            return MathNode.Call(func.text, args)
        }

        private fun validateArity(func: Tok, count: Int) {
            val name = func.text
            if (name == "integrate") {
                if (count != 2 && count != 4) {
                    throw ParseException("Function 'integrate' expects 2 or 4 arguments, got $count", func.pos)
                }
                return
            }
            val allowed = Parser.functionArity[name] ?: return // unknown = user/Symja function
            if (count !in allowed) {
                throw ParseException(
                    "Function '$name' expects ${describeArity(allowed)}, got $count",
                    func.pos,
                )
            }
        }

        private fun describeArity(range: IntRange): String = when {
            range.first == range.last && range.first != Int.MAX_VALUE -> "${range.first} argument(s)"
            range.last == Int.MAX_VALUE -> "at least ${range.first} argument(s)"
            else -> "${range.first} to ${range.last} arguments"
        }
    }
}
