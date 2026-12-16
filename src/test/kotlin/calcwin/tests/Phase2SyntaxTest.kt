package calcwin.tests

import calcwin.input.AstJson
import calcwin.input.BinaryOp
import calcwin.input.MathNode
import calcwin.input.ParseException
import calcwin.input.Parser
import calcwin.math.AngleMode
import calcwin.math.AstLowering
import calcwin.math.CalcType
import calcwin.math.EvalConfig
import calcwin.math.EvalOutcome
import calcwin.math.LatexPrinter
import calcwin.math.argAt
import calcwin.platform.LatexRender
import calcwin.platform.LatexRenderer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Phase 2 syntax coverage: equations, solve, derivatives, integrals, sums,
 * products, limits, nthroot/log forms, the polar `∠` constructor, angle-aware
 * complex helpers, preserved implicit-multiplication precedence, parser error
 * paths and LaTeX previews for all new templates.
 */
class Phase2SyntaxTest {
    private fun parse(input: String, variables: Set<String> = emptySet()): MathNode =
        Parser.parse(input, variables = variables)

    private fun eval(
        input: String,
        config: EvalConfig = EvalConfig(),
        variables: Map<String, String> = emptyMap(),
    ): EvalOutcome = TestSupport.engine.evaluate(Parser.parse(input), config, variables)

    private fun text(
        input: String,
        config: EvalConfig = EvalConfig(),
        variables: Map<String, String> = emptyMap(),
    ): String {
        val outcome = eval(input, config, variables)
        assertTrue(outcome.ok, "Evaluation of '$input' failed: ${outcome.error}")
        return outcome.result?.text ?: error("no result for '$input'")
    }

    private fun lower(input: String, config: EvalConfig = EvalConfig(), variables: Map<String, String> = emptyMap()): String =
        AstLowering.lower(Parser.parse(input), config, variables = variables)

    private fun raw(input: String): String {
        val outcome = TestSupport.engine.evaluateRaw(input)
        assertTrue(outcome.ok, "Raw evaluation of '$input' failed: ${outcome.error}")
        return outcome.expr.toString()
    }

    private fun num(n: String) = MathNode.Number(n)
    private fun sym(s: String) = MathNode.Symbol(s)

    // ------------------------------------------------------------ equations

    @Test
    fun `equations parse round-trip lower and evaluate`() {
        val ast = Parser.parse("x^2=4")
        assertEquals(
            MathNode.Binary(
                BinaryOp.EQUAL,
                MathNode.Binary(BinaryOp.POW, sym("x"), num("2")),
                num("4"),
            ),
            ast,
        )
        // `==` is accepted as the same equality operator.
        assertEquals(ast, Parser.parse("x^2==4"))

        // AST JSON round-trip keeps the EQUAL binary node.
        val encoded = AstJson.encode(ast)
        assertTrue(encoded.contains("\"op\":\"EQUAL\""), encoded)
        assertEquals(AstJson.SCHEMA_VERSION, AstJson.versionOf(encoded))
        assertEquals(ast, AstJson.decode(encoded))
        assertEquals(encoded, AstJson.encode(AstJson.decode(encoded)))

        // Lowering produces Symja's Equal[...] and preserves precedence.
        assertEquals("Equal[(x ^ 2), 4]", lower("x^2=4"))
        assertEquals("Equal[(2 + 3), 5]", lower("2+3=5"))

        // Evaluating an equation is not an error: symbolic equations stay open,
        // fully numeric equations fold to True/False.
        val open = eval("x^2=4")
        assertTrue(open.ok, "evaluating x^2=4 must not error: ${open.error}")
        assertTrue(open.result!!.text.contains("="), "text: ${open.result?.text}")
        assertTrue(open.result!!.text.contains("x^2"), "text: ${open.result?.text}")
        assertEquals("True", text("2+3=5"))
        assertEquals("False", text("2+3=6"))
        assertEquals("\\mathrm{True}", eval("2+3=5").result?.latex)

        // LaTeX preview of the equation AST contains "=".
        val latex = LatexPrinter.toLatex(ast)
        assertEquals("x^{2} = 4", latex)
        assertTrue(latex.contains("="))
        // The evaluated numeric equality prints as a relation too.
        assertTrue(eval("2+3=5").result!!.rawSymja == "True")
    }

    // ------------------------------------------------------------ solve

    /** Extracts the right-hand sides of all `Rule`s from a raw Solve result. */
    private fun solveRhs(rawExpr: String): List<String> {
        val outcome = TestSupport.engine.evaluateRaw(rawExpr)
        assertTrue(outcome.ok, "raw eval failed for '$rawExpr': ${outcome.error}")
        val expr = outcome.expr!!
        assertTrue(expr.isList, "Solve must return a List, got: $expr")
        val values = ArrayList<String>()
        for (i in 0 until expr.argSize()) {
            val solution = expr.argAt(i)
            assertTrue(solution.isList, "each solution must be a List, got: $solution")
            for (j in 0 until solution.argSize()) {
                val rule = solution.argAt(j)
                assertEquals("Rule", rule.head().toString(), "expected a Rule, got: $rule")
                assertEquals(2, rule.argSize(), "a Rule has two args: $rule")
                assertEquals("x", rule.argAt(0).toString(), "rule LHS: $rule")
                values += rule.argAt(1).toString()
            }
        }
        return values
    }

    @Test
    fun `solve finds roots for explicit and auto-zero equations`() {
        // Explicit equation: x^2 = 4 -> x = -2 and x = 2.
        val explicit = eval("solve(x^2=4, x)")
        assertTrue(explicit.ok, explicit.error)
        assertEquals("{{x -> -2}, {x -> 2}}", explicit.result?.text)
        assertTrue(explicit.result!!.latex.contains("\\to"), "latex: ${explicit.result?.latex}")
        val explicitLowered = lower("solve(x^2=4, x)")
        assertEquals("Solve[Equal[(x ^ 2), 4], x]", explicitLowered)
        assertEquals(setOf("-2", "2"), solveRhs(explicitLowered).toSet())
        assertEquals(2, solveRhs(explicitLowered).size)

        // Expression without "=" is treated as expr == 0.
        val auto = lower("solve(x^2-4, x)")
        assertEquals("Solve[(((x ^ 2) - 4) == 0), x]", auto)
        val autoOutcome = eval("solve(x^2-4, x)")
        assertTrue(autoOutcome.ok, autoOutcome.error)
        assertEquals("{{x -> -2}, {x -> 2}}", autoOutcome.result?.text)
        assertEquals(setOf("-2", "2"), solveRhs(auto).toSet())

        // Linear equation with implicit multiplication: 2x + 1 = 5 -> x = 2.
        val linear = lower("solve(2x+1=5, x)")
        assertEquals("Solve[Equal[((2 * x) + 1), 5], x]", linear)
        assertEquals(listOf("2"), solveRhs(linear))
        val linearOutcome = eval("solve(2x+1=5, x)")
        assertTrue(linearOutcome.ok, linearOutcome.error)
        assertEquals("{{x -> 2}}", linearOutcome.result?.text)

        // LaTeX preview for solve keeps the equation and the variable.
        assertEquals("\\mathrm{solve}\\left(x^{2} = 4, x\\right)", LatexPrinter.toLatex(parse("solve(x^2=4, x)")))
    }

    // ------------------------------------------------------------ derivatives

    @Test
    fun `d dx and diff lower evaluate and render`() {
        val prime = parse("d/dx(x^3, x)")
        val alias = parse("diff(x^3, x)")
        val expected = MathNode.Call(
            "diff",
            listOf(MathNode.Binary(BinaryOp.POW, sym("x"), num("3")), sym("x")),
        )
        // "d/dx" is lexed as the canonical "diff" function.
        assertEquals(expected, prime)
        assertEquals(expected, alias)
        assertEquals("D[(x ^ 3), x]", lower("d/dx(x^3, x)"))
        assertEquals(lower("d/dx(x^3, x)"), lower("diff(x^3, x)"))

        val outcome = eval("d/dx(x^3, x)")
        assertTrue(outcome.ok, outcome.error)
        assertEquals("3*x^2", outcome.result?.text)
        assertEquals("3*x^2", outcome.result?.rawSymja)
        assertEquals("3x^{2}", outcome.result?.latex)
        assertEquals("3*x^2", text("diff(x^3, x)"))

        // Numeric derivative at x = 2 is 12 (D[x^3,x] = 3x^2; substitute x -> 2).
        val numeric = TestSupport.engine.evaluateSymja("D[x^3, x] /. x -> 2")
        assertTrue(numeric.ok, numeric.error)
        assertEquals("12", numeric.result?.text)
        assertEquals("12", raw("D[x^3, x] /. x -> 2"))

        // LaTeX preview shows the d/dx operator.
        val latex = LatexPrinter.toLatex(prime)
        assertEquals("\\frac{d}{d x}\\left(x^{3}\\right)", latex)
        assertTrue(latex.contains("\\frac{d}{d"))
        assertTrue(latex.contains("\\left(x^{3}\\right)"))
    }

    // ------------------------------------------------------------ integrals

    @Test
    fun `indefinite and definite integrals evaluate`() {
        assertEquals("Integrate[(x ^ 2), x]", lower("integrate(x^2, x)"))
        val indefinite = eval("integrate(x^2, x)")
        assertTrue(indefinite.ok, indefinite.error)
        assertEquals("x^3/3", indefinite.result?.text)
        assertEquals("\\frac{x^{3}}{3}", indefinite.result?.latex)

        // Definite integral x^2 from 0 to 3 = 9.
        assertEquals("Integrate[(x ^ 2), {x, 0, 3}]", lower("integrate(x^2, x, 0, 3)"))
        val definite = eval("integrate(x^2, x, 0, 3)")
        assertTrue(definite.ok, definite.error)
        assertEquals("9", definite.result?.text)
        assertEquals("9", definite.result?.rawSymja)

        // sin(x) respects the angle mode: in RAD its antiderivative is -cos(x),
        // while DEG differentiates/integrates the degree-aware SinDegree wrapper.
        val rad = EvalConfig(angleMode = AngleMode.RAD)
        assertEquals("Integrate[Sin[x], x]", lower("integrate(sin(x), x)", rad))
        val radOutcome = eval("integrate(sin(x), x)", rad)
        assertTrue(radOutcome.ok, radOutcome.error)
        assertEquals("-cos(x)", radOutcome.result?.text)
        assertEquals("-\\cos\\left(x\\right)", radOutcome.result?.latex)
        val degOutcome = eval("integrate(sin(x), x)")
        assertTrue(degOutcome.ok, degOutcome.error)
        val degText = degOutcome.result!!.text
        assertTrue(degText.contains("cos") && degText.contains("pi*x/180"), "DEG antiderivative: $degText")
    }

    @Test
    fun `integral latex previews show limits and differential`() {
        val indefinite = LatexPrinter.toLatex(parse("integrate(x^2, x)"))
        assertEquals("\\int x^{2}\\,dx", indefinite)

        val definite = LatexPrinter.toLatex(parse("integrate(x^2, x, 0, 3)"))
        assertEquals("\\int_{0}^{3} x^{2}\\,dx", definite)
        assertTrue(definite.contains("\\int_"), definite)
        assertTrue(definite.contains("^{3}"), definite)
        assertTrue(definite.contains("\\,dx"), definite)
    }

    // ------------------------------------------------------------ sums / products / limits

    @Test
    fun `sums products and limits evaluate`() {
        assertEquals("Sum[(k ^ 2), {k, 1, 5}]", lower("sum(k^2, k, 1, 5)"))
        assertEquals("55", text("sum(k^2, k, 1, 5)"))
        assertEquals("Sum[k, {k, 1, 5}]", lower("sum(k, k, 1, 5)"))
        assertEquals("15", text("sum(k, k, 1, 5)"))

        assertEquals("Product[k, {k, 1, 5}]", lower("product(k, k, 1, 5)"))
        assertEquals("120", text("product(k, k, 1, 5)"))
        assertEquals("Product[(k ^ 2), {k, 1, 4}]", lower("product(k^2, k, 1, 4)"))
        assertEquals("576", text("product(k^2, k, 1, 4)")) // 1 * 4 * 9 * 16 = 576

        // Limits: 1/x -> 0 at +infinity; a rational function's limit at infinity.
        assertEquals("Limit[(1 / x), x -> Infinity]", lower("limit(1/x, x, ∞)"))
        assertEquals("0", text("limit(1/x, x, ∞)"))
        assertEquals("2", text("limit((2x+1)/(x+3), x, ∞)"))

        // sin(x)/x -> 1 only in RAD; in DEG the argument is in degrees (pi/180).
        val rad = EvalConfig(angleMode = AngleMode.RAD)
        assertEquals("Limit[(Sin[x] / x), x -> 0]", lower("limit(sin(x)/x, x, 0)", rad))
        assertEquals("1", text("limit(sin(x)/x, x, 0)", rad))
        assertEquals("Limit[(SinDegree[x] / x), x -> 0]", lower("limit(sin(x)/x, x, 0)"))
        assertEquals("pi/180", text("limit(sin(x)/x, x, 0)"))
    }

    @Test
    fun `sum product and limit latex previews use the expected commands`() {
        val sum = LatexPrinter.toLatex(parse("sum(k^2, k, 1, 5)"))
        assertEquals("\\sum_{k=1}^{5} k^{2}", sum)
        assertTrue(sum.contains("\\sum"))

        val product = LatexPrinter.toLatex(parse("product(k, k, 1, 5)"))
        assertEquals("\\prod_{k=1}^{5} k", product)
        assertTrue(product.contains("\\prod"))

        val limit = LatexPrinter.toLatex(parse("limit(1/x, x, ∞)"))
        assertEquals("\\lim_{x \\to \\infty} \\frac{1}{x}", limit)
        assertTrue(limit.contains("\\lim"))
        assertTrue(limit.contains("\\to \\infty"))

        // Also the sin(x)/x limit preview keeps the fraction.
        assertEquals("\\lim_{x \\to 0} \\frac{\\sin\\left(x\\right)}{x}", LatexPrinter.toLatex(parse("limit(sin(x)/x, x, 0)")))
    }

    // ------------------------------------------------------------ nthroot / log

    @Test
    fun `nthroot and logarithm forms evaluate`() {
        assertEquals("Surd[8, 3]", lower("nthroot(3, 8)"))
        assertEquals("2", text("nthroot(3, 8)"))
        assertEquals("Surd[(-8), 3]", lower("nthroot(3, -8)"))
        assertEquals("-2", text("nthroot(3, -8)"))
        assertEquals("4", text("nthroot(2, 16)"))
        assertEquals("2", text("nthroot(4, 16)"))
        assertEquals("3", text("nthroot(3, 27)"))
        assertEquals("\\sqrt[3]{8}", LatexPrinter.toLatex(parse("nthroot(3, 8)")))
        // The evaluated result is the integer 2; the root preview is AST-only.
        assertEquals("2", eval("nthroot(3, 8)").result?.latex)

        // log(x) is base 10; log(x, base) uses the explicit base.
        assertEquals("Log10[100]", lower("log(100)"))
        assertEquals("2", text("log(100)"))
        assertEquals("Log[2, 8]", lower("log(8, 2)"))
        assertEquals("3", text("log(8, 2)"))
        assertEquals("Log[10, 100]", lower("log(100, 10)"))
        assertEquals("2", text("log(100, 10)"))
        assertEquals("\\log_{2}\\left(8\\right)", LatexPrinter.toLatex(parse("log(8, 2)")))
        assertEquals("\\log\\left(100\\right)", LatexPrinter.toLatex(parse("log(100)")))
    }

    // ------------------------------------------------------------ polar and complex helpers

    @Test
    fun `polar constructor converts degrees gradians and radians`() {
        val degLowered = lower("2 ∠ 30")
        assertTrue(degLowered.contains("CosDegree[30]"), "lowered: $degLowered")
        assertTrue(degLowered.contains("SinDegree[30]"), "lowered: $degLowered")

        // 2 ∠ 30° = 2(cos 30° + i sin 30°) = sqrt(3) + i.
        val re = TestSupport.engine.evaluateRaw("Re[$degLowered]")
        assertTrue(re.ok, re.error)
        assertEquals("Sqrt(3)", re.expr.toString())
        val im = TestSupport.engine.evaluateRaw("Im[$degLowered]")
        assertTrue(im.ok, im.error)
        assertEquals("1", im.expr.toString())
        // Symbolic form is expanded to sqrt(3) + i.
        val symbolic = eval("2 ∠ 30")
        assertTrue(symbolic.ok, symbolic.error)
        val symbolicText = symbolic.result!!.text
        assertTrue(symbolicText.contains("sqrt(3)"), "symbolic polar: $symbolicText")
        assertTrue(symbolicText.contains("i"), "symbolic polar: $symbolicText")
        // Numeric form: Re ~= 1.7320508..., Im = 1.
        val decimal = text("2 ∠ 30", EvalConfig(calcType = CalcType.DECIMAL))
        assertTrue(decimal.startsWith("1.7320508"), "decimal polar: $decimal")
        assertTrue(decimal.endsWith("+ i") || decimal.endsWith("+ 1*i"), "decimal polar: $decimal")
        val nRe = TestSupport.engine.evaluateSymja("N[Re[$degLowered]]")
        assertTrue(nRe.ok, nRe.error)
        assertEquals(1.7320508075688772, nRe.result!!.text.toDouble(), 1e-12)
        val nIm = TestSupport.engine.evaluateSymja("N[Im[$degLowered]]")
        assertTrue(nIm.ok, nIm.error)
        assertEquals(1.0, nIm.result!!.text.toDouble(), 1e-12)

        // 2 ∠ 90° = 2i; 100 gradians = 90° -> 2i; 2 ∠ pi/2 rad = 2i.
        assertEquals("2*i", text("2 ∠ 90"))
        val grad = EvalConfig(angleMode = AngleMode.GRAD)
        assertTrue(lower("2 ∠ 100", grad).contains("CosGradian[100]"))
        assertEquals("2*i", text("2 ∠ 100", grad))
        val rad = EvalConfig(angleMode = AngleMode.RAD)
        assertEquals("2*i", text("2 ∠ pi/2", rad))
        val radLowered = lower("2 ∠ pi/2", rad)
        assertTrue(radLowered.contains("Cos["), "RAD polar lowering: $radLowered")
        assertTrue(radLowered.contains("Sin["), "RAD polar lowering: $radLowered")
        assertTrue(!radLowered.contains("Degree") && !radLowered.contains("Gradian"), "RAD must not use angle wrappers: $radLowered")

        // LaTeX preview keeps the angle operator.
        assertEquals("2\\angle 30", LatexPrinter.toLatex(parse("2 ∠ 30")))
        assertEquals("2\\angle 90", LatexPrinter.toLatex(parse("2 ∠ 90")))
    }

    @Test
    fun `polar angle binds looser than multiplication and addition`() {
        // ∠ has lower precedence than * and /, so the whole product is the modulus.
        assertEquals(
            MathNode.Binary(
                BinaryOp.POLAR,
                MathNode.Binary(BinaryOp.MUL, num("2"), num("3")),
                num("30"),
            ),
            parse("2*3 ∠ 30"),
        )
        // ...and looser than +, so addition happens after the polar constructor.
        assertEquals(
            MathNode.Binary(
                BinaryOp.ADD,
                MathNode.Binary(BinaryOp.POLAR, num("2"), num("30")),
                num("1"),
            ),
            parse("2 ∠ 30 + 1"),
        )
        // The angle operand extends over * and / but not over +:
        // 2 ∠ pi/2 == 2 ∠ (pi/2), not (2 ∠ pi)/2.
        assertEquals(
            MathNode.Binary(
                BinaryOp.POLAR,
                num("2"),
                MathNode.Binary(BinaryOp.DIV, sym("pi"), num("2")),
            ),
            parse("2 ∠ pi/2"),
        )
        assertEquals(
            MathNode.Binary(
                BinaryOp.POLAR,
                num("2"),
                MathNode.Binary(BinaryOp.DIV, sym("pi"), num("2")),
            ),
            parse("2 ∠ (pi/2)"),
        )
        val rad = EvalConfig(angleMode = AngleMode.RAD)
        assertEquals("2*i", text("2 ∠ pi/2", rad))

        // 2*3 ∠ 30 = 6(cos 30° + i sin 30°) = 3*sqrt(3) + 3i.
        val productLowered = lower("2*3 ∠ 30")
        assertTrue(productLowered.startsWith("Expand["), productLowered)
        val productRe = TestSupport.engine.evaluateSymja("N[Re[$productLowered]]")
        assertTrue(productRe.ok, productRe.error)
        assertEquals(3.0 * kotlin.math.sqrt(3.0), productRe.result!!.text.toDouble(), 1e-12)
        val productIm = TestSupport.engine.evaluateSymja("N[Im[$productLowered]]")
        assertTrue(productIm.ok, productIm.error)
        assertEquals(3.0, productIm.result!!.text.toDouble(), 1e-12)

        // 2 ∠ 30 + 1 = (sqrt(3) + 1) + i.
        val sumLowered = lower("2 ∠ 30 + 1")
        val sumRe = TestSupport.engine.evaluateSymja("N[Re[$sumLowered]]")
        assertTrue(sumRe.ok, sumRe.error)
        assertEquals(1.0 + kotlin.math.sqrt(3.0), sumRe.result!!.text.toDouble(), 1e-12)
        val sumIm = TestSupport.engine.evaluateSymja("N[Im[$sumLowered]]")
        assertTrue(sumIm.ok, sumIm.error)
        assertEquals(1.0, sumIm.result!!.text.toDouble(), 1e-12)
    }

    @Test
    fun `arg re im and conj respect angle mode`() {
        assertEquals("ArgDegree[(1 + I)]", lower("arg(1+i)"))
        assertEquals("45", text("arg(1+i)"))
        assertEquals("Arg[(1 + I)]", lower("arg(1+i)", EvalConfig(angleMode = AngleMode.RAD)))
        assertEquals("pi/4", text("arg(1+i)", EvalConfig(angleMode = AngleMode.RAD)))
        assertEquals("\\frac{\\pi}{4}", eval("arg(1+i)", EvalConfig(angleMode = AngleMode.RAD)).result?.latex)
        assertEquals("ArgGradian[(1 + I)]", lower("arg(1+i)", EvalConfig(angleMode = AngleMode.GRAD)))
        assertEquals("50", text("arg(1+i)", EvalConfig(angleMode = AngleMode.GRAD)))

        assertEquals("Re[(1 + (2 * I))]", lower("re(1+2i)"))
        assertEquals("1", text("re(1+2i)"))
        assertEquals("Im[(1 + (2 * I))]", lower("im(1+2i)"))
        assertEquals("2", text("im(1+2i)"))
        assertEquals("Conjugate[(3 + (4 * I))]", lower("conj(3+4i)"))
        assertEquals("3 - 4*i", text("conj(3+4i)"))
        assertEquals("3 - 4i", eval("conj(3+4i)").result?.latex)
        assertEquals("\\overline{3 + 4i}", LatexPrinter.toLatex(parse("conj(3+4i)")))
        assertEquals("\\mathrm{arg}\\left(1 + i\\right)", LatexPrinter.toLatex(parse("arg(1+i)")))
        assertEquals("\\mathrm{Re}\\left(1 + 2i\\right)", LatexPrinter.toLatex(parse("re(1+2i)")))
        assertEquals("\\mathrm{Im}\\left(1 + 2i\\right)", LatexPrinter.toLatex(parse("im(1+2i)")))
    }

    // ------------------------------------------------------------ precedence

    @Test
    fun `implicit multiplication precedence is preserved with variable substitution`() {
        // 1/2x == (1/2)*x; with x = 4 this is 2.
        assertEquals("((1 / 2) * (4))", lower("1/2x", variables = mapOf("x" to "4")))
        assertEquals("2", text("1/2x", variables = mapOf("x" to "4")))
        // 2x^2 == 2*(x^2); with x = 3 this is 18.
        assertEquals("(2 * ((3) ^ 2))", lower("2x^2", variables = mapOf("x" to "3")))
        assertEquals("18", text("2x^2", variables = mapOf("x" to "3")))

        // Without substitution the symbolic forms keep the same tree.
        assertEquals("((1 / 2) * x)", lower("1/2x"))
        assertEquals("x/2", text("1/2x"))
        assertEquals("(2 * (x ^ 2))", lower("2x^2"))
        assertEquals("2*x^2", text("2x^2"))

        // Equality has the lowest precedence: 1+2=3 parses as (1+2)=3.
        assertEquals(
            MathNode.Binary(
                BinaryOp.EQUAL,
                MathNode.Binary(BinaryOp.ADD, num("1"), num("2")),
                num("3"),
            ),
            parse("1+2=3"),
        )
        assertEquals("True", text("1+2=3"))
        // Bitwise binds weaker than + but stronger than =: 1+2 AND 3 = 3.
        assertEquals(
            MathNode.Binary(
                BinaryOp.EQUAL,
                MathNode.Binary(
                    BinaryOp.AND,
                    MathNode.Binary(BinaryOp.ADD, num("1"), num("2")),
                    num("3"),
                ),
                num("3"),
            ),
            parse("1+2 AND 3=3"),
        )
        assertEquals("True", text("1+2 AND 3=3"))
    }

    // ------------------------------------------------------------ errors

    @Test
    fun `malformed new syntax is rejected by the parser`() {
        listOf(
            "sin(1,2)", // wrong arity (Phase 1 regression)
            "solve(x)", // solve needs 2 args
            "solve(x^2=4)",
            "integrate(x,x,1)", // integrate needs 2 or 4 args
            "integrate(x,x,1,2,3)",
            "sum(x,x,1)", // sum needs 4 args
            "product(k,k,1)",
            "limit(x,x)", // limit needs 3 args
            "limit(x,x,0,1)",
            "nthroot(2)", // nthroot needs 2 args
            "nthroot(2,3,4)",
            "diff(x)", // diff needs 2 args
            "log(8,2,3)", // log accepts 1 or 2 args
            "x+", // trailing operator
            "x^2=", // missing right-hand side
            "=4", // missing left-hand side
            "solve(,x)",
            "sum(k^2, k, 1,)",
        ).forEach { input ->
            assertThrows(
                ParseException::class.java,
                { Parser.parse(input) },
                "expected ParseException for '$input'",
            )
        }
        // Sanity: the same constructs are accepted when well-formed.
        listOf(
            "solve(x^2=4, x)", "integrate(x^2, x)", "integrate(x^2, x, 0, 3)",
            "sum(k^2, k, 1, 5)", "product(k, k, 1, 5)", "limit(1/x, x, ∞)",
            "nthroot(3, 8)", "diff(x^3, x)", "log(8, 2)",
        ).forEach { input ->
            Parser.parse(input) // must not throw
        }
    }

    // ------------------------------------------------------------ LaTeX printer coverage

    @Test
    fun `latex printer supports every new template`() {
        val cases: List<Triple<String, Set<String>, String>> = listOf(
            Triple("x^2=4", emptySet(), "x^{2} = 4"),
            Triple("2+3=5", emptySet(), "2 + 3 = 5"),
            Triple("solve(x^2=4, x)", emptySet(), "\\mathrm{solve}\\left(x^{2} = 4, x\\right)"),
            Triple("d/dx(x^3, x)", emptySet(), "\\frac{d}{d x}\\left(x^{3}\\right)"),
            Triple("diff(x^3, x)", emptySet(), "\\frac{d}{d x}\\left(x^{3}\\right)"),
            Triple("integrate(x^2, x)", emptySet(), "\\int x^{2}\\,dx"),
            Triple("integrate(x^2, x, 0, 3)", emptySet(), "\\int_{0}^{3} x^{2}\\,dx"),
            Triple("sum(k^2, k, 1, 5)", emptySet(), "\\sum_{k=1}^{5} k^{2}"),
            Triple("product(k, k, 1, 5)", emptySet(), "\\prod_{k=1}^{5} k"),
            Triple("limit(1/x, x, ∞)", emptySet(), "\\lim_{x \\to \\infty} \\frac{1}{x}"),
            Triple("nthroot(3, 8)", emptySet(), "\\sqrt[3]{8}"),
            Triple("log(8, 2)", emptySet(), "\\log_{2}\\left(8\\right)"),
            Triple("2 ∠ 30", emptySet(), "2\\angle 30"),
            Triple("12 AND 10", emptySet(), "12\\ \\mathrm{AND}\\ 10"),
            Triple("12 OR 10", emptySet(), "12\\ \\mathrm{OR}\\ 10"),
            Triple("12 XOR 10", emptySet(), "12\\ \\mathrm{XOR}\\ 10"),
            Triple("12 NAND 10", emptySet(), "12\\ \\mathrm{NAND}\\ 10"),
            Triple("12 NOR 10", emptySet(), "12\\ \\mathrm{NOR}\\ 10"),
            Triple("NOT 0", emptySet(), "\\mathrm{NOT}\\ 0"),
            Triple("1 OR 2 XOR 3", emptySet(), "1\\ \\mathrm{OR}\\ 2\\ \\mathrm{XOR}\\ 3"),
            Triple("AND(12,10)", emptySet(), "\\mathrm{AND}\\left(12, 10\\right)"),
            Triple("OR(12,10)", emptySet(), "\\mathrm{OR}\\left(12, 10\\right)"),
            Triple("NOT(0)", emptySet(), "\\mathrm{NOT}\\ 0"),
            Triple("det(MatA)", setOf("MatA"), "\\det\\left(\\mathrm{MatA}\\right)"),
            Triple("inv(MatA)", setOf("MatA"), "\\mathrm{inv}\\left(\\mathrm{MatA}\\right)"),
            Triple("transpose(MatA)", setOf("MatA"), "\\mathrm{transpose}\\left(\\mathrm{MatA}\\right)"),
            Triple("rank(MatA)", setOf("MatA"), "\\mathrm{rank}\\left(\\mathrm{MatA}\\right)"),
            Triple("rowreduce(MatA)", setOf("MatA"), "\\mathrm{rowreduce}\\left(\\mathrm{MatA}\\right)"),
            Triple("eigenvalues(MatA)", setOf("MatA"), "\\mathrm{eigenvalues}\\left(\\mathrm{MatA}\\right)"),
            Triple("eigenvectors(MatA)", setOf("MatA"), "\\mathrm{eigenvectors}\\left(\\mathrm{MatA}\\right)"),
            Triple("dot(VecA, VecB)", setOf("VecA", "VecB"), "\\mathrm{dot}\\left(\\mathrm{VecA}, \\mathrm{VecB}\\right)"),
            Triple("cross(VecA, VecB)", setOf("VecA", "VecB"), "\\mathrm{cross}\\left(\\mathrm{VecA}, \\mathrm{VecB}\\right)"),
            Triple("norm(VecA)", setOf("VecA"), "\\mathrm{norm}\\left(\\mathrm{VecA}\\right)"),
            Triple("normalize(VecA)", setOf("VecA"), "\\mathrm{normalize}\\left(\\mathrm{VecA}\\right)"),
            Triple("trace(MatA)", setOf("MatA"), "\\mathrm{tr}\\left(\\mathrm{MatA}\\right)"),
            Triple("dimensions(MatA)", setOf("MatA"), "\\mathrm{dim}\\left(\\mathrm{MatA}\\right)"),
            Triple("arg(1+i)", emptySet(), "\\mathrm{arg}\\left(1 + i\\right)"),
            Triple("conj(3+4i)", emptySet(), "\\overline{3 + 4i}"),
            Triple("re(1+2i)", emptySet(), "\\mathrm{Re}\\left(1 + 2i\\right)"),
            Triple("im(1+2i)", emptySet(), "\\mathrm{Im}\\left(1 + 2i\\right)"),
        )
        cases.forEach { (input, variables, expected) ->
            val latex = LatexPrinter.toLatex(parse(input, variables))
            assertEquals(expected, latex, "LaTeX for '$input'")
        }

        // Spot-check the command families the UI relies on.
        val all = cases.joinToString("\n") { LatexPrinter.toLatex(parse(it.first, it.second)) }
        listOf(
            "\\sqrt[3]", "\\angle", "\\mathrm{AND}", "\\mathrm{NOT}", "\\det", "=",
            "\\int_{", "\\sum_", "\\prod_", "\\lim_", "\\frac{d}{d", "\\overline{",
            "\\mathrm{inv}", "\\mathrm{dot}", "\\mathrm{norm}", "\\mathrm{tr}", "\\mathrm{dim}",
        ).forEach { command -> assertTrue(all.contains(command), "expected LaTeX command '$command' in:\n$all") }
    }

    @Test
    fun `new latex formulas render through JLaTeXMath`() {
        val renderer = LatexRenderer()
        val previews = listOf(
            "x^2=4", "2+3=5", "solve(x^2=4, x)", "d/dx(x^3, x)", "integrate(x^2, x)",
            "integrate(x^2, x, 0, 3)", "sum(k^2, k, 1, 5)", "product(k, k, 1, 5)",
            "limit(1/x, x, ∞)", "nthroot(3, 8)", "2 ∠ 30", "12 AND 10", "NOT 0",
            "det(MatA)", "inv(MatA)", "eigenvalues(MatA)", "trace(MatA)", "dot(VecA, VecB)",
        ).map { input ->
            val variables = if (input.contains("MatA")) setOf("MatA") else if (input.contains("VecA")) setOf("VecA") else emptySet()
            LatexPrinter.toLatex(parse(input, variables))
        }
        // Result LaTeX for the same family (lists/rules/pmatrix/expanded polar).
        val variables = mapOf("MatA" to "{{1,2},{3,4}}", "VecA" to "{3,4}", "VecB" to "{1,2}")
        val results = listOf(
            "solve(x^2=4, x)" to EvalConfig(),
            "integrate(x^2, x, 0, 3)" to EvalConfig(),
            "sum(k^2, k, 1, 5)" to EvalConfig(),
            "eigenvalues(MatA)" to EvalConfig(),
            "MatA" to EvalConfig(),
            "inv(MatA)" to EvalConfig(),
            "2 ∠ 30" to EvalConfig(),
            "2 ∠ 30" to EvalConfig(calcType = CalcType.DECIMAL),
        ).map { (input, config) ->
            val outcome = TestSupport.engine.evaluate(Parser.parse(input), config, variables)
            assertTrue(outcome.ok, "eval failed for '$input': ${outcome.error}")
            outcome.result!!.latex
        }
        val all = previews + results
        val failures = all.filter { latex ->
            renderer.renderSync(latex, 24f, 0xFF8FD3FF.toInt(), 1f, latex) !is LatexRender.Bitmap
        }
        assertTrue(failures.isEmpty(), "JLaTeXMath rejected: $failures")
    }
}
