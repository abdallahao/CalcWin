package calcwin.tests

import calcwin.data.CalcWinDatabase
import calcwin.data.GraphWorkspacesRepository
import calcwin.graph.GraphAnalysisSettings
import calcwin.graph.GraphDefaults
import calcwin.graph.GraphItem
import calcwin.graph.GraphItemKind
import calcwin.graph.GraphViewport
import calcwin.graph.GraphWorkspace
import calcwin.graph.GraphXml
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/** SQLite persistence for graph workspaces: migration 3 schema, seeds, CRUD, transaction replace, cascade, XML glue. */
class GraphWorkspaceTest {
    private lateinit var dir: Path
    private lateinit var dbPath: Path

    @BeforeEach
    fun setUp() {
        dir = Files.createTempDirectory("calcwin-graph-test-")
        dbPath = dir.resolve("calcwin.db")
    }

    @AfterEach
    fun tearDown() {
        runCatching { dir.toFile().deleteRecursively() }
    }

    private fun repo() = GraphWorkspacesRepository(dbPath)

    private fun <T> withDb(block: (java.sql.Connection) -> T): T = CalcWinDatabase.connect(dbPath).use { c -> block(c) }

    // ------------------------------------------------------------ schema

    @Test
    fun `migration 3 creates graph tables and records schema versions 1 2 3`() {
        repo().use { it.count() }
        val tables = withDb { c ->
            c.createStatement().use { st ->
                st.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { rs ->
                    val out = ArrayList<String>()
                    while (rs.next()) out += rs.getString(1)
                    out
                }
            }
        }
        assertTrue(tables.containsAll(listOf("schema_migrations", "history", "user_functions", "variable_store", "graph_workspaces", "graph_items")), "tables: $tables")
        val versions = withDb { c ->
            c.createStatement().use { st ->
                st.executeQuery("SELECT version FROM schema_migrations ORDER BY version").use { rs ->
                    val out = ArrayList<Int>()
                    while (rs.next()) out += rs.getInt(1)
                    out
                }
            }
        }
        assertEquals(listOf(1, 2, 3), versions)

        fun columns(table: String): Set<String> = withDb { c ->
            c.createStatement().use { st ->
                st.executeQuery("PRAGMA table_info($table)").use { rs ->
                    val out = HashSet<String>()
                    while (rs.next()) out += rs.getString("name")
                    out
                }
            }
        }
        assertTrue(
            columns("graph_workspaces").containsAll(listOf("id", "name", "is_builtin", "updated_at", "view_json", "raw_xml")),
            "graph_workspaces columns: ${columns("graph_workspaces")}",
        )
        assertTrue(
            columns("graph_items").containsAll(listOf("id", "workspace_id", "position", "kind", "name", "active", "color", "payload_json")),
            "graph_items columns: ${columns("graph_items")}",
        )
        // FK graph_items.workspace_id -> graph_workspaces.id ON DELETE CASCADE
        val fks = withDb { c ->
            c.createStatement().use { st ->
                st.executeQuery("PRAGMA foreign_key_list(graph_items)").use { rs ->
                    val out = ArrayList<Triple<String, String, String>>()
                    while (rs.next()) out += Triple(rs.getString("table"), rs.getString("from"), rs.getString("on_delete"))
                    out
                }
            }
        }
        assertTrue(fks.any { it.first == "graph_workspaces" && it.second == "workspace_id" && it.third.equals("CASCADE", ignoreCase = true) }, "FKs: $fks")
    }

    // ------------------------------------------------------------ seed + read

    @Test
    fun `seedDefaults creates clean Graph1 Graph2 Graph3 templates`() {
        val repo = repo()
        assertTrue(repo.seedDefaults(), "first seed inserts builtins")
        assertFalse(repo.seedDefaults(), "second seed is a no-op")
        assertEquals(3, repo.count())
        val list = repo.list()
        assertEquals(listOf("Graph1", "Graph2", "Graph3"), list.map { it.name })
        assertTrue(list.all { it.isBuiltin }, "all seeded workspaces are built-in")
        assertTrue(list.all { it.id != null && it.updatedAt > 0L })
        assertTrue(list.all { it.view.darkTheme && it.view.showGrid && it.view.showAxes && it.view.showTicks && it.view.showLegend })
        assertTrue(list.all { it.rawXml?.contains("<document") == true }, "raw_xml cached")
        assertEquals(listOf(3, 3, 4), list.map { it.items.size }, "Graph1 2 curves+settings, Graph2 rose+circle+settings, Graph3 implicit+line+point+settings")
        assertEquals(10, repo.itemCount())

        // Graph1: x^2 with derivative + 2sin(x) with root/extremum/intersection markers
        val g1 = list[0]
        assertEquals(GraphViewport(), g1.view)
        assertEquals(listOf(GraphItemKind.CARTESIAN, GraphItemKind.CARTESIAN, GraphItemKind.SETTINGS), g1.items.map { it.kind })
        val parabola = g1.item("g1-parabola") ?: error("missing parabola")
        assertEquals("x^2", parabola.expression)
        assertTrue(parabola.showDerivative)
        assertFalse(parabola.showRoot)
        assertFalse(parabola.showExtrema)
        assertTrue(parabola.showIntersections)
        val sine = g1.item("g1-sine") ?: error("missing sine")
        assertEquals("2*sin(x)", sine.expression)
        assertTrue(sine.showRoot && sine.showExtrema && sine.showIntersections)
        assertFalse(sine.showInflection)
        assertEquals(GraphAnalysisSettings(true, true, true, true), g1.analysis)
        assertEquals("Analysis", g1.settingsItem()?.name)

        // Graph2: polar rose + parametric circle
        val g2 = list[1]
        val rose = g2.items.first { it.kind == GraphItemKind.POLAR }
        assertEquals("2*cos(3t)", rose.expression)
        assertEquals(2.0 * Math.PI, rose.endPolar, 1e-12)
        val circle = g2.items.first { it.kind == GraphItemKind.PARAMETRIC }
        assertEquals("cos(t)", circle.expression)
        assertEquals("sin(t)", circle.expression2)
        assertFalse(g2.items.any { it.kind == GraphItemKind.CARTESIAN })

        // Graph3: implicit circle + line + point
        val g3 = list[2]
        assertEquals("x^2+y^2-4", g3.items.first { it.kind == GraphItemKind.IMPLICIT }.expression)
        val line = g3.items.first { it.kind == GraphItemKind.LINE }
        assertEquals(0.5, line.slope)
        assertEquals(1.0, line.yIntersect)
        val point = g3.items.first { it.kind == GraphItemKind.POINT }
        assertEquals(2.0, point.x)
        assertEquals(0.0, point.y)

        // list/get agree; item order is preserved (positions 0..n-1)
        val first = repo.get(g1.id!!) ?: error("get(Graph1) failed")
        assertEquals(g1, first)
        val positions = withDb { c ->
            c.prepareStatement("SELECT position, kind FROM graph_items WHERE workspace_id = ? ORDER BY position").use { ps ->
                ps.setLong(1, g1.id!!)
                ps.executeQuery().use { rs ->
                    val out = ArrayList<Pair<Int, String>>()
                    while (rs.next()) out += rs.getInt(1) to rs.getString(2)
                    out
                }
            }
        }
        assertEquals(listOf(0, 1, 2), positions.map { it.first })
        assertEquals(listOf("cartesian", "cartesian", "settings"), positions.map { it.second })
        assertNull(repo.get(999_999L))
    }

    // ------------------------------------------------------------ create / rename / delete

    @Test
    fun `create rename delete honour unique names and cascade items`() {
        val repo = repo()
        repo.seedDefaults()
        val created = repo.create("My Graph")
        assertNotNull(created.id)
        assertFalse(created.isBuiltin)
        assertEquals("My Graph", created.name)
        // new workspaces start with a sensible x^2 graph + settings
        assertEquals(listOf(GraphItemKind.CARTESIAN, GraphItemKind.SETTINGS), created.items.map { it.kind })
        assertEquals("x^2", created.items[0].expression)
        assertEquals("My Graph", repo.get(created.id!!)?.name)
        assertTrue(repo.list().any { it.name == "My Graph" })
        assertEquals(4, repo.count())

        // UNIQUE(name): duplicate create and saving an existing name are rejected.
        assertThrows(IllegalArgumentException::class.java) { repo.create("My Graph") }
        assertThrows(IllegalArgumentException::class.java) { repo.create("Graph1") }
        assertThrows(IllegalArgumentException::class.java) { repo.create("   ") }
        assertThrows(IllegalArgumentException::class.java) {
            repo.save(GraphWorkspace(name = "Graph2", items = listOf(GraphItem(id = "x", kind = GraphItemKind.CARTESIAN, expression = "x"))))
        }

        // rename: success, conflict, blank, missing
        assertTrue(repo.rename(created.id!!, "Renamed Graph"))
        assertEquals("Renamed Graph", repo.get(created.id!!)?.name)
        assertFalse(repo.rename(created.id!!, "Graph1"), "conflict with builtin")
        assertFalse(repo.rename(created.id!!, "  "), "blank name")
        assertFalse(repo.rename(999_999L, "Nope"), "missing id")
        assertTrue(repo.rename(created.id!!, "Graph1") == false)
        // raw_xml is refreshed on rename
        assertTrue(repo.get(created.id!!)?.rawXml?.contains("Renamed Graph") == true)

        // delete cascades items
        assertEquals(2, repo.itemCounts()[created.id!!])
        assertTrue(repo.delete(created.id!!))
        assertNull(repo.get(created.id!!))
        assertFalse(repo.delete(created.id!!))
        assertTrue((repo.itemCounts()[created.id!!] ?: 0) == 0, "items cascade on delete")
        val orphanRows = withDb { c ->
            c.createStatement().use { st ->
                st.executeQuery("SELECT COUNT(*) FROM graph_items WHERE workspace_id = ${created.id}").use { rs -> if (rs.next()) rs.getInt(1) else -1 }
            }
        }
        assertEquals(0, orphanRows)

        // A builtin can also be deleted; the cascade still removes its items.
        assertTrue(repo.delete(g1Id(repo)))
        assertEquals(2, repo.count())
        assertEquals(7, repo.itemCount())
    }

    private fun g1Id(repo: GraphWorkspacesRepository): Long = repo.list().first { it.name == "Graph1" }.id!!

    @Test
    fun `save replaces items transactionally and round-trips custom payloads`() {
        val repo = repo()
        repo.seedDefaults()
        val g3 = repo.list().first { it.name == "Graph3" }
        val custom = GraphItem(
            id = "c1", kind = GraphItemKind.CARTESIAN, name = "Custom \"curve\"", color = 0xFFFF7F50.toInt(),
            expression = "a*x^3 - 2*x", min = -2.5, max = 3.5, showDerivative = true,
            derivativeExpression = "3*a*x^2 - 2", showRoot = false, showExtrema = true,
            showIntersections = false, showInflection = true,
        )
        val pts = GraphItem(
            id = "p1", kind = GraphItemKind.POINTS, xValues = listOf(0.5, 1.5, 2.5), yValues = listOf(-1.0, 2.0, 3.5),
            connected = true, showPoints = false, xPrefix = "t", yPrefix = "v", plotStart = 0.5, plotStep = 1.0,
        )
        val hist = GraphItem(id = "h1", kind = GraphItemKind.HISTOGRAM, values = listOf(1.0, 2.0, 2.0), freqs = listOf(2.0, 1.0, 1.0), scale = 2.0)
        val box = GraphItem(id = "b1", kind = GraphItemKind.BOXPLOT, values = listOf(1.0, 2.0, 3.0, 10.0), topY = 2.0, bottomY = -2.0)
        val settings = g3.settingsItem()!!.copy(showRoot = false, showInflection = false)
        val newItems = listOf(custom, pts, hist, box, settings)
        val saved = repo.save(g3.copy(items = newItems))
        assertEquals(g3.id, saved.id)
        assertEquals(newItems, saved.items)
        val loaded = repo.get(g3.id!!) ?: error("reload failed")
        assertEquals(newItems, loaded.items)
        assertEquals(saved.view, loaded.view)
        assertEquals("Custom \"curve\"", loaded.items[0].name)
        assertEquals(-2.5, loaded.items[0].min)
        assertEquals(3.5, loaded.items[0].max)
        assertEquals("3*a*x^2 - 2", loaded.items[0].derivativeExpression)
        assertEquals(false, loaded.items[0].showRoot)
        assertEquals(GraphAnalysisSettings(showIntersect = true, showRoot = false, showExtrema = true, showInflection = false), loaded.analysis)

        // Old Graph3 rows are gone: only the 5 new items exist at positions 0..4.
        val rows = withDb { c ->
            c.prepareStatement("SELECT position, kind, name, active, color FROM graph_items WHERE workspace_id = ? ORDER BY position").use { ps ->
                ps.setLong(1, g3.id!!)
                ps.executeQuery().use { rs ->
                    val out = ArrayList<List<Any?>>()
                    while (rs.next()) out += listOf(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getInt(4), rs.getInt(5))
                    out
                }
            }
        }
        assertEquals(5, rows.size)
        assertEquals(listOf(0, 1, 2, 3, 4), rows.map { it[0] })
        assertEquals(listOf("cartesian", "points", "histogram", "boxplot", "settings"), rows.map { it[1] })
        assertEquals(listOf("c1", "p1", "h1", "b1"), loaded.items.take(4).map { it.id })
        assertEquals(1, rows[0][3], "active column")
        assertEquals(0xFFFF7F50.toInt(), rows[0][4], "color column")
        assertEquals(5, repo.itemCounts()[g3.id!!])
        // payload_json is full JSON that decodes to the same item
        val payload = withDb { c ->
            c.prepareStatement("SELECT payload_json FROM graph_items WHERE workspace_id = ? AND position = 0").use { ps ->
                ps.setLong(1, g3.id!!)
                ps.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
            }
        }
        assertNotNull(payload)
        assertTrue(payload!!.contains("\"expression\":\"a*x^3 - 2*x\""), "payload: $payload")
        assertTrue(payload.contains("\"showDerivative\":true"))
        assertTrue(payload.contains("\"derivativeExpression\":\"3*a*x^2 - 2\""))
        // raw_xml refreshed with the new content
        assertTrue(loaded.rawXml?.contains("a*x^3 - 2*x") == true, "raw_xml should reflect saved items")

        // Saving a brand-new workspace without an id inserts it and returns an id.
        val inserted = repo.save(GraphWorkspace(name = "Inserted", items = listOf(GraphItem(id = "only", kind = GraphItemKind.POINT, x = 1.0, y = 2.0))))
        assertNotNull(inserted.id)
        assertEquals("Inserted", repo.get(inserted.id!!)?.name)
        assertTrue(repo.get(inserted.id!!)!!.items.any { it.id == "only" && it.kind == GraphItemKind.POINT })
        // Saving with an unknown id inserts under a fresh id rather than failing.
        val unknown = repo.save(GraphWorkspace(id = 987_654L, name = "Unknown Id", items = listOf(GraphItem(id = "p", kind = GraphItemKind.POINT))))
        assertNotNull(unknown.id)
        assertTrue(unknown.id != 987_654L)
        assertEquals(5, repo.count())
    }

    @Test
    fun `clearAll removes user workspaces or resets to builtins`() {
        val repo = repo()
        repo.seedDefaults()
        val u1 = repo.create("User A")
        val u2 = repo.create("User B")
        assertEquals(5, repo.count())
        val deletedUser = repo.clearAll(includeBuiltins = false)
        assertEquals(2, deletedUser)
        assertEquals(listOf("Graph1", "Graph2", "Graph3"), repo.list().map { it.name })
        assertNull(repo.get(u1.id!!))
        assertNull(repo.get(u2.id!!))
        assertEquals(10, repo.itemCount(), "user items were removed")

        // includeBuiltins = true wipes everything and re-seeds Graph1..3.
        val before = repo.count()
        val deleted = repo.clearAll(includeBuiltins = true)
        assertEquals(before, deleted)
        val list = repo.list()
        assertEquals(listOf("Graph1", "Graph2", "Graph3"), list.map { it.name })
        assertTrue(list.all { it.isBuiltin })
        assertEquals(10, repo.itemCount(), "no orphan items after reset")
        val g1 = list.first { it.name == "Graph1" }
        assertEquals("x^2", g1.items.first { it.kind == GraphItemKind.CARTESIAN }.expression)
        assertTrue(g1.rawXml?.contains("<document") == true)
    }

    @Test
    fun `workspaces persist across repository instances`() {
        val first = repo()
        first.seedDefaults()
        val created = first.create("Persisted")
        first.save(created.copy(items = created.items + GraphItem(id = "extra", kind = GraphItemKind.LINE, slope = 2.0, yIntersect = -1.0)))
        first.close()
        val second = repo()
        val loaded = second.findByName("Persisted") ?: error("workspace not persisted")
        assertTrue(loaded.items.any { it.id == "extra" && it.kind == GraphItemKind.LINE && it.slope == 2.0 })
        assertEquals(4, second.count())
        second.close()
    }

    // ------------------------------------------------------------ XML glue

    @Test
    fun `exportXml and importXml round-trip and resolve name conflicts`() {
        val repo = repo()
        repo.seedDefaults()
        val g1 = repo.list().first { it.name == "Graph1" }
        val xml = repo.exportXml(g1.id!!)
        assertNotNull(xml)
        assertTrue(xml!!.contains("<document"), "export: ${xml.take(80)}")
        assertTrue(xml.contains("function=\"2*sin(x)\""))
        assertNull(repo.exportXml(999_999L))

        // import with an explicit name
        val imported = repo.importXml("Imported Graph", xml)
        assertTrue(imported.ok, "errors: ${imported.errors}")
        assertTrue(imported.errors.isEmpty(), "clean XML should import without notes: ${imported.errors}")
        val ws = imported.workspace ?: error("no imported workspace")
        assertNotNull(ws.id)
        assertEquals("Imported Graph", ws.name)
        assertFalse(ws.isBuiltin)
        assertEquals(g1.items, ws.items, "items survive XML round-trip through the repo")
        assertEquals(g1.view, ws.view)
        assertTrue(repo.list().any { it.id == ws.id })

        // the same name again gets a " (2)" suffix instead of failing UNIQUE(name)
        val again = repo.importXml("Imported Graph", xml)
        assertEquals("Imported Graph (2)", again.workspace?.name)
        // name from the XML <document name="Graph1">, which collides with the builtin
        val unnamed = repo.importXml(null, xml)
        assertEquals("Graph1 (2)", unnamed.workspace?.name)
        val fromXmlName = repo.importXml("", xml.replace("name=\"Graph1\"", "name=\"Fresh Name\""))
        assertEquals("Fresh Name", fromXmlName.workspace?.name)

        // fatal XML errors
        val bad = repo.importXml("Bad", "<document><cartesian")
        assertNull(bad.workspace)
        assertTrue(bad.errors.isNotEmpty())
        assertFalse(bad.ok)
        val otherRoot = repo.importXml("Bad", "<root><bounds/></root>")
        assertNull(otherRoot.workspace)
        assertTrue(otherRoot.errors.any { it.contains("document") }, "errors: ${otherRoot.errors}")
        // non-fatal errors are reported but the workspace is still saved
        val tolerant = repo.importXml("Tolerant", "<document><bounds minX=\"oops\" maxX=\"5\"/><cartesian function=\"x^2\" color=\"nope\"/></document>")
        assertTrue(tolerant.ok)
        assertTrue(tolerant.errors.size >= 2, "errors: ${tolerant.errors}")
        assertEquals("Tolerant", tolerant.workspace?.name)

        // import does not mutate/consume raw_xml: exported XML is stored canonically
        val stored = repo.get(ws.id!!)!!
        assertTrue(stored.rawXml?.contains("<document") == true)
        assertEquals(GraphXml.export(stored), repo.exportXml(ws.id!!))
    }
}
