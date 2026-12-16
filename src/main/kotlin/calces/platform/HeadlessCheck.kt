package calces.platform

import calces.data.AppSettings
import calces.data.GraphWorkspacesRepository
import calces.graph.GraphAnalysis
import calces.graph.GraphEngine
import calces.graph.GraphItem
import calces.graph.GraphItemKind
import calces.graph.GraphPng
import calces.graph.GraphViewport
import calces.graph.GraphXml
import calces.graph.MarkerKind
import calces.input.TwoDEditor
import calces.input.TwoDTemplate
import calces.script.ScriptEngine
import calces.script.ScriptFiles
import calces.script.ScriptOutput
import calces.script.ScriptPalette
import calces.script.ScriptRunResult
import calces.script.ScriptSyntax
import calces.script.ScriptTokenStyle
import java.sql.DriverManager
import calces.data.HistoryRepository
import calces.data.MatrixData
import calces.data.Rational
import calces.data.ScientificConstants
import calces.data.SettingsRepository
import calces.data.UnitConverter
import calces.data.VariableStoreRepository
import calces.data.VectorData
import calces.data.UserFunction
import calces.data.UserFunctionService
import calces.data.UserFunctionsRepository
import calces.details.DetailsEngine
import calces.details.DetailsPreset
import calces.input.AstJson
import calces.input.Parser
import calces.math.AngleMode
import calces.math.BaseNConfig
import calces.math.CalcType
import calces.math.EvalConfig
import calces.math.NumBase
import calces.math.OutputFormat
import calces.math.StatMode
import calces.math.StatResult
import calces.math.StatRow
import calces.math.StatService
import calces.math.SymjaEngine
import calces.math.TableService
import java.nio.file.Files
import java.nio.file.Path

/**
 * Windowless runtime verification (run with `--headless-check` or the
 * `headlessCheck` Gradle task). Exercises settings, SQLite history, Symja
 * initialization/evaluation/timeouts/Ans, LaTeX rendering (including a set of
 * formulas that cover the LaTeX printer's command surface) and the LRU cache.
 * Phase 2 adds: equations/calculus templates, BASE-N, matrices/vectors +
 * variable_store, STAT/$data regressions, TABLE, Expression Details, units,
 * scientific constants and user-function CRUD/registration.
 */
object HeadlessCheck {
    private data class Check(val name: String, val ok: Boolean, val detail: String = "")

    private fun check(name: String, ok: Boolean, detail: String = "") = Check(name, ok, detail)

    private fun expect(name: String, actual: String?, expected: String): Check =
        if (actual == expected) check(name, true, actual ?: "")
        else check(name, false, "expected '$expected' but was '$actual'")

    private fun expectPrefix(name: String, actual: String?, prefix: String): Check =
        if (actual != null && actual.startsWith(prefix)) check(name, true, actual)
        else check(name, false, "expected prefix '$prefix' but was '$actual'")

    fun run(): Int {
        val checks = ArrayList<Check>()
        var tempDir: Path? = null
        var engine: SymjaEngine? = null
        try {
            val dir = Files.createTempDirectory("calcwin-headless-")
            tempDir = dir
            println("== CalcWin headless check ==")
            println("java=${System.getProperty("java.version")} headless=${System.getProperty("java.awt.headless")}")
            println("defaultAppDataDir=${AppPaths.appDataDir()}")
            println("defaultDb=${AppPaths.dbFile()}")

            // ---- settings
            val settingsRepo = SettingsRepository(dir.resolve("settings.json"))
            val saved = AppSettings(
                angleMode = AngleMode.GRAD,
                calcType = CalcType.DECIMAL,
                outputFormat = OutputFormat.DMS,
                darkTheme = false,
                historyLimit = 42,
            )
            settingsRepo.save(saved)
            checks += check("settings round-trip", settingsRepo.load() == saved, settingsRepo.load().toString())
            checks += check("settings defaults on missing file", SettingsRepository(dir.resolve("absent.json")).load() == AppSettings())

            // ---- history
            val history = HistoryRepository(dir.resolve("calces.db"), limit = 1000)
            val ast = Parser.parse("2+3")
            val created = history.add(
                inputText = "2+3",
                inputJson = AstJson.encode(ast),
                outputText = "5",
                outputJson = AstJson.encodeResult("5", "5"),
            )
            val entries = history.list()
            checks += check("history add/list", entries.size == 1 && entries[0].id == created && entries[0].outputText == "5")
            checks += check("history AST JSON round-trip", AstJson.decode(entries[0].inputJson) == ast)
            val history2 = HistoryRepository(dir.resolve("calces.db"), limit = 1000)
            checks += check("history persists across instances", history2.list().size == 1)
            checks += check("history delete", history2.delete(created) && history2.count() == 0)

            // ---- engine
            val eng = SymjaEngine()
            engine = eng
            val report = eng.initialize()
            println(
                "engine init: ${report.definitionsTotal} definitions, ${report.definitionsFailed} failed, " +
                    "smokePassed=${report.smokePassed}, ${report.initDurationMs} ms",
            )
            if (report.failedDefinitionPreviews.isNotEmpty()) println("failed definitions: ${report.failedDefinitionPreviews}")
            checks += check("engine smoke check SinDegree[30]==1/2", report.smokePassed)
            checks += check("all CalcWin helper definitions registered", report.definitionsFailed == 0, "${report.definitionsFailed} failed")

            fun eval(input: String, cfg: EvalConfig = EvalConfig()): String? {
                val out = eng.evaluate(Parser.parse(input), cfg)
                return if (out.ok) out.result?.text else "ERROR: ${out.error}"
            }

            // ---- arithmetic / precedence / implicit multiplication
            checks += expect("2+3*4", eval("2+3*4"), "14")
            checks += expect("(2+3)*4", eval("(2+3)*4"), "20")
            checks += expect("2^3^2 right-assoc", eval("2^3^2"), "512")
            checks += expect("-2^2", eval("-2^2"), "-4")
            checks += expect("2(3+4) implicit", eval("2(3+4)"), "14")
            checks += expect("2pi implicit", eval("2pi"), "2*pi")
            checks += expect("2x implicit", eval("2x"), "2*x")
            checks += expect("3! factorial", eval("3!"), "6")
            checks += expect("1/2+1/3", eval("1/2+1/3"), "5/6")

            // ---- angle modes
            checks += expect("sin(30) DEG", eval("sin(30)"), "1/2")
            checks += expect("sin(pi/6) RAD", eval("sin(pi/6)", EvalConfig(angleMode = AngleMode.RAD)), "1/2")
            checks += expect("sin(100/3) GRAD", eval("sin(100/3)", EvalConfig(angleMode = AngleMode.GRAD)), "1/2")
            checks += expect("arcsin(0.5) DEG", eval("arcsin(0.5)"), "30")
            checks += expect("arcsin(0.5) RAD", eval("arcsin(0.5)", EvalConfig(angleMode = AngleMode.RAD)), "pi/6")
            checks += expect("arcsin(0.5) GRAD", eval("arcsin(0.5)", EvalConfig(angleMode = AngleMode.GRAD)), "100/3")
            checks += expect("atan2(1,1) DEG", eval("atan2(1,1)"), "45")
            checks += expect("arg(1+i) DEG", eval("arg(1+i)"), "45")

            // ---- symbolic vs decimal
            checks += expect("1/3 symbolic", eval("1/3"), "1/3")
            checks += expectPrefix("1/3 decimal", eval("1/3", EvalConfig(calcType = CalcType.DECIMAL)), "0.3333")
            checks += expect("sqrt(2) symbolic", eval("sqrt(2)"), "sqrt(2)")
            checks += expectPrefix("sqrt(2) decimal", eval("sqrt(2)", EvalConfig(calcType = CalcType.DECIMAL)), "1.4142")

            // ---- complex / polar
            checks += expect("(1+i)^2", eval("(1+i)^2"), "2*i")
            checks += expect("(2+3i)(1-i)", eval("(2+3*i)*(1-i)"), "5 + i")
            checks += expect("i^2", eval("i^2"), "-1")

            // ---- output formats
            checks += expect("polar DEG", eval("1+i", EvalConfig(outputFormat = OutputFormat.POLAR_COORDINATES)), "sqrt(2) ∠ 45°")
            checks += expect("polar RAD", eval("1+i", EvalConfig(angleMode = AngleMode.RAD, outputFormat = OutputFormat.POLAR_COORDINATES)), "sqrt(2) ∠ pi/4")
            checks += expect("DMS 12.5", eval("12.5", EvalConfig(outputFormat = OutputFormat.DMS)), "12°30'0\"")
            checks += expect("DMS 30°30'30\"", eval("30 + 30/60 + 30/3600", EvalConfig(outputFormat = OutputFormat.DMS)), "30°30'30\"")
            checks += expect("mixed 7/3", eval("7/3", EvalConfig(outputFormat = OutputFormat.MIXED_FRACTION)), "2 1/3")
            checks += expect("mixed -7/3", eval("-7/3", EvalConfig(outputFormat = OutputFormat.MIXED_FRACTION)), "-2 1/3")
            checks += expect("percent 1/2", eval("1/2", EvalConfig(outputFormat = OutputFormat.PERCENT)), "50%")
            checks += expect("50% input", eval("50%"), "1/2")
            checks += expect("percent 0.125", eval("0.125", EvalConfig(outputFormat = OutputFormat.PERCENT)), "12.5%")
            checks += expect("factor 36", eval("36", EvalConfig(outputFormat = OutputFormat.FACTOR_INTEGER)), "2^2 * 3^2")
            checks += expect("factor 7", eval("7", EvalConfig(outputFormat = OutputFormat.FACTOR_INTEGER)), "7")
            checks += expect("factor -12", eval("-12", EvalConfig(outputFormat = OutputFormat.FACTOR_INTEGER)), "-2^2 * 3")
            checks += expect("divmod 7/2", eval("7/2", EvalConfig(outputFormat = OutputFormat.DIV_MOD)), "3 R 1")
            checks += expect("divmod operator 7 div 2", eval("7 div 2"), "3 R 1")

            // ---- Ans / PreAns
            eng.resetAns()
            checks += expect("ans setup 2+3", eval("2+3"), "5")
            checks += expect("Ans*2", eval("Ans*2"), "10")
            checks += expect("PreAns+1", eval("PreAns+1"), "6")

            // ---- timeout / cancellation / recovery
            val timedOut = eng.evaluateSymja("Pause[2]", timeoutMsOverride = 250)
            checks += check("timeout returns error", !timedOut.ok && timedOut.timedOut, timedOut.error ?: "")
            val recovered = eng.evaluateSymja("2+2", timeoutMsOverride = 30_000)
            checks += expect("engine recovers after timeout", if (recovered.ok) recovered.result?.text else "ERROR", "4")

            // Make sure the worker session is warm (and idle) before testing cancellation;
            // a cold re-initialization that outlasts the 300 ms grace window would miss the
            // cancel signal and make this check timing-dependent.
            val warm = eng.evaluateSymja("1+1", timeoutMsOverride = 60_000)
            checks += expect("engine ready before cancellation test", if (warm.ok) warm.result?.text else "ERROR", "2")
            var cancelOutcome: calces.math.EvalOutcome? = null
            val worker = Thread {
                cancelOutcome = eng.evaluateSymja("Pause[3]", timeoutMsOverride = 10_000)
            }.apply { isDaemon = true; start() }
            Thread.sleep(400)
            eng.cancelCurrent()
            worker.join(15_000)
            val co = cancelOutcome
            checks += check("cancellation returns promptly", co != null && !co.ok && co.cancelled, co?.error ?: "no outcome")
            val recovered2 = eng.evaluateSymja("3*3", timeoutMsOverride = 30_000)
            checks += expect("engine recovers after cancellation", if (recovered2.ok) recovered2.result?.text else "ERROR", "9")

            // ---- LaTeX rendering
            val renderer = LatexRenderer()
            val formulas = listOf(
                "\\frac{1}{2}",
                "\\sqrt{2}",
                "\\frac{\\pi}{4}",
                "2^{2} \\cdot 3^{2}",
                "1^{\\circ}30'0''",
                "x^{2}",
                "\\left| x \\right|",
                "\\binom{5}{2}",
                "\\sin\\left(30\\right)",
                "\\arcsin\\left(0.5\\right)",
                "\\sqrt{2}\\angle 45^{\\circ}",
                "\\infty",
                "\\overline{3}",
                "\\begin{pmatrix} 1 & 2 \\\\ 3 & 4 \\end{pmatrix}",
                "\\left\\lfloor 2.7\\right\\rfloor",
                "\\mathrm{atan2}\\left(1, 1\\right)",
                "\\log_{2}\\left(8\\right)",
            )
            val failedFormulas = ArrayList<String>()
            for (f in formulas) {
                val r = renderer.renderSync(f, 24f, 0xFF8FD3FF.toInt(), 1f, f)
                if (r !is LatexRender.Bitmap || r.widthPx <= 0 || r.heightPx <= 0) failedFormulas += f
            }
            checks += check("LaTeX renderer handles printer formula set", failedFormulas.isEmpty(), failedFormulas.joinToString(" | "))

            val one = renderer.renderSync("\\frac{1}{2}", 20f, 0xFF8FD3FF.toInt(), 1f, "1/2")
            val oneAgain = renderer.renderSync("\\frac{1}{2}", 20f, 0xFF8FD3FF.toInt(), 1f, "1/2")
            val two = renderer.renderSync("\\frac{1}{2}", 20f, 0xFF8FD3FF.toInt(), 2f, "1/2")
            checks += check("LaTeX bitmap", one is LatexRender.Bitmap && one.widthPx > 0 && one.heightPx > 0)
            checks += check("LaTeX cache hit", oneAgain === one && renderer.cacheHits >= 1, "hits=${renderer.cacheHits}")
            checks += check(
                "LaTeX HiDPI scale",
                one is LatexRender.Bitmap && two is LatexRender.Bitmap && two.heightPx > one.heightPx,
                "1x=${(one as? LatexRender.Bitmap)?.heightPx} 2x=${(two as? LatexRender.Bitmap)?.heightPx}",
            )
            val fallback = renderer.renderSync("\\notacommand{1}", 20f, 0xFF8FD3FF.toInt(), 1f, "fallback")
            checks += check("LaTeX ParseException fallback", fallback is LatexRender.Fallback && fallback.text == "fallback")

            // ---- result LaTeX renders through JLaTeXMath (produced by LatexPrinter)
            val resultCases = listOf(
                "1/2" to EvalConfig(),
                "sqrt(2)" to EvalConfig(),
                "2+3" to EvalConfig(),
                "(1+i)^2" to EvalConfig(),
                "(2+3*i)*(1-i)" to EvalConfig(),
                "1+i" to EvalConfig(outputFormat = OutputFormat.POLAR_COORDINATES),
                "12.5" to EvalConfig(outputFormat = OutputFormat.DMS),
                "7/3" to EvalConfig(outputFormat = OutputFormat.MIXED_FRACTION),
                "36" to EvalConfig(outputFormat = OutputFormat.FACTOR_INTEGER),
                "7/2" to EvalConfig(outputFormat = OutputFormat.DIV_MOD),
            )
            val resultLatex = resultCases.mapNotNull { (input, cfg) ->
                val out = eng.evaluate(Parser.parse(input), cfg)
                if (out.ok) out.result?.latex else null
            }
            var failedResultLatex = 0
            for (latex in resultLatex) {
                if (renderer.renderSync(latex, 28f, 0xFF8FD3FF.toInt(), 1f, latex) !is LatexRender.Bitmap) failedResultLatex++
            }
            checks += check("result LaTeX renders", failedResultLatex == 0, "${failedResultLatex}/${resultLatex.size} failed")

            // ================= Phase 2 checks =================
            fun evalVars(input: String, vars: Map<String, String>, cfg: EvalConfig = EvalConfig()): String {
                val o = eng.evaluate(Parser.parse(input, variables = vars.keys), cfg, vars)
                return if (o.ok) o.result?.text ?: "" else "ERROR: ${o.error}"
            }

            checks += check(
                "CalcWin mathematical helpers loaded",
                report.definitionsTotal >= 30 && report.definitionsFailed == 0,
                "${report.definitionsTotal} definitions, ${report.definitionsFailed} failed",
            )

            // ---- equations, calculus and analysis templates
            checks += expect("equation x^2=4", eval("x^2=4"), "x^2 = 4")
            checks += expect("equation 2+3=5", eval("2+3=5"), "True")
            checks += expect("solve(x^2=4, x)", eval("solve(x^2=4, x)"), "{{x -> -2}, {x -> 2}}")
            checks += expect("solve(x^2-4, x) assumes =0", eval("solve(x^2-4, x)"), "{{x -> -2}, {x -> 2}}")
            checks += expect("solve(2x+1=5, x)", eval("solve(2x+1=5, x)"), "{{x -> 2}}")
            checks += expect("d/dx(x^3, x)", eval("d/dx(x^3, x)"), "3*x^2")
            checks += expect("diff(x^3, x) alias", eval("diff(x^3, x)"), "3*x^2")
            checks += expect("d/dx(sin(x), x) RAD", eval("d/dx(sin(x), x)", EvalConfig(angleMode = AngleMode.RAD)), "cos(x)")
            checks += expect("integrate(x^2, x)", eval("integrate(x^2, x)"), "x^3/3")
            checks += expect("integrate(x^2, x, 0, 3)", eval("integrate(x^2, x, 0, 3)"), "9")
            checks += expect("integrate(sin(x), x) RAD", eval("integrate(sin(x), x)", EvalConfig(angleMode = AngleMode.RAD)), "-cos(x)")
            checks += expect("sum(k^2, k, 1, 5)", eval("sum(k^2, k, 1, 5)"), "55")
            checks += expect("product(k, k, 1, 5)", eval("product(k, k, 1, 5)"), "120")
            checks += expect("limit(1/x, x, ∞)", eval("limit(1/x, x, ∞)"), "0")
            checks += expect("limit(sin(x)/x, x, 0) RAD", eval("limit(sin(x)/x, x, 0)", EvalConfig(angleMode = AngleMode.RAD)), "1")
            checks += expect("nthroot(3, 8)", eval("nthroot(3, 8)"), "2")
            checks += expect("nthroot(3, -8)", eval("nthroot(3, -8)"), "-2")
            checks += expect("log(8, 2)", eval("log(8, 2)"), "3")
            checks += expect("log(100)", eval("log(100)"), "2")
            checks += expect("re(1+2i)", eval("re(1+2i)"), "1")
            checks += expect("im(1+2i)", eval("im(1+2i)"), "2")
            val polar30 = eval("2 ∠ 30") ?: ""
            checks += check("2 ∠ 30 DEG", polar30.contains("sqrt(3)") && polar30.contains("i"), polar30)
            checks += expect("2 ∠ 90 DEG", eval("2 ∠ 90"), "2*i")
            checks += expect("2 ∠ pi/2 RAD (no parens)", eval("2 ∠ pi/2", EvalConfig(angleMode = AngleMode.RAD)), "2*i")
            checks += expect("arg(1+i) RAD", eval("arg(1+i)", EvalConfig(angleMode = AngleMode.RAD)), "pi/4")

            // ---- BASE-N: bases, bit widths, literals, bitwise operators
            val hex8 = EvalConfig(calcType = CalcType.SYMBOLIC, baseN = BaseNConfig(NumBase.HEX, 8))
            val bin8 = EvalConfig(calcType = CalcType.SYMBOLIC, baseN = BaseNConfig(NumBase.BIN, 8))
            val oct8 = EvalConfig(calcType = CalcType.SYMBOLIC, baseN = BaseNConfig(NumBase.OCT, 8))
            val dec8 = EvalConfig(calcType = CalcType.SYMBOLIC, baseN = BaseNConfig(NumBase.DEC, 8))
            checks += expect("BASE-N 12 AND 10 (HEX8)", eval("12 AND 10", hex8), "08")
            checks += expect("BASE-N 12 OR 10 (HEX8)", eval("12 OR 10", hex8), "0E")
            checks += expect("BASE-N 12 XOR 10 (HEX8)", eval("12 XOR 10", hex8), "06")
            checks += expect("BASE-N 12 NAND 10 (HEX8)", eval("12 NAND 10", hex8), "F7")
            checks += expect("BASE-N 12 NOR 10 (HEX8)", eval("12 NOR 10", hex8), "F1")
            checks += expect("BASE-N NOT 0 (HEX8)", eval("NOT 0", hex8), "FF")
            checks += expect("BASE-N 0b1010 (HEX8)", eval("0b1010", hex8), "0A")
            checks += expect("BASE-N 0xFF (HEX8)", eval("0xFF", hex8), "FF")
            checks += expect("BASE-N 0b1010 (BIN8)", eval("0b1010", bin8), "0000 1010")
            checks += expect("BASE-N 255 (BIN8)", eval("255", bin8), "1111 1111")
            checks += expect("BASE-N 255 (OCT8)", eval("255", oct8), "377")
            checks += expect("BASE-N -1 (OCT8)", eval("-1", oct8), "377")
            checks += expect("BASE-N -1 (DEC8)", eval("-1", dec8), "255")
            checks += expect("base literals 0xFF + 0b1", eval("0xFF + 0b1"), "256")
            checks += expect("base literal 0o17", eval("0o17"), "15")
            checks += expect("bitwise in COMPUTE mode", eval("12 AND 10"), "8")
            checks += expect("BASE-N non-integer fallback", eval("1/2", hex8), "1/2")

            // ---- variable_store: matrix/vector persistence and operations
            val dbPath = dir.resolve("calces.db")
            val varRepo = VariableStoreRepository(dbPath)
            varRepo.saveMatrix("MatA", MatrixData(listOf(listOf("1", "2"), listOf("3", "4"))))
            varRepo.saveMatrix("MatB", MatrixData(listOf(listOf("1", "2"), listOf("2", "4"))))
            varRepo.saveVector("VecA", VectorData(listOf("3", "4")))
            varRepo.saveVector("VecB", VectorData(listOf("1", "2")))
            varRepo.saveVector("VecC", VectorData(listOf("1", "0", "0")))
            varRepo.saveVector("VecD", VectorData(listOf("0", "1", "0")))
            val mvVars = varRepo.toVariablesMap()
            checks += check(
                "variable_store round-trip (MatA..MatB, VecA..VecD)",
                varRepo.loadMatrix("MatA")?.toSymjaLiteral() == "{{1, 2}, {3, 4}}" &&
                    varRepo.loadVector("VecA")?.toSymjaLiteral() == "{3, 4}" &&
                    mvVars.size == 6 && varRepo.count() == 6,
                "vars=${mvVars.keys}",
            )
            checks += expect("MatA result", evalVars("MatA", mvVars), "{{1, 2}, {3, 4}}")
            checks += expect("det(MatA)", evalVars("det(MatA)", mvVars), "-2")
            checks += expect("transpose(MatA)", evalVars("transpose(MatA)", mvVars), "{{1, 3}, {2, 4}}")
            checks += expect("rank(MatA)", evalVars("rank(MatA)", mvVars), "2")
            checks += expect("trace(MatA)", evalVars("trace(MatA)", mvVars), "5")
            checks += expect("rowreduce(MatA)", evalVars("rowreduce(MatA)", mvVars), "{{1, 0}, {0, 1}}")
            val invA = evalVars("inv(MatA)", mvVars)
            checks += check("inv(MatA)", invA.contains("3/2") && invA.contains("-2"), invA)
            val eigA = evalVars("eigenvalues(MatA)", mvVars)
            checks += check("eigenvalues(MatA)", eigA.contains("sqrt(33)"), eigA)
            val eigVecA = evalVars("eigenvectors(MatA)", mvVars)
            checks += check("eigenvectors(MatA)", eigVecA.startsWith("{{") && !eigVecA.startsWith("ERROR"), eigVecA)
            val invB = evalVars("inv(MatB)", mvVars)
            checks += check("singular inverse reports an error", invB.startsWith("ERROR:") && invB.contains("singular"), invB)
            checks += expect("norm(VecA)", evalVars("norm(VecA)", mvVars), "5")
            checks += expect("normalize(VecA)", evalVars("normalize(VecA)", mvVars), "{3/5, 4/5}")
            checks += expect("dot(VecA, VecB)", evalVars("dot(VecA, VecB)", mvVars), "11")
            checks += expect("cross(VecC, VecD)", evalVars("cross(VecC, VecD)", mvVars), "{0, 0, 1}")

            // ---- STAT: $data injection, 1-Var/2-Var stats and regressions
            val statSvc = StatService(eng)
            fun statItem(res: StatResult?, pred: (String) -> Boolean): String? {
                res ?: return null
                res.items.firstOrNull { pred(it.label) }?.let { return it.text }
                val reg = res.regression ?: return null
                reg.coefficients.firstOrNull { pred(it.label) }?.let { return it.text }
                reg.correlation?.takeIf { pred(it.label) }?.let { return it.text }
                reg.rSquared?.takeIf { pred(it.label) }?.let { return it.text }
                return null
            }
            fun statNum(res: StatResult?, pred: (String) -> Boolean): Double? = statItem(res, pred)?.toDoubleOrNull()
            fun near(v: Double?, target: Double, tol: Double = 1e-7): Boolean = v != null && kotlin.math.abs(v - target) <= tol
            val oneRes = statSvc.compute(
                StatMode.ONE_VAR,
                listOf(StatRow("1"), StatRow("2"), StatRow("3"), StatRow("4"), StatRow("5")),
            )
            val or = oneRes.result
            checks += check(
                "STAT 1-Var mean/median/quartiles/min/max",
                or != null && near(statNum(or) { it.startsWith("Mean x") }, 3.0) &&
                    statNum(or) { it == "Median" } == 3.0 && statNum(or) { it == "Q1" } == 1.5 &&
                    statNum(or) { it == "Q3" } == 4.5 && statNum(or) { it == "Min x" } == 1.0 &&
                    statNum(or) { it == "Max x" } == 5.0,
                oneRes.error ?: or?.items?.joinToString("; ") { "${it.label}=${it.text}" } ?: "",
            )
            checks += check(
                "STAT 1-Var std dev/variance",
                or != null && near(statNum(or) { it.startsWith("Population") && it.contains("σ") && !it.contains("²") }, 1.4142135623730951) &&
                    near(statNum(or) { it.startsWith("Population") && it.contains("²") }, 2.0) &&
                    near(statNum(or) { it.startsWith("Sample s") && !it.contains("²") }, 1.5811388300841898) &&
                    near(statNum(or) { it.startsWith("Sample s") && it.contains("²") }, 2.5),
                oneRes.error ?: or?.items?.joinToString("; ") { "${it.label}=${it.text}" } ?: "",
            )
            val freqRes = statSvc.compute(StatMode.ONE_VAR, listOf(StatRow("1", freq = "2"), StatRow("3", freq = "1")))
            checks += check(
                "STAT frequency expansion",
                freqRes.result?.expandedCount == 3 && near(statNum(freqRes.result) { it.startsWith("Mean x") }, 5.0 / 3.0),
                freqRes.error ?: "n=${freqRes.result?.expandedCount} mean=${statNum(freqRes.result) { it.startsWith("Mean x") }}",
            )
            val linRes = statSvc.compute(
                StatMode.LINEAR,
                listOf(StatRow("1", "3"), StatRow("2", "5"), StatRow("3", "7"), StatRow("4", "9")),
            )
            val lr = linRes.result
            checks += check(
                "STAT linear regression",
                lr != null && near(statNum(lr) { it.startsWith("Slope") }, 2.0) &&
                    near(statNum(lr) { it.startsWith("Intercept") }, 1.0) &&
                    lr.regression?.modelText?.contains("x") == true &&
                    near(lr.regression?.rSquared?.text?.toDoubleOrNull(), 1.0),
                linRes.error ?: "model=${lr?.regression?.modelText} r2=${lr?.regression?.rSquared?.text}",
            )
            val quadRes = statSvc.compute(
                StatMode.QUADRATIC,
                listOf(StatRow("1", "6"), StatRow("2", "11"), StatRow("3", "18"), StatRow("4", "27")),
            )
            val qr = quadRes.result
            checks += check(
                "STAT quadratic regression",
                qr != null && near(statNum(qr) { it.startsWith("Constant") }, 3.0) &&
                    near(statNum(qr) { it.startsWith("x coefficient") }, 2.0) &&
                    near(statNum(qr) { it.startsWith("x² coefficient") }, 1.0) &&
                    qr.regression?.modelText?.contains("x^2") == true,
                quadRes.error ?: "model=${qr?.regression?.modelText}",
            )
            checks += check("STAT rejects empty data", !statSvc.compute(StatMode.ONE_VAR, emptyList()).ok)

            // ---- TABLE: generation, angle mode and CSV
            val tbl = TableService(eng).generate("x^2", "2x", "1", "5", "1", EvalConfig())
            val tr = tbl.result
            checks += check(
                "TABLE rows + CSV (x^2, 2x)",
                tbl.ok && tr != null && tr.rows.size == 5 &&
                    tr.rows.map { it.f.text } == listOf("1", "4", "9", "16", "25") &&
                    tr.rows.map { it.g?.text } == listOf("2", "4", "6", "8", "10") &&
                    tr.csv.startsWith("x,f(x),g(x)") && tr.csv.contains("5,25,10"),
                tbl.error ?: (tr?.rows?.joinToString("; ") { "${it.x.text}:${it.f.text}" } ?: ""),
            )
            val tblDeg = TableService(eng).generate("sin(x)", null, "30", "30", "1", EvalConfig())
            checks += check(
                "TABLE sin(30) DEG = 1/2",
                tblDeg.result?.rows?.firstOrNull()?.f?.text == "1/2",
                tblDeg.error ?: tblDeg.result?.rows?.firstOrNull()?.f?.text ?: "",
            )
            checks += check("TABLE rejects zero step", !TableService(eng).generate("x", null, "1", "5", "0", EvalConfig()).ok)

            // ---- Expression Details
            val details = DetailsEngine(eng)
            val dPoly = details.build(Parser.parse("x^2-4"), "x^2-4", EvalConfig())
            val dSections = dPoly.report?.sections?.associateBy { it.id }
            checks += check(
                "Details polynomial preset/sections",
                dPoly.ok && dPoly.report?.preset == DetailsPreset.POLYNOMIAL &&
                    listOf("result", "alternate", "derivative", "integral", "limit", "solve").all { dSections?.containsKey(it) == true },
                dPoly.error ?: dPoly.report?.sections?.joinToString { it.id } ?: "",
            )
            checks += check(
                "Details polynomial contents (Factor, D, Solve, Limit)",
                dSections?.get("alternate")?.items?.any { it.text.contains("x") && it.text.contains("2") } == true &&
                    dSections["derivative"]?.items?.any { it.text == "2*x" } == true &&
                    dSections["solve"]?.items?.map { it.text }?.toSet() == setOf("x = -2", "x = 2") &&
                    dSections["limit"]?.items?.any { it.text == "∞" } == true,
                dSections?.get("solve")?.items?.joinToString { it.text } ?: "",
            )
            val dEq = details.build(Parser.parse("x^2=4"), "x^2=4", EvalConfig())
            checks += check(
                "Details equation solve",
                dEq.report?.preset == DetailsPreset.EQUATION &&
                    dEq.report?.sections?.firstOrNull { it.id == "solve" }?.items?.map { it.text }?.toSet() == setOf("x = -2", "x = 2"),
                dEq.error ?: dEq.report?.sections?.joinToString { it.id } ?: "",
            )
            val dNum = details.build(Parser.parse("36"), "36", EvalConfig())
            val nt = dNum.report?.sections?.firstOrNull { it.id == "numberTheory" }?.items.orEmpty()
            checks += check(
                "Details number theory (36)",
                dNum.report?.preset == DetailsPreset.NUMBER &&
                    nt.any { it.label == "Prime factorization" && it.text == "2^2 * 3^2" } &&
                    nt.any { it.label == "Divisors" && it.text == "{1, 2, 3, 4, 6, 9, 12, 18, 36}" } &&
                    nt.any { it.label == "Binary (BIN)" && it.text == "100100" } &&
                    nt.any { it.label == "Octal (OCT)" && it.text == "44" } &&
                    nt.any { it.label == "Hexadecimal (HEX)" && it.text == "24" } &&
                    nt.any { it.label == "Roman numeral" && it.text == "XXXVI" },
                dNum.error ?: nt.joinToString { "${it.label}=${it.text}" },
            )
            val dCx = details.build(Parser.parse("1+i"), "1+i", EvalConfig())
            val cxItems = dCx.report?.sections?.firstOrNull { it.id == "complex" }?.items.orEmpty()
            checks += check(
                "Details complex components",
                dCx.report?.preset == DetailsPreset.COMPLEX &&
                    cxItems.any { it.label == "Real part" && it.text == "1" } &&
                    cxItems.any { it.label == "Imaginary part" && it.text == "1" } &&
                    cxItems.any { it.label.startsWith("Argument") && it.text == "45" } &&
                    cxItems.any { it.label == "Conjugate" && it.text == "1 - i" } &&
                    cxItems.any { it.label.startsWith("Polar form") },
                dCx.error ?: cxItems.joinToString { "${it.label}=${it.text}" },
            )
            val dMat = details.build(Parser.parse("MatA", variables = mvVars.keys), "MatA", EvalConfig(), mvVars)
            val matItems = dMat.report?.sections?.firstOrNull { it.id == "properties" }?.items.orEmpty()
            checks += check(
                "Details matrix properties",
                dMat.report?.preset == DetailsPreset.MATRIX &&
                    listOf("Dimensions", "Determinant", "Trace", "Rank", "Inverse", "RREF", "Eigenvalues", "Eigenvectors").all { l -> matItems.any { it.label == l } } &&
                    matItems.any { it.label == "Determinant" && it.text == "-2" } &&
                    matItems.any { it.label == "Rank" && it.text == "2" } &&
                    matItems.any { it.label == "Inverse" && it.text.contains("3/2") },
                dMat.error ?: matItems.joinToString { "${it.label}=${it.text}" },
            )
            val dBad = details.build(Parser.parse("MatB", variables = mvVars.keys), "MatB", EvalConfig(), mvVars)
            checks += check(
                "Details singular matrix omits inverse",
                dBad.report?.sections?.firstOrNull { it.id == "properties" }?.items?.none { it.label == "Inverse" } == true,
                dBad.error ?: dBad.report?.sections?.firstOrNull { it.id == "properties" }?.items?.joinToString { it.label } ?: "",
            )
            val dVec = details.build(Parser.parse("VecA", variables = mvVars.keys), "VecA", EvalConfig(), mvVars)
            val vecItems = dVec.report?.sections?.firstOrNull { it.id == "properties" }?.items.orEmpty()
            checks += check(
                "Details vector properties",
                dVec.report?.preset == DetailsPreset.VECTOR &&
                    vecItems.any { it.label == "Norm" && it.text == "5" } &&
                    vecItems.any { it.label == "Normalized" && it.text == "{3/5, 4/5}" },
                dVec.error ?: vecItems.joinToString { "${it.label}=${it.text}" },
            )
            val dSolve = details.build(Parser.parse("solve(x^2=4, x)"), "solve(x^2=4, x)", EvalConfig())
            checks += check(
                "Details of solve(...) result",
                dSolve.ok && dSolve.report?.preset == DetailsPreset.EQUATION &&
                    dSolve.report?.sections?.firstOrNull()?.items?.map { it.text }?.toSet() == setOf("x = -2", "x = 2"),
                dSolve.error ?: dSolve.report?.sections?.firstOrNull()?.items?.joinToString { it.text } ?: "",
            )
            var detailsLatexFailed = 0
            var detailsLatexTotal = 0
            for (d in listOf(dPoly, dEq, dNum, dCx, dMat, dVec, dSolve)) {
                d.report?.sections?.forEach { section ->
                    section.items.forEach { item ->
                        detailsLatexTotal++
                        if (renderer.renderSync(item.latex, 19f, 0xFF8FD3FF.toInt(), 1f, item.text) !is LatexRender.Bitmap) detailsLatexFailed++
                    }
                }
            }
            checks += check("details LaTeX renders through JLaTeXMath", detailsLatexTotal > 0 && detailsLatexFailed == 0, "$detailsLatexFailed/$detailsLatexTotal failed")

            // ---- Units and scientific constants
            val units = UnitConverter.loadDefault()
            val inCm = units.all().first { it.id == "in_to_cm" }
            val fToC = units.all().first { it.id == "f_to_c" }
            val cToF = units.all().first { it.id == "c_to_f" }
            checks += check(
                "unit converter 40 entries / standard groups / unique ids",
                units.all().size == 40 &&
                    units.categories().toSet() == setOf("Length", "Area", "Volume", "Mass", "Speed", "Pressure", "Energy", "Temperature") &&
                    units.all().map { it.id }.distinct().size == units.all().size,
                "${units.all().size} entries, ${units.categories().size} groups",
            )
            checks += check("unit converter 1 in → 127/50 cm", units.convert(inCm, Rational.ONE).toString() == "127/50", units.convert(inCm, Rational.ONE).toString())
            checks += check(
                "unit converter temperature formulas",
                units.convert(fToC, Rational.of(32)).toString() == "0" &&
                    units.convert(cToF, Rational.of(100)).toString() == "212" &&
                    units.convert(fToC, Rational.of(-40)).toString() == "-40" &&
                    units.convert(cToF, Rational.of(-40)).toString() == "-40",
                "32°F=${units.convert(fToC, Rational.of(32))}, 100°C=${units.convert(cToF, Rational.of(100))}",
            )
            checks += check("unit converter search 'gallon'", units.search("gallon").size == 4, "${units.search("gallon").size} matches")
            val consts = ScientificConstants.loadDefault()
            checks += check(
                "scientific constants 40 entries / clean units / safe symbols",
                consts.all().size == 40 && consts.all().none { it.cleanUnit.contains("<") } &&
                    consts.bySymbol("µN")?.cleanUnit == "J T^-1" && consts.bySymbol("C₀")?.cleanUnit == "m s^-1" &&
                    consts.toVariablesMap().size == 40 && consts.all().map { it.safeSymbol }.distinct().size == 40,
                "${consts.all().size} constants, ${consts.toVariablesMap().size} variables",
            )
            val mpVal = evalVars("mp", consts.toVariablesMap())
            checks += check("constant symbol mp evaluates", mpVal.contains("1.6726"), mpVal)
            checks += expect("constant symbol c_0 evaluates", evalVars("c_0", consts.toVariablesMap()), "299792458")

            // ---- user functions: seed, validate, save/register, update, delete
            val ufRepo = UserFunctionsRepository(dbPath)
            val seededNow = ufRepo.seedDefaults()
            val ufSvc = UserFunctionService(eng, ufRepo)
            eng.setUserDefinitions(ufRepo.list().map { it.symjaDefinition() })
            checks += check(
                "user_functions seed Hypot(x, y) = Sqrt(x^2 + y^2)",
                seededNow && ufRepo.list().size == 1 && ufRepo.list()[0].symjaDefinition() == "Hypot[x_, y_] := Sqrt(x^2 + y^2)",
                ufRepo.list().joinToString { it.symjaDefinition() },
            )
            checks += expect("seeded Hypot(3,4) evaluates to 5", eval("Hypot(3,4)"), "5")
            val savedF = ufSvc.save(UserFunction(name = "f", params = listOf("x"), expression = "x^2+1"))
            val f3 = eng.evaluate(Parser.parse("f(3)", userFunctions = setOf("f")), EvalConfig())
            checks += check(
                "user function save + registration f(3) = 10",
                savedF.ok && f3.ok && f3.result?.text == "10",
                savedF.error ?: (f3.error ?: f3.result?.text ?: ""),
            )
            val updatedF = savedF.function?.let { ufSvc.save(it.copy(expression = "2*x")) }
            val f3b = eng.evaluate(Parser.parse("f(3)", userFunctions = setOf("f")), EvalConfig())
            checks += check(
                "user function update f(3) = 6",
                updatedF?.ok == true && f3b.result?.text == "6",
                updatedF?.error ?: (f3b.result?.text ?: ""),
            )
            val badName = ufSvc.validate(UserFunction(name = "1bad", params = listOf("x"), expression = "x"))
            val badExpr = ufSvc.validate(UserFunction(name = "good", params = listOf("x"), expression = "x +"))
            val reservedName = ufSvc.validate(UserFunction(name = "sin", params = listOf("x"), expression = "x"))
            val protectedName = ufSvc.validate(UserFunction(name = "Area", params = listOf("w", "h"), expression = "w*h"))
            checks += check(
                "user function validation rejects bad/protected input",
                !badName.ok && !badExpr.ok && !reservedName.ok && !protectedName.ok &&
                    protectedName.error?.contains("protected") == true,
                "${badName.error} | ${badExpr.error} | ${reservedName.error} | ${protectedName.error}",
            )
            val fRow = ufRepo.findByName("f")
            val deletedF = fRow != null && ufSvc.delete(fRow.id)
            val f3c = eng.evaluate(Parser.parse("f(3)", userFunctions = setOf("f")), EvalConfig())
            checks += check(
                "user function delete clears f(3)",
                deletedF && ufRepo.findByName("f") == null && (f3c.error != null || f3c.result?.text != "10"),
                f3c.result?.text ?: f3c.error ?: "",
            )

            // ---- Phase 2 LaTeX surface renders through JLaTeXMath
            val p2Formulas = listOf(
                "\\frac{d}{dx}\\left(x^{3}\\right)",
                "\\int_{0}^{3} x^{2}\\,dx",
                "\\sum_{k=1}^{5} k^{2}",
                "\\prod_{k=1}^{5} k",
                "\\lim_{x \\to \\infty} \\frac{1}{x}",
                "\\sqrt[3]{8}",
                "\\left\\{\\left\\{x \\to -2\\right\\}, \\left\\{x \\to 2\\right\\}\\right\\}",
                "\\mathtt{1111\\ 1111}",
                "2\\angle 30",
                "2\\ \\mathrm{AND}\\ 10",
                "\\mathrm{solve}\\left(x^{2} = 4, x\\right)",
                "\\det\\left(\\begin{pmatrix} 1 & 2 \\\\ 3 & 4 \\end{pmatrix}\\right)",
                "\\mathrm{inv}\\left(\\begin{pmatrix} 1 & 2 \\\\ 3 & 4 \\end{pmatrix}\\right)",
                "\\mathrm{NOT}\\ 0",
                "\\left\\{x \\to -2\\right\\}",
            )
            val failedP2Formulas = p2Formulas.filter { f ->
                renderer.renderSync(f, 24f, 0xFF8FD3FF.toInt(), 1f, f) !is LatexRender.Bitmap
            }
            checks += check("Phase 2 LaTeX formula surface renders", failedP2Formulas.isEmpty(), failedP2Formulas.joinToString(" | "))

            val p2ResultCases = listOf(
                "solve(x^2=4, x)" to EvalConfig(),
                "d/dx(x^3, x)" to EvalConfig(),
                "integrate(x^2, x, 0, 3)" to EvalConfig(),
                "sum(k^2, k, 1, 5)" to EvalConfig(),
                "nthroot(3, 8)" to EvalConfig(),
                "2 ∠ 30" to EvalConfig(),
                "limit(1/x, x, ∞)" to EvalConfig(),
                "12 AND 10" to hex8,
                "0b1010" to bin8,
                "36" to EvalConfig(),
            )
            var failedP2ResultLatex = 0
            var p2ResultCount = 0
            for ((input, cfg) in p2ResultCases) {
                val out = eng.evaluate(Parser.parse(input), cfg)
                val latex = out.result?.latex ?: continue
                p2ResultCount++
                if (renderer.renderSync(latex, 28f, 0xFF8FD3FF.toInt(), 1f, latex) !is LatexRender.Bitmap) failedP2ResultLatex++
            }
            checks += check("Phase 2 result LaTeX renders", p2ResultCount == p2ResultCases.size && failedP2ResultLatex == 0, "$failedP2ResultLatex/$p2ResultCount failed")

            // ================= Phase 3: graphing, scripting, 2D editor =================
            val graphRepo = GraphWorkspacesRepository(dbPath)
            val gSeedFirst = runCatching { graphRepo.seedDefaults() }.getOrDefault(false)
            val gSeedAgain = runCatching { graphRepo.seedDefaults() }.getOrDefault(true)
            val gNames = graphRepo.list().map { it.name }
            checks += check(
                "graph workspaces seeded Graph1..Graph3",
                gSeedFirst && !gSeedAgain && gNames.containsAll(listOf("Graph1", "Graph2", "Graph3")),
                gNames.joinToString(","),
            )
            val gSchemaOk = runCatching {
                DriverManager.getConnection("jdbc:sqlite:${dbPath.toAbsolutePath()}").use { c ->
                    val names = HashSet<String>()
                    c.createStatement().use { st ->
                        st.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { rs ->
                            while (rs.next()) names += rs.getString(1)
                        }
                    }
                    val versions = ArrayList<Int>()
                    c.createStatement().use { st ->
                        st.executeQuery("SELECT version FROM schema_migrations ORDER BY version").use { rs ->
                            while (rs.next()) versions += rs.getInt(1)
                        }
                    }
                    names.containsAll(listOf("graph_workspaces", "graph_items")) && versions == listOf(1, 2, 3)
                }
            }.getOrDefault(false)
            checks += check("migration 3: graph tables + schema_migrations [1,2,3]", gSchemaOk, "")

            val gCrudOk = runCatching {
                val created = graphRepo.create("P3 Headless WS")
                val item = GraphItem(id = "c1", kind = GraphItemKind.CARTESIAN, expression = "x^2", name = "f")
                val saved = graphRepo.save(created.copy(view = created.view.copy(maxX = 7.5), items = listOf(item)))
                val loaded = graphRepo.get(saved.id!!)
                val renamed = graphRepo.rename(saved.id, "P3 Headless Renamed")
                val found = graphRepo.findByName("P3 Headless Renamed")
                val deleted = graphRepo.delete(saved.id)
                loaded != null && loaded.drawableItems().size == 1 &&
                    loaded.drawableItems()[0].expression == "x^2" && loaded.settingsItem() != null &&
                    loaded.view.maxX == 7.5 && renamed && found != null && deleted &&
                    graphRepo.findByName("P3 Headless Renamed") == null
            }.getOrDefault(false)
            checks += check("graph workspace create/save/load/rename/delete", gCrudOk, "")

            val graphEngine = GraphEngine(eng)
            val g1 = graphRepo.findByName("Graph1")
            val g1Scene = g1?.let { graphEngine.sampleWorkspace(it, samples = 160) }
            checks += check(
                "Graph1 default scene samples curves + analysis markers",
                g1Scene != null && g1Scene.curves.size >= 2 && g1Scene.markers.isNotEmpty() && g1Scene.errors.isEmpty(),
                "curves=${g1Scene?.curves?.size} markers=${g1Scene?.markers?.size} errors=${g1Scene?.errors?.size}",
            )

            val gVp = GraphViewport()
            val asym = graphEngine.sampleCartesian(
                GraphItem(id = "asym", kind = GraphItemKind.CARTESIAN, expression = "1/x"), gVp, samples = 240,
            )
            val asymSegs = asym.segments
            val asymSplit = asymSegs.size >= 2 &&
                asymSegs.any { seg -> seg.isNotEmpty() && seg.all { it.x < 0.0 } } &&
                asymSegs.any { seg -> seg.isNotEmpty() && seg.all { it.x > 0.0 } } &&
                asymSegs.none { seg -> seg.any { it.x < 0.0 } && seg.any { it.x > 0.0 } }
            checks += check("1/x sampling splits at the asymptote (no bridging segment)", asymSplit, "segments=${asymSegs.size}")

            val polar = graphEngine.samplePolar(
                GraphItem(id = "pol", kind = GraphItemKind.POLAR, expression = "2*cos(3t)"), gVp,
            )
            val par = graphEngine.sampleParametric(
                GraphItem(id = "par", kind = GraphItemKind.PARAMETRIC, expression = "cos(t)", expression2 = "sin(t)"), gVp,
            )
            val imp = graphEngine.sampleImplicit(
                GraphItem(id = "imp", kind = GraphItemKind.IMPLICIT, expression = "x^2+y^2-4"), gVp,
            )
            val polarPts = polar.segments.flatten()
            val parPts = par.segments.flatten()
            val impPts = imp.segments.flatten()
            checks += check(
                "polar rose 2*cos(3t) samples",
                polar.error == null && polarPts.size >= 100 && polarPts.any { it.x < -1.0 } && polarPts.any { it.x > 1.0 },
                "points=${polarPts.size} error=${polar.error}",
            )
            checks += check(
                "parametric circle samples on the unit circle",
                par.error == null && parPts.size >= 100 && parPts.all { kotlin.math.abs(it.x * it.x + it.y * it.y - 1.0) < 1e-6 },
                "points=${parPts.size} error=${par.error}",
            )
            checks += check(
                "implicit circle x^2+y^2-4 marching-squares contour",
                imp.error == null && impPts.isNotEmpty() && impPts.any { kotlin.math.abs(it.x * it.x + it.y * it.y - 4.0) < 0.3 },
                "points=${impPts.size} segments=${imp.segments.size} error=${imp.error}",
            )

            val linePlot = graphEngine.sampleLine(GraphItem(id = "ln", kind = GraphItemKind.LINE, slope = 2.0, yIntersect = 1.0), gVp)
            val histPlot = graphEngine.sampleHistogram(
                GraphItem(id = "hist", kind = GraphItemKind.HISTOGRAM, values = listOf(1.0, 2.0, 2.0, 3.0, 4.0, 5.0), freqs = listOf(1.0, 2.0, 1.0, 1.0, 2.0)),
            )
            val boxPlot = graphEngine.sampleBoxplot(
                GraphItem(id = "box", kind = GraphItemKind.BOXPLOT, values = listOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 100.0)),
            )
            val boxStats = boxPlot.stats
            checks += check(
                "line/histogram/boxplot geometry",
                linePlot.error == null && linePlot.slope == 2.0 && linePlot.yIntercept == 1.0 &&
                    histPlot.error == null && histPlot.bars.size >= 2 && histPlot.bars.all { it.y1 > it.y0 } &&
                    boxStats != null && boxStats.count == 7 && boxStats.median == 4.0 && boxStats.outliers.contains(100.0),
                "bars=${histPlot.bars.size} boxCount=${boxStats?.count} outliers=${boxStats?.outliers}",
            )

            val roots = GraphAnalysis.findRoots({ x -> x * x - 4.0 }, -5.0, 5.0)
            val extrema = GraphAnalysis.findExtrema({ x -> x * x * x - 3.0 * x }, -3.0, 3.0)
            val crossings = GraphAnalysis.findIntersections({ x -> x }, { x -> x * x }, -2.0, 3.0)
            val inflections = GraphAnalysis.findInflections({ x -> x * x * x }, -2.0, 2.0)
            fun nearAll(actual: List<Double>, expected: List<Double>, tol: Double = 1e-3): Boolean =
                actual.size == expected.size && expected.all { e -> actual.any { a -> kotlin.math.abs(a - e) <= tol } }
            val extremaOk = extrema.size == 2 &&
                extrema.any { it.kind == MarkerKind.MIN && kotlin.math.abs(it.x - 1.0) < 1e-3 } &&
                extrema.any { it.kind == MarkerKind.MAX && kotlin.math.abs(it.x + 1.0) < 1e-3 }
            checks += check(
                "numeric solvers: roots, extrema, intersections, inflections",
                nearAll(roots, listOf(-2.0, 2.0)) && extremaOk && nearAll(crossings, listOf(0.0, 1.0)) && nearAll(inflections, listOf(0.0)),
                "roots=$roots extrema=${extrema.map { "${it.kind}@${it.x}" }} intersections=$crossings inflections=$inflections",
            )

            val gXml = g1?.let { GraphXml.export(it) }.orEmpty()
            val gXmlImported = GraphXml.import(gXml)
            val gXmlRoundTrip = g1 != null && gXmlImported.ok && gXmlImported.workspace?.items?.size == g1.items.size &&
                gXmlImported.workspace?.view?.minX == g1.view.minX && gXmlImported.workspace?.view?.maxX == g1.view.maxX &&
                gXml.contains("<document") && gXml.contains("<cartesian") && gXml.contains("function=")
            checks += check("workspace XML <document> export/import round-trip", gXmlRoundTrip, "bytes=${gXml.length} errors=${gXmlImported.errors.size}")
            val gXmlViaRepo = runCatching {
                val exported = g1?.id?.let { graphRepo.exportXml(it) }
                val imported = exported?.let { graphRepo.importXml("P3 Imported Graph", it) }
                imported != null && imported.ok && graphRepo.findByName("P3 Imported Graph") != null
            }.getOrDefault(false)
            checks += check("workspace XML export/import through the repository", gXmlViaRepo, "")

            val pngBytes = runCatching {
                g1?.let { GraphPng.render(it, graphEngine, widthPx = 640, heightPx = 400) }
            }.getOrNull() ?: ByteArray(0)
            val pngSignature = pngBytes.size > 24 &&
                pngBytes[0] == 0x89.toByte() && pngBytes[1] == 0x50.toByte() && pngBytes[2] == 0x4E.toByte() && pngBytes[3] == 0x47.toByte()
            val pngWidth = if (pngSignature) ((pngBytes[16].toInt() and 0xFF) shl 24) or ((pngBytes[17].toInt() and 0xFF) shl 16) or
                ((pngBytes[18].toInt() and 0xFF) shl 8) or (pngBytes[19].toInt() and 0xFF) else 0
            val pngHeight = if (pngSignature) ((pngBytes[20].toInt() and 0xFF) shl 24) or ((pngBytes[21].toInt() and 0xFF) shl 16) or
                ((pngBytes[22].toInt() and 0xFF) shl 8) or (pngBytes[23].toInt() and 0xFF) else 0
            checks += check("graph PNG export (signature, 640x400, non-trivial payload)", pngSignature && pngWidth == 640 && pngHeight == 400 && pngBytes.size > 5000, "bytes=${pngBytes.size} ${pngWidth}x${pngHeight}")

            // ---- scripting
            val p3Script = ScriptEngine(eng)
            val sRun = p3Script.run("1 + 2\nPrint[\"hello\"]\nFor[i = 1, i <= 3, i++, Print[i]]\na = 5; a*2")
            val sPrints = sRun.outputs.filter { it.kind == ScriptOutput.Kind.PRINT }.map { it.text }
            val sResults = sRun.outputs.filter { it.kind == ScriptOutput.Kind.RESULT }.map { it.text }
            checks += check(
                "script run: results, Print capture inside a loop, suppressed assignment",
                sRun.ok && sResults == listOf("3", "10") && sPrints == listOf("hello", "1", "2", "3") && sRun.statements == 5,
                "results=$sResults prints=$sPrints statements=${sRun.statements}",
            )
            val sSolve = p3Script.run("Solve[x^2 == 4, x]")
            val sSolveOut = sSolve.outputs.firstOrNull { it.kind == ScriptOutput.Kind.RESULT }
            checks += check(
                "script CAS result carries LaTeX (Solve)",
                sSolve.ok && sSolveOut != null && !sSolveOut.latex.isNullOrBlank() && sSolveOut.text.contains("x"),
                "text=${sSolveOut?.text}",
            )
            val ufReg = eng.registerUserFunction("P3Sq[x_] := x^2 + 1")
            val sUser = p3Script.run("P3Sq[3]")
            val sUserOut = sUser.outputs.firstOrNull { it.kind == ScriptOutput.Kind.RESULT }
            runCatching { eng.unregisterUserFunction("P3Sq") }
            checks += check(
                "scripts see saved/registered user functions",
                ufReg.ok && sUser.ok && sUserOut?.text == "10",
                "register=${ufReg.ok} result=${sUserOut?.text} error=${sUser.error}",
            )

            val sIter = p3Script.run("Do[Null, {20000}]", iterationLimit = 10_000)
            val sRecover1 = p3Script.run("2 + 3")
            checks += check(
                "iteration limit enforced + engine recovers",
                !sIter.ok && (sIter.error ?: "").contains("iteration limit", ignoreCase = true) &&
                    sRecover1.ok && sRecover1.outputs.any { it.kind == ScriptOutput.Kind.RESULT && it.text == "5" },
                "error=${sIter.error}",
            )
            val sRec = p3Script.run("rec[x_] := rec[x]\nrec[1]", timeoutMs = 20_000)
            val sRecover2 = p3Script.run("4 + 5")
            checks += check(
                "recursion limit enforced + engine recovers",
                !sRec.ok && !sRec.error.isNullOrBlank() && sRecover2.ok && sRecover2.outputs.any { it.text == "9" },
                "error=${sRec.error}",
            )

            // warm up before timing-sensitive checks
            val sWarm = p3Script.run("1 + 1", timeoutMs = 60_000)
            val sTimeout = p3Script.run("Pause[3]", timeoutMs = 500)
            val sRecover3 = p3Script.run("6 + 7")
            checks += check(
                "script timeout stops the run + engine recovers",
                sWarm.ok && !sTimeout.ok && sTimeout.timedOut && sRecover3.ok && sRecover3.outputs.any { it.text == "13" },
                "timedOut=${sTimeout.timedOut} error=${sTimeout.error}",
            )
            var sCancelResult: ScriptRunResult? = null
            val sWorker = Thread {
                sCancelResult = p3Script.run("Pause[5]", timeoutMs = 10_000)
            }.apply { isDaemon = true; start() }
            Thread.sleep(450)
            p3Script.cancel()
            sWorker.join(15_000)
            val sAfterCancel = p3Script.run("8 + 9")
            val sCancel = sCancelResult
            checks += check(
                "script cancellation returns promptly + engine recovers",
                sCancel != null && !sCancel.ok && sCancel.cancelled && sAfterCancel.ok && sAfterCancel.outputs.any { it.text == "17" },
                "cancelled=${sCancel?.cancelled} error=${sCancel?.error}",
            )

            val hCode = "f[x_] := Sin[x] + 2 (* note *)\nIf[f[1] > 0, Print[\"hi; there\"]]"
            val hSpans = ScriptSyntax.highlight(hCode)
            val stylesSeen = hSpans.map { it.style }.toSet()
            val validSpans = hSpans.isNotEmpty() && hSpans.zipWithNext().all { (a, b) -> a.end <= b.start } &&
                hSpans.all { it.start in 0..hCode.length && it.end in it.start..hCode.length } &&
                stylesSeen.containsAll(listOf(ScriptTokenStyle.KEYWORD, ScriptTokenStyle.BUILTIN, ScriptTokenStyle.NUMBER, ScriptTokenStyle.STRING, ScriptTokenStyle.COMMENT))
            checks += check(
                "script syntax highlighter tokenizes keywords/builtins/numbers/strings/comments",
                validSpans && ScriptPalette.ALL.map { it.name } == listOf("Light", "Dark", "Monokai"),
                "spans=${hSpans.size} styles=${stylesSeen.map { it.name }}",
            )
            val scriptFile = dir.resolve("p3-check.wl")
            val sFileOk = runCatching {
                ScriptFiles.write(scriptFile, "Print[\"file-ok\"]\n")
                ScriptFiles.isScriptFile("a.wl") && ScriptFiles.isScriptFile("A.TXT") && !ScriptFiles.isScriptFile("a.png") &&
                    ScriptFiles.read(scriptFile) == "Print[\"file-ok\"]\n"
            }.getOrDefault(false)
            checks += check("script file helpers (.wl/.txt round-trip)", sFileOk, "")

            // ---- interactive 2D editor
            val edEmpty = TwoDEditor()
            checks += check("2D editor reports unfilled placeholders", edEmpty.toAst() == null && !edEmpty.validationError().isNullOrBlank(), edEmpty.validationError() ?: "")
            val fracEd = TwoDEditor()
            fracEd.insertText("1")
            fracEd.applyTemplate(TwoDTemplate.FRACTION)
            fracEd.insertText("2")
            val fracText = fracEd.toText()
            val fracAst = fracEd.toAst()
            val fracEval = fracAst?.let { eng.evaluate(it, EvalConfig()) }
            checks += check(
                "2D fraction: (1)/(2), Parser round-trip, evaluates to 1/2",
                fracText == "(1)/(2)" && fracAst != null && Parser.parse(fracText) == fracAst &&
                    fracEval?.ok == true && fracEval.result?.text == "1/2",
                "text=$fracText eval=${fracEval?.result?.text} err=${fracEval?.error}",
            )
            val measure: (String, Float) -> Pair<Float, Float> = { s, fs -> (s.length * 0.55f * fs) to (fs * 1.25f) }
            val fracLay = fracEd.layout(measure, 20f)
            val layInside = fracLay.width > 0f && fracLay.height > 0f && fracLay.slots.all { s ->
                s.x >= -0.01f && s.y >= -0.01f && s.x + s.width <= fracLay.width + 0.01f && s.y + s.height <= fracLay.height + 0.01f
            }
            val layOverlap = fracLay.slots.indices.any { i ->
                (i + 1 until fracLay.slots.size).any { j ->
                    val a = fracLay.slots[i]
                    val b = fracLay.slots[j]
                    a.x < b.x + b.width - 0.01f && b.x < a.x + a.width - 0.01f && a.y < b.y + b.height - 0.01f && b.y < a.y + a.height - 0.01f
                }
            }
            val numSlot = fracLay.slots.firstOrNull { it.text == "1" }
            val denSlot = fracLay.slots.firstOrNull { it.text == "2" }
            checks += check(
                "2D layout bounds: slots inside root, non-overlapping, numerator above denominator",
                layInside && !layOverlap && numSlot != null && denSlot != null && numSlot.y + numSlot.height <= denSlot.y + 0.5f,
                "size=${fracLay.width}x${fracLay.height} slots=${fracLay.slots.size}",
            )
            val clickTarget = denSlot
            val clickOk = clickTarget != null && fracEd.focusAt(fracLay, clickTarget.x + clickTarget.width / 2f, clickTarget.y + clickTarget.height / 2f) &&
                fracEd.focusedSlotId == clickTarget.id
            fracEd.moveUp()
            val upOk = fracEd.focusedSlotText == "1"
            fracEd.moveDown()
            val downOk = fracEd.focusedSlotText == "2"
            checks += check("2D click-to-place cursor + up/down placeholder navigation", clickOk && upOk && downOk, "up=$upOk down=$downOk")

            val matrixEd = TwoDEditor()
            matrixEd.applyTemplate(TwoDTemplate.MATRIX_2X2)
            matrixEd.insertText("1")
            matrixEd.moveRight()
            matrixEd.insertText("2")
            matrixEd.moveDown()
            matrixEd.insertText("4")
            // Left first moves the caret inside the "4" slot; the second Left crosses to (row 2, col 1).
            matrixEd.moveLeft()
            matrixEd.moveLeft()
            matrixEd.insertText("3")
            val matrixText = matrixEd.toText()
            val matrixAst = matrixEd.toAst()
            val detOut = eng.evaluate(Parser.parse("det($matrixText)"), EvalConfig())
            checks += check(
                "2D inline matrix: {{1, 2}, {3, 4}}, Parser round-trip, det = -2",
                matrixText == "{{1, 2}, {3, 4}}" && matrixAst != null && Parser.parse(matrixText) == matrixAst &&
                    detOut.ok && detOut.result?.text == "-2",
                "text=$matrixText det=${detOut.result?.text} err=${detOut.error}",
            )
            val sqrtEd = TwoDEditor("4")
            sqrtEd.applyTemplate(TwoDTemplate.SQRT)
            val sqrtOut = sqrtEd.toAst()?.let { eng.evaluate(it, EvalConfig()) }
            checks += check("2D square root template evaluates", sqrtEd.toText() == "sqrt(4)" && sqrtOut?.result?.text == "2", "text=${sqrtEd.toText()}")

            val twoDLoaded = runCatching {
                val cases = listOf(
                    Triple("integrate(x^2, x, 0, 3)", "9", TwoDTemplate.DEFINITE_INTEGRAL),
                    Triple("sum(k^2, k, 1, 5)", "55", TwoDTemplate.SUM),
                    Triple("limit((x^2 - 1)/(x - 1), x, 1)", "2", TwoDTemplate.LIMIT),
                    Triple("nthroot(3, 8)", "2", TwoDTemplate.NTH_ROOT),
                    Triple("abs(-5)", "5", TwoDTemplate.ABS),
                )
                cases.all { (source, expected, _) ->
                    val e = TwoDEditor(source)
                    val ast = e.toAst()
                    val out = ast?.let { eng.evaluate(it, EvalConfig()) }
                    ast != null && Parser.parse(e.toText()) == ast && out?.ok == true && out.result?.text == expected
                }
            }.getOrDefault(false)
            checks += check("2D loadFromText round-trips integral/sum/limit/nthroot/abs and evaluates", twoDLoaded, "")


            // ---- report
            var ok = true
            for (c in checks) {
                println("${if (c.ok) "PASS" else "FAIL"}  ${c.name}${if (c.detail.isNotEmpty()) "  :: ${c.detail}" else ""}")
                if (!c.ok) ok = false
            }
            println(if (ok) "HEADLESS_CHECK_OK (${checks.size} checks)" else "HEADLESS_CHECK_FAILED")
            return if (ok) 0 else 1
        } catch (t: Throwable) {
            System.err.println("HEADLESS_CHECK_EXCEPTION: $t")
            t.printStackTrace()
            return 1
        } finally {
            runCatching { engine?.close() }
            runCatching { tempDir?.toFile()?.deleteRecursively() }
        }
    }
}
