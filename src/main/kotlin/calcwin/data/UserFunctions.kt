package calcwin.data

import calcwin.input.Parser
import calcwin.math.SymjaEngine
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.nio.file.Path
import java.sql.ResultSet
import java.util.UUID

/**
 * A user-defined function persisted in `user_functions` and registered in Symja
 * as `Name[p1_, p2_, …] := expression`.
 */
@Serializable
data class UserFunction(
    val id: String = "",
    val name: String = "",
    val params: List<String> = emptyList(),
    val expression: String = "",
    val description: String = "",
    val sortOrder: Int = 0,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
) {
    /** Symja definition string, e.g. `Hypot[x_, y_] := Sqrt(x^2 + y^2)`. */
    fun symjaDefinition(): String =
        "$name[${params.joinToString(", ") { "${it}_" }}] := $expression"

    companion object {
        val IDENTIFIER: Regex = Regex("^[A-Za-z][A-Za-z0-9]*$")
        const val DEFAULT_HYPOT_ID = "hypot-default"

        fun defaultHypot(now: Long = System.currentTimeMillis()): UserFunction = UserFunction(
            id = DEFAULT_HYPOT_ID,
            name = "Hypot",
            params = listOf("x", "y"),
            expression = "Sqrt(x^2 + y^2)",
            description = "Length of the hypotenuse: sqrt(x^2 + y^2)",
            sortOrder = 0,
            createdAt = now,
            updatedAt = now,
        )
    }
}

/** SQLite CRUD for user functions; seeds `Hypot` on first run. */
class UserFunctionsRepository(private val dbPath: Path) : AutoCloseable {
    private val json = Json { ignoreUnknownKeys = true }

    init {
        CalcWinDatabase.ensureSchema(dbPath)
    }

    @Synchronized
    fun seedDefaults(): Boolean {
        if (count() > 0) return false
        upsert(UserFunction.defaultHypot())
        return true
    }

    @Synchronized
    fun count(): Int = CalcWinDatabase.connect(dbPath).use { c ->
        c.createStatement().use { st ->
            st.executeQuery("SELECT COUNT(*) FROM user_functions").use { rs ->
                if (rs.next()) rs.getInt(1) else 0
            }
        }
    }

    @Synchronized
    fun list(): List<UserFunction> = CalcWinDatabase.connect(dbPath).use { c ->
        c.prepareStatement(
            "SELECT id, name, params_json, expression, description, sort_order, created_at, updated_at " +
                "FROM user_functions ORDER BY sort_order ASC, name COLLATE NOCASE ASC",
        ).use { ps ->
            ps.executeQuery().use { rs ->
                val out = ArrayList<UserFunction>()
                while (rs.next()) out += rs.toFunction()
                out
            }
        }
    }

    @Synchronized
    fun findById(id: String): UserFunction? = CalcWinDatabase.connect(dbPath).use { c ->
        c.prepareStatement(
            "SELECT id, name, params_json, expression, description, sort_order, created_at, updated_at " +
                "FROM user_functions WHERE id = ?",
        ).use { ps ->
            ps.setString(1, id)
            ps.executeQuery().use { rs -> if (rs.next()) rs.toFunction() else null }
        }
    }

    @Synchronized
    fun findByName(name: String): UserFunction? = CalcWinDatabase.connect(dbPath).use { c ->
        c.prepareStatement(
            "SELECT id, name, params_json, expression, description, sort_order, created_at, updated_at " +
                "FROM user_functions WHERE name = ? COLLATE NOCASE",
        ).use { ps ->
            ps.setString(1, name)
            ps.executeQuery().use { rs -> if (rs.next()) rs.toFunction() else null }
        }
    }

    @Synchronized
    fun nextSortOrder(): Int = CalcWinDatabase.connect(dbPath).use { c ->
        c.createStatement().use { st ->
            st.executeQuery("SELECT COALESCE(MAX(sort_order), -1) + 1 FROM user_functions").use { rs ->
                if (rs.next()) rs.getInt(1) else 0
            }
        }
    }

    /** Inserts or updates a function; assigns id/timestamps/sortOrder when missing. */
    @Synchronized
    fun upsert(fn: UserFunction): UserFunction {
        val now = System.currentTimeMillis()
        val existing = if (fn.id.isNotBlank()) findById(fn.id) else null
        val saved = fn.copy(
            id = fn.id.ifBlank { UUID.randomUUID().toString() },
            name = fn.name.trim(),
            params = fn.params.map { it.trim() },
            expression = fn.expression.trim(),
            description = fn.description.trim(),
            sortOrder = if (fn.sortOrder != 0 || existing != null) fn.sortOrder else nextSortOrder(),
            createdAt = existing?.createdAt ?: if (fn.createdAt != 0L) fn.createdAt else now,
            updatedAt = now,
        )
        CalcWinDatabase.connect(dbPath).use { c ->
            c.prepareStatement(
                """
                INSERT INTO user_functions(id, name, params_json, expression, description, sort_order, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET
                  name = excluded.name,
                  params_json = excluded.params_json,
                  expression = excluded.expression,
                  description = excluded.description,
                  sort_order = excluded.sort_order,
                  updated_at = excluded.updated_at
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, saved.id)
                ps.setString(2, saved.name)
                ps.setString(3, json.encodeToString(ListSerializer(String.serializer()), saved.params))
                ps.setString(4, saved.expression)
                ps.setString(5, saved.description)
                ps.setInt(6, saved.sortOrder)
                ps.setLong(7, saved.createdAt)
                ps.setLong(8, saved.updatedAt)
                ps.executeUpdate()
            }
        }
        return saved
    }

    @Synchronized
    fun delete(id: String): Boolean = CalcWinDatabase.connect(dbPath).use { c ->
        c.prepareStatement("DELETE FROM user_functions WHERE id = ?").use { ps ->
            ps.setString(1, id)
            ps.executeUpdate() > 0
        }
    }

    private fun ResultSet.toFunction(): UserFunction {
        val params = runCatching {
            json.decodeFromString(ListSerializer(String.serializer()), getString("params_json") ?: "[]")
        }.getOrDefault(emptyList())
        return UserFunction(
            id = getString("id") ?: "",
            name = getString("name") ?: "",
            params = params,
            expression = getString("expression") ?: "",
            description = getString("description") ?: "",
            sortOrder = getInt("sort_order"),
            createdAt = getLong("created_at"),
            updatedAt = getLong("updated_at"),
        )
    }

    override fun close() {}
}

data class UserFunctionValidation(
    val ok: Boolean,
    val error: String? = null,
    val normalized: UserFunction? = null,
)

data class UserFunctionSaveResult(
    val ok: Boolean,
    val function: UserFunction? = null,
    val error: String? = null,
)

/**
 * Validation + Symja registration for user functions.
 *
 * Validation rules: name/parameter identifiers, reserved names, unique
 * parameters, non-empty expression; the definition must be accepted by Symja
 * (`SetDelayed`) and a test call with dummy arguments must evaluate without an
 * error. After validation the live engine is restored to its previous state.
 */
class UserFunctionService(
    private val engine: SymjaEngine,
    private val repo: UserFunctionsRepository,
) {
    private val reserved: Set<String> = Parser.functionNames + setOf(
        "pi", "e", "i", "infinity", "ans", "preans", "true", "false",
    )

    fun validate(fn: UserFunction): UserFunctionValidation = validateInternal(fn)

    /** Validates and saves; registers the definition in Symja and clears stale patterns. */
    fun save(fn: UserFunction): UserFunctionSaveResult {
        val old = if (fn.id.isNotBlank()) repo.findById(fn.id) else null
        val check = validateInternal(fn)
        if (!check.ok || check.normalized == null) {
            return UserFunctionSaveResult(false, error = check.error ?: "Invalid function")
        }
        val normalized = check.normalized
        val conflict = repo.findByName(normalized.name)
        if (conflict != null && conflict.id != normalized.id) {
            return UserFunctionSaveResult(false, error = "A function named '${normalized.name}' already exists")
        }
        val saved = try {
            repo.upsert(normalized)
        } catch (t: Throwable) {
            return UserFunctionSaveResult(false, error = t.message ?: "Could not save function")
        }
        // Validate left the engine clean; register the new definition and remove a renamed old one.
        val registration = engine.registerUserFunction(saved.symjaDefinition())
        if (!registration.ok) {
            return UserFunctionSaveResult(false, error = registration.error ?: "Could not register function")
        }
        if (old != null && old.name != saved.name) {
            engine.unregisterUserFunction(old.name)
        }
        return UserFunctionSaveResult(true, saved)
    }

    fun delete(id: String): Boolean {
        val old = repo.findById(id) ?: return false
        val removed = repo.delete(id)
        if (removed) engine.unregisterUserFunction(old.name)
        return removed
    }

    private fun validateInternal(fn: UserFunction): UserFunctionValidation {
        val name = fn.name.trim()
        val params = fn.params.map { it.trim() }
        val expression = fn.expression.trim()
        val description = fn.description.trim()
        if (name.isEmpty()) return UserFunctionValidation(false, "Name is required")
        if (!UserFunction.IDENTIFIER.matches(name)) {
            return UserFunctionValidation(false, "Name must start with a letter and contain only letters and digits")
        }
        if (name.lowercase() in reserved) {
            return UserFunctionValidation(false, "'$name' is a reserved name")
        }
        if (params.isEmpty()) return UserFunctionValidation(false, "At least one parameter is required")
        if (params.size > 8) return UserFunctionValidation(false, "At most 8 parameters are supported")
        for (p in params) {
            if (!UserFunction.IDENTIFIER.matches(p)) {
                return UserFunctionValidation(false, "Invalid parameter name '$p' (letters/digits, starting with a letter)")
            }
        }
        if (params.map { it.lowercase() }.toSet().size != params.size) {
            return UserFunctionValidation(false, "Parameter names must be unique")
        }
        if (expression.isEmpty()) return UserFunctionValidation(false, "Expression is required")
        if (expression.length > 2000) return UserFunctionValidation(false, "Expression is too long")

        // Symja has many protected built-ins (e.g. Area, Det, Norm); redefining them fails
        // with a generic FailedException. Detect that up front for a useful message.
        val attributes = engine.evaluateRaw("Attributes[$name]", timeoutMsOverride = 2_000)
        if (attributes.ok && attributes.expr?.toString()?.contains("Protected") == true) {
            return UserFunctionValidation(false, "'$name' is a protected Symja built-in and cannot be redefined")
        }

        val existing = if (fn.id.isNotBlank()) repo.findById(fn.id) else null
        val normalized = fn.copy(name = name, params = params, expression = expression, description = description)
        val definition = normalized.symjaDefinition()

        // Snapshot & clear any live pattern for this name, validate, then restore the snapshot.
        val previousLive = existing?.symjaDefinition()
        engine.evaluateRaw("Clear[$name]")
        val defOutcome = engine.evaluateRaw(definition, timeoutMsOverride = 10_000)
        if (!defOutcome.ok) {
            restore(name, previousLive)
            return UserFunctionValidation(false, "Definition rejected by Symja: ${defOutcome.error ?: "syntax error"}")
        }
        val dummyArgs = params.indices.joinToString(", ") { (it + 1).toString() }
        val callOutcome = engine.evaluateRaw("$name[$dummyArgs]", timeoutMsOverride = 10_000)
        if (!callOutcome.ok) {
            restore(name, previousLive)
            return UserFunctionValidation(false, "Expression could not be evaluated: ${callOutcome.error ?: "error"}")
        }
        restore(name, previousLive)
        return UserFunctionValidation(true, normalized = normalized)
    }

    private fun restore(name: String, previousDefinition: String?) {
        engine.evaluateRaw("Clear[$name]")
        if (previousDefinition != null) {
            engine.evaluateRaw(previousDefinition, timeoutMsOverride = 10_000)
            // Re-add to the re-registration list (Clear/registration only touches the session).
            engine.registerUserFunction(previousDefinition)
        }
    }
}
