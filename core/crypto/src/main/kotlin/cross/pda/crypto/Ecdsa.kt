package cross.pda.crypto

import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

/**
 * ECDSA over a configurable suite of mainstream elliptic curves.
 *
 * Backed by BouncyCastle so the SECG / NIST P / Brainpool families all
 * resolve through one provider — JDK's built-in SunEC ships some curves
 * (secp256r1, secp384r1, secp521r1, secp256k1 since JDK 15) but lacks the
 * Brainpool family. Routing every call through BC keeps signature DER
 * encoding consistent across curves.
 *
 * Each call constructs fresh `KeyPairGenerator` / `Signature` instances,
 * so the API is safe for concurrent callers. Signatures are returned in
 * standard ASN.1 DER `SEQUENCE(INTEGER r, INTEGER s)` form, matching the
 * format produced by OpenSSL `ecdsa` and the JDK `SHA256withECDSA`
 * signature provider.
 */
object Ecdsa {

    /**
     * Curves wired by name to BouncyCastle's named-curve table. The
     * standard names mirror the SECG / RFC 5639 / NIST identifiers.
     *
     * - `SECP256R1` (alias `prime256v1` / NIST P-256) — the default for
     *   most TLS and web crypto use cases.
     * - `SECP256K1` — Bitcoin / Ethereum curve.
     * - `SECP384R1` / `SECP521R1` — higher-strength NIST options.
     * - `BRAINPOOLP256R1` / `BRAINPOOLP384R1` / `BRAINPOOLP512R1` — RFC 5639
     *   curves popular in EU regulatory contexts.
     * - `SECP192R1` / `SECP224R1` / `BRAINPOOLP224R1` — legacy / small
     *   form-factor curves; included for interop, not recommended for new
     *   designs.
     */
    enum class Curve(val standardName: String) {
        SECP256R1("secp256r1"),
        SECP256K1("secp256k1"),
        SECP384R1("secp384r1"),
        SECP521R1("secp521r1"),
        BRAINPOOLP256R1("brainpoolP256r1"),
        BRAINPOOLP384R1("brainpoolP384r1"),
        BRAINPOOLP512R1("brainpoolP512r1"),
        SECP192R1("secp192r1"),
        SECP224R1("secp224r1"),
        BRAINPOOLP224R1("brainpoolP224r1"),
    }

    enum class HashAlg(internal val javaSignatureName: String) {
        SHA1("SHA1withECDSA"),
        SHA256("SHA256withECDSA"),
        SHA384("SHA384withECDSA"),
        SHA512("SHA512withECDSA"),
        SHA3_256("SHA3-256withECDSA"),
    }

    data class KeyPair(
        val publicKey: ECPublicKey,
        val privateKey: ECPrivateKey,
        val curve: Curve,
    )

    private val secureRandom = SecureRandom()

    private val provider: BouncyCastleProvider by lazy { BouncyCastleProvider() }

    fun generateKeyPair(curve: Curve = Curve.SECP256R1): KeyPair {
        val gen = KeyPairGenerator.getInstance("EC", provider)
        gen.initialize(ECGenParameterSpec(curve.standardName), secureRandom)
        val kp = gen.generateKeyPair()
        return KeyPair(
            publicKey = kp.public as ECPublicKey,
            privateKey = kp.private as ECPrivateKey,
            curve = curve,
        )
    }

    /**
     * Sign [message] with [priv] using the requested [hash], returning the
     * standard ASN.1 DER `SEQUENCE(INTEGER r, INTEGER s)` signature.
     */
    fun sign(
        message: ByteArray,
        priv: ECPrivateKey,
        hash: HashAlg = HashAlg.SHA256,
    ): ByteArray {
        val signer = Signature.getInstance(hash.javaSignatureName, provider)
        signer.initSign(priv, secureRandom)
        signer.update(message)
        return signer.sign()
    }

    /**
     * Verify a DER ECDSA signature. Returns `false` for tampered or
     * mismatched-curve inputs; mirrors the JDK `Signature.verify` contract
     * which may also throw on malformed DER — callers wanting a uniform
     * boolean response should wrap with `runCatching { ... }.getOrDefault(false)`.
     */
    fun verify(
        message: ByteArray,
        sig: ByteArray,
        pub: ECPublicKey,
        hash: HashAlg = HashAlg.SHA256,
    ): Boolean {
        val verifier = Signature.getInstance(hash.javaSignatureName, provider)
        verifier.initVerify(pub)
        verifier.update(message)
        return verifier.verify(sig)
    }

    fun listSupportedCurves(): List<Curve> = Curve.entries
}
