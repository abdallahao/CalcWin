package calces.script

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight

/**
 * Semantic class of one highlighted source token.
 *
 * Each style maps to a palette colour via [ScriptPalette.colorFor]; `PLAIN` covers
 * whitespace, structural brackets, commas, semicolons and user identifiers.
 */
enum class ScriptTokenStyle { PLAIN, KEYWORD, BUILTIN, NUMBER, STRING, COMMENT, OPERATOR }

/**
 * One highlighted range of the script source.
 *
 * Ranges are half-open: `code.substring(start, end)` is the token text. Spans returned
 * by [ScriptSyntax.highlight] are sorted, non-overlapping and cover the entire input,
 * so applying every span reconstructs the original source exactly.
 */
data class HighlightSpan(
    val start: Int,
    val end: Int,
    val style: ScriptTokenStyle,
) {
    init {
        require(start >= 0 && end >= start) { "Invalid highlight span $start..$end" }
    }
}

/**
 * Built-in colour palettes for the Programming panel: a light theme, a dark theme that
 * matches CalcWin's dark chrome, and a Monokai-inspired dark theme. All colours are
 * defined here (no third-party theme files); the highlighter, gutter, toolbar, editor
 * and console all read from the active [ScriptPalette].
 *
 * Syntax colours are chosen for at least ~4.5:1 contrast against [editorBackground]
 * (WCAG AA for normal text); the test suite asserts the contrast and distinctness
 * invariants. [selection] is used for selected chips/accents, [consoleBackground] /
 * [consoleForeground] / [print] / [error] style the console.
 */
data class ScriptPalette(
    val name: String,
    val isDark: Boolean,
    /** Panel shell behind the toolbar, editor and console cards. */
    val background: Color,
    /** Code editor + gutter background. */
    val editorBackground: Color,
    /** Line-number text. */
    val gutter: Color,
    /** Default editor text (also identifiers, brackets, whitespace). */
    val foreground: Color,
    val keyword: Color,
    val builtin: Color,
    val number: Color,
    val string: Color,
    val comment: Color,
    val operator: Color,
    /** Selected-chip / active-tab fill. */
    val selection: Color,
    /** Primary accent (selected chips, focus border, "Out" markers). */
    val accent: Color,
    /** Text on top of [accent]/[success]/[error] fills. */
    val onAccent: Color,
    val consoleBackground: Color,
    val consoleForeground: Color,
    /** Muted labels, hints and INFO lines in the console. */
    val consoleMuted: Color,
    /** `Print[...]` output. */
    val print: Color,
    /** ERROR entries and failure status text. */
    val error: Color,
    val border: Color,
    /** Run button and success status text. */
    val success: Color,
) {
    /** Colour for a highlighted token style. */
    fun colorFor(style: ScriptTokenStyle): Color = when (style) {
        ScriptTokenStyle.PLAIN -> foreground
        ScriptTokenStyle.KEYWORD -> keyword
        ScriptTokenStyle.BUILTIN -> builtin
        ScriptTokenStyle.NUMBER -> number
        ScriptTokenStyle.STRING -> string
        ScriptTokenStyle.COMMENT -> comment
        ScriptTokenStyle.OPERATOR -> operator
    }

    companion object {
        /** Clean light theme (white editor, dark text, saturated syntax colours). */
        val Light: ScriptPalette = ScriptPalette(
            name = "Light",
            isDark = false,
            background = Color(0xFFEDF1F5),
            editorBackground = Color(0xFFFFFFFF),
            gutter = Color(0xFF7C8A97),
            foreground = Color(0xFF1B232A),
            keyword = Color(0xFFB3261E),
            builtin = Color(0xFF0B5FA5),
            number = Color(0xFF9A5B00),
            string = Color(0xFF1B7F3B),
            comment = Color(0xFF657480),
            operator = Color(0xFF6D28D9),
            selection = Color(0xFFCDE4FA),
            accent = Color(0xFF0B6BCB),
            onAccent = Color(0xFFFFFFFF),
            consoleBackground = Color(0xFFF7F9FB),
            consoleForeground = Color(0xFF1B232A),
            consoleMuted = Color(0xFF657480),
            print = Color(0xFF1B6B45),
            error = Color(0xFFB3261E),
            border = Color(0xFFC9D3DC),
            success = Color(0xFF166B42),
        )

        /** Dark theme built on the same blue-grey family as CalcWin's dark chrome. */
        val Dark: ScriptPalette = ScriptPalette(
            name = "Dark",
            isDark = true,
            background = Color(0xFF11181E),
            editorBackground = Color(0xFF0C1216),
            gutter = Color(0xFF5E7180),
            foreground = Color(0xFFE6EDF3),
            keyword = Color(0xFFFF7B72),
            builtin = Color(0xFF79C0FF),
            number = Color(0xFFFFA657),
            string = Color(0xFF7EE787),
            comment = Color(0xFF8B9BA8),
            operator = Color(0xFFD2A8FF),
            selection = Color(0xFF24465F),
            accent = Color(0xFF8FD3FF),
            onAccent = Color(0xFF00344B),
            consoleBackground = Color(0xFF0A1014),
            consoleForeground = Color(0xFFE6EDF3),
            consoleMuted = Color(0xFF8B9BA8),
            print = Color(0xFF9FE8B0),
            error = Color(0xFFFF8A80),
            border = Color(0xFF27363F),
            success = Color(0xFF56D364),
        )

        /**
         * Monokai-inspired dark theme: warm charcoal, pink keywords, cyan builtins,
         * purple numbers, yellow strings and green operators. The classic Monokai pink
         * is brightened slightly so keywords stay readable on the dark background.
         */
        val Monokai: ScriptPalette = ScriptPalette(
            name = "Monokai",
            isDark = true,
            background = Color(0xFF221F22),
            editorBackground = Color(0xFF2D2A2E),
            gutter = Color(0xFF8F8C7A),
            foreground = Color(0xFFFCFCFA),
            keyword = Color(0xFFFF6188),
            builtin = Color(0xFF78DCE8),
            number = Color(0xFFAB9DF2),
            string = Color(0xFFFFD866),
            comment = Color(0xFF9C9986),
            operator = Color(0xFFA9DC76),
            selection = Color(0xFF4A454B),
            accent = Color(0xFFFC9867),
            onAccent = Color(0xFF221F22),
            consoleBackground = Color(0xFF1C1A1D),
            consoleForeground = Color(0xFFFCFCFA),
            consoleMuted = Color(0xFFA6A39A),
            print = Color(0xFFB8E986),
            error = Color(0xFFFF6188),
            border = Color(0xFF403C41),
            success = Color(0xFFA9DC76),
        )

        /** Palettes in the order shown by the theme chips. */
        val ALL: List<ScriptPalette> = listOf(Light, Dark, Monokai)

        /** Palette with the given display name (case-insensitive), or null. */
        fun byName(name: String): ScriptPalette? = ALL.firstOrNull { it.name.equals(name, ignoreCase = true) }

        /** Default palette for the application theme (dark chrome -> Dark, else Light). */
        fun forTheme(darkTheme: Boolean): ScriptPalette = if (darkTheme) Dark else Light
    }
}

/**
 * Pure syntax highlighter for the Mathematica/Symja script language.
 *
 * The tokenizer is a single left-to-right scan over the source; it never rewrites
 * characters, so [highlight] spans cover the input exactly. Recognised tokens:
 *
 *  - `(* ... *)` comments, including nested comments (unterminated -> to end of text);
 *  - `"..."` strings with backslash escapes (`\"`, `\\`, …; unterminated -> to end);
 *  - numbers: integers, decimals (`1.5`, `.5`, `1.`), scientific notation
 *    (`1e-5`, `2.5E+3`) and base literals (`16^^FF`, `2^^101`);
 *  - identifiers `[A-Za-z_$][A-Za-z0-9_$]*` (Unicode letters allowed) classified as
 *    [ScriptTokenStyle.KEYWORD], [ScriptTokenStyle.BUILTIN] (Symja built-ins,
 *    constants, the app's custom functions and any [userFunctions] supplied by the
 *    caller) or [ScriptTokenStyle.PLAIN];
 *  - Mathematica operators (`:=`, `:>`, `->`, `==`, `!=`, `<=`, `>=`, `&&`, `||`,
 *    `[[`, `]]`, `/.`, `//.`, `@@`, `/@`, `^=`, `=`, `+`, `-`, `*`, `/`, `^`, `!`, `&`,
 *    `_`, `#`, `%`, `'`, `~`, `@`, `.`, …);
 *  - whitespace, brackets and separators (`( ) [ ] { } , ;`) as PLAIN.
 */
object ScriptSyntax {

    /**
     * Control-flow, scoping, pattern/rule, assignment and I/O names. Keywords take
     * precedence over [BUILTINS] (e.g. `Print`, `Table`, `Map`, `Range` are keywords
     * even though Symja evaluates them as built-in functions).
     */
    val KEYWORDS: Set<String> = setOf(
        "Abort", "AbortProtect", "AbsoluteTiming", "AddTo", "Alternatives", "And", "AppendTo", "Apply",
        "Assert", "Assuming", "Begin", "BeginPackage", "Blank", "BlankNullSequence", "BlankSequence",
        "Block", "Break", "Catch", "Check", "Clear", "ClearAll", "ClearAttributes", "Composition",
        "CompoundExpression", "Condition", "Continue", "Decrement", "Default", "DivideBy", "Do",
        "Else", "ElseIf", "End", "EndPackage", "Evaluate", "Except", "Export", "False", "FixedPoint",
        "FixedPointList", "Fold", "FoldList", "For", "Function", "Get", "Hold", "HoldAll", "HoldFirst",
        "HoldForm", "HoldRest", "Identity", "If", "Import", "Increment", "Map", "MapIndexed", "MapThread",
        "Message", "MessageName", "Module", "Needs", "Nest", "NestList", "Not", "Null", "Optional", "Or",
        "Pattern", "PatternTest", "Pause", "PrependTo", "Print", "Put", "Quiet", "Range", "Replace",
        "ReplaceAll", "ReplaceRepeated", "Return", "Scan", "Set", "SetAttributes", "SetDelayed", "Slot",
        "SlotSequence", "SubtractFrom", "Switch", "Table", "TagSet", "TagSetDelayed", "Then", "Thread",
        "Through", "Throw", "TimesBy", "Timing", "True", "Unset", "Until", "UpSet", "UpSetDelayed",
        "Verbatim", "Which", "While", "With",
    )

    /**
     * Symja/Mathematica built-in functions and constants, plus the calculator's custom
     * definitions (`SinDegree`, `CalcLinearRegression`, …). User-defined functions are supplied at
     * highlight time via the `userFunctions` parameter.
     */
    val BUILTINS: Set<String> = setOf(
        // constants and type/pattern names
        "Pi", "E", "I", "Infinity", "ComplexInfinity", "Indeterminate", "DirectedInfinity", "Degree",
        "GoldenRatio", "EulerGamma", "Catalan", "All", "Automatic", "None", "Integer", "Real", "Rational",
        "Complex", "String", "Symbol", "List", "Rule", "RuleDelayed", "Expression", "Number", "Numeric",
        "Boolean", "TrueQ", "NumberQ", "IntegerQ", "NumericQ", "AtomQ", "EvenQ", "OddQ", "PrimeQ",
        "MatrixQ", "VectorQ", "StringQ", "Element", "Boole",
        // elementary functions and trigonometry
        "Sin", "Cos", "Tan", "Cot", "Sec", "Csc", "ArcSin", "ArcCos", "ArcTan", "ArcCot", "ArcSec", "ArcCsc",
        "Sinh", "Cosh", "Tanh", "Coth", "Sech", "Csch", "ArcSinh", "ArcCosh", "ArcTanh", "ArcCoth",
        "Log", "Log2", "Log10", "Exp", "Sqrt", "Abs", "Sign", "Floor", "Ceiling", "Round", "Mod", "Quotient",
        "Remainder", "Power", "Factorial", "Factorial2", "Binomial", "Gamma", "Beta", "Zeta", "Erf", "Erfc",
        "Max", "Min", "GCD", "LCM", "Fibonacci", "LucasL", "Prime", "NextPrime", "FactorInteger", "Divisors",
        "EulerPhi", "BernoulliB", "Re", "Im", "Arg", "Conjugate", "ComplexExpand", "Rationalize", "N",
        "Chop", "Root", "ToRadicals", "ToRules",
        // algebra and calculus
        "Integrate", "D", "Derivative", "Solve", "NSolve", "DSolve", "RSolve", "Reduce", "Eliminate",
        "Simplify", "FullSimplify", "Factor", "FactorTerms", "Expand", "ExpandAll", "Together", "Apart",
        "Cancel", "Collect", "Coefficient", "Coefficients", "PolynomialQuotient", "PolynomialRemainder",
        "Roots", "NIntegrate", "FindRoot", "Minimize", "Maximize", "Limit", "Series", "Sum", "Product",
        "Refine", "TrigExpand", "TrigFactor", "TrigReduce", "TrigSimplify", "Numerator", "Denominator",
        "ExpandNumerator", "ExpandDenominator", "PowerExpand", "FunctionExpand", "FullForm", "InputForm",
        "TeXForm", "CForm", "FortranForm", "Head",
        // lists, parts and aggregates
        "Length", "First", "Last", "Rest", "Most", "Append", "Prepend", "Join", "Total", "Sort", "SortBy",
        "Reverse", "Flatten", "Partition", "Riffle", "Accumulate", "Differences", "Union", "Intersection",
        "Complement", "Catenate", "ConstantArray", "Array", "Tuples", "Subsets", "Permutations", "RotateLeft",
        "RotateRight", "Take", "Drop", "TakeWhile", "DropWhile", "Split", "Select", "SelectFirst", "Pick",
        "Cases", "DeleteCases", "MemberQ", "FreeQ", "Position", "Count", "Insert", "Delete", "ReplacePart",
        "Extract", "MapAt", "Tally", "Gather", "GatherBy", "GroupBy", "MaximalBy", "MinimalBy", "Ordering",
        "Transpose", "Dimensions", "MatrixForm", "Dot", "Cross", "Norm", "Tr", "IdentityMatrix",
        "DiagonalMatrix", "Det", "Inverse", "Eigenvalues", "Eigenvectors", "RowReduce", "NullSpace",
        "LinearSolve", "PseudoInverse", "MatrixPower", "MatrixRank", "Adjugate", "Cofactor",
        // statistics, regression and random numbers
        "Mean", "Median", "StandardDeviation", "Variance", "Quantile", "Quartiles", "Correlation",
        "Covariance", "Skewness", "Kurtosis", "LinearModelFit", "Fit", "RandomReal", "RandomInteger",
        "RandomChoice", "RandomSample", "SeedRandom", "Histogram", "BoxWhiskerChart", "PopulationStdDev",
        "NormalizeVariate", "EstimateX", "EstimateY", "EstimateX2",
        // plotting
        "Plot", "Plot3D", "ListPlot", "ListLinePlot", "ParametricPlot", "PolarPlot", "ContourPlot",
        "DensityPlot", "RegionPlot", "Graphics", "Graphics3D", "Show", "RevolutionPlot3D",
        // strings and conversion
        "StringLength", "StringJoin", "StringSplit", "StringReplace", "StringTake", "StringDrop",
        "StringReverse", "ToString", "ToExpression", "IntegerString", "Characters", "StringMatchQ",
        // CalcWin custom definitions (symja_custom_definitions.txt / symja_stats_definitions.txt)
        "SinDegree", "CosDegree", "TanDegree", "CotDegree", "SecDegree", "CscDegree", "SinGradian",
        "CosGradian", "TanGradian", "CotGradian", "SecGradian", "CscGradian", "ArcSinDegree",
        "ArcCosDegree", "ArcTanDegree", "ArcCotDegree", "ArcSecDegree", "ArcCscDegree", "ArcSinGradian",
        "ArcCosGradian", "ArcTanGradian", "ArcCotGradian", "ArcSecGradian", "ArcCscGradian", "ArgDegree",
        "ArgGradian", "DIntegrate", "DLimit", "DLimitNegative", "DLimitPositive", "DNIntegrate", "DProduct",
        "DSum", "UndefinedIntegrate", "NumericDerivative", "CalcMatrixPower", "MatrixTimes", "Multiply",
        "CalcStatDataEmptyError",
        "Nullity", "Permutation", "CDFNormalDistP", "CDFNormalDistQ", "CDFNormalDistR", "CalcLinearRegression",
        "CalcQuadraticRegression", "CalcExponentialRegression", "CalcEulerExponentialRegression", "CalcInverseRegression", "CalcLogarithmicRegression", "CalcPowerRegression",
        "CalcCorrelationCoefficient", "CalcCoefficientOfDetermination", "VectorAngleDegree",
        "VectorAngleGradian", "ExpandList", "ISurd", "AbsVector", "CheckDimAtLeast", "GetRegDataError",
        "IsRegDataValid",
    )

    /**
     * Operators, longest match first. `[[` / `]]` (Part) and pattern blanks are
     * operators; single brackets/parens, commas and semicolons are PLAIN.
     */
    private val OPERATORS: List<String> = listOf(
        // 3 characters
        "=!=", "===", "^:=", "@@@", "//.", "...", "//@", "___",
        // 2 characters
        ":=", ":>", "->", "==", "!=", "<=", ">=", "&&", "||", "[[", "]]", "/.", "//", "/@", "@@",
        "^=", "=.", "+=", "-=", "*=", "/=", "++", "--", "..", ";;", "<>", "::", "@*", "/*", "/;",
        "/:", "!!", "##", "%%", "__",
        // 1 character
        "+", "-", "*", "/", "^", "!", "&", "<", ">", "=", "|", ":", "@", "~", "#", "%", "'", ".",
        "_", "?",
    )

    /**
     * Highlights [code], returning sorted, non-overlapping spans that cover the entire
     * input (every character belongs to exactly one span). The concatenation of all
     * span substrings equals [code].
     *
     * @param userFunctions names of the user's own functions; they are highlighted as
     *   BUILTIN so calls stand out from ordinary identifiers. Purely optional.
     */
    fun highlight(code: String, userFunctions: Set<String> = emptySet()): List<HighlightSpan> {
        if (code.isEmpty()) return emptyList()
        val spans = ArrayList<HighlightSpan>()
        val n = code.length
        var i = 0
        while (i < n) {
            val ch = code[i]

            // Nested (* ... *) comment.
            if (ch == '(' && i + 1 < n && code[i + 1] == '*') {
                val end = scanComment(code, i)
                spans += HighlightSpan(i, end, ScriptTokenStyle.COMMENT)
                i = end
                continue
            }

            // "..." string with backslash escapes.
            if (ch == '"') {
                val end = scanString(code, i)
                spans += HighlightSpan(i, end, ScriptTokenStyle.STRING)
                i = end
                continue
            }

            // Number: digit, or a leading '.' followed by a digit at a token boundary.
            if (ch.isDigit() || (ch == '.' && i + 1 < n && code[i + 1].isDigit() && isNumberDotBoundary(code, i))) {
                val end = scanNumber(code, i)
                spans += HighlightSpan(i, end, ScriptTokenStyle.NUMBER)
                i = end
                continue
            }

            // Identifier -> keyword / builtin / plain.
            if (isIdentStart(ch)) {
                var j = i + 1
                while (j < n && isIdentPart(code[j])) j++
                val word = code.substring(i, j)
                val style = when {
                    word in KEYWORDS -> ScriptTokenStyle.KEYWORD
                    word in BUILTINS || word in userFunctions -> ScriptTokenStyle.BUILTIN
                    else -> ScriptTokenStyle.PLAIN
                }
                spans += HighlightSpan(i, j, style)
                i = j
                continue
            }

            // Whitespace run.
            if (ch.isWhitespace()) {
                var j = i + 1
                while (j < n && code[j].isWhitespace()) j++
                spans += HighlightSpan(i, j, ScriptTokenStyle.PLAIN)
                i = j
                continue
            }

            // Longest matching operator.
            val op = matchOperator(code, i)
            if (op != null) {
                spans += HighlightSpan(i, i + op.length, ScriptTokenStyle.OPERATOR)
                i += op.length
                continue
            }

            // Anything else (brackets, parens, braces, comma, semicolon, …) is PLAIN.
            var j = i + 1
            while (j < n && isPlainRunChar(code[j])) j++
            spans += HighlightSpan(i, j, ScriptTokenStyle.PLAIN)
            i = j
        }
        return spans
    }

    /**
     * Builds an [AnnotatedString] of [code] with the active [palette]'s syntax colours,
     * ready for a `VisualTransformation` (which must keep offsets identical — this
     * function only adds spans and never changes the text).
     */
    fun annotate(
        code: String,
        palette: ScriptPalette,
        userFunctions: Set<String> = emptySet(),
    ): AnnotatedString = buildAnnotatedString {
        append(code)
        for (span in highlight(code, userFunctions)) {
            if (span.style == ScriptTokenStyle.PLAIN) continue
            val style = when (span.style) {
                ScriptTokenStyle.KEYWORD -> SpanStyle(
                    color = palette.keyword,
                    fontWeight = FontWeight.SemiBold,
                )
                ScriptTokenStyle.BUILTIN -> SpanStyle(
                    color = palette.builtin,
                    fontWeight = FontWeight.Medium,
                )
                ScriptTokenStyle.COMMENT -> SpanStyle(
                    color = palette.comment,
                    fontStyle = FontStyle.Italic,
                )
                else -> SpanStyle(color = palette.colorFor(span.style))
            }
            addStyle(style, span.start, span.end)
        }
    }

    // ------------------------------------------------------------ scanners

    private fun scanComment(code: String, start: Int): Int {
        val n = code.length
        var depth = 1
        var i = start + 2
        while (i < n) {
            if (code[i] == '(' && i + 1 < n && code[i + 1] == '*') {
                depth++
                i += 2
            } else if (code[i] == '*' && i + 1 < n && code[i + 1] == ')') {
                depth--
                i += 2
                if (depth == 0) return i
            } else {
                i++
            }
        }
        return n
    }

    private fun scanString(code: String, start: Int): Int {
        val n = code.length
        var i = start + 1
        while (i < n) {
            val ch = code[i]
            if (ch == '\\') {
                // Escape the next character (including a quote or a newline).
                i += 2
                continue
            }
            if (ch == '"') return i + 1
            i++
        }
        return n
    }

    private fun scanNumber(code: String, start: Int): Int {
        val n = code.length
        var i = start
        if (code[i] == '.') {
            // Leading-dot real: .5
            i++
            while (i < n && code[i].isDigit()) i++
        } else {
            while (i < n && code[i].isDigit()) i++
            // Base literal: 16^^FF
            if (i + 1 < n && code[i] == '^' && code[i + 1] == '^') {
                var j = i + 2
                while (j < n && code[j].isLetterOrDigit()) j++
                if (j > i + 2) return j
            }
            // Decimal point (but not the start of '..' / '...').
            if (i < n && code[i] == '.' && !(i + 1 < n && code[i + 1] == '.')) {
                i++
                while (i < n && code[i].isDigit()) i++
            }
        }
        // Exponent: 1e-5, 2.5E+3
        if (i < n && (code[i] == 'e' || code[i] == 'E')) {
            var j = i + 1
            if (j < n && (code[j] == '+' || code[j] == '-')) j++
            if (j < n && code[j].isDigit()) {
                j++
                while (j < n && code[j].isDigit()) j++
                i = j
            }
        }
        return i
    }

    private fun matchOperator(code: String, index: Int): String? {
        for (op in OPERATORS) {
            if (code.startsWith(op, index)) return op
        }
        return null
    }

    private fun isNumberDotBoundary(code: String, index: Int): Boolean {
        if (index == 0) return true
        val prev = code[index - 1]
        return !prev.isLetterOrDigit() && prev != ')' && prev != ']' && prev != '}' && prev != '_' && prev != '$'
    }

    /** Characters that may be grouped into one PLAIN run (structural punctuation). */
    private fun isPlainRunChar(ch: Char): Boolean =
        ch == '(' || ch == ')' || ch == '[' || ch == ']' || ch == '{' || ch == '}' || ch == ',' || ch == ';'

    private fun isIdentStart(ch: Char): Boolean = ch.isLetter() || ch == '$'

    private fun isIdentPart(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '$'
}
