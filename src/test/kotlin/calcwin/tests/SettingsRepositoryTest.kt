package calcwin.tests

import calcwin.data.AppSettings
import calcwin.data.SettingsRepository
import calcwin.math.AngleMode
import calcwin.math.CalcType
import calcwin.math.OutputFormat
import calcwin.platform.AppPaths
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class SettingsRepositoryTest {
    private lateinit var dir: Path

    @BeforeEach
    fun setUp() {
        dir = Files.createTempDirectory("calcwin-settings-test-")
    }

    @AfterEach
    fun tearDown() {
        runCatching { dir.toFile().deleteRecursively() }
    }

    @Test
    fun `defaults match the app defaults`() {
        val settings = SettingsRepository(dir.resolve("settings.json")).load()
        assertEquals(AppSettings(), settings)
        assertEquals(AngleMode.DEG, settings.angleMode)
        assertEquals(CalcType.SYMBOLIC, settings.calcType)
        assertEquals(OutputFormat.NORMAL, settings.outputFormat)
        assertTrue(settings.darkTheme)
        assertEquals(1000, settings.historyLimit)
    }

    @Test
    fun `round trip persists all fields atomically`() {
        val file = dir.resolve("settings.json")
        val repo = SettingsRepository(file)
        val custom = AppSettings(
            angleMode = AngleMode.GRAD,
            calcType = CalcType.DECIMAL,
            outputFormat = OutputFormat.FACTOR_INTEGER,
            darkTheme = false,
            historyLimit = 42,
        )
        repo.save(custom)
        assertTrue(Files.exists(file))
        assertFalse(Files.exists(file.resolveSibling("settings.json.tmp")))
        assertEquals(custom, repo.load())
        val raw = Files.readString(file)
        assertTrue(raw.contains("\"angleMode\": \"GRAD\""), raw)
        assertTrue(raw.contains("\"historyLimit\": 42"), raw)
    }

    @Test
    fun `missing and corrupt files fall back to defaults`() {
        val repo = SettingsRepository(dir.resolve("absent.json"))
        assertEquals(AppSettings(), repo.load())

        val file = dir.resolve("corrupt.json")
        Files.writeString(file, "{not valid json")
        assertEquals(AppSettings(), SettingsRepository(file).load())

        Files.writeString(file, "[]")
        assertEquals(AppSettings(), SettingsRepository(file).load())
    }

    @Test
    fun `unknown keys are tolerated for forward compatibility`() {
        val file = dir.resolve("future.json")
        Files.writeString(
            file,
            """
            {
              "angleMode": "RAD",
              "calcType": "DECIMAL",
              "outputFormat": "DMS",
              "darkTheme": false,
              "historyLimit": 77,
              "futureOption": true,
              "anotherFuture": "x"
            }
            """.trimIndent(),
        )
        val loaded = SettingsRepository(file).load()
        assertEquals(AngleMode.RAD, loaded.angleMode)
        assertEquals(CalcType.DECIMAL, loaded.calcType)
        assertEquals(OutputFormat.DMS, loaded.outputFormat)
        assertFalse(loaded.darkTheme)
        assertEquals(77, loaded.historyLimit)
    }

    @Test
    fun `history limit is clamped`() {
        val repo = SettingsRepository(dir.resolve("settings.json"))
        repo.save(AppSettings(historyLimit = 0))
        assertEquals(1, repo.load().historyLimit)
        repo.save(AppSettings(historyLimit = -5))
        assertEquals(1, repo.load().historyLimit)
        repo.save(AppSettings(historyLimit = 99_999))
        assertEquals(AppSettings.MAX_HISTORY_LIMIT, repo.load().historyLimit)
    }

    @Test
    fun `app data paths follow APPDATA CalcWin`() {
        val base = "C:\\Users\\Someone\\AppData\\Roaming"
        val dir = AppPaths.appDataDir(mapOf("APPDATA" to base))
        assertEquals(Paths.get(base, "CalcWin"), dir)
        assertEquals(dir.resolve("calcwin.db"), AppPaths.dbFile(dir))
        assertEquals(dir.resolve("settings.json"), AppPaths.settingsFile(dir))
        assertEquals("CalcWin", AppPaths.APP_DIR_NAME)
        assertEquals("calcwin.db", AppPaths.DB_FILE_NAME)
        assertEquals("settings.json", AppPaths.SETTINGS_FILE_NAME)
    }
}
