package cross.pda.codec

/**
 * Bytewise XOR helpers.
 */
object Xor {

    /**
     * Returns a new array where each byte is `a[i] XOR b[i]`.
     * Requires the two inputs to have the same length.
     */
    fun xor(a: ByteArray, b: ByteArray): ByteArray {
        require(a.size == b.size) { "xor requires equal lengths, got ${a.size} and ${b.size}" }
        val out = ByteArray(a.size)
        for (i in a.indices) {
            out[i] = ((a[i].toInt() and 0xFF) xor (b[i].toInt() and 0xFF)).toByte()
        }
        return out
    }

    /**
     * Returns `data` XOR'd with `key`, cycling `key` as needed.
     * Empty `data` returns empty. Empty `key` is rejected.
     */
    fun xorWithKey(data: ByteArray, key: ByteArray): ByteArray {
        require(key.isNotEmpty()) { "key must be non-empty" }
        val out = ByteArray(data.size)
        for (i in data.indices) {
            out[i] = ((data[i].toInt() and 0xFF) xor (key[i % key.size].toInt() and 0xFF)).toByte()
        }
        return out
    }
}
