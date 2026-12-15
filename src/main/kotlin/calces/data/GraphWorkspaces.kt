package calces.data

import calces.graph.GraphDefaults
import calces.graph.GraphImportResult
import calces.graph.GraphItem
import calces.graph.GraphItemKind
import calces.graph.GraphViewport
import calces.graph.GraphWorkspace
import calces.graph.GraphXml
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.nio.file.Path
import java.sql.Connection
import java.sql.ResultSet

/**
 * SQLite persistence for graph workspaces (migration 3: `graph_workspaces` +
 * `graph_items`, PRE_BUILD_SPEC.md §3.6).
 *
 *  - `view_json` stores the [GraphViewport] JSON.
 *  - each item is stored in `graph_items` with its ordering `position`, kind,
 *    name/active/color columns and the full [GraphItem] JSON in `payload_json`
 *    (the payload is authoritative on load; columns are for querying).
 *  - `raw_xml` caches the canonical workspace XML for exports / round-trip
 *    fidelity; it is refreshed on every save.
 *  - `save` runs in a single transaction: update the workspace row, replace all
 *    of its `graph_items` (delete + insert in order), commit; rollback on error.
 *  - built-in workspaces Graph1..Graph3 are seeded by [seedDefaults]; clearing
 *    with `includeBuiltins = true` re-seeds them.
 *  - the repository enables `PRAGMA foreign_keys=ON` on every connection it
 *    opens so `ON DELETE CASCADE` removes items with their workspace.
 *
 * Name uniqueness follows the schema's `UNIQUE(name)`: conflicting names raise
 * [IllegalArgumentException] from [save]/[create]; [rename] returns false.
 */
class GraphWorkspacesRepository(private val dbPath: Path) : AutoCloseable {
    private val log = LoggerFactory.getLogger(GraphWorkspacesRepository::class.java)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    init {
        CalcesDatabase.ensureSchema(dbPath)
    }

    private fun open(): Connection {
        val c = CalcesDatabase.connect(dbPath)
        // ensureSchema enables foreign keys only on its own connection; make sure
        // this connection enforces ON DELETE CASCADE too.
        runCatching { c.createStatement().use { it.execute("PRAGMA foreign_keys=ON") } }
            .onFailure { log.warn("Could not enable foreign keys for graph repository", it) }
        return c
    }

    // ------------------------------------------------------------ seeding / counts

    /**
     * Inserts the clean defaults Graph1..Graph3 when the table is empty.
     * Returns true when rows were inserted, false when workspaces already exist.
     */
    @Synchronized
    fun seedDefaults(): Boolean {
        open().use { c ->
            val existing = countWorkspaces(c)
            if (existing > 0) return false
            c.autoCommit = false
            try {
                for (ws in GraphDefaults.builtins()) insertWorkspaceLocked(c, ws)
                c.commit()
                return true
            } catch (t: Throwable) {
                runCatching { c.rollback() }
                throw t
            }
        }
    }

    @Synchronized
    fun count(): Int = open().use { c -> countWorkspaces(c) }

    /** Number of `graph_items` rows (all workspaces); used by tests/diagnostics. */
    @Synchronized
    fun itemCount(): Int = open().use { c ->
        c.createStatement().use { st ->
            st.executeQuery("SELECT COUNT(*) FROM graph_items").use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }
    }

    // ------------------------------------------------------------ reads

    /** All workspaces ordered by id (built-ins seeded first, then user workspaces) with items loaded. */
    @Synchronized
    fun list(): List<GraphWorkspace> = open().use { c ->
        c.createStatement().use { st ->
            st.executeQuery(
                "SELECT id, name, is_builtin, updated_at, view_json, raw_xml FROM graph_workspaces ORDER BY id ASC",
            ).use { rs ->
                val out = ArrayList<GraphWorkspace>()
                while (rs.next()) {
                    val id = rs.getLong("id")
                    out += rs.toWorkspace(c, id)
                }
                out
            }
        }
    }

    @Synchronized
    fun get(id: Long): GraphWorkspace? = open().use { c -> readWorkspace(c, id) }

    @Synchronized
    fun findByName(name: String): GraphWorkspace? = open().use { c ->
        val id = c.prepareStatement("SELECT id FROM graph_workspaces WHERE name = ?").use { ps ->
            ps.setString(1, name.trim())
            ps.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) else null }
        }
        if (id == null) null else readWorkspace(c, id)
    }

    /** Expands every workspace id → item count (diagnostics/tests). */
    @Synchronized
    fun itemCounts(): Map<Long, Int> = open().use { c ->
        c.createStatement().use { st ->
            st.executeQuery("SELECT workspace_id, COUNT(*) AS n FROM graph_items GROUP BY workspace_id").use { rs ->
                val out = LinkedHashMap<Long, Int>()
                while (rs.next()) out[rs.getLong("workspace_id")] = rs.getInt("n")
                out
            }
        }
    }

    // ------------------------------------------------------------ writes

    /**
     * Inserts or updates a workspace and replaces its items atomically.
     * Returns the saved workspace (with id, updatedAt and refreshed rawXml).
     * Throws [IllegalArgumentException] for a blank or duplicate name.
     */
    @Synchronized
    fun save(workspace: GraphWorkspace): GraphWorkspace {
        val ws = workspace.normalized().copy(name = workspace.name.trim())
        if (ws.name.isEmpty()) throw IllegalArgumentException("Workspace name is required")
        val now = System.currentTimeMillis()
        open().use { c ->
            c.autoCommit = false
            try {
                val existing = if (ws.id != null) readWorkspaceRow(c, ws.id) else null
                val conflict = workspaceIdByName(c, ws.name)
                if (conflict != null && conflict != existing?.first) {
                    throw IllegalArgumentException("A workspace named '${ws.name}' already exists")
                }
                val id: Long
                val builtin: Boolean
                if (existing == null) {
                    id = insertWorkspaceRow(c, ws.name, ws.isBuiltin, now, ws.view, null)
                    builtin = ws.isBuiltin
                } else {
                    id = existing.first
                    builtin = existing.second
                    c.prepareStatement(
                        "UPDATE graph_workspaces SET name = ?, is_builtin = ?, updated_at = ?, view_json = ?, raw_xml = ? WHERE id = ?",
                    ).use { ps ->
                        ps.setString(1, ws.name)
                        ps.setInt(2, if (builtin) 1 else 0)
                        ps.setLong(3, now)
                        ps.setString(4, encodeView(ws.view))
                        ps.setString(5, null)
                        ps.setLong(6, id)
                        ps.executeUpdate()
                    }
                }
                replaceItemsLocked(c, id, ws.items)
                val saved = ws.copy(id = id, isBuiltin = builtin, updatedAt = now, rawXml = null).normalized()
                val xml = runCatching { GraphXml.export(saved) }.getOrNull()
                c.prepareStatement("UPDATE graph_workspaces SET raw_xml = ? WHERE id = ?").use { ps ->
                    ps.setString(1, xml)
                    ps.setLong(2, id)
                    ps.executeUpdate()
                }
                c.commit()
                return saved.copy(rawXml = xml)
            } catch (t: Throwable) {
                runCatching { c.rollback() }
                throw t
            }
        }
    }

    /**
     * Creates a workspace (with a sensible default `x^2` graph and settings item)
     * and returns it. [builtin] marks it as a built-in.
     */
    @Synchronized
    fun create(name: String, builtin: Boolean = false): GraphWorkspace {
        val clean = name.trim()
        if (clean.isEmpty()) throw IllegalArgumentException("Workspace name is required")
        val seed = GraphDefaults.forName(clean)
        val base = if (seed.items.isNotEmpty()) {
            seed.copy(name = clean, isBuiltin = builtin, id = null, rawXml = null)
        } else {
            GraphWorkspace(name = clean, isBuiltin = builtin)
                .withItem(GraphItem.defaultFor(GraphItemKind.CARTESIAN, 0, id = "item-1"))
                .normalized()
        }
        return save(base)
    }

    /** Renames a workspace. Returns false when the id is unknown, the name is blank or already taken. */
    @Synchronized
    fun rename(id: Long, name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty()) return false
        open().use { c ->
            val existing = readWorkspaceRow(c, id) ?: return false
            val conflict = workspaceIdByName(c, clean)
            if (conflict != null && conflict != id) return false
            val ws = readWorkspace(c, id)?.copy(name = clean) ?: return false
            val now = System.currentTimeMillis()
            val xml = runCatching { GraphXml.export(ws) }.getOrNull()
            c.prepareStatement("UPDATE graph_workspaces SET name = ?, updated_at = ?, raw_xml = ? WHERE id = ?").use { ps ->
                ps.setString(1, clean)
                ps.setLong(2, now)
                ps.setString(3, xml)
                ps.setLong(4, id)
                ps.executeUpdate()
            }
            return true
        }
    }

    /** Deletes a workspace; its items are removed by the foreign-key cascade. */
    @Synchronized
    fun delete(id: Long): Boolean = open().use { c ->
        c.prepareStatement("DELETE FROM graph_workspaces WHERE id = ?").use { ps ->
            ps.setLong(1, id)
            ps.executeUpdate() > 0
        }
    }

    /**
     * Clears workspaces.
     *  - [includeBuiltins] = false: deletes only user workspaces (built-ins stay).
     *  - [includeBuiltins] = true: deletes everything and re-seeds Graph1..Graph3.
     * Returns the number of workspace rows deleted.
     */
    @Synchronized
    fun clearAll(includeBuiltins: Boolean = false): Int {
        open().use { c ->
            c.autoCommit = false
            try {
                // Count workspace rows explicitly: SQLite's update count also includes rows
                // removed by the ON DELETE CASCADE, so executeUpdate() is not the workspace count.
                val toDelete = if (includeBuiltins) {
                    countWorkspaces(c)
                } else {
                    c.createStatement().use { st ->
                        st.executeQuery("SELECT COUNT(*) FROM graph_workspaces WHERE is_builtin = 0").use { rs ->
                            if (rs.next()) rs.getInt(1) else 0
                        }
                    }
                }
                if (includeBuiltins) {
                    c.createStatement().use { st -> st.executeUpdate("DELETE FROM graph_workspaces") }
                    for (ws in GraphDefaults.builtins()) insertWorkspaceLocked(c, ws)
                } else {
                    c.createStatement().use { st -> st.executeUpdate("DELETE FROM graph_workspaces WHERE is_builtin = 0") }
                }
                c.commit()
                return toDelete
            } catch (t: Throwable) {
                runCatching { c.rollback() }
                throw t
            }
        }
    }

    // ------------------------------------------------------------ XML import / export

    /** Exports the workspace as app-style `<document>` XML, or null when the id is unknown. */
    @Synchronized
    fun exportXml(id: Long): String? = open().use { c -> readWorkspace(c, id)?.let { GraphXml.export(it) } }

    /**
     * Imports workspace XML, saves it and returns the stored workspace.
     * [name] overrides the name from the XML; blank names fall back to the XML
     * name or "Imported". Existing names get a " (2)", " (3)", … suffix.
     * Fatal XML errors return a result with a null workspace; non-fatal parse
     * errors are preserved in [GraphImportResult.errors].
     */
    @Synchronized
    fun importXml(name: String? = null, xml: String): GraphImportResult {
        val parsed = GraphXml.import(xml)
        val source = parsed.workspace
            ?: return GraphImportResult(null, parsed.errors.ifEmpty { listOf("Could not parse workspace XML") })
        val baseName = name?.trim()?.takeIf { it.isNotEmpty() }
            ?: source.name.trim().takeIf { it.isNotEmpty() }
            ?: "Imported"
        open().use { c ->
            val unique = uniqueName(c, baseName)
            val toSave = source.copy(id = null, name = unique, isBuiltin = false, rawXml = null)
            return try {
                val saved = save(toSave)
                GraphImportResult(saved, parsed.errors)
            } catch (t: Throwable) {
                GraphImportResult(null, parsed.errors + (t.message ?: "Could not save imported workspace"))
            }
        }
    }

    private fun uniqueName(c: Connection, base: String): String {
        if (workspaceIdByName(c, base) == null) return base
        for (i in 2..200) {
            val candidate = "$base ($i)"
            if (workspaceIdByName(c, candidate) == null) return candidate
        }
        return "$base (${System.currentTimeMillis()})"
    }

    // ------------------------------------------------------------ SQL helpers

    private fun countWorkspaces(c: Connection): Int = c.createStatement().use { st ->
        st.executeQuery("SELECT COUNT(*) FROM graph_workspaces").use { rs -> if (rs.next()) rs.getInt(1) else 0 }
    }

    private fun workspaceIdByName(c: Connection, name: String): Long? =
        c.prepareStatement("SELECT id FROM graph_workspaces WHERE name = ?").use { ps ->
            ps.setString(1, name)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) else null }
        }

    /** Returns (id, isBuiltin) for an existing workspace row, or null. */
    private fun readWorkspaceRow(c: Connection, id: Long): Pair<Long, Boolean>? =
        c.prepareStatement("SELECT id, is_builtin FROM graph_workspaces WHERE id = ?").use { ps ->
            ps.setLong(1, id)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) to (rs.getInt(2) != 0) else null }
        }

    private fun encodeView(view: GraphViewport): String =
        json.encodeToString(GraphViewport.serializer(), view.sanitized())

    private fun insertWorkspaceRow(
        c: Connection,
        name: String,
        builtin: Boolean,
        now: Long,
        view: GraphViewport,
        rawXml: String?,
    ): Long {
        c.prepareStatement(
            "INSERT INTO graph_workspaces(name, is_builtin, updated_at, view_json, raw_xml) VALUES (?, ?, ?, ?, ?)",
            java.sql.Statement.RETURN_GENERATED_KEYS,
        ).use { ps ->
            ps.setString(1, name)
            ps.setInt(2, if (builtin) 1 else 0)
            ps.setLong(3, now)
            ps.setString(4, encodeView(view))
            ps.setString(5, rawXml)
            ps.executeUpdate()
            ps.generatedKeys.use { keys -> if (keys.next()) return keys.getLong(1) }
        }
        error("Could not insert workspace '$name'")
    }

    /** Inserts a built-in workspace and its items inside the caller's transaction (used by seeding/clear). */
    private fun insertWorkspaceLocked(c: Connection, workspace: GraphWorkspace): Long {
        val ws = workspace.normalized().copy(name = workspace.name.trim(), isBuiltin = true)
        val now = System.currentTimeMillis()
        val conflict = workspaceIdByName(c, ws.name)
        if (conflict != null) {
            // Seeding is idempotent-ish: never violate UNIQUE(name).
            return conflict
        }
        val id = insertWorkspaceRow(c, ws.name, true, now, ws.view, null)
        replaceItemsLocked(c, id, ws.items)
        val xml = runCatching { GraphXml.export(ws.copy(id = id, updatedAt = now)) }.getOrNull()
        c.prepareStatement("UPDATE graph_workspaces SET raw_xml = ? WHERE id = ?").use { ps ->
            ps.setString(1, xml)
            ps.setLong(2, id)
            ps.executeUpdate()
        }
        return id
    }

    private fun replaceItemsLocked(c: Connection, workspaceId: Long, items: List<GraphItem>) {
        c.prepareStatement("DELETE FROM graph_items WHERE workspace_id = ?").use { ps ->
            ps.setLong(1, workspaceId)
            ps.executeUpdate()
        }
        c.prepareStatement(
            """
            INSERT INTO graph_items(workspace_id, position, kind, name, active, color, payload_json)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { ps ->
            for ((position, item) in items.withIndex()) {
                ps.setLong(1, workspaceId)
                ps.setInt(2, position)
                ps.setString(3, item.kind.wire)
                ps.setString(4, item.name.takeIf { it.isNotBlank() })
                ps.setInt(5, if (item.active) 1 else 0)
                ps.setInt(6, item.color)
                ps.setString(7, json.encodeToString(GraphItem.serializer(), item))
                ps.addBatch()
            }
            ps.executeBatch()
        }
    }

    private fun readWorkspace(c: Connection, id: Long): GraphWorkspace? {
        c.prepareStatement(
            "SELECT id, name, is_builtin, updated_at, view_json, raw_xml FROM graph_workspaces WHERE id = ?",
        ).use { ps ->
            ps.setLong(1, id)
            ps.executeQuery().use { rs ->
                if (!rs.next()) return null
                return rs.toWorkspace(c, id)
            }
        }
    }

    private fun ResultSet.toWorkspace(c: Connection, id: Long): GraphWorkspace {
        val view = runCatching {
            json.decodeFromString(GraphViewport.serializer(), getString("view_json") ?: "")
        }.getOrNull() ?: GraphViewport()
        return GraphWorkspace(
            id = id,
            name = getString("name") ?: "",
            isBuiltin = getInt("is_builtin") != 0,
            updatedAt = getLong("updated_at"),
            view = view.sanitized(),
            items = loadItems(c, id),
            rawXml = getString("raw_xml"),
        )
    }

    private fun loadItems(c: Connection, workspaceId: Long): List<GraphItem> {
        c.prepareStatement(
            "SELECT kind, name, active, color, payload_json FROM graph_items WHERE workspace_id = ? ORDER BY position ASC",
        ).use { ps ->
            ps.setLong(1, workspaceId)
            ps.executeQuery().use { rs ->
                val out = ArrayList<GraphItem>()
                while (rs.next()) {
                    val payload = rs.getString("payload_json") ?: ""
                    val decoded = runCatching { json.decodeFromString(GraphItem.serializer(), payload) }.getOrNull()
                    if (decoded != null) {
                        out += decoded
                        continue
                    }
                    // Corrupt payload fallback: reconstruct from the indexed columns.
                    val kind = GraphItemKind.fromWire(rs.getString("kind")) ?: continue
                    out += GraphItem(
                        id = "item-${out.size + 1}",
                        kind = kind,
                        name = rs.getString("name") ?: "",
                        active = rs.getInt("active") != 0,
                        color = rs.getInt("color"),
                    )
                }
                return out
            }
        }
    }

    /** No persistent connection is held; present for symmetry with AutoCloseable. */
    override fun close() {
        log.debug("GraphWorkspacesRepository closed ({})", dbPath)
    }
}
