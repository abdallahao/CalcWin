package calces

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import calces.data.GraphWorkspacesRepository
import calces.data.HistoryRepository
import calces.data.SettingsRepository
import calces.data.UserFunctionsRepository
import calces.data.VariableStoreRepository
import calces.math.SymjaEngine
import calces.platform.AppPaths
import calces.platform.HeadlessCheck
import calces.platform.LatexRenderer
import calces.ui.CalcApp
import calces.ui.CalculatorController
import calces.ui.CalculatorMode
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
    val historyRepo = HistoryRepository(AppPaths.dbFile(dataDir))
    val userFunctionsRepo = UserFunctionsRepository(AppPaths.dbFile(dataDir))
    val variableStoreRepo = VariableStoreRepository(AppPaths.dbFile(dataDir))
    val graphWorkspacesRepo = GraphWorkspacesRepository(AppPaths.dbFile(dataDir))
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
            onCloseRequest = {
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
