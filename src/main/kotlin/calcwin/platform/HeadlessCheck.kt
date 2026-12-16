package calcwin.platform

import calcwin.data.HistoryRepository
import calcwin.data.CalcWinDatabase
import calcwin.graph.GraphEngine
import calcwin.graph.GraphItem
import calcwin.graph.GraphItemKind
import calcwin.graph.GraphPng
import calcwin.graph.GraphWorkspace
import calcwin.math.BaseNConfig
import calcwin.math.CalcType
import calcwin.math.EvalConfig
import calcwin.math.NumBase
import calcwin.math.StatMode
import calcwin.math.StatRow
import calcwin.math.StatService
import calcwin.math.SymjaEngine
import calcwin.input.Parser
import calcwin.script.ScriptEngine
import java.awt.Color
import java.io.ByteArrayInputStream
import java.nio.file.Files
import javax.imageio.ImageIO

/** Compact runtime smoke checks for the packaged app and Gradle `headlessCheck` task. */
object HeadlessCheck {
    private data class Check(val name: String, val passed: Boolean, val detail: String = "")

    fun run(): Int {
        val checks = ArrayList<Check>()
        val dir = Files.createTempDirectory("calcwin-headless-")
        val engine = SymjaEngine()
        fun check(name: String, passed: Boolean, detail: String = "") {
            checks += Check(name, passed, detail)
        }
        fun eval(source: String, config: EvalConfig = EvalConfig()): String? {
            val result = engine.evaluate(Parser.parse(source), config)
            return if (result.ok) result.result?.text else null
        }

        try {
            println("== CalcWin headless check ==")
            println("java=${System.getProperty("java.version")} headless=${System.getProperty("java.awt.headless")}")
            val init = engine.initialize()
            check("engine initializes", init.smokePassed && init.definitionsFailed == 0, "failed=${init.definitionsFailed}")
            check("arithmetic", eval("2+3*4") == "14")
            check("trigonometry", eval("sin(30)") == "1/2")
            check("calculus", eval("integrate(x^2, x, 0, 3)") == "9")
            val hex = EvalConfig(calcType = CalcType.SYMBOLIC, baseN = BaseNConfig(NumBase.HEX, 8))
            check("BASE-N evaluation", eval("255", hex) == "FF")
            check("matrix evaluation", eval("det({{1, 2}, {3, 4}})") == "-2")

            val statistics = StatService(engine).compute(StatMode.ONE_VAR, listOf(StatRow("1"), StatRow("2"), StatRow("3")))
            check("statistics", statistics.ok && statistics.result?.items?.any { it.label == "Mean x̄" && it.text == "2" } == true)

            val historyPath = dir.resolve(AppPaths.DB_FILE_NAME)
            val history = HistoryRepository(historyPath)
            val id = history.add("2+3", """{"type":"number","value":"2"}""", "5", """{"text":"5"}""")
            check("SQLite history", history.count() == 1 && history.list().single().id == id)
            check("SQLite schema", Files.exists(historyPath) && CalcWinDatabase.SCHEMA_VERSION == 3)

            val latex = LatexRenderer().renderSync("\\frac{1}{2}", 24f, Color.BLACK.rgb, fallbackText = "1/2")
            check("offscreen JLaTeXMath", latex is LatexRender.Bitmap)

            val graph = GraphWorkspace(
                name = "Smoke",
                items = listOf(GraphItem(id = "smoke", kind = GraphItemKind.CARTESIAN, expression = "x^2")),
            )
            val png = GraphPng.render(graph, GraphEngine(engine), widthPx = 320, heightPx = 200)
            check("graph PNG", ImageIO.read(ByteArrayInputStream(png))?.let { it.width == 320 && it.height == 200 } == true)

            val script = ScriptEngine(engine).run("Print[2+3]; 3*4")
            check(
                "script runtime",
                script.ok && script.outputs.any { it.kind.name == "PRINT" && it.text == "5" } &&
                    script.outputs.any { it.kind.name == "RESULT" && it.text == "12" },
                script.error.orEmpty(),
            )
        } catch (t: Throwable) {
            System.err.println("HEADLESS_CHECK_EXCEPTION: $t")
            t.printStackTrace()
            return 1
        } finally {
            runCatching { engine.close() }
            runCatching { dir.toFile().deleteRecursively() }
        }

        checks.forEach { println("${if (it.passed) "PASS" else "FAIL"}  ${it.name}${if (it.detail.isNotEmpty()) " :: ${it.detail}" else ""}") }
        val failed = checks.count { !it.passed }
        println(if (failed == 0) "HEADLESS_CHECK_OK (${checks.size} checks)" else "HEADLESS_CHECK_FAILED ($failed/${checks.size})")
        return if (failed == 0) 0 else 1
    }
}
