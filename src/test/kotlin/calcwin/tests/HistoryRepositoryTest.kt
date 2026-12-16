package calcwin.tests

import calcwin.data.AppSettings
import calcwin.data.HistoryRepository
import calcwin.input.AstJson
import calcwin.input.Parser
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager

class HistoryRepositoryTest {
    private lateinit var dir: Path

    @BeforeEach
    fun setUp() {
        dir = Files.createTempDirectory("calcwin-history-test-")
    }

    @AfterEach
    fun tearDown() {
        runCatching { dir.toFile().deleteRecursively() }
    }

    private fun repo(limit: Int = AppSettings.DEFAULT_HISTORY_LIMIT) =
        HistoryRepository(dir.resolve("calcwin.db"), limit)

    @Test
    fun `add list newest first and JSON round-trip`() {
        val repo = repo()
        val ast1 = Parser.parse("1+1")
        val ast2 = Parser.parse("sin(30)")
        val id1 = repo.add("1+1", AstJson.encode(ast1), "2", AstJson.encodeResult("2", "2"), createdAt = 1_000)
        val id2 = repo.add("sin(30)", AstJson.encode(ast2), "1/2", AstJson.encodeResult("1/2", "\\frac{1}{2}"), createdAt = 2_000)
        val entries = repo.list()
        assertEquals(2, entries.size)
        assertEquals(listOf(id2, id1), entries.map { it.id })
        assertEquals(listOf("sin(30)", "1+1"), entries.map { it.inputText })
        assertEquals("COMPUTE", entries[0].mode)
        assertEquals("expression", entries[0].kind)
        assertEquals(ast2, AstJson.decode(entries[0].inputJson))
        assertEquals("1/2", AstJson.decodeResult(entries[0].outputJson).text)
        assertEquals("\\frac{1}{2}", AstJson.decodeResult(entries[0].outputJson).latex)
        assertEquals(ast1, AstJson.decode(entries[1].inputJson))
        assertEquals(2, repo.count())
    }

    @Test
    fun `history persists across repository instances`() {
        val first = repo()
        val id = first.add("2+3", AstJson.encode(Parser.parse("2+3")), "5", AstJson.encodeResult("5", "5"), createdAt = 5_000)
        val second = repo()
        val entries = second.list()
        assertEquals(1, entries.size)
        assertEquals(id, entries[0].id)
        assertEquals("2+3", entries[0].inputText)
        assertEquals("5", entries[0].outputText)
        assertEquals(5_000, entries[0].createdAt)
    }

    @Test
    fun `delete and clear`() {
        val repo = repo()
        val id1 = repo.add("1+1", AstJson.encode(Parser.parse("1+1")), "2", "{}", createdAt = 1)
        val id2 = repo.add("2+2", AstJson.encode(Parser.parse("2+2")), "4", "{}", createdAt = 2)
        assertTrue(repo.delete(id1))
        assertFalse(repo.delete(id1))
        assertEquals(listOf(id2), repo.list().map { it.id })
        assertEquals(1, repo.clear())
        assertEquals(0, repo.count())
        assertTrue(repo.list().isEmpty())
    }

    @Test
    fun `limit trims the oldest entries`() {
        val repo = repo(limit = 5)
        assertEquals(5, repo.limit)
        repeat(7) { i ->
            repo.add("$i+1", AstJson.encode(Parser.parse("$i+1")), "${i + 1}", "{}", createdAt = 1_000L + i)
        }
        assertEquals(5, repo.count())
        assertEquals(listOf("6+1", "5+1", "4+1", "3+1", "2+1"), repo.list().map { it.inputText })
        repo.updateLimit(3)
        assertEquals(3, repo.limit)
        assertEquals(3, repo.count())
        assertEquals(listOf("6+1", "5+1", "4+1"), repo.list().map { it.inputText })
        repo.updateLimit(0) // clamped to 1
        assertEquals(1, repo.limit)
        assertEquals(1, repo.count())
    }

    @Test
    fun `default limit is 1000`() {
        val repo = repo()
        assertEquals(1000, repo.limit)
        assertEquals(AppSettings.DEFAULT_HISTORY_LIMIT, repo.limit)
    }

    @Test
    fun `schema matches the pre-build spec`() {
        repo()
        val db = dir.resolve("calcwin.db")
        assertTrue(Files.exists(db))
        DriverManager.getConnection("jdbc:sqlite:$db").use { c ->
            val columns = ArrayList<String>()
            c.createStatement().use { st ->
                st.executeQuery("PRAGMA table_info(history)").use { rs ->
                    while (rs.next()) columns += rs.getString("name")
                }
            }
            assertEquals(
                listOf(
                    "id", "created_at", "mode", "kind", "input_json", "output_json", "input_text", "output_text",
                    "category_code", "source_unit_code", "target_unit_code", "source_value_json",
                ),
                columns,
            )
            c.createStatement().use { st ->
                st.executeQuery("SELECT version FROM schema_migrations").use { rs ->
                    assertTrue(rs.next())
                    assertEquals(1, rs.getInt(1))
                }
            }
            val tables = ArrayList<String>()
            c.createStatement().use { st ->
                st.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { rs ->
                    while (rs.next()) tables += rs.getString(1)
                }
            }
            assertTrue(tables.contains("history"))
            assertTrue(tables.contains("schema_migrations"))
            assertNotEquals(0, tables.size)
        }
    }

    @Test
    fun `custom createdAt ordering and kind`() {
        val repo = repo()
        val a = repo.add("a", "{}", "a", "{}", createdAt = 300)
        val b = repo.add("b", "{}", "b", "{}", createdAt = 100)
        val c = repo.add("c", "{}", "c", "{}", createdAt = 200)
        assertEquals(listOf(a, c, b), repo.list().map { it.id })
    }
}
