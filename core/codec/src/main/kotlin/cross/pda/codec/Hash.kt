package cross.pda.codec

import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.MessageDigest
import java.security.Provider

/**
 * One-shot cryptographic hashing for the V11-aligned 17-algorithm set
 * (`→ 01_FUNCTIONAL_PLAN.md F13`, `→ B_algo_diff.md §3`,
 * `→ 01_app_so_dart_ui_reverse.md §3.6.3`).
 *
 * The four "legacy / interop" digests (MD5, SHA-1, SHA-256, SM3) are kept for
 * backward compatibility and existing protocol use; the other 13 are exposed
 * via [Algorithm] for the XorPage / future HashPage dropdown.
 *
 * MD5 and SHA-1 are retained for interop with legacy protocols and debugging
 * but are cryptographically broken; new code should use SHA-256 or SM3.
 *
 * BouncyCastle (`bcprov-jdk18on`) is instantiated locally as a [Provider]
 * object rather than registered via `Security.addProvider(...)`, so this
 * module has no JVM-wide side effects at load time. JDK-native algorithms
 * (MD5/SHA-1/SHA-2/SHA-3) skip the BC provider; everything else routes
 * through it explicitly.
 *
 * Each call creates a fresh [MessageDigest] - instances are not thread-safe,
 * but because they are not reused this API is safe for concurrent callers.
 */
object Hash {

    enum class Algorithm {
        @Deprecated(
            message = "MD2 is cryptographically broken; use SHA256 or SM3 for new code.",
            level = DeprecationLevel.WARNING,
        )
        MD2,

        @Deprecated(
            message = "MD4 is cryptographically broken; use SHA256 or SM3 for new code.",
            level = DeprecationLevel.WARNING,
        )
        MD4,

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

        SHA224,
        SHA256,
        SHA384,
        SHA512,

        SHA3_224,
        SHA3_256,
        SHA3_384,
        SHA3_512,

        RIPEMD160,

        TIGER,
        WHIRLPOOL,
        BLAKE2B_512,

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
            // JDK-native digests (no provider arg, JVM ships them).
            Algorithm.MD5 -> MessageDigest.getInstance("MD5")
            Algorithm.SHA1 -> MessageDigest.getInstance("SHA-1")
            Algorithm.SHA224 -> MessageDigest.getInstance("SHA-224")
            Algorithm.SHA256 -> MessageDigest.getInstance("SHA-256")
            Algorithm.SHA384 -> MessageDigest.getInstance("SHA-384")
            Algorithm.SHA512 -> MessageDigest.getInstance("SHA-512")
            Algorithm.SHA3_224 -> MessageDigest.getInstance("SHA3-224")
            Algorithm.SHA3_256 -> MessageDigest.getInstance("SHA3-256")
            Algorithm.SHA3_384 -> MessageDigest.getInstance("SHA3-384")
            Algorithm.SHA3_512 -> MessageDigest.getInstance("SHA3-512")
            // BouncyCastle-only digests (legacy / GM / experimental).
            Algorithm.MD2 -> MessageDigest.getInstance("MD2", bcProvider)
            Algorithm.MD4 -> MessageDigest.getInstance("MD4", bcProvider)
            Algorithm.RIPEMD160 -> MessageDigest.getInstance("RIPEMD160", bcProvider)
            Algorithm.TIGER -> MessageDigest.getInstance("Tiger", bcProvider)
            Algorithm.WHIRLPOOL -> MessageDigest.getInstance("Whirlpool", bcProvider)
            Algorithm.BLAKE2B_512 -> MessageDigest.getInstance("BLAKE2B-512", bcProvider)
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
