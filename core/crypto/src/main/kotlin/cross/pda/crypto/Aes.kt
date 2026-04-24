package cross.pda.crypto

/**
 * AES-128/192/256 in ECB or CBC mode, with PKCS#7 or no padding.
 *
 * Uses the JDK's built-in `SunJCE` provider; no `Security` side-effects.
 * Each call creates a fresh `Cipher` instance, so the API is safe for
 * concurrent callers.
 */
object Aes {

    const val BLOCK_SIZE: Int = 16

    private val VALID_KEY_SIZES = intArrayOf(16, 24, 32)

    fun encrypt(
        key: ByteArray,
        data: ByteArray,
        mode: CipherMode,
        padding: Padding,
        iv: ByteArray? = null,
    ): ByteArray {
        requireValidKey(key)
        return BlockCipherEngine.encrypt(
            algorithm = "AES",
            blockSize = BLOCK_SIZE,
            key = key,
            data = data,
            mode = mode,
            padding = padding,
            iv = iv,
        )
    }

    fun decrypt(
        key: ByteArray,
        data: ByteArray,
        mode: CipherMode,
        padding: Padding,
        iv: ByteArray? = null,
    ): ByteArray {
        requireValidKey(key)
        return BlockCipherEngine.decrypt(
            algorithm = "AES",
            blockSize = BLOCK_SIZE,
            key = key,
            data = data,
            mode = mode,
            padding = padding,
            iv = iv,
        )
    }

    private fun requireValidKey(key: ByteArray) {
        require(key.size in VALID_KEY_SIZES) {
            "AES key must be 16, 24 or 32 bytes, got ${key.size}"
        }
    }
}
