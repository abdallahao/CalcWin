package calces.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import kotlin.math.abs

/**
 * One scientific constant, enriched for the calculator UI and for Symja.
 *
 * The first six properties mirror `scientific_constants.json` (with [order]
 * being the zero-based JSON index, since the file has no explicit order field):
 *  - [unit]: raw unit markup, e.g. `"JT<sup><small>-1</small></sup>"`.
 *  - [cleanUnit]: Unicode rendering for display, e.g. `"JT⁻¹"`.
 *  - [safeSymbol]: deterministic ASCII identifier used as the Symja variable
 *    name, e.g. `h` → `h_planck` so it cannot collide with calculator
 *    variables or built-in constants.
 *  - [valueExpression]: the numeric literal to insert into the calculator
 *    input; integers stay integers, other values use `BigDecimal` plain or `E`
 *    scientific notation that the app parser accepts.
 *  - [symjaValue]: a Symja-safe numeric expression without bare `E` floats,
 *    e.g. `"1.67262189821*10^(-27)"` or `"299792458"`.
 */
data class ScientificConstant(
    val order: Int,
    val symbol: String,
    val name: String,
    val value: Double,
    val unit: String,
    val cleanUnit: String,
    val safeSymbol: String,
    val valueExpression: String,
    val symjaValue: String,
)

/**
 * Read-only scientific-constants catalog (40 entries in bundled JSON order).
 */
class ScientificConstants(private val list: List<ScientificConstant>) {
    /** All constants in JSON order. */
    fun all(): List<ScientificConstant> = list

    /**
     * Case-insensitive substring search over [ScientificConstant.symbol],
     * [ScientificConstant.name], raw [ScientificConstant.unit],
     * [ScientificConstant.safeSymbol] and [ScientificConstant.cleanUnit].
     * A blank query returns every constant in catalog order.
     */
    fun search(query: String = ""): List<ScientificConstant> {
        val q = query.trim()
        if (q.isEmpty()) return list
        return list.filter { constant ->
            constant.symbol.contains(q, ignoreCase = true) ||
                constant.name.contains(q, ignoreCase = true) ||
                constant.unit.contains(q, ignoreCase = true) ||
                constant.safeSymbol.contains(q, ignoreCase = true) ||
                constant.cleanUnit.contains(q, ignoreCase = true)
        }
    }

    /** Looks up a constant by its display symbol (e.g. `"µe"`, `"C₀"`). */
    fun bySymbol(symbol: String): ScientificConstant? =
        list.firstOrNull { it.symbol == symbol }

    /** Looks up a constant by its ASCII Symja identifier (e.g. `"mu_e"`, `"c_0"`). */
    fun bySafeSymbol(safeSymbol: String): ScientificConstant? =
        list.firstOrNull { it.safeSymbol == safeSymbol }

    /**
     * Symja variable map (`safeSymbol` → `symjaValue`) in catalog order, ready
     * to be handed to the evaluation engine for constant substitution.
     */
    fun toVariablesMap(): Map<String, String> {
        val out = LinkedHashMap<String, String>(list.size)
        for (constant in list) out[constant.safeSymbol] = constant.symjaValue
        return out
    }

    /** The set of Symja identifiers defined by this catalog (catalog order). */
    fun toKnownSymbols(): Set<String> {
        val out = LinkedHashSet<String>(list.size)
        for (constant in list) out += constant.safeSymbol
        return out
    }

    companion object {
        private const val RESOURCE = "/scientific_constants.json"

        private val json = Json { ignoreUnknownKeys = true }

        /**
         * Deterministic mapping from the 40 bundled symbols to ASCII Symja
         * identifiers. Single-letter symbols (and `h`, `e`, `k`, `R`, `g`, `t`,
         * `G`, `F`, `c`, `u`, …) are expanded so they cannot collide with
         * calculator variables or built-in constants.
         */
        private val SAFE_SYMBOLS: Map<String, String> = linkedMapOf(
            "mp" to "mp",
            "mn" to "mn",
            "me" to "me",
            "mµ" to "mmu",
            "a₀" to "a0",
            "h" to "h_planck",
            "µN" to "muN",
            "µB" to "muB",
            "ℏ" to "hbar",
            "α" to "alpha",
            "re" to "r_e",
            "λc" to "lambda_c",
            "γp" to "gamma_p",
            "λcp" to "lambda_cp",
            "λcn" to "lambda_cn",
            "R∞" to "R_inf",
            "u" to "u_atomic",
            "µp" to "mu_p",
            "µe" to "mu_e",
            "µn" to "mu_n",
            "µµ" to "mu_mu",
            "F" to "F_faraday",
            "e" to "e_charge",
            "NA" to "N_A",
            "k" to "k_B",
            "Vm" to "V_m",
            "R" to "R_gas",
            "C₀" to "c_0",
            "C₁" to "c_1",
            "C₂" to "c_2",
            "σ" to "sigma_SB",
            "ε₀" to "eps_0",
            "µ₀" to "mu_0",
            "φ₀" to "phi_0",
            "g" to "g_std",
            "G₀" to "G_0",
            "Z₀" to "Z_0",
            "t" to "t_celsius",
            "G" to "G_grav",
            "atm" to "atm_std",
        )

        private val SUP_RE = Regex(
            """<sup>\s*<small>(.*?)</small>\s*</sup>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        private val TAG_RE = Regex("""<[^>]*>""")
        private val SUPERSCRIPT: Map<Char, Char> = mapOf(
            '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
            '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
            '-' to '⁻', '+' to '⁺',
        )

        /** Loads the bundled `/scientific_constants.json` (40 entries). */
        fun loadDefault(): ScientificConstants {
            val stream = ScientificConstants::class.java.getResourceAsStream(RESOURCE)
                ?: throw IllegalStateException("Missing classpath resource $RESOURCE")
            val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return load(text)
        }

        /**
         * Parses `{"data":[...]}` JSON. Unknown keys are ignored; [order] is the
         * zero-based position in `data`. Derived fields ([ScientificConstant.cleanUnit],
         * [ScientificConstant.safeSymbol], [ScientificConstant.valueExpression],
         * [ScientificConstant.symjaValue]) are computed deterministically here.
         * Malformed JSON or a missing `data`/`symbol`/`value` field throws
         * [IllegalArgumentException] (kotlinx [kotlinx.serialization.SerializationException]
         * is a subclass).
         */
        fun load(jsonText: String): ScientificConstants {
            val file = json.decodeFromString(
                ScientificConstantsFile.serializer(),
                jsonText.removePrefix("\uFEFF"),
            )
            val usedSafeSymbols = HashSet<String>(file.data.size)
            val constants = file.data.mapIndexed { index, raw ->
                ScientificConstant(
                    order = index,
                    symbol = raw.symbol,
                    name = raw.name,
                    value = raw.value,
                    unit = raw.unit,
                    cleanUnit = cleanUnit(raw.unit),
                    safeSymbol = resolveSafeSymbol(raw.symbol, index, usedSafeSymbols),
                    valueExpression = valueExpression(raw.value),
                    symjaValue = symjaValue(raw.value),
                )
            }
            return ScientificConstants(constants)
        }

        /**
         * Renders a raw unit with Unicode superscripts and without HTML:
         * `<sup><small>-1</small></sup>` → `⁻¹`, `<sup><small>3</small></sup>` →
         * `³`; any remaining tags are stripped.
         */
        private fun cleanUnit(unit: String): String {
            val superscripted = SUP_RE.replace(unit) { match ->
                match.groupValues[1].trim().map { ch -> SUPERSCRIPT[ch] ?: ch }.joinToString("")
            }
            return TAG_RE.replace(superscripted, "").trim()
        }

        /**
         * Maps a raw symbol to a unique ASCII identifier. The 40 bundled symbols
         * use [SAFE_SYMBOLS] verbatim; any other symbol deterministically falls
         * back to `const_<order>` (and duplicates get a numeric suffix) so the
         * result always matches `[A-Za-z_][A-Za-z0-9_]*` and stays unique.
         */
        private fun resolveSafeSymbol(symbol: String, order: Int, used: MutableSet<String>): String {
            val mapped = SAFE_SYMBOLS[symbol]
            if (mapped != null && used.add(mapped)) return mapped

            val base = if (mapped != null) "${mapped}_$order" else "const_$order"
            if (used.add(base)) return base
            var suffix = 1
            while (true) {
                val candidate = "${base}_$suffix"
                if (used.add(candidate)) return candidate
                suffix++
            }
        }

        private fun isIntegral(value: Double): Boolean =
            value.isFinite() && value == Math.rint(value) && abs(value) < 1e15

        /**
         * Numeric literal for calculator input: an integer when the value is
         * integral with `|value| < 1e15`, otherwise
         * `BigDecimal.valueOf(value).stripTrailingZeros().toString()` (plain
         * decimal or `E` scientific notation, which the app parser accepts).
         */
        private fun valueExpression(value: Double): String {
            if (!value.isFinite()) return value.toString()
            if (isIntegral(value)) return value.toLong().toString()
            return BigDecimal.valueOf(value).stripTrailingZeros().toString()
        }

        /**
         * Symja-safe numeric expression: an integer when integral, otherwise
         * `mantissa*10^(exponent)` (e.g. `"1.67262189821*10^(-27)"`) – never a
         * bare `E` float.
         */
        private fun symjaValue(value: Double): String {
            if (!value.isFinite()) return value.toString()
            if (isIntegral(value)) return value.toLong().toString()

            val stripped = BigDecimal.valueOf(value).stripTrailingZeros()
            val digits = stripped.unscaledValue().abs().toString()
            val exponent = digits.length - 1 - stripped.scale()
            val mantissa = if (digits.length <= 1) digits else "${digits[0]}.${digits.substring(1)}"
            return buildString {
                if (stripped.signum() < 0) append('-')
                append(mantissa)
                append("*10^(")
                append(exponent)
                append(')')
            }
        }
    }
}

@Serializable
private data class ConstantJson(
    val symbol: String,
    val name: String = "",
    val value: Double,
    val unit: String = "",
)

@Serializable
private data class ScientificConstantsFile(val data: List<ConstantJson>)
