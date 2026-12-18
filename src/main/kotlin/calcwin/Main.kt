package calcwin

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import calcwin.data.GraphWorkspacesRepository
import calcwin.data.CalcWinDatabase
import calcwin.ui.script.confirmScriptClose
import javax.swing.JOptionPane
import calcwin.data.HistoryRepository
import calcwin.data.SettingsRepository
import calcwin.data.UserFunctionsRepository
import calcwin.data.VariableStoreRepository
import calcwin.math.SymjaEngine
import calcwin.platform.AppPaths
import calcwin.platform.HeadlessCheck
import calcwin.platform.LatexRenderer
import calcwin.ui.CalcApp
import calcwin.ui.CalculatorController
import calcwin.ui.CalculatorMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.system.exitProcess

/**
 * Entry point.
 *
 * Normal launch opens the Compose Desktop window using `%APPDATA%\CalcWin`
 * for the SQLite database and settings.
 *
 * `--headless-check` runs a windowless smoke test (engine, formats, LaTeX
 * rendering, history) with `java.awt.headless=true` and exits; see
 * `HeadlessCheck` and the `headlessCheck` Gradle task.
 */
fun main(args: Array<String>) {
    if (args.contains("--headless-check")) {
        System.setProperty("java.awt.headless", "true")
        exitProcess(HeadlessCheck.run())
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val dataDir = AppPaths.ensureDir(AppPaths.appDataDir())
    val settingsRepo = SettingsRepository(AppPaths.settingsFile(dataDir))
    val db = try {
        CalcWinDatabase.prepareAppDatabase(dataDir)
    } catch (e: Exception) {
        JOptionPane.showMessageDialog(null, "Could not upgrade calces.db. The original is still in $dataDir.\n${e.message}",
            "CalcWin", JOptionPane.ERROR_MESSAGE)
        exitProcess(1)
    }
    val historyRepo = HistoryRepository(db)
    val userFunctionsRepo = UserFunctionsRepository(db)
    val variableStoreRepo = VariableStoreRepository(db)
    val graphWorkspacesRepo = GraphWorkspacesRepository(db)
    val engine = SymjaEngine()
    val renderer = LatexRenderer()
    val controller = CalculatorController(
        engine = engine,
        history = historyRepo,
        settingsRepo = settingsRepo,
        scope = scope,
        userFunctionsRepo = userFunctionsRepo,
        variableStoreRepo = variableStoreRepo,
        graphWorkspacesRepo = graphWorkspacesRepo,
    )
    // Optional `--start-mode GRAPH|SCRIPT|...` and `--auto-run-script` for verification screenshots.
    val autoRunScript = args.contains("--auto-run-script")
    val startModeArg = args.indexOf("--start-mode").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
    val startMode = startModeArg?.let { arg ->
        CalculatorMode.entries.firstOrNull { it.name.equals(arg, ignoreCase = true) || it.label.equals(arg, ignoreCase = true) }
    }
    if (startMode != null) controller.setMode(startMode)
    controller.initializeAsync()

    application {
        Window(
            onCloseRequest = close@{
                val graphSaved = controller.graphEdits.flush()
                if (!graphSaved && JOptionPane.showConfirmDialog(
                        null, "Could not save graph edits. Exit and discard them?",
                        "CalcWin", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE,
                    ) != JOptionPane.YES_OPTION) return@close
                if (!confirmScriptClose()) return@close
                if (!graphSaved) controller.graphEdits.discardAfter { true }
                controller.close()
                scope.cancel()
                exitApplication()
            },
            title = "CalcWin — Scientific Calculator",
            state = rememberWindowState(size = DpSize(1360.dp, 800.dp)),
        ) {
            CalcApp(controller, renderer, autoRunScript = autoRunScript)
        }
    }
}
