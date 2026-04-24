package cross.pda.crypto

/**
 * DES (single-key, 56-bit effective) in ECB or CBC, with PKCS#7 or no padding.
 *
 * Uses the JDK's built-in `SunJCE` provider; no `Security` side-effects.
 * Each call creates a fresh `Cipher` instance, so the API is safe for
 * concurrent callers.
 *
 * **Deprecated**: single-key DES is broken by brute force and must not be used
 * for confidentiality in new systems. It is retained for legacy interop and
 * PDA debug tooling only.
 */
object Des {

    const val BLOCK_SIZE: Int = 8

    private const val KEY_SIZE: Int = 8

    @Deprecated(
        message = "Single-key DES is broken; use Tdes, Aes or Sm4 for new code.",
        level = DeprecationLevel.WARNING,
    )
    fun encrypt(
        key: ByteArray,
        data: ByteArray,
        mode: CipherMode,
        padding: Padding,
        iv: ByteArray? = null,
    ): ByteArray {
        requireValidKey(key)
        return BlockCipherEngine.encrypt(
            algorithm = "DES",
            blockSize = BLOCK_SIZE,
            key = key,
            data = data,
            mode = mode,
            padding = padding,
            iv = iv,
        )
    }

    @Deprecated(
        message = "Single-key DES is broken; use Tdes, Aes or Sm4 for new code.",
        level = DeprecationLevel.WARNING,
    )
    fun decrypt(
        key: ByteArray,
        data: ByteArray,
        mode: CipherMode,
        padding: Padding,
        iv: ByteArray? = null,
    ): ByteArray {
        requireValidKey(key)
        return BlockCipherEngine.decrypt(
            algorithm = "DES",
            blockSize = BLOCK_SIZE,
            key = key,
            data = data,
            mode = mode,
            padding = padding,
            iv = iv,
        )
    }

    private fun requireValidKey(key: ByteArray) {
        require(key.size == KEY_SIZE) { "DES key must be 8 bytes, got ${key.size}" }
    }
}
