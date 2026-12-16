package calcwin.tests

import calcwin.data.CalcWinDatabase
import calcwin.data.MatrixData
import calcwin.data.VariableStoreRepository
import calcwin.data.VectorData
import calcwin.input.BinaryOp
import calcwin.input.MathNode
import calcwin.input.Parser
import calcwin.math.AstLowering
import calcwin.math.EvalConfig
import calcwin.math.EvalOutcome
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import kotlin.math.sqrt

/**
 * Phase 2 MATRIX/VECTOR coverage: grid data model, `variable_store`
 * persistence + Symja variable map, parser symbol handling and matrix/vector
 * operations evaluated through the shared engine.
 */
class MatrixVectorTest {
    private lateinit var dir: Path
    private lateinit var db: Path

    private val matA = MatrixData(listOf(listOf("1", "2"), listOf("3", "4")))
    private val vecA = VectorData(listOf("3", "4"))
    private val vecB = VectorData(listOf("1", "2"))

    private val vars: Map<String, String> = mapOf(
        "MatA" to "{{1,2},{3,4}}",
        "MatB" to "{{1,2},{2,4}}",
        "MatC" to "{{1,2,3},{0,1,4},{5,6,0}}",
        "MatD" to "{{2,0},{0,3}}",
        "VecA" to "{3,4}",
        "VecB" to "{1,2}",
        "VecC" to "{1,0,0}",
        "VecD" to "{0,1,0}",
    )

    @BeforeEach
    fun setUp() {
        dir = Files.createTempDirectory("calcwin-matrix-test-")
        db = dir.resolve("calcwin.db")
    }

    @AfterEach
    fun tearDown() {
        runCatching { dir.toFile().deleteRecursively() }
    }

    private fun eval(input: String, variables: Map<String, String> = vars, config: EvalConfig = EvalConfig()): EvalOutcome =
        TestSupport.engine.evaluate(
            Parser.parse(input, variables = variables.keys),
            config,
            variables,
        )

    private fun text(input: String, variables: Map<String, String> = vars, config: EvalConfig = EvalConfig()): String {
        val outcome = eval(input, variables, config)
        assertTrue(outcome.ok, "Evaluation of '$input' failed: ${outcome.error}")
        return outcome.result?.text ?: error("no result for '$input'")
    }

    // ------------------------------------------------------------ data model

    @Test
    fun `matrix and vector data build Symja literals`() {
        assertEquals("{{1, 2}, {3, 4}}", matA.toSymjaLiteral())
        assertEquals(2, matA.rowCount)
        assertEquals(2, matA.colCount)
        assertEquals("{{0, 0}, {0, 0}}", MatrixData.blank(2, 2).toSymjaLiteral())
        assertEquals("{{1, 1, 1}, {1, 1, 1}}", MatrixData.blank(2, 3, "1").toSymjaLiteral())
        assertEquals(2, MatrixData.blank(2, 3).rowCount)
        assertEquals(3, MatrixData.blank(2, 3).colCount)
        assertEquals("{}", MatrixData().toSymjaLiteral())
        assertEquals(0, MatrixData().rowCount)
        assertEquals(0, MatrixData().colCount)

        // Blank or whitespace cells become 0; other cells are trimmed but kept as expressions.
        val sparse = MatrixData(listOf(listOf("", " "), listOf(" 2 ", "x+1")))
        assertEquals("{{0, 0}, {2, x+1}}", sparse.toSymjaLiteral())

        // withCell replaces exactly one cell and does not mutate the original.
        val edited = matA.withCell(0, 1, "5")
        assertEquals("{{1, 5}, {3, 4}}", edited.toSymjaLiteral())
        assertEquals("{{1, 2}, {3, 4}}", matA.toSymjaLiteral())
        assertEquals("{{1, 2}, {3, 4}}", matA.withCell(9, 9, "7").toSymjaLiteral())

        assertEquals("{3, 4}", vecA.toSymjaLiteral())
        assertEquals(2, vecA.values.size)
        assertEquals("{0, 0, 0}", VectorData.blank(3).toSymjaLiteral())
        assertEquals("{}", VectorData().toSymjaLiteral())
        assertEquals("{3, 5}", vecA.withValue(1, "5").toSymjaLiteral())
        assertEquals("{3, 4}", vecA.toSymjaLiteral())
        assertEquals("{0, 0}", VectorData(listOf("", " ")).toSymjaLiteral())
    }

    // ------------------------------------------------------------ repository

    @Test
    fun `variable store persists matrices and vectors`() {
        val repo = VariableStoreRepository(db)
        repo.saveMatrix("MatA", matA)
        repo.saveVector("VecA", vecA)
        assertEquals(2, repo.count())
        assertEquals(listOf("MatA"), repo.listMatrixNames())
        assertEquals(listOf("VecA"), repo.listVectorNames())

        // Round-trip through a fresh repository instance (same SQLite file).
        val second = VariableStoreRepository(db)
        assertEquals(matA, second.loadMatrix("MatA"))
        assertEquals(vecA, second.loadVector("VecA"))
        assertEquals(2, second.count())
        assertNull(second.loadMatrix("MatB"))
        assertNull(second.loadVector("VecB"))
        assertNull(second.loadMatrix("VecA"))

        // Saving the same name overwrites instead of inserting a duplicate.
        val updated = matA.withCell(1, 1, "9")
        second.saveMatrix("MatA", updated)
        assertEquals(2, second.count())
        assertEquals(updated, second.loadMatrix("MatA"))
        assertEquals("{{1, 2}, {3, 9}}", second.toVariablesMap()["MatA"])

        // Delete removes only the named entry.
        assertTrue(second.deleteMatrix("MatA"))
        assertFalse(second.deleteMatrix("MatA"))
        assertNull(second.loadMatrix("MatA"))
        assertEquals(1, second.count())
        assertTrue(second.listMatrixNames().isEmpty())
        assertEquals(listOf("VecA"), second.listVectorNames())
        assertNull(second.toVariablesMap()["MatA"])

        assertTrue(second.deleteVector("VecA"))
        assertFalse(second.deleteVector("VecA"))
        assertEquals(0, second.count())
        assertTrue(second.toVariablesMap().isEmpty())
    }

    @Test
    fun `variable_store table is created by the migration`() {
        // Repository construction runs CalcWinDatabase.ensureSchema.
        VariableStoreRepository(db)
        assertTrue(Files.exists(db))
        DriverManager.getConnection("jdbc:sqlite:$db").use { c ->
            val tables = ArrayList<String>()
            c.createStatement().use { st ->
                st.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { rs ->
                    while (rs.next()) tables += rs.getString(1)
                }
            }
            assertTrue(tables.contains("variable_store"), "tables: $tables")
            assertTrue(tables.contains("user_functions"), "tables: $tables")
            assertTrue(tables.contains("schema_migrations"), "tables: $tables")

            val columns = ArrayList<String>()
            c.createStatement().use { st ->
                st.executeQuery("PRAGMA table_info(variable_store)").use { rs ->
                    while (rs.next()) columns += rs.getString("name")
                }
            }
            assertEquals(listOf("namespace", "name", "value_text", "updated_at"), columns)

            val versions = ArrayList<Int>()
            c.createStatement().use { st ->
                st.executeQuery("SELECT version FROM schema_migrations ORDER BY version").use { rs ->
                    while (rs.next()) versions += rs.getInt(1)
                }
            }
            assertEquals(listOf(1, 2, 3), versions)
        }
        // Idempotent: a second ensureSchema does not fail or duplicate rows.
        CalcWinDatabase.ensureSchema(db)
        val repo = VariableStoreRepository(db)
        assertEquals(0, repo.count())
    }

    @Test
    fun `toVariablesMap exposes only stored matrix and vector names`() {
        val repo = VariableStoreRepository(db)
        assertTrue(repo.toVariablesMap().isEmpty(), "fresh store must not expose unset variables")

        repo.saveMatrix("MatA", matA)
        repo.saveVector("VecA", vecA)
        val map = repo.toVariablesMap()
        assertEquals(
            mapOf("MatA" to "{{1, 2}, {3, 4}}", "VecA" to "{3, 4}"),
            map,
        )
        assertEquals(setOf("MatA", "VecA"), map.keys)
        listOf("MatB", "MatC", "MatD", "VecB", "VecC", "VecD").forEach { unset ->
            assertFalse(map.containsKey(unset), "unset variable $unset must not be in the map")
        }

        // A second matrix/vector is picked up; the first stays.
        repo.saveMatrix("MatB", MatrixData(listOf(listOf("1", "2"), listOf("2", "4"))))
        repo.saveVector("VecD", VectorData(listOf("0", "1", "0")))
        val all = repo.toVariablesMap()
        assertEquals(
            mapOf(
                "MatA" to "{{1, 2}, {3, 4}}",
                "MatB" to "{{1, 2}, {2, 4}}",
                "VecA" to "{3, 4}",
                "VecD" to "{0, 1, 0}",
            ),
            all,
        )
    }

    // ------------------------------------------------------------ parser

    @Test
    fun `parser recognizes matrix and vector symbols`() {
        assertEquals(MathNode.Symbol("MatA"), Parser.parse("MatA"))
        assertEquals(MathNode.Symbol("MatA"), Parser.parse("MatA", variables = setOf("MatA")))
        assertEquals(MathNode.Symbol("VecA"), Parser.parse("VecA", variables = setOf("VecA")))
        assertEquals(MathNode.Symbol("VecA"), Parser.parse("VecA"))

        assertEquals(
            MathNode.Call("det", listOf(MathNode.Symbol("MatA"))),
            Parser.parse("det(MatA)", variables = setOf("MatA")),
        )
        // Uppercase multi-letter identifiers are symbols even without an explicit variable list.
        assertEquals(
            MathNode.Call("det", listOf(MathNode.Symbol("MatA"))),
            Parser.parse("det(MatA)"),
        )
        assertEquals(
            MathNode.Call("dot", listOf(MathNode.Symbol("VecA"), MathNode.Symbol("VecB"))),
            Parser.parse("dot(VecA, VecB)", variables = setOf("VecA", "VecB")),
        )
        assertEquals(
            MathNode.Call("inv", listOf(MathNode.Symbol("MatB"))),
            Parser.parse("inv(MatB)", variables = setOf("MatB")),
        )
        assertEquals(
            MathNode.Binary(
                BinaryOp.ADD,
                MathNode.Symbol("MatA"),
                MathNode.Symbol("VecA"),
            ),
            Parser.parse("MatA + VecA", variables = setOf("MatA", "VecA")),
        )
        assertEquals(
            MathNode.Binary(BinaryOp.IMPLICIT_MUL, MathNode.Number("2"), MathNode.Symbol("MatA")),
            Parser.parse("2MatA", variables = setOf("MatA")),
        )
    }

    // ------------------------------------------------------------ evaluation

    @Test
    fun `matrix and vector expressions evaluate with the variable context`() {
        // A bare matrix / vector variable returns the stored object.
        val matrix = eval("MatA")
        assertTrue(matrix.ok, matrix.error)
        assertEquals("{{1, 2}, {3, 4}}", matrix.result?.text)
        assertTrue(matrix.result!!.latex.contains("\\begin{pmatrix}"), "latex: ${matrix.result?.latex}")
        assertTrue(matrix.result!!.latex.contains("1 & 2"), "latex: ${matrix.result?.latex}")
        assertTrue(matrix.result!!.latex.contains("3 & 4"), "latex: ${matrix.result?.latex}")

        val vector = eval("VecA")
        assertTrue(vector.ok, vector.error)
        assertEquals("{3, 4}", vector.result?.text)
        assertTrue(vector.result!!.latex.contains("\\left\\{"), "latex: ${vector.result?.latex}")
        assertTrue(vector.result!!.latex.contains("3, 4"), "latex: ${vector.result?.latex}")

        // Determinant, trace, dimensions, rank.
        assertEquals("-2", text("det(MatA)"))
        assertEquals("5", text("trace(MatA)"))
        assertEquals("{2, 2}", text("dimensions(MatA)"))
        assertEquals("2", text("rank(MatA)"))
        assertEquals("1", text("det(MatC)")) // 3x3 determinant
        assertEquals("2", text("trace(MatC)"))

        // Inverse, transpose, row reduction.
        assertEquals("{{-2, 1}, {3/2, -1/2}}", text("inv(MatA)"))
        assertEquals("{{1, 3}, {2, 4}}", text("transpose(MatA)"))
        assertEquals("{{1, 0}, {0, 1}}", text("rowreduce(MatA)"))
        assertEquals("{{1/2, 0}, {0, 1/3}}", text("inv(MatD)"))

        // Vector operations.
        assertEquals("11", text("dot(VecA, VecB)"))
        assertEquals("{0, 0, 1}", text("cross(VecC, VecD)"))
        assertEquals("5", text("norm(VecA)"))
        assertEquals("{3/5, 4/5}", text("normalize(VecA)"))

        // Deterministic diagonal eigenvalues (Symja returns them largest-first).
        assertEquals("{3, 2}", text("eigenvalues(MatD)"))
        val diagVectors = text("eigenvectors(MatD)")
        assertTrue(
            diagVectors == "{{0, 1}, {1, 0}}" || diagVectors == "{{1, 0}, {0, 1}}",
            "expected the two unit eigenvectors of a diagonal matrix, got: $diagVectors",
        )
    }

    @Test
    fun `eigenvalues of a general matrix are returned exactly and numerically`() {
        val exact = eval("eigenvalues(MatA)")
        assertTrue(exact.ok, exact.error)
        val exactText = exact.result!!.text
        assertTrue(
            exactText.contains("sqrt(33)") || exactText.contains("Sqrt[33]"),
            "expected sqrt(33) in eigenvalues, got: $exactText",
        )
        val lowered = AstLowering.lower(Parser.parse("eigenvalues(MatA)", variables = vars.keys), EvalConfig(), variables = vars)
        val raw = TestSupport.engine.evaluateRaw(lowered)
        assertTrue(raw.ok, raw.error)
        assertTrue(raw.expr!!.isList, "eigenvalues must be a List, got: ${raw.expr}")
        assertEquals(2, raw.expr!!.argSize())

        // Numerical check: (5 ± sqrt(33)) / 2.
        val numeric = TestSupport.engine.evaluateSymja("N[Eigenvalues[{{1,2},{3,4}}]]")
        assertTrue(numeric.ok, numeric.error)
        val numericText = numeric.result!!.text
        val nums = Regex("-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?").findAll(numericText)
            .map { it.value.toDouble() }
            .sorted()
            .toList()
        assertEquals(2, nums.size, "expected two numeric eigenvalues, got: $numericText")
        val expected = listOf((5.0 - sqrt(33.0)) / 2.0, (5.0 + sqrt(33.0)) / 2.0)
        expected.zip(nums).forEach { (want, got) ->
            assertEquals(want, got, 1e-9, "eigenvalue mismatch in $numericText")
        }

        // Eigenvectors come back as a list with one vector per eigenvalue.
        val vectors = eval("eigenvectors(MatA)")
        assertTrue(vectors.ok, vectors.error)
        val vectorsText = vectors.result!!.text
        assertTrue(vectorsText.startsWith("{{"), "expected list of vectors, got: $vectorsText")
        val vectorsLowered =
            AstLowering.lower(Parser.parse("eigenvectors(MatA)", variables = vars.keys), EvalConfig(), variables = vars)
        val vectorsRaw = TestSupport.engine.evaluateRaw(vectorsLowered)
        assertTrue(vectorsRaw.ok, vectorsRaw.error)
        assertTrue(vectorsRaw.expr!!.isList, "eigenvectors must be a List, got: ${vectorsRaw.expr}")
        assertEquals(2, vectorsRaw.expr!!.argSize())
    }

    @Test
    fun `singular matrix inverse fails gracefully without breaking the engine`() {
        val outcome = eval("inv(MatB)")
        assertFalse(outcome.ok, "inverse of a singular matrix must not succeed: ${outcome.result?.text}")
        assertNotNull(outcome.error, "singular inverse must report an error")
        assertTrue(
            outcome.error!!.contains("singular", ignoreCase = true),
            "error should mention the singular matrix: ${outcome.error}",
        )
        assertNull(outcome.result)
        assertFalse(outcome.timedOut, "singular inverse should fail deterministically, not time out")

        // The engine stays usable and the singular matrix is still inspectable.
        assertEquals("0", text("det(MatB)"))
        assertEquals("1", text("rank(MatB)"))
        assertEquals("{{1, 2}, {0, 0}}", text("rowreduce(MatB)"))
        assertEquals("-2", text("det(MatA)"))
        assertEquals("4", TestSupport.text("sqrt(16)"))
    }

    @Test
    fun `stored matrices flow through toVariablesMap into the engine`() {
        val repo = VariableStoreRepository(db)
        repo.saveMatrix("MatA", matA)
        repo.saveMatrix("MatB", MatrixData(listOf(listOf("1", "2"), listOf("2", "4"))))
        repo.saveVector("VecA", vecA)
        repo.saveVector("VecB", vecB)

        // Read back through a fresh repository, as the app does on startup.
        val context = VariableStoreRepository(db).toVariablesMap()
        assertEquals("{{1, 2}, {3, 4}}", context["MatA"])
        assertEquals("{3, 4}", context["VecA"])

        val parsed = Parser.parse("det(MatA)", variables = context.keys)
        assertEquals(
            MathNode.Call("det", listOf(MathNode.Symbol("MatA"))),
            parsed,
        )
        val outcome = TestSupport.engine.evaluate(parsed, EvalConfig(), context)
        assertTrue(outcome.ok, outcome.error)
        assertEquals("-2", outcome.result?.text)

        assertEquals("11", text("dot(VecA, VecB)", variables = context))
        assertEquals("{3, 4}", text("VecA", variables = context))
        assertEquals("{{-2, 1}, {3/2, -1/2}}", text("inv(MatA)", variables = context))
    }

    @Test
    fun `matrix with rational and expression cells persists and evaluates`() {
        val repo = VariableStoreRepository(db)
        val rational = MatrixData(listOf(listOf("1/2", "0"), listOf("0", "1/3")))
        repo.saveMatrix("MatR", rational)
        val loaded = VariableStoreRepository(db).loadMatrix("MatR")
        assertEquals(rational, loaded)
        assertEquals("{{1/2, 0}, {0, 1/3}}", loaded!!.toSymjaLiteral())

        val rationalVars = VariableStoreRepository(db).toVariablesMap()
        assertEquals("1/6", text("det(MatR)", variables = rationalVars))
        assertEquals("5/6", text("trace(MatR)", variables = rationalVars))
        assertEquals("{{2, 0}, {0, 3}}", text("inv(MatR)", variables = rationalVars))

        // Expression cells: det([[1/2, x], [3, 4]]) = 2 - 3x.
        val symbolic = MatrixData(listOf(listOf("1/2", "x"), listOf("3", "4")))
        repo.saveMatrix("MatS", symbolic)
        val symbolicVars = VariableStoreRepository(db).toVariablesMap()
        assertEquals("{{1/2, x}, {3, 4}}", symbolicVars["MatS"])
        assertEquals("{{1/2, x}, {3, 4}}", text("MatS", variables = symbolicVars))
        assertEquals("2 - 3*x", text("det(MatS)", variables = symbolicVars))
    }
}
