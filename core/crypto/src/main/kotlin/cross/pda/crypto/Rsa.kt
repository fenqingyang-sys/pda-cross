package cross.pda.crypto

import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAKeyGenParameterSpec
import java.security.spec.RSAPrivateKeySpec
import java.security.spec.RSAPublicKeySpec
import javax.crypto.Cipher

/**
 * RSA full stack: key generation, encrypt/decrypt, sign/verify, and a
 * compact length-prefixed key serialization compatible with the V11
 * `RsaPage` Compact-key field.
 *
 * Backed by the JDK's built-in `SunJCE` / `SunRsaSign` providers so we do
 * not need to register BouncyCastle for asymmetric operations. Each call
 * constructs fresh `Cipher` / `Signature` instances, so the API is safe
 * for concurrent callers.
 *
 * Padding modes:
 * - [Padding.NONE] — textbook RSA (`m^e mod n`); plaintext must be exactly
 *   `modulus_byte_len` long, leading-zero padded.
 * - [Padding.PKCS1] — PKCS#1 v1.5 encryption (`RSA/ECB/PKCS1Padding`).
 * - [Padding.OAEP] — OAEP with SHA-1 + MGF1-SHA-1
 *   (`RSA/ECB/OAEPWithSHA-1AndMGF1Padding`).
 *
 * Compact key format (V11-compatible): big-endian unsigned integer pairs,
 * each prefixed by a 16-bit big-endian byte length.
 *
 * - Public:  `[2B len(modulus)][modulus][2B len(e)][e]`
 * - Private: `[2B len(modulus)][modulus][2B len(d)][d]`
 *
 * The raw bytes are produced by [BigInteger.toByteArray] which already
 * yields a minimal two's-complement big-endian representation; the leading
 * `0x00` sign byte (when present) is preserved on round-trip.
 */
object Rsa {

    enum class Padding { NONE, PKCS1, OAEP }

    enum class HashAlg(internal val javaSignatureName: String) {
        SHA1("SHA1withRSA"),
        SHA256("SHA256withRSA"),
        SHA384("SHA384withRSA"),
        SHA512("SHA512withRSA"),
    }

    data class KeyPair(val publicKey: RSAPublicKey, val privateKey: RSAPrivateKey)

    private const val MIN_BITS = 512
    private val secureRandom = SecureRandom()

    fun generateKeyPair(
        bits: Int = 2048,
        e: BigInteger = BigInteger.valueOf(65537),
    ): KeyPair {
        require(bits >= MIN_BITS) { "RSA key length must be >= $MIN_BITS bits, got $bits" }
        require(e.signum() > 0 && e.testBit(0)) { "RSA public exponent must be a positive odd integer, got $e" }
        val gen = java.security.KeyPairGenerator.getInstance("RSA")
        gen.initialize(RSAKeyGenParameterSpec(bits, e), secureRandom)
        val kp = gen.generateKeyPair()
        return KeyPair(kp.public as RSAPublicKey, kp.private as RSAPrivateKey)
    }

    /**
     * Convenience wrapper for the V11 license format (RSA-2048 with public
     * exponent e = 3). The small exponent makes verification ~10000x faster
     * than e = 65537 — used by `tools/Signature.dll` for license validation.
     */
    fun generateKeyPairLowExp3(bits: Int = 2048): KeyPair =
        generateKeyPair(bits, BigInteger.valueOf(3))

    fun encrypt(input: ByteArray, pub: RSAPublicKey, padding: Padding = Padding.PKCS1): ByteArray {
        val cipher = Cipher.getInstance(transformation(padding))
        cipher.init(Cipher.ENCRYPT_MODE, pub)
        return cipher.doFinal(input)
    }

    fun decrypt(input: ByteArray, priv: RSAPrivateKey, padding: Padding = Padding.PKCS1): ByteArray {
        val cipher = Cipher.getInstance(transformation(padding))
        cipher.init(Cipher.DECRYPT_MODE, priv)
        return cipher.doFinal(input)
    }

    fun sign(input: ByteArray, priv: RSAPrivateKey, hash: HashAlg = HashAlg.SHA256): ByteArray {
        val signer = Signature.getInstance(hash.javaSignatureName)
        signer.initSign(priv, secureRandom)
        signer.update(input)
        return signer.sign()
    }

    fun verify(
        input: ByteArray,
        sig: ByteArray,
        pub: RSAPublicKey,
        hash: HashAlg = HashAlg.SHA256,
    ): Boolean {
        val verifier = Signature.getInstance(hash.javaSignatureName)
        verifier.initVerify(pub)
        verifier.update(input)
        return verifier.verify(sig)
    }

    fun publicKeyToCompact(pub: RSAPublicKey): ByteArray =
        encodePair(pub.modulus, pub.publicExponent)

    fun publicKeyFromCompact(bytes: ByteArray): RSAPublicKey {
        val (modulus, exponent) = decodePair(bytes)
        val factory = KeyFactory.getInstance("RSA")
        return factory.generatePublic(RSAPublicKeySpec(modulus, exponent)) as RSAPublicKey
    }

    fun privateKeyToCompact(priv: RSAPrivateKey): ByteArray =
        encodePair(priv.modulus, priv.privateExponent)

    fun privateKeyFromCompact(bytes: ByteArray): RSAPrivateKey {
        val (modulus, privateExponent) = decodePair(bytes)
        val factory = KeyFactory.getInstance("RSA")
        return factory.generatePrivate(RSAPrivateKeySpec(modulus, privateExponent)) as RSAPrivateKey
    }

    private fun transformation(padding: Padding): String = when (padding) {
        Padding.NONE -> "RSA/ECB/NoPadding"
        Padding.PKCS1 -> "RSA/ECB/PKCS1Padding"
        Padding.OAEP -> "RSA/ECB/OAEPWithSHA-1AndMGF1Padding"
    }

    private fun encodePair(a: BigInteger, b: BigInteger): ByteArray {
        val aBytes = a.toByteArray()
        val bBytes = b.toByteArray()
        require(aBytes.size <= 0xFFFF && bBytes.size <= 0xFFFF) {
            "compact RSA key component too large for a 16-bit length prefix"
        }
        val buf = ByteBuffer.allocate(2 + aBytes.size + 2 + bBytes.size).order(ByteOrder.BIG_ENDIAN)
        buf.putShort(aBytes.size.toShort())
        buf.put(aBytes)
        buf.putShort(bBytes.size.toShort())
        buf.put(bBytes)
        return buf.array()
    }

    private fun decodePair(bytes: ByteArray): Pair<BigInteger, BigInteger> {
        require(bytes.size >= 4) { "compact RSA key too short: ${bytes.size} bytes" }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val aLen = buf.short.toInt() and 0xFFFF
        require(aLen in 1..buf.remaining()) {
            "compact RSA key: invalid first component length $aLen"
        }
        val aBytes = ByteArray(aLen).also { buf.get(it) }
        require(buf.remaining() >= 2) { "compact RSA key truncated before second length prefix" }
        val bLen = buf.short.toInt() and 0xFFFF
        require(bLen in 1..buf.remaining()) {
            "compact RSA key: invalid second component length $bLen"
        }
        val bBytes = ByteArray(bLen).also { buf.get(it) }
        require(!buf.hasRemaining()) {
            "compact RSA key has ${buf.remaining()} trailing bytes"
        }
        return BigInteger(aBytes) to BigInteger(bBytes)
    }
}
