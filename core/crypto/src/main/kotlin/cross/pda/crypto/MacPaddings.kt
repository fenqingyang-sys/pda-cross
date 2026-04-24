package cross.pda.crypto

/**
 * Internal helper that applies a [MacPadding] rule ahead of the MAC
 * computation step. Empty inputs are rejected: ISO/IEC 9797-1 defines MACs
 * only over non-empty messages, and allowing empty data would obscure
 * caller bugs such as forgetting to concatenate header bytes.
 */
internal object MacPaddings {

    /**
     * Always returns a freshly-allocated array — callers that mutate the
     * result cannot alias [data]. The `copyOf()` on the no-op paths is a
     * defensive choice rather than a performance-critical one.
     */
    fun apply(data: ByteArray, blockSize: Int, padding: MacPadding): ByteArray {
        require(data.isNotEmpty()) { "MAC input must not be empty" }
        return when (padding) {
            MacPadding.NONE -> {
                require(data.size % blockSize == 0) {
                    "NoPadding requires data to be a multiple of $blockSize bytes, got ${data.size}"
                }
                data.copyOf()
            }
            MacPadding.ISO9797_METHOD_1 -> {
                val residue = data.size % blockSize
                if (residue == 0) data.copyOf() else data + ByteArray(blockSize - residue)
            }
            MacPadding.ISO9797_METHOD_2 -> {
                // Always append 1..blockSize bytes: first is 0x80, rest zero.
                val needed = blockSize - (data.size % blockSize)
                val padded = ByteArray(data.size + needed)
                data.copyInto(padded)
                padded[data.size] = 0x80.toByte()
                padded
            }
        }
    }
}
