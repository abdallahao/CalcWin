package calcwin.data

import kotlinx.serialization.json.Json
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * JSON settings store. Missing or corrupt files fall back to [AppSettings] defaults;
 * writes are atomic (temp file + move). Reads tolerate unknown keys so older
 * builds can open newer files.
 */
class SettingsRepository(private val file: Path) {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    @Synchronized
    fun load(): AppSettings {
        if (!Files.exists(file)) return AppSettings()
        return runCatching {
            json.decodeFromString(AppSettings.serializer(), Files.readString(file)).sanitized()
        }.getOrElse { AppSettings() }
    }

    @Synchronized
    fun save(settings: AppSettings) {
        val clean = settings.sanitized()
        val absolute = file.toAbsolutePath()
        absolute.parent?.let { Files.createDirectories(it) }
        val tmp = absolute.resolveSibling(absolute.fileName.toString() + ".tmp")
        Files.writeString(tmp, json.encodeToString(AppSettings.serializer(), clean))
        try {
            Files.move(tmp, absolute, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(tmp, absolute, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
