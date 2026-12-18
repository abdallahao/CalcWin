package calcwin.data

import calcwin.platform.AppPaths
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager

/**
 * Single SQLite database (`%APPDATA%\CalcWin\calcwin.db`).
 *
 * Schema:
 *  - migration 1: `history`
 *  - migration 2 (Phase 2): `user_functions`, `variable_store`
 *  - migration 3 (Phase 3): `graph_workspaces`, `graph_items`
 *
 * `schema_migrations` records applied versions; tables are created idempotently
 * (`CREATE TABLE IF NOT EXISTS`) so upgrading a Phase 1 database is safe.
 */
object CalcWinDatabase {
    const val SCHEMA_VERSION = 3

    /** Snapshot the legacy database once, including committed WAL pages. Never merge or overwrite. */
    fun prepareAppDatabase(dir: Path): Path {
        val current = AppPaths.dbFile(dir)
        val legacy = dir.resolve("calces.db")
        if (Files.exists(current) || Files.notExists(legacy)) return current

        val snapshot = Files.createTempFile(dir, "calcwin-upgrade-", ".db")
        try {
            connect(legacy).use { source ->
                source.prepareStatement("VACUUM INTO ?").use { statement ->
                    statement.setString(1, snapshot.toAbsolutePath().toString())
                    statement.execute()
                }
            }
            Files.move(snapshot, current)
        } finally {
            Files.deleteIfExists(snapshot)
        }
        return current
    }

    fun connect(dbPath: Path): Connection {
        dbPath.toAbsolutePath().parent?.let { AppPaths.ensureDir(it) }
        val connection = DriverManager.getConnection("jdbc:sqlite:${dbPath.toAbsolutePath()}")
        // Foreign keys are per-connection in SQLite; enable them for cascade deletes.
        connection.createStatement().use { it.execute("PRAGMA foreign_keys=ON") }
        connection.createStatement().use { it.execute("PRAGMA busy_timeout=5000") }
        return connection
    }

    fun ensureSchema(dbPath: Path) {
        dbPath.toAbsolutePath().parent?.let { AppPaths.ensureDir(it) }
        connect(dbPath).use { c ->
            c.createStatement().use { st ->
                st.execute("PRAGMA journal_mode=WAL")
                st.execute("PRAGMA busy_timeout=5000")
                st.execute("PRAGMA foreign_keys=ON")
                st.execute(
                    """
                    CREATE TABLE IF NOT EXISTS schema_migrations (
                      version INTEGER PRIMARY KEY,
                      applied_at INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                st.execute(
                    """
                    CREATE TABLE IF NOT EXISTS history (
                      id INTEGER PRIMARY KEY AUTOINCREMENT,
                      created_at INTEGER NOT NULL,
                      mode TEXT NOT NULL DEFAULT 'COMPUTE',
                      kind TEXT NOT NULL DEFAULT 'expression' CHECK (kind IN ('expression','unit_conversion')),
                      input_json TEXT NOT NULL,
                      output_json TEXT NOT NULL,
                      input_text TEXT,
                      output_text TEXT,
                      category_code TEXT,
                      source_unit_code TEXT,
                      target_unit_code TEXT,
                      source_value_json TEXT
                    )
                    """.trimIndent(),
                )
                st.execute("CREATE INDEX IF NOT EXISTS idx_history_created_desc ON history(created_at DESC)")
                st.execute(
                    """
                    CREATE TABLE IF NOT EXISTS user_functions (
                      id TEXT PRIMARY KEY,
                      name TEXT NOT NULL,
                      params_json TEXT NOT NULL,
                      expression TEXT NOT NULL,
                      description TEXT,
                      sort_order INTEGER NOT NULL DEFAULT 0,
                      created_at INTEGER NOT NULL,
                      updated_at INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                st.execute("CREATE UNIQUE INDEX IF NOT EXISTS ux_user_functions_name ON user_functions(name COLLATE NOCASE)")
                st.execute(
                    """
                    CREATE TABLE IF NOT EXISTS variable_store (
                      namespace TEXT NOT NULL,
                      name TEXT NOT NULL,
                      value_text TEXT NOT NULL,
                      updated_at INTEGER NOT NULL,
                      PRIMARY KEY (namespace, name)
                    )
                    """.trimIndent(),
                )
                // Phase 3 migration 3: graph workspaces/items.
                st.execute(
                    """
                    CREATE TABLE IF NOT EXISTS graph_workspaces (
                      id INTEGER PRIMARY KEY AUTOINCREMENT,
                      name TEXT NOT NULL UNIQUE,
                      is_builtin INTEGER NOT NULL DEFAULT 0,
                      updated_at INTEGER NOT NULL,
                      view_json TEXT,
                      raw_xml TEXT
                    )
                    """.trimIndent(),
                )
                st.execute(
                    """
                    CREATE TABLE IF NOT EXISTS graph_items (
                      id INTEGER PRIMARY KEY AUTOINCREMENT,
                      workspace_id INTEGER NOT NULL REFERENCES graph_workspaces(id) ON DELETE CASCADE,
                      position INTEGER NOT NULL,
                      kind TEXT NOT NULL CHECK (kind IN ('cartesian','polar','parametric','implicit','point','points','histogram','boxplot','line','settings')),
                      name TEXT,
                      active INTEGER NOT NULL DEFAULT 1,
                      color INTEGER,
                      payload_json TEXT NOT NULL,
                      UNIQUE(workspace_id, position)
                    )
                    """.trimIndent(),
                )
                st.execute("CREATE INDEX IF NOT EXISTS idx_graph_items_ws ON graph_items(workspace_id, position)")
                val now = System.currentTimeMillis()
                st.execute("INSERT OR IGNORE INTO schema_migrations(version, applied_at) VALUES (1, $now)")
                st.execute("INSERT OR IGNORE INTO schema_migrations(version, applied_at) VALUES (2, $now)")
                st.execute("INSERT OR IGNORE INTO schema_migrations(version, applied_at) VALUES (3, $now)")
            }
        }
    }
}
