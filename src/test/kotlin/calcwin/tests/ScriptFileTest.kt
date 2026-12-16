package calcwin.tests

import calcwin.script.ScriptFiles
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.awt.GraphicsEnvironment
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path

/**
 * Tests for [ScriptFiles]: UTF-8 `.wl`/`.txt` read/write round-trips, parent directory
 * creation, extension detection/suggestion, BOM handling and headless-safe dialog
 * wrappers. Dialog tests only run when the JVM is actually headless (the Gradle test
 * task forces `java.awt.headless=true`); the wrappers are designed to return null
 * immediately in that case, so no dialog can ever block the suite.
 */
class ScriptFileTest {

    @Test
    fun `write and read round-trip wl and txt files as UTF-8`(@TempDir dir: Path) {
        val text = "(* script *)\nPrint[\"héllo → π\"]\nf[x_] := x^2 + 1\n"
        for (name in listOf("sample.wl", "notes.txt", "Sample.WL", "Notes.TXT", "unicode-α.wl")) {
            val path = dir.resolve("nested").resolve(name)
            ScriptFiles.write(path, text)
            assertTrue(Files.exists(path), "$name should exist after write")
            assertEquals(text, ScriptFiles.read(path), "$name should round-trip exactly")
            assertTrue(ScriptFiles.isScriptFile(name), "$name should be detected as a script file")
        }
    }

    @Test
    fun `write creates missing parent directories`(@TempDir dir: Path) {
        val path = dir.resolve("a").resolve("b").resolve("c").resolve("script.wl")
        assertFalse(Files.exists(path.parent), "parent directories should not exist yet")
        ScriptFiles.write(path, "1+2")
        assertTrue(Files.isDirectory(path.parent), "write should create parent directories")
        assertEquals("1+2", ScriptFiles.read(path))
    }

    @Test
    fun `write overwrites existing content and truncates`(@TempDir dir: Path) {
        val path = dir.resolve("script.wl")
        ScriptFiles.write(path, "first content that is longer")
        assertEquals("first content that is longer", ScriptFiles.read(path))
        ScriptFiles.write(path, "second")
        assertEquals("second", ScriptFiles.read(path))
        assertEquals("second".toByteArray(StandardCharsets.UTF_8).size.toLong(), Files.size(path))
    }

    @Test
    fun `read preserves CRLF and trailing newlines`(@TempDir dir: Path) {
        val path = dir.resolve("crlf.txt")
        val text = "1+2\r\n3+4\r\n\r\n"
        ScriptFiles.write(path, text)
        assertEquals(text, ScriptFiles.read(path))
    }

    @Test
    fun `read of an empty file returns an empty string`(@TempDir dir: Path) {
        val path = dir.resolve("empty.wl")
        ScriptFiles.write(path, "")
        assertTrue(Files.exists(path))
        assertEquals("", ScriptFiles.read(path))
    }

    @Test
    fun `read strips a leading UTF-8 byte order mark`(@TempDir dir: Path) {
        val path = dir.resolve("bom.wl")
        val payload = "1+2\n".toByteArray(StandardCharsets.UTF_8)
        Files.write(path, byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + payload)
        assertEquals("1+2\n", ScriptFiles.read(path))
    }

    @Test
    fun `read of a missing file fails with NoSuchFileException`(@TempDir dir: Path) {
        val missing = dir.resolve("does-not-exist.wl")
        assertFalse(Files.exists(missing))
        assertThrows(NoSuchFileException::class.java) { ScriptFiles.read(missing) }
    }

    @Test
    fun `write and read handle paths with spaces and unicode`(@TempDir dir: Path) {
        val path = dir.resolve("my scripts").resolve("σ script.wl")
        val text = "Print[\"ok\"]\n"
        ScriptFiles.write(path, text)
        assertEquals(text, ScriptFiles.read(path))
        assertTrue(ScriptFiles.isScriptFile(path.fileName.toString()))
    }

    @Test
    fun `isScriptFile accepts wl and txt case-insensitively and rejects other names`() {
        val accepted = listOf(
            "script.wl",
            "script.WL",
            "script.Wl",
            "script.txt",
            "script.TXT",
            "a.b.wl",
            "path/to/script.wl",
            "C:\\dir\\script.Txt",
            "script.wl ",
        )
        for (name in accepted) assertTrue(ScriptFiles.isScriptFile(name), "expected accepted: <$name>")

        val rejected = listOf(
            "",
            "script",
            "script.md",
            "script.py",
            "script.json",
            "script.wl.bak",
            "wl",
            "txt",
            ".wl",
            "script.",
            "script.w",
            "path/script",
            "script wl",
        )
        for (name in rejected) assertFalse(ScriptFiles.isScriptFile(name), "expected rejected: <$name>")
    }

    @Test
    fun `suggested name is a wl script`() {
        val name = ScriptFiles.suggestedName()
        assertEquals("script.wl", name)
        assertTrue(ScriptFiles.isScriptFile(name))
        assertEquals("wl", ScriptFiles.DEFAULT_EXTENSION)
        assertTrue("wl" in ScriptFiles.SCRIPT_EXTENSIONS)
        assertTrue("txt" in ScriptFiles.SCRIPT_EXTENSIONS)
        assertEquals(2, ScriptFiles.SCRIPT_EXTENSIONS.size)
    }

    @Test
    fun `ensureExtension adds wl only when no extension was typed`() {
        assertEquals("script.wl", ScriptFiles.ensureExtension("script"))
        assertEquals("script.wl", ScriptFiles.ensureExtension("script.wl"))
        assertEquals("script.txt", ScriptFiles.ensureExtension("script.txt"))
        assertEquals("script.WL", ScriptFiles.ensureExtension("script.WL"))
        assertEquals("my.script", ScriptFiles.ensureExtension("my.script"))
        assertEquals("script.wl", ScriptFiles.ensureExtension(""))
        assertEquals("script.wl", ScriptFiles.ensureExtension("   "))
        assertEquals("script.wl", ScriptFiles.ensureExtension("script."))
        assertEquals("notes.wl", ScriptFiles.ensureExtension("notes"))
        assertEquals("C:\\dir\\notes.wl", ScriptFiles.ensureExtension("C:\\dir\\notes"))
        assertEquals("path/notes.wl", ScriptFiles.ensureExtension("path/notes"))
    }

    @Test
    fun `dialog wrappers are safe no-ops in headless mode`(@TempDir dir: Path) {
        assumeTrue(GraphicsEnvironment.isHeadless(), "dialog wrappers are only invoked in headless tests")
        assertNull(ScriptFiles.openScriptDialog())
        assertNull(ScriptFiles.openScriptDialog(initialDirectory = dir))
        assertNull(ScriptFiles.saveScriptDialog("sample.wl"))
        assertNull(ScriptFiles.saveScriptDialog("sample.wl", initialDirectory = dir))
    }
}
