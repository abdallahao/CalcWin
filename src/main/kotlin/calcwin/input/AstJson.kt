package calcwin.input

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Canonical, versioned JSON encoding of [MathNode].
 *
 * Output is deterministic (fixed property order, compact) and is stored in the
 * `history.input_json` column. The document wrapper keeps a schema version so
 * that Phase 2's 2D tree can evolve without breaking stored history.
 */
object AstJson {
    const val SCHEMA_VERSION = "2.0"

    private val json = Json {
        classDiscriminator = "type"
        encodeDefaults = true
        ignoreUnknownKeys = true
        prettyPrint = false
    }

    @Serializable
    data class Document(
        val version: String = SCHEMA_VERSION,
        val ast: MathNode,
    )

    @Serializable
    data class StoredResult(
        val text: String = "",
        val latex: String = "",
    )

    fun encode(node: MathNode): String =
        json.encodeToString(Document.serializer(), Document(SCHEMA_VERSION, node))

    fun decode(text: String): MathNode {
        val element = json.parseToJsonElement(text)
        val obj: JsonObject = element.jsonObject
        return if (obj.containsKey("ast")) {
            json.decodeFromJsonElement(Document.serializer(), element).ast
        } else {
            // Raw node encoding without a document wrapper.
            json.decodeFromJsonElement<MathNode>(element)
        }
    }

    /** JSON for a formatted result (stored in history.output_json). */
    fun encodeResult(text: String, latex: String): String =
        json.encodeToString(StoredResult.serializer(), StoredResult(text, latex))

    fun decodeResult(jsonText: String): StoredResult =
        runCatching { json.decodeFromString(StoredResult.serializer(), jsonText) }
            .getOrDefault(StoredResult())

    fun versionOf(jsonText: String): String =
        runCatching {
            json.parseToJsonElement(jsonText).jsonObject["version"]?.jsonPrimitive?.content ?: ""
        }.getOrDefault("")
}
