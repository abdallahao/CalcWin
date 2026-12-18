package calcwin.tests

import calcwin.data.CalcWinDatabase
import calcwin.data.HistoryRepository
import calcwin.platform.AppPaths
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.sql.SQLException

class DatabaseUpgradeTest {
    @TempDir lateinit var dir: Path

    @Test fun `upgrade includes committed WAL rows and keeps the original intact`() {
        val legacy = dir.resolve("calces.db")
        val history = HistoryRepository(legacy)
        CalcWinDatabase.connect(legacy).use { reader ->
            // A live read transaction keeps the writer's commit in the WAL.
            reader.autoCommit = false
            reader.createStatement().use { statement ->
                statement.executeQuery("SELECT count(*) FROM history").use { rows ->
                    assertTrue(rows.next())
                    assertEquals(0, rows.getInt(1))
                }
            }
            history.add("2+2", "{}", "4", "{}")
            assertTrue(Files.size(dir.resolve("calces.db-wal")) > 0)
            val upgraded = CalcWinDatabase.prepareAppDatabase(dir)
            assertEquals(AppPaths.dbFile(dir), upgraded)
            assertEquals("4", HistoryRepository(upgraded).list().single().outputText)
            history.add("1+1", "{}", "2", "{}")
            assertEquals(1, HistoryRepository(CalcWinDatabase.prepareAppDatabase(dir)).count())
            assertEquals(2, history.count())
        }
    }

    @Test fun `existing database wins even when empty`() {
        HistoryRepository(dir.resolve("calces.db")).add("2+2", "{}", "4", "{}")
        HistoryRepository(AppPaths.dbFile(dir))
        assertEquals(0, HistoryRepository(CalcWinDatabase.prepareAppDatabase(dir)).count())
    }

    @Test fun `broken source never installs a partial database`() {
        val legacy = Files.writeString(dir.resolve("calces.db"), "broken database")
        assertThrows(SQLException::class.java) { CalcWinDatabase.prepareAppDatabase(dir) }
        assertFalse(Files.exists(AppPaths.dbFile(dir)))
        assertEquals("broken database", Files.readString(legacy))
    }

    @Test fun `fresh install needs no legacy file`() {
        assertEquals(AppPaths.dbFile(dir), CalcWinDatabase.prepareAppDatabase(dir))
    }
}
