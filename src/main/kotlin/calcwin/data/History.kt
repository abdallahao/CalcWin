package calcwin.data

/** One history row (mirrors the `history` table). */
data class HistoryEntry(
    val id: Long,
    val createdAt: Long,
    val mode: String,
    val kind: String,
    val inputText: String,
    val outputText: String,
    val inputJson: String,
    val outputJson: String,
    val categoryCode: String? = null,
    val sourceUnitCode: String? = null,
    val targetUnitCode: String? = null,
    val sourceValueJson: String? = null,
)
