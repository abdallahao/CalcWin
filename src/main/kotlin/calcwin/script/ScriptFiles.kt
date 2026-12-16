package calcwin.script

import java.awt.FileDialog
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardOpenOption
import java.util.Locale

/**
 * Script file helpers for the Programming panel.
 *
 * Pure, headless-safe helpers ([read], [write], [isScriptFile], [suggestedName],
 * [ensureExtension]) are separated from the AWT dialog wrappers
 * ([openScriptDialog], [saveScriptDialog]) so the file logic can be unit-tested
 * without ever showing a dialog. Both dialog wrappers first check
 * [GraphicsEnvironment.isHeadless] and also swallow any dialog/AWT failure
 * (including `HeadlessException`), returning `null` when the user cancels or the
 * dialog is unavailable.
 *
 * Scripts are plain UTF-8 text with `.wl` (Mathematica/Symja worksheet) or `.txt`
 * extension. A leading UTF-8 byte-order mark (common from Windows editors) is
 * stripped on [read] so it cannot break the first statement.
 */
object ScriptFiles {

    /** Accepted script file extensions (lower-case, without the dot). */
    val SCRIPT_EXTENSIONS: Set<String> = setOf("wl", "txt")

    /** Extension appended when a save name has none. */
    const val DEFAULT_EXTENSION: String = "wl"

    /** Name suggested by Save when the editor has no file name yet. */
    const val DEFAULT_FILE_NAME: String = "script.wl"

    /** True when [name] ends in `.wl` or `.txt` (case-insensitive; path components ignored). */
    fun isScriptFile(name: String): Boolean {
        val base = baseName(name)
        val dot = base.lastIndexOf('.')
        if (dot <= 0 || dot == base.length - 1) return false
        return base.substring(dot + 1).lowercase(Locale.ROOT) in SCRIPT_EXTENSIONS
    }

    /** Default file name for a fresh save (`script.wl`). */
    fun suggestedName(): String = DEFAULT_FILE_NAME

    /**
     * Adds the default `.wl` extension when [name] has none (or ends with a dot).
     * Explicit extensions are kept as typed; an empty name becomes `script.wl`.
     */
    fun ensureExtension(name: String): String {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return DEFAULT_FILE_NAME
        val base = baseName(trimmed)
        val dot = base.lastIndexOf('.')
        if (dot <= 0 || dot == base.length - 1) return "${trimmed.trimEnd('.')}.$DEFAULT_EXTENSION"
        return trimmed
    }

    /**
     * Reads [path] as UTF-8. Throws [java.nio.file.NoSuchFileException] when the file
     * does not exist and [java.io.IOException] for other I/O failures; callers (the
     * panel) surface the error to the user.
     */
    fun read(path: Path): String {
        val text = Files.readString(path, StandardCharsets.UTF_8)
        return if (text.startsWith("\uFEFF")) text.substring(1) else text
    }

    /**
     * Writes [text] to [path] as UTF-8, creating missing parent directories and
     * replacing any existing content. Throws [java.io.IOException] on failure.
     */
    fun write(path: Path, text: String) {
        val absolute = path.toAbsolutePath()
        absolute.parent?.let { Files.createDirectories(it) }
        Files.writeString(
            absolute,
            text,
            StandardCharsets.UTF_8,
            StandardOpenOption.CREATE,
            StandardOpenOption.TRUNCATE_EXISTING,
            StandardOpenOption.WRITE,
        )
    }

    /**
     * Shows a native Open dialog filtered to `.wl`/`.txt` scripts. Returns the chosen
     * path, or null when cancelled, headless or the dialog fails. Never throws.
     *
     * @param initialDirectory directory the dialog starts in (ignored if not a directory).
     */
    fun openScriptDialog(
        initialDirectory: Path? = null,
        title: String = "Open script",
    ): Path? {
        if (GraphicsEnvironment.isHeadless()) return null
        return runCatching {
            val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
            dialog.isMultipleMode = false
            applyInitialDirectory(dialog, initialDirectory)
            dialog.setFilenameFilter { _, name -> isScriptFile(name) }
            dialog.isVisible = true
            val directory = dialog.directory ?: return@runCatching null
            val file = dialog.file ?: return@runCatching null
            Paths.get(directory, file)
        }.getOrNull()
    }

    /**
     * Shows a native Save dialog. [suggestedName] is prefilled (a `.wl` extension is
     * added if it has none). Returns the chosen path, or null when cancelled, headless
     * or the dialog fails. Never throws.
     *
     * @param initialDirectory directory the dialog starts in (ignored if not a directory).
     */
    fun saveScriptDialog(
        suggestedName: String = suggestedName(),
        initialDirectory: Path? = null,
        title: String = "Save script",
    ): Path? {
        if (GraphicsEnvironment.isHeadless()) return null
        return runCatching {
            val dialog = FileDialog(null as Frame?, title, FileDialog.SAVE)
            dialog.file = ensureExtension(suggestedName)
            applyInitialDirectory(dialog, initialDirectory)
            dialog.isVisible = true
            val directory = dialog.directory ?: return@runCatching null
            val file = dialog.file ?: return@runCatching null
            Paths.get(directory, ensureExtension(file))
        }.getOrNull()
    }

    private fun applyInitialDirectory(dialog: FileDialog, directory: Path?) {
        if (directory == null) return
        val absolute = directory.toAbsolutePath()
        val dir = if (Files.isDirectory(absolute)) absolute else absolute.parent ?: return
        if (Files.isDirectory(dir)) {
            try {
                dialog.directory = dir.toString()
            } catch (_: Throwable) {
                // Keep the dialog's default directory if the platform rejects this one.
            }
        }
    }

    private fun baseName(name: String): String =
        name.trim().substringAfterLast('/').substringAfterLast('\\')
}
