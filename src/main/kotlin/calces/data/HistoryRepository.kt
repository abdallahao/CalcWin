package calces.data

import calces.platform.AppPaths
import org.slf4j.LoggerFactory
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet

/**
 * SQLite history repository.
 *
 * Schema follows PRE_BUILD_SPEC.md §3.6: table `history` plus `schema_migrations`
 * (the Android app had no SQLite/Room for user data; this is the clean port's
 * proposed schema). The token-tree JSON is stored verbatim in `input_json`
 * (version 2.0 AST document) and the formatted result in `output_json`.
 *
 * The number of rows is capped at [limit] (default 1000); the newest rows win.
 */
class HistoryRepository(
    private val dbPath: Path,
    limit: Int = AppSettings.DEFAULT_HISTORY_LIMIT,
) : AutoCloseable {
    private val log = LoggerFactory.getLogger(HistoryRepository::class.java)

    @Volatile
    var limit: Int = limit.coerceIn(1, AppSettings.MAX_HISTORY_LIMIT)
        private set

    init {
        CalcesDatabase.ensureSchema(dbPath)
    }

    private fun open(): Connection = CalcesDatabase.connect(dbPath)

    @Synchronized
    fun add(
        inputText: String,
        inputJson: String,
        outputText: String,
        outputJson: String,
        mode: String = "COMPUTE",
        kind: String = "expression",
        createdAt: Long = System.currentTimeMillis(),
    ): Long {
        open().use { c ->
            c.autoCommit = false
            try {
                val id = c.prepareStatement(
                    """
                    INSERT INTO history(created_at, mode, kind, input_json, output_json, input_text, output_text)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent(),
                    java.sql.Statement.RETURN_GENERATED_KEYS,
                ).use { ps ->
                    ps.setLong(1, createdAt)
                    ps.setString(2, mode)
                    ps.setString(3, kind)
                    ps.setString(4, inputJson)
                    ps.setString(5, outputJson)
                    ps.setString(6, inputText)
                    ps.setString(7, outputText)
                    ps.executeUpdate()
                    ps.generatedKeys.use { keys ->
                        if (keys.next()) keys.getLong(1) else -1L
                    }
                }
                trimLocked(c)
                c.commit()
                return id
            } catch (t: Throwable) {
                runCatching { c.rollback() }
                throw t
            }
        }
    }

    @Synchronized
    fun list(maxRows: Int = limit): List<HistoryEntry> {
        open().use { c ->
            c.prepareStatement(
                """
                SELECT id, created_at, mode, kind, input_json, output_json, input_text, output_text,
                       category_code, source_unit_code, target_unit_code, source_value_json
                FROM history
                ORDER BY created_at DESC, id DESC
                LIMIT ?
                """.trimIndent(),
            ).use { ps ->
                ps.setInt(1, maxRows.coerceAtLeast(1))
                ps.executeQuery().use { rs ->
                    val out = ArrayList<HistoryEntry>()
                    while (rs.next()) out += rs.toEntry()
                    return out
                }
            }
        }
    }

    @Synchronized
    fun count(): Int = open().use { c ->
        c.createStatement().use { st ->
            st.executeQuery("SELECT COUNT(*) FROM history").use { rs ->
                if (rs.next()) rs.getInt(1) else 0
            }
        }
    }

    @Synchronized
    fun delete(id: Long): Boolean = open().use { c ->
        c.prepareStatement("DELETE FROM history WHERE id = ?").use { ps ->
            ps.setLong(1, id)
            ps.executeUpdate() > 0
        }
    }

    @Synchronized
    fun clear(): Int = open().use { c ->
        c.createStatement().use { st -> st.executeUpdate("DELETE FROM history") }
    }

    @Synchronized
    fun updateLimit(newLimit: Int) {
        limit = newLimit.coerceIn(1, AppSettings.MAX_HISTORY_LIMIT)
        open().use { c ->
            c.autoCommit = false
            try {
                trimLocked(c)
                c.commit()
            } catch (t: Throwable) {
                runCatching { c.rollback() }
                throw t
            }
        }
    }

    /** Deletes rows beyond [limit] (oldest first by created_at/id). */
    private fun trimLocked(c: Connection) {
        c.prepareStatement(
            """
            DELETE FROM history WHERE id NOT IN (
              SELECT id FROM history ORDER BY created_at DESC, id DESC LIMIT ?
            )
            """.trimIndent(),
        ).use { ps ->
            ps.setInt(1, limit)
            ps.executeUpdate()
        }
    }

    private fun ResultSet.toEntry(): HistoryEntry = HistoryEntry(
        id = getLong("id"),
        createdAt = getLong("created_at"),
        mode = getString("mode") ?: "COMPUTE",
        kind = getString("kind") ?: "expression",
        inputText = getString("input_text") ?: "",
        outputText = getString("output_text") ?: "",
        inputJson = getString("input_json") ?: "",
        outputJson = getString("output_json") ?: "",
        categoryCode = getString("category_code"),
        sourceUnitCode = getString("source_unit_code"),
        targetUnitCode = getString("target_unit_code"),
        sourceValueJson = getString("source_value_json"),
    )

    /** No persistent connection is held; present for symmetry with AutoCloseable. */
    override fun close() {
        log.debug("HistoryRepository closed ({})", dbPath)
    }
}
