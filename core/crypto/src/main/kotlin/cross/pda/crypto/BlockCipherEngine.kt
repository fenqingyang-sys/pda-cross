package cross.pda.crypto

import java.security.Provider
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.IllegalBlockSizeException
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Thin wrapper around `javax.crypto.Cipher` that centralises IV and padding
 * validation for the per-algorithm `object`s in this package.
 *
 * Each call constructs a fresh [Cipher] instance, so this helper is safe to
 * share across threads even though the underlying JCA object is not.
 *
 * Intentionally `internal`: callers go through the algorithm-specific facades
 * ([Aes], [Des], [Tdes], [Sm4]) which own their own key-length contracts.
 */
internal object BlockCipherEngine {

    fun encrypt(
        algorithm: String,
        blockSize: Int,
        key: ByteArray,
        data: ByteArray,
        mode: CipherMode,
        padding: Padding,
        iv: ByteArray?,
        provider: Provider? = null,
    ): ByteArray = run(
        opmode = Cipher.ENCRYPT_MODE,
        algorithm = algorithm,
        blockSize = blockSize,
        key = key,
        data = data,
        mode = mode,
        padding = padding,
        iv = iv,
        provider = provider,
    )

    fun decrypt(
        algorithm: String,
        blockSize: Int,
        key: ByteArray,
        data: ByteArray,
        mode: CipherMode,
        padding: Padding,
        iv: ByteArray?,
        provider: Provider? = null,
    ): ByteArray = run(
        opmode = Cipher.DECRYPT_MODE,
        algorithm = algorithm,
        blockSize = blockSize,
        key = key,
        data = data,
        mode = mode,
        padding = padding,
        iv = iv,
        provider = provider,
    )

    private fun run(
        opmode: Int,
        algorithm: String,
        blockSize: Int,
        key: ByteArray,
        data: ByteArray,
        mode: CipherMode,
        padding: Padding,
        iv: ByteArray?,
        provider: Provider?,
    ): ByteArray {
        validate(blockSize, mode, padding, iv, data, opmode)
        val transformation = "$algorithm/${mode.name}/${padding.jcaName}"
        val cipher = if (provider != null) {
            Cipher.getInstance(transformation, provider)
        } else {
            Cipher.getInstance(transformation)
        }
        val keySpec = SecretKeySpec(key, algorithm)
        when (mode) {
            CipherMode.ECB -> cipher.init(opmode, keySpec)
            CipherMode.CBC -> cipher.init(opmode, keySpec, IvParameterSpec(iv!!))
        }
        // Wrap JCA's checked crypto failures in IllegalArgumentException so the
        // public facade has a single error vocabulary. The wrapped message is
        // deliberately generic (does not distinguish "bad padding" from
        // "wrong key") to avoid giving a padding-oracle attacker useful signal.
        return try {
            cipher.doFinal(data)
        } catch (e: BadPaddingException) {
            throw IllegalArgumentException("decryption failed: bad padding or wrong key", e)
        } catch (e: IllegalBlockSizeException) {
            throw IllegalArgumentException("decryption failed: illegal block size", e)
        }
    }

    private fun validate(
        blockSize: Int,
        mode: CipherMode,
        padding: Padding,
        iv: ByteArray?,
        data: ByteArray,
        opmode: Int,
    ) {
        when (mode) {
            CipherMode.ECB -> require(iv == null) {
                "ECB mode must not supply an IV"
            }
            CipherMode.CBC -> {
                require(iv != null) { "CBC mode requires an IV" }
                require(iv.size == blockSize) {
                    "IV must be $blockSize bytes, got ${iv.size}"
                }
            }
        }
        if (opmode == Cipher.DECRYPT_MODE) {
            require(data.isNotEmpty()) { "ciphertext must not be empty" }
            require(data.size % blockSize == 0) {
                "ciphertext size must be a multiple of $blockSize bytes, got ${data.size}"
            }
        } else if (padding == Padding.NO_PADDING) {
            require(data.size % blockSize == 0) {
                "NoPadding requires data to be a multiple of $blockSize bytes, got ${data.size}"
            }
        }
    }

    // JCA spells it "PKCS5Padding" for every block size; the byte layout is
    // identical to PKCS#7 for 8- and 16-byte blocks.
    //
    // ANSI X9.23 and ISO 7816-4 are intentionally not mapped to JCA — JDK
    // SunJCE has no token for them. Callers that need those schemes apply
    // [Padding.pad] / [Padding.unpad] manually around a NO_PADDING cipher.
    private val Padding.jcaName: String
        get() = when (this) {
            Padding.PKCS7 -> "PKCS5Padding"
            Padding.NO_PADDING -> "NoPadding"
            Padding.ANSI_X923, Padding.ISO_7816_4 -> throw IllegalArgumentException(
                "$this is not supported by JCA — use Padding.pad/unpad with NO_PADDING",
            )
        }
}
