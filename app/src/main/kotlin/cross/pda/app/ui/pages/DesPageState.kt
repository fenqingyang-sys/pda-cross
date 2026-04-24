package cross.pda.app.ui.pages

import cross.pda.codec.Hex
import cross.pda.crypto.Aes
import cross.pda.crypto.CipherMode
import cross.pda.crypto.Des
import cross.pda.crypto.Padding
import cross.pda.crypto.Sm4
import cross.pda.crypto.Tdes

/**
 * Pure logic backing the Des tab: parses hex strings from the UI, dispatches
 * to the per-algorithm `object`s in `:core:crypto`, and returns either a
 * hex-encoded ciphertext / plaintext or a failure wrapping the underlying
 * [IllegalArgumentException]. No Compose dependencies, so it is unit-testable
 * without the UI runtime.
 */
object DesPageState {

    enum class Algorithm { AES, DES, TDES, SM4 }

    fun encrypt(
        algorithm: Algorithm,
        keyHex: String,
        ivHex: String,
        dataHex: String,
        mode: CipherMode,
        padding: Padding,
        x952: Boolean = false,
    ): Result<String> = runCatching {
        val key = parseHex(keyHex, "key")
        requireKeyMatchesTdesVariant(algorithm, key, x952)
        val data = parseHex(dataHex, "data")
        val iv = parseIv(ivHex)
        val ct = encryptBytes(algorithm, key, data, mode, padding, iv)
        Hex.encode(ct, uppercase = true)
    }

    fun decrypt(
        algorithm: Algorithm,
        keyHex: String,
        ivHex: String,
        dataHex: String,
        mode: CipherMode,
        padding: Padding,
        x952: Boolean = false,
    ): Result<String> = runCatching {
        val key = parseHex(keyHex, "key")
        requireKeyMatchesTdesVariant(algorithm, key, x952)
        val data = parseHex(dataHex, "data")
        val iv = parseIv(ivHex)
        val pt = decryptBytes(algorithm, key, data, mode, padding, iv)
        Hex.encode(pt, uppercase = true)
    }

    // The X9.52 checkbox is an explicit user assertion about the TDES keying
    // variant. Silently accepting a 16-byte key under X9.52 would let the
    // underlying `Tdes.encrypt` fall through to 2-key X9.19 semantics, which
    // is a correctness trap for a crypto tool.
    private fun requireKeyMatchesTdesVariant(algorithm: Algorithm, key: ByteArray, x952: Boolean) {
        if (algorithm != Algorithm.TDES) return
        if (x952) {
            require(key.size == 24) {
                "X9.52 requires a 24-byte (3-key) TDES key, got ${key.size}"
            }
        } else {
            require(key.size == 16) {
                "2-key TDES (X9.19) requires a 16-byte key — tick X9.52 for a 24-byte key"
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun encryptBytes(
        algorithm: Algorithm,
        key: ByteArray,
        data: ByteArray,
        mode: CipherMode,
        padding: Padding,
        iv: ByteArray?,
    ): ByteArray = when (algorithm) {
        Algorithm.AES -> Aes.encrypt(key, data, mode, padding, iv)
        Algorithm.DES -> Des.encrypt(key, data, mode, padding, iv)
        Algorithm.TDES -> Tdes.encrypt(key, data, mode, padding, iv)
        Algorithm.SM4 -> Sm4.encrypt(key, data, mode, padding, iv)
    }

    @Suppress("DEPRECATION")
    private fun decryptBytes(
        algorithm: Algorithm,
        key: ByteArray,
        data: ByteArray,
        mode: CipherMode,
        padding: Padding,
        iv: ByteArray?,
    ): ByteArray = when (algorithm) {
        Algorithm.AES -> Aes.decrypt(key, data, mode, padding, iv)
        Algorithm.DES -> Des.decrypt(key, data, mode, padding, iv)
        Algorithm.TDES -> Tdes.decrypt(key, data, mode, padding, iv)
        Algorithm.SM4 -> Sm4.decrypt(key, data, mode, padding, iv)
    }

    private fun parseHex(raw: String, field: String): ByteArray = try {
        Hex.decode(raw)
    } catch (e: IllegalArgumentException) {
        throw IllegalArgumentException("$field: ${e.message}", e)
    }

    private fun parseIv(raw: String): ByteArray? =
        if (raw.isBlank()) null else parseHex(raw, "IV")
}
