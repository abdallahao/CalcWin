package calces.platform

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Application data locations.
 *
 * On Windows the database lives at `%APPDATA%\CalcWin\calces.db` and settings
 * at `%APPDATA%\CalcWin\settings.json` (PRE_BUILD_SPEC.md §3.6). For
 * non-Windows/test environments where APPDATA is not set, a `~/.calcwin`
 * fallback is used.
 */
object AppPaths {
    const val APP_DIR_NAME = "CalcWin"
    const val DB_FILE_NAME = "calces.db"
    const val SETTINGS_FILE_NAME = "settings.json"

    fun appDataDir(env: Map<String, String> = System.getenv()): Path {
        val appData = env["APPDATA"]?.takeIf { it.isNotBlank() }
        return if (appData != null) {
            Paths.get(appData, APP_DIR_NAME)
        } else {
            Paths.get(System.getProperty("user.home"), ".calcwin")
        }
    }

    fun dbFile(dir: Path = appDataDir()): Path = dir.resolve(DB_FILE_NAME)

    fun settingsFile(dir: Path = appDataDir()): Path = dir.resolve(SETTINGS_FILE_NAME)

    fun ensureDir(dir: Path): Path {
        Files.createDirectories(dir)
        return dir
    }
}
