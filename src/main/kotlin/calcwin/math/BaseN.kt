package calcwin.math

import java.math.BigInteger

/** Output base for BASE-N mode. */
enum class NumBase(val label: String, val radix: Int) {
    BIN("BIN", 2),
    OCT("OCT", 8),
    DEC("DEC", 10),
    HEX("HEX", 16),
}

/**
 * BASE-N mode configuration: output base and bit width (8/16/32/64).
 * Results are masked to [bitWidth] bits (two's-complement/unsigned
 * representation), e.g. `NOT 0` with 8 bits → 255 / `1111 1111` / `FF`.
 */
data class BaseNConfig(
    val base: NumBase = NumBase.DEC,
    val bitWidth: Int = DEFAULT_BIT_WIDTH,
) {
    init {
        require(bitWidth in SUPPORTED_BIT_WIDTHS) { "bitWidth must be one of $SUPPORTED_BIT_WIDTHS" }
    }

    companion object {
        const val DEFAULT_BIT_WIDTH: Int = 32
        val SUPPORTED_BIT_WIDTHS: List<Int> = listOf(8, 16, 32, 64)
    }
}

object BaseNFormatter {
    /** Unsigned value modulo 2^bitWidth. */
    fun mask(value: BigInteger, bitWidth: Int): BigInteger {
        val modulus = BigInteger.ONE.shiftLeft(bitWidth)
        return value.mod(modulus)
    }

    fun format(value: BigInteger, config: BaseNConfig): String {
        val masked = mask(value, config.bitWidth)
        return when (config.base) {
            NumBase.DEC -> masked.toString()
            NumBase.HEX -> masked.toString(16).uppercase().padStart(config.bitWidth / 4, '0')
            NumBase.OCT -> masked.toString(8).padStart((config.bitWidth + 2) / 3, '0')
            NumBase.BIN -> masked.toString(2).padStart(config.bitWidth, '0').chunked(4).joinToString(" ")
        }
    }

    /** LaTeX for a BASE-N result string (monospace, grouping spaces preserved). */
    fun latex(text: String): String = "\\mathtt{" + text.replace(" ", "\\ ") + "}"

    fun format(value: BigInteger, base: NumBase, bitWidth: Int = BaseNConfig.DEFAULT_BIT_WIDTH): String =
        format(value, BaseNConfig(base, bitWidth))

    /** Parses numbers written as `0b…`, `0o…`, `0x…` into a BigInteger. */
    fun parseBaseLiteral(raw: String): BigInteger? {
        if (raw.length < 3 || raw[0] != '0') return null
        val radix = when (raw[1]) {
            'b', 'B' -> 2
            'o', 'O' -> 8
            'x', 'X' -> 16
            else -> return null
        }
        return runCatching { BigInteger(raw.substring(2), radix) }.getOrNull()
    }
}
