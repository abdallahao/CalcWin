package calcwin.tests

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import calcwin.script.HighlightSpan
import calcwin.script.ScriptPalette
import calcwin.script.ScriptSamples
import calcwin.script.ScriptSyntax
import calcwin.script.ScriptTokenStyle
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Tests for the pure script highlighter ([ScriptSyntax]) and the built-in palettes
 * ([ScriptPalette]): token classification, span invariants (sorted, non-overlapping,
 * exact coverage/reconstruction), annotation and palette completeness/contrast.
 */
class ScriptHighlighterTest {

    private fun styled(text: String, style: ScriptTokenStyle, userFunctions: Set<String> = emptySet()): List<String> =
        ScriptSyntax.highlight(text, userFunctions)
            .filter { it.style == style }
            .map { text.substring(it.start, it.end) }

    private fun styleOfToken(text: String, token: String, occurrence: Int = 1): ScriptTokenStyle {
        var from = 0
        repeat(occurrence - 1) { from = text.indexOf(token, from) + token.length }
        val index = text.indexOf(token, from)
        require(index >= 0) { "'$token' not found in <$text>" }
        return ScriptSyntax.highlight(text).first { index >= it.start && index < it.end }.style
    }

    private fun assertCoverage(code: String, spans: List<HighlightSpan>) {
        if (code.isEmpty()) {
            assertTrue(spans.isEmpty(), "empty input must produce no spans")
            return
        }
        assertTrue(spans.isNotEmpty(), "non-empty input must produce spans")
        assertEquals(0, spans.first().start, "first span must start at 0 for <$code>")
        assertEquals(code.length, spans.last().end, "last span must end at length for <$code>")
        var cursor = 0
        for (span in spans) {
            assertEquals(cursor, span.start, "gap or overlap at ${span.start} in <$code>")
            assertTrue(span.end > span.start, "empty span ${span.start}..${span.end} in <$code>")
            assertTrue(span.end <= code.length, "span past end in <$code>")
            cursor = span.end
        }
        assertEquals(code.length, cursor, "spans do not cover the whole input <$code>")
        // Sorted and non-overlapping.
        assertTrue(spans.zipWithNext().all { (a, b) -> a.end <= b.start }, "spans not sorted in <$code>")
        // Applying the spans reconstructs the original source exactly.
        assertEquals(code, spans.joinToString("") { code.substring(it.start, it.end) })
    }

    // ------------------------------------------------------------ tokens

    @Test
    fun `highlights control-flow and structural keywords`() {
        val text = "If[x > 0, Print[\"yes\"], Else]; For[i = 1, i <= 3, i++, Null]; While[True, Break]"
        assertEquals(listOf("If", "Print", "Else", "For", "Null", "While", "True", "Break"), styled(text, ScriptTokenStyle.KEYWORD))
        // Keywords are not also reported as builtins or plain text.
        assertTrue(styled(text, ScriptTokenStyle.BUILTIN).isEmpty(), "no builtins in this snippet")
        assertTrue(styled(text, ScriptTokenStyle.PLAIN).none { it in ScriptSyntax.KEYWORDS }, "keywords must not also be plain")
    }

    @Test
    fun `every required keyword is classified as a keyword`() {
        val required = listOf(
            "If", "Then", "Else", "For", "While", "Do", "Module", "Block", "With", "Function",
            "Return", "Break", "Continue", "Switch", "Which", "Table", "Map", "Print", "Clear",
            "SetDelayed", "Set", "True", "False", "Null", "And", "Or", "Not", "Import", "Export",
            "Pause", "Range",
        )
        for (word in required) {
            val spans = ScriptSyntax.highlight(word)
            assertEquals(1, spans.size, "single-token highlight for $word")
            assertEquals(ScriptTokenStyle.KEYWORD, spans[0].style, "$word should be a keyword")
            assertTrue(word in ScriptSyntax.KEYWORDS, "$word missing from KEYWORDS")
            assertFalse(word in ScriptSyntax.BUILTINS, "$word should not also be in BUILTINS")
        }
    }

    @Test
    fun `highlights built-in functions, constants and app custom functions`() {
        val text = "Sin[x] + Integrate[x^2, x] + Solve[x == 1, x] + Mean[{1, 2}] + SinDegree[30] + Pi + RandomInteger[10]"
        assertEquals(
            listOf("Sin", "Integrate", "Solve", "Mean", "SinDegree", "Pi", "RandomInteger"),
            styled(text, ScriptTokenStyle.BUILTIN),
        )
        // Ordinary identifiers stay plain: x, and the user's function names.
        assertTrue("x" in styled(text, ScriptTokenStyle.PLAIN))
        assertTrue("f" in styled("f[3]", ScriptTokenStyle.PLAIN))
    }

    @Test
    fun `every required builtin is classified as a builtin`() {
        val required = listOf(
            "Sin", "Cos", "Tan", "Cot", "Sec", "Csc", "ArcSin", "ArcCos", "ArcTan", "Log", "Exp",
            "Sqrt", "Abs", "Integrate", "D", "Solve", "NSolve", "Sum", "Product", "Limit", "Factor",
            "Expand", "Simplify", "FullSimplify", "N", "Plot", "Length", "Mean", "Median",
            "StandardDeviation", "Min", "Max", "GCD", "LCM", "RandomReal", "RandomInteger", "Flatten",
            "First", "Last", "Append", "Prepend", "Join", "Total", "Sort", "Reverse", "MatrixForm",
            "Det", "Inverse", "Transpose", "Eigenvalues",
        )
        for (word in required) {
            val spans = ScriptSyntax.highlight(word)
            assertEquals(1, spans.size, "single-token highlight for $word")
            assertEquals(ScriptTokenStyle.BUILTIN, spans[0].style, "$word should be a builtin")
            assertTrue(word in ScriptSyntax.BUILTINS, "$word missing from BUILTINS")
            assertFalse(word in ScriptSyntax.KEYWORDS, "$word should not also be in KEYWORDS")
        }
    }

    @Test
    fun `keyword and builtin sets are disjoint and non-trivial`() {
        assertTrue(ScriptSyntax.KEYWORDS.intersect(ScriptSyntax.BUILTINS).isEmpty(), "keywords and builtins overlap")
        assertTrue(ScriptSyntax.KEYWORDS.size >= 80, "keyword set unexpectedly small: ${ScriptSyntax.KEYWORDS.size}")
        assertTrue(ScriptSyntax.BUILTINS.size >= 250, "builtin set unexpectedly small: ${ScriptSyntax.BUILTINS.size}")
        assertTrue(ScriptSyntax.KEYWORDS.all { it.isNotBlank() })
        assertTrue(ScriptSyntax.BUILTINS.all { it.isNotBlank() })
    }

    @Test
    fun `identifiers are matched whole so prefixes of keywords are plain`() {
        val text = "Ifx Sinus Pie ForEach NSolve Pin"
        assertEquals(emptyList<String>(), styled(text, ScriptTokenStyle.KEYWORD))
        assertEquals(listOf("NSolve"), styled(text, ScriptTokenStyle.BUILTIN))
        assertEquals(listOf("Ifx", "Sinus", "Pie", "ForEach", "Pin"), styled(text, ScriptTokenStyle.PLAIN).filter { it.isNotBlank() })
    }

    @Test
    fun `highlights integers decimals scientific notation and base literals`() {
        val text = "0 42 3.14 1e-5 2.5E+3 .5 1. 16^^FF 2^^101 x2"
        assertEquals(
            listOf("0", "42", "3.14", "1e-5", "2.5E+3", ".5", "1.", "16^^FF", "2^^101"),
            styled(text, ScriptTokenStyle.NUMBER),
        )
        assertTrue("x2" in styled(text, ScriptTokenStyle.PLAIN), "x2 must not be split into an identifier and a number")
    }

    @Test
    fun `highlights strings with escapes and ignores markers inside them`() {
        val text = """Print["hello; (* not a comment *)"] + "say \"hi\"" + "a\\" + "unterminated"""
        val strings = styled(text, ScriptTokenStyle.STRING)
        assertEquals(4, strings.size, "strings: $strings")
        assertEquals("\"hello; (* not a comment *)\"", strings[0])
        assertEquals("\"say \\\"hi\\\"\"", strings[1])
        assertEquals("\"a\\\\\"", strings[2])
        assertEquals("\"unterminated", strings[3])
        assertTrue(styled(text, ScriptTokenStyle.COMMENT).isEmpty(), "comment markers inside strings must not start comments")
        assertEquals(listOf("Print"), styled(text, ScriptTokenStyle.KEYWORD))
        assertEquals(listOf("+", "+", "+"), styled(text, ScriptTokenStyle.OPERATOR))
    }

    @Test
    fun `highlights comments including nested ones`() {
        val text = "(* outer (* inner *) still *) 1 + 2 (* tail"
        val comments = styled(text, ScriptTokenStyle.COMMENT)
        assertEquals(listOf("(* outer (* inner *) still *)", "(* tail"), comments)
        assertEquals(listOf("1", "2"), styled(text, ScriptTokenStyle.NUMBER))
        assertEquals(listOf("+"), styled(text, ScriptTokenStyle.OPERATOR))
    }

    @Test
    fun `comment markers inside strings or nested comments do not confuse the scanner`() {
        val text = "\"(*\" + 1 (* close \" maybe *) + 2"
        assertEquals(listOf("\"(*\""), styled(text, ScriptTokenStyle.STRING))
        assertEquals(listOf("(* close \" maybe *)"), styled(text, ScriptTokenStyle.COMMENT))
        assertEquals(listOf("1", "2"), styled(text, ScriptTokenStyle.NUMBER))
        assertEquals(listOf("+", "+"), styled(text, ScriptTokenStyle.OPERATOR))
    }

    @Test
    fun `highlights multi-character operators with longest match`() {
        val text = "f[x_] := x^2 + 1; a[[1]] -> b /. c //. d @@ e /@ f @@@ g && h || i == j =!= k"
        assertEquals(
            listOf("_", ":=", "^", "+", "[[", "]]", "->", "/.", "//.", "@@", "/@", "@@@", "&&", "||", "==", "=!="),
            styled(text, ScriptTokenStyle.OPERATOR),
        )
    }

    @Test
    fun `highlights comparison assignment and update operators`() {
        val text = "a <= b >= c != d :> e ++ -- += -= *= /= ^= =."
        assertEquals(
            listOf("<=", ">=", "!=", ":>", "++", "--", "+=", "-=", "*=", "/=", "^=", "=."),
            styled(text, ScriptTokenStyle.OPERATOR),
        )
    }

    @Test
    fun `highlights pattern blanks slots and symbolic operators`() {
        val text = "f[x_Integer, y__] := #1 & + x' + 5! + ~ + a.b + x_?y + p | q + r : s + %"
        assertEquals(
            listOf("_", "__", ":=", "#", "&", "+", "'", "+", "!", "+", "~", "+", ".", "+", "_", "?", "+", "|", "+", ":", "+", "%"),
            styled(text, ScriptTokenStyle.OPERATOR),
        )
        assertEquals(listOf("Integer"), styled(text, ScriptTokenStyle.BUILTIN))
    }

    @Test
    fun `brackets commas and semicolons are plain while double brackets are operators`() {
        val text = "myVar = {1, 2}; f[x] + a[[1]]"
        assertEquals(listOf("=", "+", "[[", "]]"), styled(text, ScriptTokenStyle.OPERATOR))
        val plainText = styled(text, ScriptTokenStyle.PLAIN).joinToString("")
        assertTrue(plainText.contains("myVar"), plainText)
        for (ch in listOf("(", ")", "{", "}", "[", "]", ",", ";")) {
            if (ch in text) assertTrue(plainText.contains(ch), "expected '$ch' to be plain in <$text>, plain=<$plainText>")
        }
        assertEquals(listOf("1", "2", "1"), styled(text, ScriptTokenStyle.NUMBER))
    }

    @Test
    fun `user functions are highlighted as builtins when supplied`() {
        val text = "Hypot[3, 4] + custom[1] + SinDegree[30]"
        assertEquals(
            listOf("Hypot", "custom", "SinDegree"),
            styled(text, ScriptTokenStyle.BUILTIN, setOf("Hypot", "custom")),
        )
        // Without the user-function set, only the built-in app function is highlighted.
        assertEquals(listOf("SinDegree"), styled(text, ScriptTokenStyle.BUILTIN))
        val plain = styled(text, ScriptTokenStyle.PLAIN)
        assertTrue("Hypot" in plain)
        assertTrue("custom" in plain)
    }

    // ------------------------------------------------------------ span invariants

    @Test
    fun `spans are sorted non-overlapping and reconstruct the source exactly`() {
        val corpus = listOf(
            "",
            "1+2",
            ScriptSamples.DEFAULT_SCRIPT,
            "(* c *) f[x_] := \"a;b\\\"c\" (* x *) + 1e-5 + 16^^FF + x_?NumberQ[[1]]",
            "a\r\nb\t\tc",
            "α + β*Sin[π] // N",
            "()[]{};, + - * / ^ ! & = := -> :> == != <= >= && || [[ ]] /. //. @@ /@ @@@ # % ' ~ @ . ? | : _ __ ___",
            "(* unterminated",
            "\"unterminated",
            "1e",
            "1..2",
            "((((",
            "x_",
            "16^^",
            ".",
            "...",
            "If[x > 0,\n  Print[\"yes\"],\n  Print[\"no\"]\n];",
        )
        for (code in corpus) {
            assertCoverage(code, ScriptSyntax.highlight(code))
        }
        // Every span in the sample is non-empty and within bounds.
        val sampleSpans = ScriptSyntax.highlight(ScriptSamples.DEFAULT_SCRIPT)
        assertTrue(sampleSpans.all { it.end > it.start && it.start >= 0 && it.end <= ScriptSamples.DEFAULT_SCRIPT.length })
    }

    @Test
    fun `incomplete input never throws and still covers the text`() {
        val inputs = listOf(
            "(*", "(* (*", "\"", "\"\\", "16^^", "1e+", ".", "..", "x_", "[", "]", "1 +* 2", "\n\n", "\t",
        )
        for (code in inputs) assertCoverage(code, ScriptSyntax.highlight(code))
    }

    @Test
    fun `highlight of the default sample separates code from comments and strings`() {
        val code = ScriptSamples.DEFAULT_SCRIPT
        val spans = ScriptSyntax.highlight(code)
        val comments = spans.filter { it.style == ScriptTokenStyle.COMMENT }.map { code.substring(it.start, it.end) }
        assertEquals(1, comments.size, "comments: $comments")
        assertTrue(comments[0].startsWith("(* CalcWin script sample"), comments[0])
        assertTrue(comments[0].endsWith("*)"), comments[0])

        val keywords = spans.filter { it.style == ScriptTokenStyle.KEYWORD }.map { code.substring(it.start, it.end) }
        assertEquals(listOf("Print", "For", "Print", "Print"), keywords)
        val builtins = spans.filter { it.style == ScriptTokenStyle.BUILTIN }.map { code.substring(it.start, it.end) }
        assertEquals(listOf("Solve", "Integrate", "N", "Pi"), builtins)
        val strings = spans.filter { it.style == ScriptTokenStyle.STRING }.map { code.substring(it.start, it.end) }
        assertEquals(
            listOf("\"f(3) = \"", "\"i = \"", "\"  running sum = \"", "\"sum 1..5 = \""),
            strings,
        )
    }

    // ------------------------------------------------------------ annotation

    @Test
    fun `annotate preserves text and applies palette colours without changing offsets`() {
        val palette = ScriptPalette.Dark
        val code = "If[1 + 2 == 3, \"yes\", x]"
        val annotated = ScriptSyntax.annotate(code, palette)
        assertEquals(code, annotated.text, "annotate must not alter the source text")

        val styledSpans = ScriptSyntax.highlight(code).filter { it.style != ScriptTokenStyle.PLAIN }
        assertEquals(styledSpans.size, annotated.spanStyles.size, "one SpanStyle per non-plain token")
        assertEquals(styledSpans.map { it.start to it.end }, annotated.spanStyles.map { it.start to it.end })

        fun colorAt(token: String): Color? {
            val index = code.indexOf(token)
            return annotated.spanStyles.firstOrNull { index >= it.start && index < it.end }?.item?.color
        }
        assertEquals(palette.keyword, colorAt("If"))
        assertEquals(palette.number, colorAt("1"))
        assertEquals(palette.operator, colorAt("=="))
        assertEquals(palette.string, colorAt("\"yes\""))
        assertNull(colorAt("x"), "plain identifiers and whitespace are not annotated")
        assertNull(colorAt(" "), "whitespace is not annotated")
        assertTrue(annotated.spanStyles.first { it.start == code.indexOf("If") }.item.fontWeight != null)
    }

    @Test
    fun `annotate supports user functions and light palette`() {
        val annotated = ScriptSyntax.annotate("Hypot[3, 4] + x", ScriptPalette.Light, setOf("Hypot"))
        val hypotIndex = "Hypot".length - 1
        val style = annotated.spanStyles.first { hypotIndex >= it.start && hypotIndex < it.end }
        assertEquals(ScriptPalette.Light.builtin, style.item.color)
    }

    // ------------------------------------------------------------ palettes

    private fun luminance(color: Color): Double {
        fun channel(v: Float): Double {
            val d = v.toDouble()
            return if (d <= 0.03928) d / 12.92 else Math.pow((d + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        val hi = maxOf(la, lb)
        val lo = minOf(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun allColours(p: ScriptPalette): List<Pair<String, Color>> = listOf(
        "background" to p.background,
        "editorBackground" to p.editorBackground,
        "gutter" to p.gutter,
        "foreground" to p.foreground,
        "keyword" to p.keyword,
        "builtin" to p.builtin,
        "number" to p.number,
        "string" to p.string,
        "comment" to p.comment,
        "operator" to p.operator,
        "selection" to p.selection,
        "accent" to p.accent,
        "onAccent" to p.onAccent,
        "consoleBackground" to p.consoleBackground,
        "consoleForeground" to p.consoleForeground,
        "consoleMuted" to p.consoleMuted,
        "print" to p.print,
        "error" to p.error,
        "border" to p.border,
        "success" to p.success,
    )

    @Test
    fun `built-in palettes are named and selectable`() {
        assertEquals(listOf("Light", "Dark", "Monokai"), ScriptPalette.ALL.map { it.name })
        assertEquals(3, ScriptPalette.ALL.map { it.name }.distinct().size)
        assertTrue(ScriptPalette.ALL.all { it.name.isNotBlank() })
        assertEquals(ScriptPalette.Light, ScriptPalette.byName("Light"))
        assertEquals(ScriptPalette.Dark, ScriptPalette.byName("dark"))
        assertEquals(ScriptPalette.Monokai, ScriptPalette.byName("MONOKAI"))
        assertNull(ScriptPalette.byName("nope"))
        assertEquals(ScriptPalette.Dark, ScriptPalette.forTheme(darkTheme = true))
        assertEquals(ScriptPalette.Light, ScriptPalette.forTheme(darkTheme = false))
        assertFalse(ScriptPalette.Light.isDark)
        assertTrue(ScriptPalette.Dark.isDark)
        assertTrue(ScriptPalette.Monokai.isDark)
        assertEquals(listOf("Light", "Dark", "Monokai"), ScriptPalette.ALL.map { it.name })
    }

    @Test
    fun `every palette colour is set and opaque`() {
        for (palette in ScriptPalette.ALL) {
            for ((name, colour) in allColours(palette)) {
                assertEquals(1f, colour.alpha, "${palette.name}.$name must be fully opaque")
                assertTrue(colour != Color.Unspecified, "${palette.name}.$name must be specified")
                assertTrue(colour != Color.Transparent, "${palette.name}.$name must not be transparent")
            }
        }
    }

    @Test
    fun `palette style mapping returns the declared colours`() {
        for (palette in ScriptPalette.ALL) {
            assertEquals(palette.foreground, palette.colorFor(ScriptTokenStyle.PLAIN))
            assertEquals(palette.keyword, palette.colorFor(ScriptTokenStyle.KEYWORD))
            assertEquals(palette.builtin, palette.colorFor(ScriptTokenStyle.BUILTIN))
            assertEquals(palette.number, palette.colorFor(ScriptTokenStyle.NUMBER))
            assertEquals(palette.string, palette.colorFor(ScriptTokenStyle.STRING))
            assertEquals(palette.comment, palette.colorFor(ScriptTokenStyle.COMMENT))
            assertEquals(palette.operator, palette.colorFor(ScriptTokenStyle.OPERATOR))
        }
    }

    @Test
    fun `syntax colours and surfaces are distinct within each palette`() {
        for (palette in ScriptPalette.ALL) {
            val syntax = listOf(
                "foreground" to palette.foreground,
                "keyword" to palette.keyword,
                "builtin" to palette.builtin,
                "number" to palette.number,
                "string" to palette.string,
                "comment" to palette.comment,
                "operator" to palette.operator,
            )
            for (i in syntax.indices) {
                for (j in i + 1 until syntax.size) {
                    assertTrue(
                        syntax[i].second.toArgb() != syntax[j].second.toArgb(),
                        "${palette.name}: ${syntax[i].first} and ${syntax[j].first} must be distinct",
                    )
                }
                assertTrue(
                    syntax[i].second.toArgb() != palette.editorBackground.toArgb(),
                    "${palette.name}: ${syntax[i].first} must differ from editorBackground",
                )
            }
            val surfaces = listOf(
                "background" to palette.background,
                "editorBackground" to palette.editorBackground,
                "consoleBackground" to palette.consoleBackground,
            )
            assertEquals(3, surfaces.map { it.second.toArgb() }.distinct().size, "${palette.name}: surfaces must differ")
            assertTrue(palette.selection.toArgb() != palette.editorBackground.toArgb(), "${palette.name}: selection vs editorBackground")
            assertTrue(palette.selection.toArgb() != palette.background.toArgb(), "${palette.name}: selection vs background")
            assertTrue(palette.border.toArgb() != palette.editorBackground.toArgb(), "${palette.name}: border vs editorBackground")
            assertTrue(palette.gutter.toArgb() != palette.editorBackground.toArgb(), "${palette.name}: gutter vs editorBackground")
            assertTrue(palette.consoleForeground.toArgb() != palette.consoleBackground.toArgb(), "${palette.name}: console text vs background")
            assertEquals(
                3,
                listOf(palette.accent, palette.success, palette.error).map { it.toArgb() }.distinct().size,
                "${palette.name}: accent/success/error must be distinct",
            )
        }
    }

    @Test
    fun `palette colours meet contrast targets`() {
        for (palette in ScriptPalette.ALL) {
            fun check(label: String, fg: Color, bg: Color, minimum: Double) {
                val ratio = contrast(fg, bg)
                assertTrue(ratio >= minimum, "${palette.name}: $label contrast %.2f < %.2f".format(ratio, minimum))
            }
            // Editor readability: body text and all syntax colours.
            check("foreground/editorBackground", palette.foreground, palette.editorBackground, 7.0)
            check("foreground/background", palette.foreground, palette.background, 7.0)
            for ((name, colour) in listOf(
                "keyword" to palette.keyword,
                "builtin" to palette.builtin,
                "number" to palette.number,
                "string" to palette.string,
                "comment" to palette.comment,
                "operator" to palette.operator,
            )) {
                check("$name/editorBackground", colour, palette.editorBackground, 4.5)
            }
            check("gutter/editorBackground", palette.gutter, palette.editorBackground, 3.0)

            // Console readability.
            check("consoleForeground/consoleBackground", palette.consoleForeground, palette.consoleBackground, 7.0)
            check("consoleMuted/consoleBackground", palette.consoleMuted, palette.consoleBackground, 4.5)
            check("print/consoleBackground", palette.print, palette.consoleBackground, 4.5)
            check("error/consoleBackground", palette.error, palette.consoleBackground, 4.5)

            // Controls: accent chips, Run button, status text.
            check("accent/background", palette.accent, palette.background, 3.0)
            check("onAccent/accent", palette.onAccent, palette.accent, 4.5)
            check("onAccent/success", palette.onAccent, palette.success, 4.5)
            check("success/background", palette.success, palette.background, 3.0)
        }
    }
}
