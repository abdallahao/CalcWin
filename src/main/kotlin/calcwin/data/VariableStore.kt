package calcwin.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Path

/** Matrix cell grid, e.g. MatA = [["1","2"],["3","4"]] (cells are Symja expressions). */
@Serializable
data class MatrixData(val rows: List<List<String>> = emptyList()) {
    val rowCount: Int get() = rows.size
    val colCount: Int get() = rows.firstOrNull()?.size ?: 0

    /** Symja list-of-lists literal; blank cells become 0. */
    fun toSymjaLiteral(): String = rows.joinToString(", ", "{", "}") { row ->
        row.joinToString(", ", "{", "}") { cell -> cell.trim().ifEmpty { "0" } }
    }

    fun withCell(rowIndex: Int, col: Int, value: String): MatrixData =
        copy(rows = rows.mapIndexed { r, row ->
            if (r != rowIndex) row else row.mapIndexed { c, old -> if (c == col) value else old }
        })

    companion object {
        fun blank(rows: Int, cols: Int, fill: String = "0") = MatrixData(List(rows) { List(cols) { fill } })
    }
}

@Serializable
data class VectorData(val values: List<String> = emptyList()) {
    fun toSymjaLiteral(): String = values.joinToString(", ", "{", "}") { it.trim().ifEmpty { "0" } }
    fun withValue(index: Int, value: String): VectorData =
        copy(values = values.mapIndexed { i, old -> if (i == index) value else old })

    companion object {
        fun blank(size: Int, fill: String = "0") = VectorData(List(size) { fill })
    }
}

/** Fixed mat/vec variable names from the app (MatA..MatD, VecA..VecD). */
object VariableNames {
    val MATRICES: List<String> = listOf("MatA", "MatB", "MatC", "MatD")
    val VECTORS: List<String> = listOf("VecA", "VecB", "VecC", "VecD")
    const val NS_MATRIX = "matrix"
    const val NS_VECTOR = "vector"
}

/**
 * SQLite store for matrix/vector grids in `variable_store` (spec §3.6), plus a
 * Symja variable map (`MatA` → `{{…},{…}}`, `VecA` → `{…}`) used when evaluating
 * expressions in MATRIX/VECTOR mode.
 */
class VariableStoreRepository(private val dbPath: Path) : AutoCloseable {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    init {
        CalcWinDatabase.ensureSchema(dbPath)
    }

    @Synchronized
    fun saveMatrix(name: String, data: MatrixData) = put(VariableNames.NS_MATRIX, name, json.encodeToString(MatrixData.serializer(), data))

    @Synchronized
    fun loadMatrix(name: String): MatrixData? = get(VariableNames.NS_MATRIX, name)?.let {
        runCatching { json.decodeFromString(MatrixData.serializer(), it) }.getOrNull()
    }

    @Synchronized
    fun deleteMatrix(name: String) = delete(VariableNames.NS_MATRIX, name)

    @Synchronized
    fun saveVector(name: String, data: VectorData) = put(VariableNames.NS_VECTOR, name, json.encodeToString(VectorData.serializer(), data))

    @Synchronized
    fun loadVector(name: String): VectorData? = get(VariableNames.NS_VECTOR, name)?.let {
        runCatching { json.decodeFromString(VectorData.serializer(), it) }.getOrNull()
    }

    @Synchronized
    fun deleteVector(name: String) = delete(VariableNames.NS_VECTOR, name)

    @Synchronized
    fun listMatrixNames(): List<String> = listNames(VariableNames.NS_MATRIX)

    @Synchronized
    fun listVectorNames(): List<String> = listNames(VariableNames.NS_VECTOR)

    /** Symja input for all stored matrix/vector variables. */
    @Synchronized
    fun toVariablesMap(): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (name in VariableNames.MATRICES + listMatrixNames()) {
            val data = loadMatrix(name) ?: continue
            if (data.rows.isNotEmpty()) out[name] = data.toSymjaLiteral()
        }
        for (name in VariableNames.VECTORS + listVectorNames()) {
            val data = loadVector(name) ?: continue
            if (data.values.isNotEmpty()) out[name] = data.toSymjaLiteral()
        }
        return out
    }

    @Synchronized
    fun put(namespace: String, name: String, valueText: String) {
        val now = System.currentTimeMillis()
        CalcWinDatabase.connect(dbPath).use { c ->
            c.prepareStatement(
                """
                INSERT INTO variable_store(namespace, name, value_text, updated_at) VALUES (?, ?, ?, ?)
                ON CONFLICT(namespace, name) DO UPDATE SET value_text = excluded.value_text, updated_at = excluded.updated_at
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, namespace)
                ps.setString(2, name)
                ps.setString(3, valueText)
                ps.setLong(4, now)
                ps.executeUpdate()
            }
        }
    }

    @Synchronized
    fun get(namespace: String, name: String): String? = CalcWinDatabase.connect(dbPath).use { c ->
        c.prepareStatement("SELECT value_text FROM variable_store WHERE namespace = ? AND name = ?").use { ps ->
            ps.setString(1, namespace)
            ps.setString(2, name)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
        }
    }

    @Synchronized
    fun delete(namespace: String, name: String): Boolean = CalcWinDatabase.connect(dbPath).use { c ->
        c.prepareStatement("DELETE FROM variable_store WHERE namespace = ? AND name = ?").use { ps ->
            ps.setString(1, namespace)
            ps.setString(2, name)
            ps.executeUpdate() > 0
        }
    }

    @Synchronized
    fun listNames(namespace: String): List<String> = CalcWinDatabase.connect(dbPath).use { c ->
        c.prepareStatement("SELECT name FROM variable_store WHERE namespace = ? ORDER BY name").use { ps ->
            ps.setString(1, namespace)
            ps.executeQuery().use { rs ->
                val out = ArrayList<String>()
                while (rs.next()) out += rs.getString(1)
                out
            }
        }
    }

    @Synchronized
    fun count(): Int = CalcWinDatabase.connect(dbPath).use { c ->
        c.createStatement().use { st ->
            st.executeQuery("SELECT COUNT(*) FROM variable_store").use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }
    }

    override fun close() {}
}
