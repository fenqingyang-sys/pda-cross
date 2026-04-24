package cross.pda.crypto

import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Provider

/**
 * SM4 (GM/T 0002-2012, GB/T 32907-2016) in ECB or CBC, with PKCS7 or
 * no padding. Uses BouncyCastle (`bcprov-jdk18on`), instantiated as a
 * local Provider without touching JVM-wide `Security.addProvider`.
 *
 * Block size and key size are both 128 bits (16 bytes).
 */
object Sm4 {

    const val BLOCK_SIZE: Int = 16
    private const val KEY_SIZE: Int = 16

    private val bcProvider: Provider by lazy { BouncyCastleProvider() }

    fun encrypt(
        key: ByteArray,
        data: ByteArray,
        mode: CipherMode,
        padding: Padding,
        iv: ByteArray? = null,
    ): ByteArray {
        requireValidKey(key)
        return BlockCipherEngine.encrypt(
            algorithm = "SM4",
            blockSize = BLOCK_SIZE,
            key = key,
            data = data,
            mode = mode,
            padding = padding,
            iv = iv,
            provider = bcProvider,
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
            algorithm = "SM4",
            blockSize = BLOCK_SIZE,
            key = key,
            data = data,
            mode = mode,
            padding = padding,
            iv = iv,
            provider = bcProvider,
        )
    }

    private fun requireValidKey(key: ByteArray) {
        require(key.size == KEY_SIZE) { "SM4 key must be 16 bytes, got ${key.size}" }
    }
}
