package calcwin.tests

import calcwin.data.UserFunction
import calcwin.data.UserFunctionService
import calcwin.data.UserFunctionsRepository
import calcwin.input.MathNode
import calcwin.input.Parser
import calcwin.math.EvalConfig
import calcwin.math.EvalOutcome
import calcwin.math.SymjaEngine
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.sql.SQLException

/**
 * Phase 2 user-defined functions: SQLite repository, validation service and
 * Symja registration on the live and on a freshly started engine.
 *
 * Uses a dedicated [SymjaEngine] for the whole class (user definitions are
 * global engine state) and a fresh temp database per test.
 */
class UserFunctionsTest {
    private lateinit var dir: Path

    companion object {
        private lateinit var engine: SymjaEngine

        @JvmStatic
        @BeforeAll
        fun startEngine() {
            engine = SymjaEngine()
            engine.initialize()
        }

        @JvmStatic
        @AfterAll
        fun stopEngine() {
            engine.close()
        }
    }

    @BeforeEach
    fun setUp() {
        dir = Files.createTempDirectory("calcwin-userfn-test-")
    }

    @AfterEach
    fun tearDown() {
        // Clear any live user definitions registered by the test before the next one runs.
        listOf("Hypot", "f", "g", "Rect", "Double", "Quad", "CircleArea", "Area").forEach {
            runCatching { engine.unregisterUserFunction(it) }
        }
        runCatching { dir.toFile().deleteRecursively() }
    }

    private fun repo(): UserFunctionsRepository = UserFunctionsRepository(dir.resolve("calcwin.db"))

    private fun service(repo: UserFunctionsRepository): UserFunctionService = UserFunctionService(engine, repo)

    private fun eval(input: String, userFunctions: Set<String> = emptySet(), config: EvalConfig = EvalConfig()): EvalOutcome =
        engine.evaluate(Parser.parse(input, userFunctions = userFunctions), config)

    private fun text(input: String, userFunctions: Set<String> = emptySet()): String {
        val outcome = eval(input, userFunctions)
        assertTrue(outcome.ok, "Evaluation of '$input' failed: ${outcome.error}")
        return outcome.result?.text ?: error("no result for '$input'")
    }

    private fun fn(name: String, expression: String, vararg params: String, description: String = "") =
        UserFunction(name = name, params = params.toList(), expression = expression, description = description)

    // ------------------------------------------------------------ repository

    @Test
    fun `seedDefaults inserts Hypot exactly once`() {
        val repo = repo()
        assertTrue(repo.seedDefaults())
        assertFalse(repo.seedDefaults(), "second seedDefaults must be a no-op")
        assertEquals(1, repo.count())

        val list = repo.list()
        assertEquals(1, list.size)
        val hypot = list.single()
        assertEquals(UserFunction.DEFAULT_HYPOT_ID, hypot.id)
        assertEquals("Hypot", hypot.name)
        assertEquals(listOf("x", "y"), hypot.params)
        assertEquals("Sqrt(x^2 + y^2)", hypot.expression)
        assertEquals("Length of the hypotenuse: sqrt(x^2 + y^2)", hypot.description)
        assertEquals(0, hypot.sortOrder)
        assertTrue(hypot.createdAt > 0, "createdAt must be set")
        assertTrue(hypot.updatedAt >= hypot.createdAt, "updatedAt must be >= createdAt")
        assertEquals("Hypot[x_, y_] := Sqrt(x^2 + y^2)", hypot.symjaDefinition())
        assertEquals(hypot, repo.findByName("Hypot"))
        assertEquals(hypot, repo.findById(UserFunction.DEFAULT_HYPOT_ID))
    }

    @Test
    fun `upsert creates and updates with ids timestamps and sort order`() {
        val repo = repo()
        repo.seedDefaults()

        // Create: id, timestamps and the next sort order are filled in.
        val created = repo.upsert(fn("f", "x^2+1", "x", description = "square plus one"))
        assertTrue(created.id.isNotBlank(), "new function must get an id")
        assertEquals("f", created.name)
        assertEquals(listOf("x"), created.params)
        assertEquals("x^2+1", created.expression)
        assertEquals("square plus one", created.description)
        assertEquals(1, created.sortOrder, "sort order follows Hypot (0)")
        assertTrue(created.createdAt > 0)
        assertTrue(created.updatedAt >= created.createdAt)
        assertEquals(2, repo.count())
        assertEquals(created, repo.findById(created.id))
        assertEquals(created, repo.findByName("f"))

        // Update by id: expression/description change, id/createdAt/sortOrder are kept.
        val updated = repo.upsert(created.copy(expression = "2*x", description = "doubled"))
        assertEquals(created.id, updated.id)
        assertEquals(created.createdAt, updated.createdAt)
        assertEquals(1, updated.sortOrder)
        assertEquals("2*x", updated.expression)
        assertEquals("doubled", updated.description)
        assertTrue(updated.updatedAt >= created.updatedAt)
        assertEquals(2, repo.count(), "update must not insert a new row")
        assertEquals(updated, repo.findById(created.id))
        assertEquals(updated, repo.findByName("f"))

        // Explicit sort order is honored; the next automatic order follows it.
        val g = repo.upsert(fn("g", "x+1", "x").copy(sortOrder = 7))
        assertEquals(7, g.sortOrder)
        assertEquals(8, repo.nextSortOrder())
        val h = repo.upsert(fn("h", "x", "x"))
        assertEquals(8, h.sortOrder)
        assertEquals(listOf("Hypot", "f", "g", "h"), repo.list().map { it.name })

        // Caller-supplied ids are kept; values are trimmed.
        val custom = repo.upsert(
            UserFunction(id = "custom-id", name = "  Trim  ", params = listOf(" x "), expression = " x+1 ", description = " d "),
        )
        assertEquals("custom-id", custom.id)
        assertEquals("Trim", custom.name)
        assertEquals(listOf("x"), custom.params)
        assertEquals("x+1", custom.expression)
        assertEquals("d", custom.description)
        assertEquals(custom, repo.findById("custom-id"))
    }

    @Test
    fun `params JSON and rows persist across repository instances`() {
        val first = repo()
        val saved = first.upsert(fn("Area", "w*h", "w", "h"))
        val hypot = first.upsert(UserFunction.defaultHypot())

        // A second repository over the same DB sees the same rows and params.
        val second = repo()
        val loaded = second.findByName("Area")
        assertNotNull(loaded)
        assertEquals(listOf("w", "h"), loaded!!.params)
        assertEquals(saved, loaded)
        assertEquals(hypot, second.findById(UserFunction.DEFAULT_HYPOT_ID))
        assertEquals(2, second.count())

        // The stored params_json column is a JSON array of strings.
        DriverManager.getConnection("jdbc:sqlite:${dir.resolve("calcwin.db")}").use { c ->
            c.prepareStatement("SELECT params_json FROM user_functions WHERE name = ?").use { ps ->
                ps.setString(1, "Area")
                ps.executeQuery().use { rs ->
                    assertTrue(rs.next())
                    assertEquals("[\"w\",\"h\"]", rs.getString(1))
                }
            }
        }

        // Updating through one instance is visible through the other.
        second.upsert(loaded.copy(expression = "w*h/2"))
        assertEquals("w*h/2", first.findByName("Area")!!.expression)
        assertEquals(2, first.count())
    }

    @Test
    fun `findByName is case-insensitive`() {
        val repo = repo()
        repo.seedDefaults()
        val hypot = repo.findByName("Hypot")
        assertNotNull(hypot)
        assertEquals(hypot, repo.findByName("hypot"))
        assertEquals(hypot, repo.findByName("HYPOT"))
        assertEquals(hypot, repo.findByName("hYpOt"))
        assertNull(repo.findByName("missing"))

        val myFn = repo.upsert(fn("MyFunc", "x+1", "x"))
        assertEquals(myFn, repo.findByName("myfunc"))
        assertEquals(myFn, repo.findByName("MYFUNC"))
        assertNull(repo.findByName("MyFun"))
    }

    @Test
    fun `duplicate names are rejected case-insensitively`() {
        val repo = repo()
        repo.seedDefaults()
        // A new row with an existing name (any case) violates the unique index.
        assertThrows(SQLException::class.java) {
            repo.upsert(fn("Hypot", "x", "x"))
        }
        assertThrows(SQLException::class.java) {
            repo.upsert(fn("hypot", "x", "x"))
        }
        assertEquals(1, repo.count())
        assertEquals("Hypot", repo.list().single().name)

        repo.upsert(fn("MyFn", "x+1", "x"))
        assertThrows(SQLException::class.java) {
            repo.upsert(fn("myfn", "x+2", "x"))
        }
        assertEquals(2, repo.count())
        assertEquals("x+1", repo.findByName("MyFn")!!.expression)
    }

    @Test
    fun `delete removes a function`() {
        val repo = repo()
        repo.seedDefaults()
        val f = repo.upsert(fn("f", "x^2+1", "x"))
        assertEquals(2, repo.count())

        assertTrue(repo.delete(f.id))
        assertFalse(repo.delete(f.id))
        assertEquals(1, repo.count())
        assertNull(repo.findById(f.id))
        assertNull(repo.findByName("f"))
        assertEquals(listOf("Hypot"), repo.list().map { it.name })

        // Deleting an unknown id is false, not an error.
        assertFalse(repo.delete("does-not-exist"))
        assertTrue(repo.delete(UserFunction.DEFAULT_HYPOT_ID))
        assertEquals(0, repo.count())
        assertTrue(repo.list().isEmpty())
    }

    @Test
    fun `schema includes user_functions table and unique name index`() {
        repo() // constructor runs CalcWinDatabase.ensureSchema
        DriverManager.getConnection("jdbc:sqlite:${dir.resolve("calcwin.db")}").use { c ->
            val tables = ArrayList<String>()
            c.createStatement().use { st ->
                st.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { rs ->
                    while (rs.next()) tables += rs.getString(1)
                }
            }
            assertTrue(tables.contains("user_functions"), "tables: $tables")
            assertTrue(tables.contains("variable_store"), "tables: $tables")

            val columns = ArrayList<String>()
            c.createStatement().use { st ->
                st.executeQuery("PRAGMA table_info(user_functions)").use { rs ->
                    while (rs.next()) columns += rs.getString("name")
                }
            }
            assertEquals(
                listOf(
                    "id", "name", "params_json", "expression", "description",
                    "sort_order", "created_at", "updated_at",
                ),
                columns,
            )

            c.createStatement().use { st ->
                st.executeQuery("SELECT name, sql FROM sqlite_master WHERE type='index' AND tbl_name='user_functions'").use { rs ->
                    val indexes = HashMap<String, String>()
                    while (rs.next()) indexes[rs.getString(1)] = rs.getString(2)
                    assertTrue(indexes.containsKey("ux_user_functions_name"), "indexes: ${indexes.keys}")
                    val sql = indexes.getValue("ux_user_functions_name").uppercase()
                    assertTrue(sql.contains("UNIQUE"), "index SQL: $sql")
                    assertTrue(sql.contains("NOCASE"), "index SQL: $sql")
                }
            }

            val versions = ArrayList<Int>()
            c.createStatement().use { st ->
                st.executeQuery("SELECT version FROM schema_migrations ORDER BY version").use { rs ->
                    while (rs.next()) versions += rs.getInt(1)
                }
            }
            assertEquals(listOf(1, 2, 3), versions)
        }
        // Re-running the migration is safe and keeps existing rows.
        val again = repo()
        assertTrue(again.seedDefaults())
        assertFalse(again.seedDefaults())
        assertEquals(1, again.count())
    }

    // ------------------------------------------------------------ validation

    @Test
    fun `validate accepts a valid definition without registering it`() {
        val repo = repo()
        val service = service(repo)
        val result = service.validate(fn("  f  ", " x^2+1 ", " x "))
        assertTrue(result.ok, "expected valid definition: ${result.error}")
        assertNull(result.error)
        val normalized = result.normalized
        assertNotNull(normalized)
        assertEquals("f", normalized!!.name)
        assertEquals(listOf("x"), normalized.params)
        assertEquals("x^2+1", normalized.expression)

        // validate() must not leave the function registered on the engine.
        val after = eval("f(5)", setOf("f"))
        assertTrue(after.ok, after.error)
        assertEquals("f(5)", after.result?.text)
        assertEquals(0, repo.count(), "validate must not persist anything")

        // A valid definition with multiple params and a built-in call also passes.
        val multi = service.validate(fn("Slope", "(y2-y1)/(x2-x1)", "x1", "y1", "x2", "y2"))
        assertTrue(multi.ok, "expected valid 4-param definition: ${multi.error}")
    }

    @Test
    fun `validate rejects malformed names params and expressions`() {
        val service = service(repo())
        val invalid = listOf(
            fn("", "x", "x") to "Name is required",
            fn("1f", "x", "x") to "must start with a letter",
            fn("my fn", "x", "x") to "must start with a letter",
            fn("my_fn", "x", "x") to "must start with a letter",
            fn("sin", "x", "x") to "reserved",
            fn("Sin", "x", "x") to "reserved",
            fn("sum", "x", "x") to "reserved",
            fn("integrate", "x", "x") to "reserved",
            fn("pi", "x", "x") to "reserved",
            fn("f", "x") to "At least one parameter",
            fn("f", "x", "1a") to "Invalid parameter name",
            fn("f", "x", "a", "a") to "unique",
            fn("f", "x", "A", "a") to "unique",
            fn("f", "", "x") to "Expression is required",
            fn("f", "   ", "x") to "Expression is required",
        )
        invalid.forEach { (candidate, expected) ->
            val result = service.validate(candidate)
            assertFalse(result.ok, "expected validation to fail for ${candidate.name}(${candidate.params})='${candidate.expression}'")
            assertNull(result.normalized)
            assertNotNull(result.error, "validation failure must carry an error")
            assertTrue(
                result.error!!.contains(expected, ignoreCase = true),
                "error for '${candidate.name}' should mention '$expected', got: ${result.error}",
            )
        }

        // Syntax errors are rejected by Symja's parser and surface as an error.
        val syntax = service.validate(fn("f", "x +", "x"))
        assertFalse(syntax.ok, "syntax error must be rejected")
        assertNotNull(syntax.error)
        assertTrue(syntax.error!!.isNotBlank())

        // Too many parameters (max 8).
        val tooMany = service.validate(fn("f", "x", "a", "b", "c", "d", "e", "f", "g", "h", "i"))
        assertFalse(tooMany.ok)
        assertNotNull(tooMany.error)

        // None of the rejected names may be callable after validation; the engine stays healthy.
        val afterBad = eval("f(5)", setOf("f"))
        assertTrue(afterBad.ok, "engine must stay healthy after failed validation: ${afterBad.error}")
        assertEquals("f(5)", afterBad.result?.text)
        assertEquals("2", text("1+1"))
        assertEquals("1/2", text("sin(30)"))
    }

    @Test
    fun `failed validation leaves the previous registration intact`() {
        val repo = repo()
        val service = service(repo)
        val saved = service.save(fn("f", "x^2+1", "x"))
        assertTrue(saved.ok, saved.error)
        assertEquals("26", text("f(5)", setOf("f")))

        // A broken update for the same id must be rejected...
        val rejected = service.validate(saved.function!!.copy(expression = "x +"))
        assertFalse(rejected.ok)
        assertNotNull(rejected.error)
        // ...and the previously registered version must still answer.
        assertEquals("26", text("f(5)", setOf("f")))
        assertEquals("x^2+1", repo.findByName("f")!!.expression)

        // save() with the same invalid expression must not overwrite the row either.
        val badSave = service.save(saved.function!!.copy(expression = "x +"))
        assertFalse(badSave.ok)
        assertNotNull(badSave.error)
        assertEquals("26", text("f(5)", setOf("f")))
        assertEquals("x^2+1", repo.findByName("f")!!.expression)

        // A broken brand-new function is rejected and not left registered.
        val badNew = service.save(fn("g", "x +", "x"))
        assertFalse(badNew.ok)
        assertNotNull(badNew.error)
        assertEquals("g(5)", text("g(5)", setOf("g")))
        assertNull(repo.findByName("g"))

        // A valid update still works afterwards.
        val fixed = service.save(saved.function!!.copy(expression = "2*x"))
        assertTrue(fixed.ok, fixed.error)
        assertEquals("10", text("f(5)", setOf("f")))
    }

    // ------------------------------------------------------------ service lifecycle

    @Test
    fun `save update rename and delete manage engine registration`() {
        val repo = repo()
        val service = service(repo)

        // Before saving, the single-letter call is symbolic and must not error the engine.
        assertEquals("f(3)", text("f(3)", setOf("f")))
        assertEquals(MathNode.Call("f", listOf(MathNode.Number("3"))), Parser.parse("f(3)", userFunctions = setOf("f")))

        // Save f(x) = x^2 + 1.
        val save1 = service.save(fn("f", "x^2+1", "x"))
        assertTrue(save1.ok, save1.error)
        val saved = save1.function!!
        assertTrue(saved.id.isNotBlank(), "saved function must have an id")
        assertEquals(1, repo.count())
        assertEquals("f", repo.findByName("f")?.name)
        assertEquals("10", text("f(3)", setOf("f")))
        assertEquals(
            MathNode.Call("f", listOf(MathNode.Number("3"))),
            Parser.parse("f(3)", userFunctions = setOf("f")),
        )
        // f is not a call without the user-function hint: it parses as implicit multiplication.
        assertEquals(
            MathNode.Binary(calcwin.input.BinaryOp.IMPLICIT_MUL, MathNode.Symbol("f"), MathNode.Number("3")),
            Parser.parse("f(3)"),
        )

        // Update to f(x) = 2x: same row/id, new expression.
        val save2 = service.save(saved.copy(expression = "2*x"))
        assertTrue(save2.ok, save2.error)
        assertEquals(saved.id, save2.function!!.id)
        assertEquals(1, repo.count())
        assertEquals("2*x", repo.findByName("f")!!.expression)
        assertEquals("6", text("f(3)", setOf("f")))

        // Rename to g(x) = x+1: old f is cleared, g answers.
        val save3 = service.save(save2.function!!.copy(name = "g", expression = "x+1"))
        assertTrue(save3.ok, save3.error)
        assertEquals(saved.id, save3.function!!.id)
        assertEquals(1, repo.count())
        assertNull(repo.findByName("f"))
        assertEquals("g", repo.findByName("g")!!.name)
        assertEquals("f(3)", text("f(3)", setOf("f", "g")), "renamed-away f must be cleared from Symja")
        assertEquals("3", text("g(2)", setOf("f", "g")))
        val oldRaw = engine.evaluateRaw("f[3]")
        assertTrue(oldRaw.ok, oldRaw.error)
        assertEquals("f(3)", oldRaw.expr.toString()) // unevaluated Symja call

        // Delete: registration cleared, row removed.
        assertTrue(service.delete(saved.id))
        assertFalse(service.delete(saved.id))
        assertEquals(0, repo.count())
        assertTrue(repo.list().isEmpty())
        assertEquals("g(2)", text("g(2)", setOf("f", "g")))
        val deletedRaw = engine.evaluateRaw("g[2]")
        assertTrue(deletedRaw.ok, deletedRaw.error)
        assertEquals("g(2)", deletedRaw.expr.toString()) // unevaluated Symja call

        // The engine is still healthy after all of the above.
        assertEquals("2", text("1+1"))
        assertEquals("4", text("sqrt(16)"))
    }

    @Test
    fun `seeded Hypot registers from repo definitions and evaluates`() {
        val repo = repo()
        assertTrue(repo.seedDefaults())
        val definitions = repo.list().map { it.symjaDefinition() }
        assertEquals(listOf("Hypot[x_, y_] := Sqrt(x^2 + y^2)"), definitions)

        engine.setUserDefinitions(definitions)
        engine.initialize() // idempotent on the already-initialized class engine

        assertEquals(MathNode.Call("Hypot", listOf(MathNode.Number("3"), MathNode.Number("4"))), Parser.parse("Hypot(3,4)"))
        assertEquals("5", text("Hypot(3,4)"))
        assertEquals("13", text("Hypot(5,12)"))
        // Multi-letter auto function: no parser userFunctions hint needed.
        val raw = engine.evaluateRaw("Hypot[3, 4]")
        assertTrue(raw.ok, raw.error)
        assertEquals("5", raw.expr.toString())
    }

    @Test
    fun `multi-arg user functions and built-ins work with parser hints`() {
        val repo = repo()
        val service = service(repo)
        // "Rect" is a free name (Symja protects built-ins such as Area; see report).
        assertTrue(service.save(fn("Rect", "w*h", "w", "h")).ok)
        assertTrue(service.save(fn("CircleArea", "pi*r^2", "r")).ok)

        // Multi-letter unknown names followed by '(' are auto-detected as calls.
        assertEquals(
            MathNode.Call("Rect", listOf(MathNode.Number("3"), MathNode.Number("4"))),
            Parser.parse("Rect(3,4)"),
        )
        assertEquals("12", text("Rect(3,4)"))
        assertEquals("10", text("Rect(2.5, 4)"))

        // Built-in constants/functions inside a user function expression.
        assertEquals("4*pi", text("CircleArea(2)"))
        assertEquals("pi", text("CircleArea(1)")) // pi*r^2 with r=1

        // A single-letter user function requires the parser hint; without it "f(3)" is f*3.
        val saved = service.save(fn("f", "x^2+1", "x"))
        assertTrue(saved.ok, saved.error)
        assertEquals("10", text("f(3)", setOf("f")))
        assertEquals(
            MathNode.Binary(calcwin.input.BinaryOp.IMPLICIT_MUL, MathNode.Symbol("f"), MathNode.Number("3")),
            Parser.parse("f(3)"),
        )
        val unhinted = engine.evaluate(Parser.parse("f(3)"), EvalConfig())
        assertTrue(unhinted.ok, unhinted.error)
        assertEquals("3*f", unhinted.result?.text)

        // Wrong arity is left symbolic rather than crashing. (Symja prints unknown
        // multi-letter calls lower-cased, e.g. rect(3), so compare case-insensitively.)
        val wrongArity = eval("Rect(3)", setOf("Rect"))
        assertTrue(wrongArity.ok, wrongArity.error)
        val wrongText = wrongArity.result!!.text
        assertTrue(wrongText.contains("rect(3)", ignoreCase = true), "wrong-arity call: $wrongText")
        assertNotEquals("12", wrongText)
    }

    @Test
    fun `protected Symja built-in names are rejected with a clear error`() {
        val repo = repo()
        val service = service(repo)

        // Area is a protected Symja built-in; it cannot be redefined as a user function.
        val area = fn("Area", "w*h", "w", "h")
        val validation = service.validate(area)
        assertFalse(validation.ok, "Area must not be accepted as a user function name")
        assertNull(validation.normalized)
        assertNotNull(validation.error)
        assertTrue(
            validation.error!!.contains("protected", ignoreCase = true),
            "error should explain the protected name: ${validation.error}",
        )
        assertTrue(validation.error!!.contains("Area"), "error should name Area: ${validation.error}")

        val save = service.save(area)
        assertFalse(save.ok)
        assertNull(save.function)
        assertNotNull(save.error)
        assertTrue(save.error!!.contains("protected", ignoreCase = true), "save error: ${save.error}")
        assertEquals(0, repo.count(), "rejected function must not be persisted")
        assertNull(repo.findByName("Area"))

        // The name was not registered and the engine stayed healthy.
        val call = eval("Area(3,4)", setOf("Area"))
        assertTrue(call.ok, call.error)
        assertNotEquals("12", call.result?.text, "Area must not resolve to the user definition")
        assertEquals("2", text("1+1"))
    }

    @Test
    fun `definitions survive a freshly started engine`() {
        val repo = repo()
        val service = service(repo)
        val f = service.save(fn("f", "x^2+1", "x"))
        assertTrue(f.ok, f.error)
        val rect = service.save(fn("Rect", "w*h", "w", "h"))
        assertTrue(rect.ok, rect.error)
        assertEquals(2, repo.count())

        // Simulate app startup: read persisted rows and register them on a brand-new engine.
        val persisted = repo.list()
        val definitions = persisted.map { it.symjaDefinition() }
        assertTrue(definitions.contains("f[x_] := x^2+1"), "definitions: $definitions")
        assertTrue(definitions.contains("Rect[w_, h_] := w*h"), "definitions: $definitions")

        val fresh = SymjaEngine()
        try {
            assertFalse(fresh.initialized)
            fresh.setUserDefinitions(definitions)
            fresh.initialize()
            assertTrue(fresh.initialized)

            fun freshText(input: String, userFunctions: Set<String> = emptySet()): String {
                val outcome = fresh.evaluate(Parser.parse(input, userFunctions = userFunctions), EvalConfig())
                assertTrue(outcome.ok, "fresh engine failed on '$input': ${outcome.error}")
                return outcome.result?.text ?: error("no result for '$input'")
            }
            assertEquals("10", freshText("f(3)", setOf("f")))
            assertEquals("17", freshText("f(4)", setOf("f")))
            assertEquals("12", freshText("Rect(3,4)"))
            assertEquals("5", freshText("f(2)", setOf("f")))
            assertEquals("6", freshText("2+4"))

            val raw = fresh.evaluateRaw("f[3]")
            assertTrue(raw.ok, raw.error)
            assertEquals("10", raw.expr.toString())
        } finally {
            fresh.close()
        }

        // The class engine still has its own registrations and remains usable.
        assertEquals("10", text("f(3)", setOf("f")))
    }
}
