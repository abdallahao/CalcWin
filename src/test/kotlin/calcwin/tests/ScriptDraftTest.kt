package calcwin.tests

import calcwin.ui.script.ScriptDraft
import calcwin.ui.script.ScriptChoice
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class ScriptDraftTest {
    private val draft = ScriptDraft().apply {
        code = "Print[42]"
        dirty = true
    }

    @Test
    fun `clean script needs no confirmation`() {
        draft.dirty = false
        assertTrue(draft.confirmClose({ error("Unexpected prompt") }, { error("Unexpected save") }))
    }

    @Test
    fun `only explicit discard allows leaving without saving`() {
        assertFalse(draft.confirmClose({ ScriptChoice.CANCEL }, { error("Unexpected save") }))
        assertTrue(draft.confirmClose({ ScriptChoice.DISCARD }, { error("Unexpected save") }))
        // The next file could fail to open.
        assertTrue(draft.dirty)
        assertEquals("Print[42]", draft.code)
    }

    @Test
    fun `cancelled or failed save preserves unsaved changes`(@TempDir directory: Path) {
        assertFalse(draft.confirmClose({ ScriptChoice.SAVE }, { null }))
        assertFalse(draft.confirmClose({ ScriptChoice.SAVE }, { directory }))
        assertTrue(draft.dirty)
        assertEquals("Print[42]", draft.code)
    }

    @Test
    fun `save writes the draft before allowing close`(@TempDir directory: Path) {
        val file = directory.resolve("draft.wl")
        assertTrue(draft.confirmClose({ ScriptChoice.SAVE }, { file }))
        assertEquals("Print[42]", Files.readString(file))
        assertFalse(draft.dirty)
        assertEquals(file, draft.currentPath)
        assertEquals("draft.wl", draft.fileName)
    }
}
