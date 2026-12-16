package calcwin.tests

import calcwin.input.AstJson
import calcwin.input.BinaryOp
import calcwin.input.MathNode
import calcwin.input.NodeNames
import calcwin.input.ParseException
import calcwin.input.Parser
import calcwin.input.PostfixOp
import calcwin.input.UnaryOp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ParserAndAstTest {
    private fun num(s: String) = MathNode.Number(s)
    private fun sym(s: String) = MathNode.Symbol(s)

    @Test
    fun `precedence builds the expected tree`() {
        assertEquals(
            MathNode.Binary(
                BinaryOp.ADD,
                num("2"),
                MathNode.Binary(BinaryOp.MUL, num("3"), num("4")),
            ),
            Parser.parse("2+3*4"),
        )
        assertEquals(
            MathNode.Binary(
                BinaryOp.MUL,
                MathNode.Binary(BinaryOp.ADD, num("2"), num("3")),
                num("4"),
            ),
            Parser.parse("(2+3)*4"),
        )
        // Power is right-associative.
        assertEquals(
            MathNode.Binary(
                BinaryOp.POW,
                num("2"),
                MathNode.Binary(BinaryOp.POW, num("3"), num("2")),
            ),
            Parser.parse("2^3^2"),
        )
        // Unary minus binds weaker than power: -2^2 == -(2^2).
        assertEquals(
            MathNode.Unary(UnaryOp.NEG, MathNode.Binary(BinaryOp.POW, num("2"), num("2"))),
            Parser.parse("-2^2"),
        )
        // Factorial binds tighter than power: 2^3! == 2^(3!).
        assertEquals(
            MathNode.Binary(BinaryOp.POW, num("2"), MathNode.Postfix(PostfixOp.FACTORIAL, num("3"))),
            Parser.parse("2^3!"),
        )
    }

    @Test
    fun `implicit multiplication forms`() {
        assertEquals(
            MathNode.Binary(BinaryOp.IMPLICIT_MUL, num("2"), sym("x")),
            Parser.parse("2x"),
        )
        assertEquals(
            MathNode.Binary(BinaryOp.IMPLICIT_MUL, num("2"), num("3")),
            Parser.parse("2(3)"),
        )
        assertEquals(
            MathNode.Binary(BinaryOp.IMPLICIT_MUL, num("2"), sym(NodeNames.PI)),
            Parser.parse("2pi"),
        )
        assertEquals(
            MathNode.Binary(
                BinaryOp.IMPLICIT_MUL,
                MathNode.Binary(BinaryOp.IMPLICIT_MUL, sym("x"), sym("y")),
                num("2"),
            ),
            Parser.parse("xy2"),
        )
        assertEquals(
            MathNode.Binary(
                BinaryOp.IMPLICIT_MUL,
                num("2"),
                MathNode.Call("sin", listOf(num("30"))),
            ),
            Parser.parse("2sin(30)"),
        )
        // Implicit multiplication binds like explicit multiplication (1/2x == (1/2)*x).
        assertEquals(
            MathNode.Binary(
                BinaryOp.IMPLICIT_MUL,
                MathNode.Binary(BinaryOp.DIV, num("1"), num("2")),
                sym("x"),
            ),
            Parser.parse("1/2x"),
        )
        assertEquals(
            MathNode.Binary(
                BinaryOp.IMPLICIT_MUL,
                num("2"),
                MathNode.Binary(BinaryOp.POW, sym("x"), num("2")),
            ),
            Parser.parse("2x^2"),
        )
    }

    @Test
    fun `constants variables and functions`() {
        assertEquals(sym(NodeNames.PI), Parser.parse("pi"))
        assertEquals(sym(NodeNames.PI), Parser.parse("π"))
        assertEquals(sym(NodeNames.E), Parser.parse("e"))
        assertEquals(sym(NodeNames.I), Parser.parse("i"))
        assertEquals(sym(NodeNames.INFINITY), Parser.parse("∞"))
        assertEquals(sym(NodeNames.ANS), Parser.parse("Ans"))
        assertEquals(sym(NodeNames.PRE_ANS), Parser.parse("PreAns"))
        assertEquals(sym("x"), Parser.parse("x"))

        assertEquals(MathNode.Call("sin", listOf(num("30"))), Parser.parse("sin(30)"))
        // Case-insensitive known names and aliases; e.g. ArcSin -> canonical asin.
        assertEquals(MathNode.Call("asin", listOf(num("0.5"))), Parser.parse("ArcSin(0.5)"))
        assertEquals(MathNode.Call("asin", listOf(num("0.5"))), Parser.parse("arcsin(0.5)"))
        assertEquals(MathNode.Call("atan2", listOf(num("1"), num("1"))), Parser.parse("atan2(1, 1)"))
        assertEquals(MathNode.Call("log", listOf(num("8"), num("2"))), Parser.parse("log(8, 2)"))
        assertEquals(MathNode.Call("ncr", listOf(num("5"), num("2"))), Parser.parse("ncr(5,2)"))
    }

    @Test
    fun `postfix percent factorial and divmod`() {
        assertEquals(MathNode.Postfix(PostfixOp.PERCENT, num("50")), Parser.parse("50%"))
        assertEquals(MathNode.Postfix(PostfixOp.FACTORIAL, num("3")), Parser.parse("3!"))
        assertEquals(
            MathNode.Binary(BinaryOp.DIVMOD, num("7"), num("2")),
            Parser.parse("7 div 2"),
        )
        assertEquals(
            MathNode.Binary(BinaryOp.DIVMOD, num("7"), num("2")),
            Parser.parse("7 ÷R 2"),
        )
        assertEquals(MathNode.Number("2.5e-3"), Parser.parse("2.5e-3"))
        assertEquals(MathNode.Number(".5"), Parser.parse(".5"))
    }

    @Test
    fun `unicode operators`() {
        assertEquals(
            MathNode.Binary(
                BinaryOp.MUL,
                MathNode.Binary(BinaryOp.ADD, num("2"), num("3")),
                num("4"),
            ),
            Parser.parse("(2+3)×4"),
        )
        assertEquals(MathNode.Binary(BinaryOp.DIV, num("6"), num("2")), Parser.parse("6÷2"))
        assertEquals(MathNode.Binary(BinaryOp.SUB, num("5"), num("2")), Parser.parse("5−2"))
    }

    @Test
    fun `malformed input throws ParseException`() {
        listOf(
            "",
            "2+",
            "sin()",
            "sin(1,2)",
            "(2+3",
            "2+3)",
            "2==",
            "=2",
            "[1]",
            "log()",
            "atan2(1)",
            "2+*3",
        ).forEach { input ->
            assertThrows(ParseException::class.java, { Parser.parse(input) }, "expected ParseException for '$input'")
        }
    }

    @Test
    fun `canonical AST JSON round-trips and is deterministic`() {
        val inputs = listOf(
            "2+3*4",
            "sin(30)",
            "2x",
            "1/2x",
            "(x+1)(x-1)",
            "7 div 2",
            "50%",
            "-2^2",
            "2^3^2",
            "atan2(1,1)",
            "sqrt(2)",
            "3!",
            "Ans+PreAns",
            "log(8, 2)",
            "x^2=4",
            "2 ∠ 30",
            "12 AND 10",
        )
        for (input in inputs) {
            val ast = Parser.parse(input)
            val encoded = AstJson.encode(ast)
            val encodedAgain = AstJson.encode(ast)
            assertEquals(encoded, encodedAgain, "encoding must be deterministic for '$input'")
            assertEquals(AstJson.SCHEMA_VERSION, AstJson.versionOf(encoded))
            assertEquals(ast, AstJson.decode(encoded), "round-trip failed for '$input'")
            assertTrue(encoded.contains("\"version\":\"2.0\""), encoded)
        }
        val encoded = AstJson.encode(Parser.parse("sin(30)"))
        assertTrue(encoded.contains("\"type\":\"call\""), encoded)
        assertTrue(encoded.contains("\"name\":\"sin\""), encoded)
        assertTrue(encoded.contains("\"type\":\"num\""), encoded)
    }

    @Test
    fun `AST JSON result helper round-trips`() {
        val stored = AstJson.encodeResult("1/2", "\\frac{1}{2}")
        assertEquals("1/2", AstJson.decodeResult(stored).text)
        assertEquals("\\frac{1}{2}", AstJson.decodeResult(stored).latex)
        assertEquals("", AstJson.decodeResult("not json").text)
    }
}
