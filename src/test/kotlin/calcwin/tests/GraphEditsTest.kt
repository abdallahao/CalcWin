package calcwin.tests

import calcwin.data.GraphWorkspacesRepository
import calcwin.ui.graph.GraphEdits
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class GraphEditsTest {
    @Test
    fun flushBeforeDebouncePersistsLatestViewAndCannotUndoRename(@TempDir dir: Path) {
        val repo = GraphWorkspacesRepository(dir.resolve("calcwin.db"))
        val edits = GraphEdits(repo)
        val ws = repo.create("First")
        edits.record(ws.copy(view = ws.view.copy(parameterValue = 2.0)))
        edits.record(ws.copy(view = ws.view.copy(parameterValue = 3.0)))
        assertTrue(edits.flush())
        assertTrue(repo.rename(ws.id!!, "Renamed"))
        assertTrue(edits.flush())
        assertEquals(3.0, repo.findByName("Renamed")!!.view.parameterValue)
    }

    @Test
    fun failedSaveRetainsDraftForRetry(@TempDir dir: Path) {
        val repo = GraphWorkspacesRepository(dir.resolve("calcwin.db"))
        val edits = GraphEdits(repo)
        val draft = repo.create("First").copy(name = "Conflict")
        val conflict = repo.create("Conflict")
        edits.record(draft)
        assertFalse(edits.flush())
        assertEquals(draft, edits.pending)
        repo.delete(conflict.id!!)
        assertTrue(edits.flush())
        assertNull(edits.pending)
        assertEquals(draft.id, repo.findByName("Conflict")!!.id)
    }

    @Test
    fun onlySuccessfulResetDiscardsDraft(@TempDir dir: Path) {
        val repo = GraphWorkspacesRepository(dir.resolve("calcwin.db"))
        val edits = GraphEdits(repo)
        val ws = repo.create("Custom")
        edits.record(ws)
        assertFalse(edits.discardAfter { error("write failed") })
        assertEquals(ws, edits.pending)
        assertTrue(edits.discardAfter { repo.clearAll(includeBuiltins = true) == 1 })
        assertTrue(edits.flush())
        assertNull(repo.findByName("Custom"))
    }

    @Test
    fun confirmedDeletionCannotBeUndoneByAutosave(@TempDir dir: Path) {
        val repo = GraphWorkspacesRepository(dir.resolve("calcwin.db"))
        val edits = GraphEdits(repo)
        val ws = repo.create("First")
        edits.record(ws.copy(view = ws.view.copy(parameterValue = 4.0)))
        assertTrue(edits.discardAfter { repo.delete(ws.id!!) })
        assertTrue(edits.flush())
        assertEquals(0, repo.count())
    }
}
