package cross.pda.codec

import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.MessageDigest
import java.security.Provider

/**
 * One-shot cryptographic hashing for MD5, SHA-1, SHA-256 and SM3.
 *
 * MD5 and SHA-1 are retained for interop with legacy protocols and debugging
 * but are cryptographically broken; new code should use SHA-256 or SM3.
 *
 * SM3 uses BouncyCastle (`bcprov-jdk18on`), instantiated locally as a
 * [Provider] object rather than registered via `Security.addProvider(...)`,
 * so this module has no JVM-wide side effects at load time.
 *
 * Each call creates a fresh [MessageDigest] — instances are not thread-safe,
 * but because they are not reused this API is safe for concurrent callers.
 */
object Hash {

    enum class Algorithm {
        @Deprecated(
            message = "MD5 is cryptographically broken; use SHA256 or SM3 for new code.",
            level = DeprecationLevel.WARNING,
        )
        MD5,

        @Deprecated(
            message = "SHA-1 is cryptographically broken; use SHA256 or SM3 for new code.",
            level = DeprecationLevel.WARNING,
        )
        SHA1,

        SHA256,
        SM3,
    }

    private val bcProvider: Provider by lazy { BouncyCastleProvider() }

    /**
     * Generic entry point when the algorithm is selected at runtime (e.g. a UI
     * dropdown). For static call sites prefer [md5], [sha1], [sha256], [sm3].
     */
    @Suppress("DEPRECATION")
    fun of(algorithm: Algorithm, bytes: ByteArray): ByteArray {
        val digest = when (algorithm) {
            Algorithm.MD5 -> MessageDigest.getInstance("MD5")
            Algorithm.SHA1 -> MessageDigest.getInstance("SHA-1")
            Algorithm.SHA256 -> MessageDigest.getInstance("SHA-256")
            Algorithm.SM3 -> MessageDigest.getInstance("SM3", bcProvider)
        }
        return digest.digest(bytes)
    }

    @Deprecated(
        message = "MD5 is cryptographically broken; use sha256 or sm3 for new code.",
        level = DeprecationLevel.WARNING,
    )
    @Suppress("DEPRECATION")
    fun md5(bytes: ByteArray): ByteArray = of(Algorithm.MD5, bytes)

    @Deprecated(
        message = "SHA-1 is cryptographically broken; use sha256 or sm3 for new code.",
        level = DeprecationLevel.WARNING,
    )
    @Suppress("DEPRECATION")
    fun sha1(bytes: ByteArray): ByteArray = of(Algorithm.SHA1, bytes)

    fun sha256(bytes: ByteArray): ByteArray = of(Algorithm.SHA256, bytes)

    fun sm3(bytes: ByteArray): ByteArray = of(Algorithm.SM3, bytes)
}
