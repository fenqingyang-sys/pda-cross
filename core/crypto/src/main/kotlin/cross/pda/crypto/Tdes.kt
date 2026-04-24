package cross.pda.crypto

/**
 * Triple DES (3DES / DESede / TDEA) in ECB or CBC, with PKCS7 or no padding.
 *
 * Accepts both 2-key (16-byte, K1||K2) and 3-key (24-byte, K1||K2||K3)
 * variants defined in NIST SP 800-67 Rev 2. 2-key input is transparently
 * expanded to K1||K2||K1 (the "2TDEA" keying option 2 from ANSI X9.52 /
 * ISO 11568-2) before being handed to JCA's `DESede`.
 *
 * Block size is 8 bytes (inherited from DES). Uses the JDK's built-in
 * `SunJCE` provider; no `Security` side-effects. Each call creates a
 * fresh `Cipher` instance, so the API is safe for concurrent callers.
 *
 * Key parity bits (bit 8 of each byte) are NOT validated — callers that
 * require ANSI X9.52 parity checks must enforce them separately.
 */
object Tdes {

    const val BLOCK_SIZE: Int = 8

    fun encrypt(
        key: ByteArray,
        data: ByteArray,
        mode: CipherMode,
        padding: Padding,
        iv: ByteArray? = null,
    ): ByteArray {
        val expanded = requireValidKey(key)
        return BlockCipherEngine.encrypt(
            algorithm = "DESede",
            blockSize = BLOCK_SIZE,
            key = expanded,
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
        val expanded = requireValidKey(key)
        return BlockCipherEngine.decrypt(
            algorithm = "DESede",
            blockSize = BLOCK_SIZE,
            key = expanded,
            data = data,
            mode = mode,
            padding = padding,
            iv = iv,
        )
    }

    /**
     * Validates the key length and returns the 24-byte form expected by JCA's
     * `DESede`. A 16-byte (K1||K2) key is expanded to K1||K2||K1; a 24-byte key
     * is returned as-is. Any other length is rejected.
     */
    private fun requireValidKey(key: ByteArray): ByteArray {
        require(key.size == 16 || key.size == 24) {
            "3DES key must be 16 or 24 bytes, got ${key.size}"
        }
        return if (key.size == 24) key else key + key.copyOfRange(0, 8)
    }
}
