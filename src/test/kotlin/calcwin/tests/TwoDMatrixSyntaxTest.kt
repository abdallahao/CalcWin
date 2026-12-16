package calcwin.tests

import calcwin.input.AstJson
import calcwin.input.BinaryOp
import calcwin.input.MathNode
import calcwin.input.ParseException
import calcwin.input.Parser
import calcwin.input.PostfixOp
import calcwin.input.UnaryOp
import calcwin.math.AstLowering
import calcwin.math.CalcType
import calcwin.math.EvalConfig
import calcwin.math.LatexPrinter
import calcwin.platform.LatexRender
import calcwin.platform.LatexRenderer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Phase 3 inline matrix / list literals:
 *  - parser: `{1, 2}` → 1×2 matrix, `{{1, 2}, {3, 4}}` → 2×2, nested-row tolerance,
 *    ragged/empty/mixed/unclosed errors, `[ ]` still rejected;
 *  - AST JSON round-trip (`type = "matrix"`);
 *  - lowering to nested Symja lists and engine evaluation (`det`, `transpose`,
 *    addition, multiplication, `rowreduce`, `dimensions`, …);
 *  - LaTeX printing to `pmatrix` + JLaTeXMath acceptance;
 *  - pre-existing parser behaviour (`[1]` invalid, `2=3` valid) unchanged.
 */
class TwoDMatrixSyntaxTest {
    private fun num(raw: String) = MathNode.Number(raw)
    private fun sym(name: String) = MathNode.Symbol(name)
    private fun matrix(vararg rows: List<MathNode>) = MathNode.Matrix(rows.toList())
    private fun lower(input: String, config: EvalConfig = EvalConfig()): String =
        AstLowering.lower(Parser.parse(input), config)

    // ------------------------------------------------------------ parser

    @Test
    fun `single brace group is a one row matrix`() {
        assertEquals(matrix(listOf(num("1"), num("2"))), Parser.parse("{1, 2}"))
        assertEquals(matrix(listOf(num("7"))), Parser.parse("{7}"))
        assertEquals(
            matrix(listOf(sym("x"), sym("y"), num("3.5"))),
            Parser.parse("{x, y, 3.5}"),
        )
        // Whitespace and newlines are ignored.
        assertEquals(
            matrix(listOf(num("1"), num("2"))),
            Parser.parse("{\n  1 ,\n  2\n}"),
        )
    }

    @Test
    fun `nested brace rows produce 2D and 3D matrices`() {
        assertEquals(
            matrix(listOf(num("1"), num("2")), listOf(num("3"), num("4"))),
            Parser.parse("{{1, 2}, {3, 4}}"),
        )
        assertEquals(
            matrix(
                listOf(num("1"), num("2"), num("3")),
                listOf(num("4"), num("5"), num("6")),
            ),
            Parser.parse("{{1, 2, 3}, {4, 5, 6}}"),
        )
        assertEquals(
            matrix(listOf(num("1")), listOf(num("2")), listOf(num("3"))),
            Parser.parse("{{1}, {2}, {3}}"),
        )
        // 3×3
        assertEquals(
            matrix(
                listOf(num("1"), num("2"), num("3")),
                listOf(num("4"), num("5"), num("6")),
                listOf(num("7"), num("8"), num("9")),
            ),
            Parser.parse("{{1,2,3},{4,5,6},{7,8,9}}"),
        )
    }

    @Test
    fun `nested rows are tolerated`() {
        // Extra row nesting around a single row: {{1, 2}} is still a 1×2 matrix.
        assertEquals(matrix(listOf(num("1"), num("2"))), Parser.parse("{{1, 2}}"))
        // Extra block nesting is flattened to its rows.
        assertEquals(
            matrix(listOf(num("1"), num("2")), listOf(num("3"), num("4"))),
            Parser.parse("{{{1, 2}, {3, 4}}}"),
        )
        // Row blocks may be mixed with plain rows of the same width.
        assertEquals(
            matrix(
                listOf(num("1"), num("2")),
                listOf(num("3"), num("4")),
                listOf(num("5"), num("6")),
            ),
            Parser.parse("{{{1, 2}, {3, 4}}, {5, 6}}"),
        )
        assertEquals(matrix(listOf(num("1"))), Parser.parse("{{1}}"))
    }

    @Test
    fun `matrix cells are full expressions`() {
        assertEquals(
            matrix(
                listOf(MathNode.Binary(BinaryOp.ADD, num("1"), num("2")), MathNode.Binary(BinaryOp.MUL, num("2"), num("3"))),
                listOf(MathNode.Call("sqrt", listOf(num("4"))), MathNode.Binary(BinaryOp.DIV, num("1"), num("2"))),
            ),
            Parser.parse("{{1 + 2, 2*3}, {sqrt(4), 1/2}}"),
        )
        // Negative cells, factorials, implicit multiplication and symbols.
        assertEquals(
            matrix(
                listOf(MathNode.Unary(UnaryOp.NEG, num("1")), MathNode.Postfix(PostfixOp.FACTORIAL, num("2"))),
                listOf(MathNode.Binary(BinaryOp.IMPLICIT_MUL, num("2"), sym("x")), sym("y")),
            ),
            Parser.parse("{{-1, 2!}, {2x, y}}"),
        )
        // Uppercase identifiers (MatA) are matrix/vector variables.
        assertEquals(
            matrix(listOf(sym("MatA"), num("2")), listOf(num("3"), num("4"))),
            Parser.parse("{{MatA, 2}, {3, 4}}"),
        )
        // Infinite constant and a function call as cells.
        assertEquals(
            matrix(listOf(sym("∞"), MathNode.Call("abs", listOf(MathNode.Unary(UnaryOp.NEG, num("3")))))),
            Parser.parse("{∞, abs(-3)}"),
        )
    }

    @Test
    fun `matrix literals compose with functions and operators`() {
        val m = matrix(listOf(num("1"), num("2")), listOf(num("3"), num("4")))
        assertEquals(MathNode.Call("det", listOf(m)), Parser.parse("det({{1, 2}, {3, 4}})"))
        assertEquals(MathNode.Call("transpose", listOf(m)), Parser.parse("transpose({{1, 2}, {3, 4}})"))
        assertEquals(
            MathNode.Call("inv", listOf(matrix(listOf(num("2"), num("0")), listOf(num("0"), num("4"))))),
            Parser.parse("inv({{2, 0}, {0, 4}})"),
        )
        // Implicit multiplication with a matrix literal: 2{1, 2} == 2 * {{1, 2}}.
        assertEquals(
            MathNode.Binary(BinaryOp.IMPLICIT_MUL, num("2"), matrix(listOf(num("1"), num("2")))),
            Parser.parse("2{1, 2}"),
        )
        // Explicit arithmetic on matrix literals.
        assertEquals(
            MathNode.Binary(
                BinaryOp.ADD,
                matrix(listOf(num("1"), num("2"))),
                matrix(listOf(num("3"), num("4"))),
            ),
            Parser.parse("{1, 2} + {3, 4}"),
        )
        assertEquals(
            MathNode.Binary(BinaryOp.POW, matrix(listOf(num("1"), num("2"))), num("2")),
            Parser.parse("{1, 2}^2"),
        )
        // Matrix literal as the second argument of a two-argument function.
        assertEquals(
            MathNode.Call(
                "dot",
                listOf(matrix(listOf(num("1"), num("2"))), matrix(listOf(num("3"), num("4")))),
            ),
            Parser.parse("dot({1, 2}, {3, 4})"),
        )
        // Nested inside a larger expression.
        assertEquals(
            MathNode.Binary(BinaryOp.ADD, MathNode.Call("det", listOf(m)), num("1")),
            Parser.parse("det({{1, 2}, {3, 4}}) + 1"),
        )
        // Implicit multiplication between two matrices.
        assertEquals(
            MathNode.Binary(
                BinaryOp.IMPLICIT_MUL,
                matrix(listOf(num("1"), num("2"))),
                matrix(listOf(num("3"), num("4"))),
            ),
            Parser.parse("{1, 2}{3, 4}"),
        )
    }

    @Test
    fun `malformed matrix literals throw ParseException`() {
        listOf(
            "{}", // empty
            "{{}}", // empty row
            "{{1, 2}, {3}}", // ragged: 2 vs 1
            "{{1, 2, 3}, {4, 5}}", // ragged: 3 vs 2
            "{{1, 2}, 3}", // mixed row and plain cell
            "{1, {2, 3}}", // mixed plain cell and row
            "{1, 2", // unclosed
            "{{1, 2}, {3, 4}", // unclosed outer
            "{{1, 2}, {3, 4}", // unclosed inner + outer
            "{{1, 2}, {3, 4}}}", // trailing brace
            "{1, 2}}", // trailing brace
            "{1, 2,}", // trailing comma
            "{,}", // missing expression
            "{1,,2}", // double comma
            "[1]", // square brackets remain unsupported
            "[]",
            "[1, 2]",
            "{1, 2]", // mismatched brackets
            "{{1, 2}, {3, 4}]",
            "{1, 2} +", // trailing operator after a matrix
            "det({1, 2}", // unclosed call with matrix
        ).forEach { input ->
            assertThrows(ParseException::class.java, { Parser.parse(input) }, "expected ParseException for '$input'")
        }
        // `{1 2, 3 4}` is NOT malformed: implicit multiplication makes it a 1×2 matrix [1*2, 3*4].
        assertEquals(
            matrix(
                listOf(MathNode.Binary(BinaryOp.IMPLICIT_MUL, num("1"), num("2")), MathNode.Binary(BinaryOp.IMPLICIT_MUL, num("3"), num("4"))),
            ),
            Parser.parse("{1 2, 3 4}"),
        )
    }

    @Test
    fun `existing bracket and equation behaviour is unchanged`() {
        assertThrows(ParseException::class.java, { Parser.parse("[1]") })
        // Equations remain valid; '=' is not a matrix feature.
        assertEquals(MathNode.Binary(BinaryOp.EQUAL, num("2"), num("3")), Parser.parse("2=3"))
        assertEquals(MathNode.Binary(BinaryOp.EQUAL, sym("x"), num("1")), Parser.parse("x=1"))
        // Parenthesised expressions and negative numbers are unaffected.
        assertEquals(num("1"), Parser.parse("(1)"))
        assertThrows(ParseException::class.java, { Parser.parse("(1") })
        // Braces inside function calls that are not matrices still fail clearly.
        assertThrows(ParseException::class.java, { Parser.parse("sin({})") })
    }

    // ------------------------------------------------------------ AST JSON

    @Test
    fun `matrix AST JSON round-trips deterministically`() {
        val matrices = listOf(
            "{{1, 2}, {3, 4}}",
            "{1, 2}",
            "{{1, 2, 3}, {4, 5, 6}}",
            "{{1}, {2}, {3}}",
            "{{1/2, x + 1}, {2^3, sqrt(4)}}",
            "{{MatA, -1}, {2!, 3}}",
        )
        for (input in matrices) {
            val ast = Parser.parse(input)
            assertTrue(ast is MathNode.Matrix, "expected Matrix for '$input'")
            val encoded = AstJson.encode(ast)
            assertEquals(encoded, AstJson.encode(ast), "encoding must be deterministic for '$input'")
            assertTrue(encoded.contains("\"type\":\"matrix\""), encoded)
            assertTrue(encoded.contains("\"rows\""), encoded)
            assertEquals(AstJson.SCHEMA_VERSION, AstJson.versionOf(encoded))
            assertEquals(ast, AstJson.decode(encoded), "round-trip failed for '$input'")
        }
        // Matrices nested inside calls round-trip too.
        val nested = Parser.parse("det({{1, 2}, {3, 4}})")
        assertEquals(nested, AstJson.decode(AstJson.encode(nested)))
        // Bare node encoding (no document wrapper) is accepted as well.
        val bare = """{"type":"matrix","rows":[[{"type":"num","raw":"1"},{"type":"num","raw":"2"}],[{"type":"num","raw":"3"},{"type":"num","raw":"4"}]]}"""
        assertEquals(matrix(listOf(num("1"), num("2")), listOf(num("3"), num("4"))), AstJson.decode(bare))
    }

    // ------------------------------------------------------------ lowering

    @Test
    fun `matrix lowering produces nested symja lists`() {
        assertEquals("{{1, 2}}", lower("{1, 2}"))
        assertEquals("{{1, 2}, {3, 4}}", lower("{{1, 2}, {3, 4}}"))
        assertEquals("{{1, 2, 3}, {4, 5, 6}}", lower("{{1, 2, 3}, {4, 5, 6}}"))
        assertEquals("{{1}, {2}, {3}}", lower("{{1}, {2}, {3}}"))
        // Cells are lowered normally — binary cells are parenthesised.
        assertEquals(
            "{{(1 / 2), (x + 1)}, {(2 ^ 3), Sqrt[4]}}",
            lower("{{1/2, x + 1}, {2^3, sqrt(4)}}"),
        )
        assertEquals("{{(-1), 2}}", lower("{{-1, 2}}"))
        // DECIMAL mode keeps decimal literals instead of exact rationals.
        assertEquals(
            "{{0.5, 1.25}}",
            lower("{{0.5, 1.25}}", EvalConfig(calcType = CalcType.DECIMAL)),
        )
        // SYMBOLIC mode turns decimal cells into exact rationals.
        assertEquals("{{(1 / 2), (5 / 4)}}", lower("{{0.5, 1.25}}"))
        // Composition with operators / function calls.
        assertEquals("(2 * {{1, 2}})", lower("2{1, 2}"))
        assertEquals("Det[{{1, 2}, {3, 4}}]", lower("det({{1, 2}, {3, 4}})"))
        assertEquals("({{1, 2}} + {{3, 4}})", lower("{1, 2} + {3, 4}"))
    }

    // ------------------------------------------------------------ engine evaluation

    @Test
    fun `matrix literals evaluate directly in the engine`() {
        assertEquals("{{1, 2}, {3, 4}}", TestSupport.text("{{1, 2}, {3, 4}}"))
        assertEquals("{{1, 2}}", TestSupport.text("{1, 2}"))
        assertEquals("{{1, 2, 3}}", TestSupport.text("{1, 2, 3}"))
        assertEquals("{{1, 2}, {3, 4}}", TestSupport.text("{ {1, 2}, {3, 4} }"))
    }

    @Test
    fun `matrix operations work on literal matrices`() {
        assertEquals("{{1, 3}, {2, 4}}", TestSupport.text("transpose({{1, 2}, {3, 4}})"))
        assertEquals("-2", TestSupport.text("det({{1, 2}, {3, 4}})"))
        assertEquals("5", TestSupport.text("trace({{1, 2}, {3, 4}})"))
        assertEquals("{{1, 0}, {0, 1}}", TestSupport.text("rowreduce({{1, 2}, {3, 4}})"))
        assertEquals("{2, 2}", TestSupport.text("dimensions({{1, 2}, {3, 4}})"))
        assertEquals("{{1/2, 0}, {0, 1/4}}", TestSupport.text("inv({{2, 0}, {0, 4}})"))
        // Symja's `*` is element-wise (Hadamard) multiplication for matrices.
        assertEquals("{{1, 0}, {0, 4}}", TestSupport.text("{{1, 2}, {3, 4}} * {{1, 0}, {0, 1}}"))
        // Matrix product goes through Dot (the parser's `dot` function).
        assertEquals("{{1, 2}, {3, 4}}", TestSupport.text("dot({{1, 2}, {3, 4}}, {{1, 0}, {0, 1}})"))
        assertEquals("{{2, 2}, {3, 5}}", TestSupport.text("{{1, 2}, {3, 4}} + {{1, 0}, {0, 1}}"))
        assertEquals("{{2, 4}, {6, 8}}", TestSupport.text("2 * {{1, 2}, {3, 4}}"))
        assertEquals("{{4, 8, 12}}", TestSupport.text("2{1, 2, 3} + 2{1, 2, 3}"))
        assertEquals("-1", TestSupport.text("det({{1, 2}, {3, 4}}) + 1"))
    }

    @Test
    fun `single row and other shaped literals evaluate with functions`() {
        assertEquals("{{1}, {2}}", TestSupport.text("transpose({1, 2})"))
        assertEquals("{{4, 6}}", TestSupport.text("{1, 2} + {3, 4}"))
        assertEquals("{{1, 2, 3}}", TestSupport.text("transpose({{1}, {2}, {3}})"))
        assertEquals("{{1/2, 0}, {0, 1/3}}", TestSupport.text("{{1/2, 0}, {0, 1/3}}"))
    }

    @Test
    fun `matrix literal results print as pmatrix latex`() {
        val latex = TestSupport.latex("{{1, 2}, {3, 4}}")
        assertTrue(latex.contains("\\begin{pmatrix}"), "latex: $latex")
        assertTrue(latex.contains("1 & 2"), "latex: $latex")
        assertTrue(latex.contains("3 & 4"), "latex: $latex")
        assertTrue(latex.contains("\\end{pmatrix}"), "latex: $latex")

        val transposed = TestSupport.latex("transpose({{1, 2}, {3, 4}})")
        assertTrue(transposed.contains("\\begin{pmatrix}"), "latex: $transposed")
        assertTrue(transposed.contains("1 & 3"), "latex: $transposed")
        assertTrue(transposed.contains("2 & 4"), "latex: $transposed")
    }

    // ------------------------------------------------------------ LaTeX printer

    @Test
    fun `latex printer renders matrix AST as pmatrix`() {
        assertEquals(
            "\\begin{pmatrix} 1 & 2 \\\\ 3 & 4 \\end{pmatrix}",
            LatexPrinter.toLatex(Parser.parse("{{1, 2}, {3, 4}}")),
        )
        assertEquals(
            "\\begin{pmatrix} 1 & 2 \\end{pmatrix}",
            LatexPrinter.toLatex(Parser.parse("{1, 2}")),
        )
        assertEquals(
            "\\begin{pmatrix} 1 \\\\ 2 \\\\ 3 \\end{pmatrix}",
            LatexPrinter.toLatex(Parser.parse("{{1}, {2}, {3}}")),
        )
        assertEquals(
            "\\begin{pmatrix} \\frac{1}{2} & x^{2} \\\\ y & -1 \\end{pmatrix}",
            LatexPrinter.toLatex(Parser.parse("{{1/2, x^2}, {y, -1}}")),
        )
        assertEquals(
            "\\det\\left(\\begin{pmatrix} 1 & 2 \\\\ 3 & 4 \\end{pmatrix}\\right)",
            LatexPrinter.toLatex(Parser.parse("det({{1, 2}, {3, 4}})")),
        )
        assertEquals(
            "\\begin{pmatrix} 1 & 2 \\end{pmatrix} + \\begin{pmatrix} 3 & 4 \\end{pmatrix}",
            LatexPrinter.toLatex(Parser.parse("{1, 2} + {3, 4}")),
        )
        // Implicit multiplication juxtaposes the matrix (no \times); explicit * uses \times.
        assertEquals(
            "2\\begin{pmatrix} 1 & 2 \\end{pmatrix}",
            LatexPrinter.toLatex(Parser.parse("2{1, 2}")),
        )
        assertEquals(
            "2 \\times \\begin{pmatrix} 1 & 2 \\\\ 3 & 4 \\end{pmatrix}",
            LatexPrinter.toLatex(Parser.parse("2*{{1, 2}, {3, 4}}")),
        )
        assertEquals(
            "\\begin{pmatrix} 1 & 2 \\end{pmatrix}^{2}",
            LatexPrinter.toLatex(Parser.parse("{1, 2}^2")),
        )
        // Empty matrix (never produced by the parser, only hand-built ASTs).
        assertEquals(
            "\\begin{pmatrix} \\end{pmatrix}",
            LatexPrinter.toLatex(MathNode.Matrix(emptyList())),
        )
    }

    @Test
    fun `matrix latex is accepted by JLaTeXMath`() {
        val renderer = LatexRenderer()
        val formulas = listOf(
            "{{1, 2}, {3, 4}}",
            "{1, 2}",
            "{{1}, {2}, {3}}",
            "{{1/2, x^2}, {y, -1}}",
            "det({{1, 2}, {3, 4}})",
            "{1, 2} + {3, 4}",
            "2{1, 2}",
            "{{1, 2, 3}, {4, 5, 6}}",
        ).map { LatexPrinter.toLatex(Parser.parse(it)) }
        val failures = formulas.filter { latex ->
            renderer.renderSync(latex, 24f, 0xFF8FD3FF.toInt(), 1f, latex) !is LatexRender.Bitmap
        }
        assertTrue(failures.isEmpty(), "JLaTeXMath rejected matrix LaTeX: $failures")
        // Result-rendered matrices (Symja List of rows) also render.
        val results = listOf("{{1, 2}, {3, 4}}", "transpose({{1, 2}, {3, 4}})").map { input ->
            val outcome = TestSupport.engine.evaluate(Parser.parse(input), EvalConfig())
            assertTrue(outcome.ok, "eval failed for '$input': ${outcome.error}")
            assertNotNull(outcome.result?.latex)
            outcome.result!!.latex
        }
        val resultFailures = results.filter { latex ->
            renderer.renderSync(latex, 24f, 0xFF8FD3FF.toInt(), 1f, latex) !is LatexRender.Bitmap
        }
        assertTrue(resultFailures.isEmpty(), "JLaTeXMath rejected matrix result LaTeX: $resultFailures")
    }
}
