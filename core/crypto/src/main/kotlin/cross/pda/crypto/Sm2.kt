package cross.pda.crypto

import org.bouncycastle.asn1.gm.GMNamedCurves
import org.bouncycastle.crypto.CryptoException
import org.bouncycastle.crypto.digests.SM3Digest
import org.bouncycastle.crypto.engines.SM2Engine
import org.bouncycastle.crypto.params.ECDomainParameters
import org.bouncycastle.crypto.params.ECPrivateKeyParameters
import org.bouncycastle.crypto.params.ECPublicKeyParameters
import org.bouncycastle.crypto.params.ParametersWithID
import org.bouncycastle.crypto.params.ParametersWithRandom
import org.bouncycastle.crypto.signers.SM2Signer
import org.bouncycastle.jce.interfaces.ECPrivateKey
import org.bouncycastle.jce.interfaces.ECPublicKey
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.jce.spec.ECParameterSpec
import org.bouncycastle.jce.spec.ECPrivateKeySpec
import org.bouncycastle.jce.spec.ECPublicKeySpec
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom

/**
 * SM2 elliptic curve algorithm (GB/T 32918) on the standard Chinese
 * curve `sm2p256v1` (256-bit prime field defined by GM/T 0003).
 *
 * Wraps BouncyCastle's lightweight `SM2Engine` and `SM2Signer` so callers
 * stay on JCE-compatible key types while we still get the GM-specific
 * algorithms not exposed via JCE provider names. Each call constructs a
 * fresh engine/signer instance, so the API is safe for concurrent callers.
 *
 * Provided primitives:
 * - [generateKeyPair]: 256-bit `sm2p256v1` keys.
 * - [encrypt] / [decrypt]: GB/T 32918.4 hybrid encryption, **C1C3C2** layout
 *   serialised as `0x04 || X || Y || SM3(M||x2||y2) || cipher`.
 * - [sign] / [verify]: GB/T 32918.2 SM2-DSA over SM3, with the user
 *   identifier `ID` (default `"1234567812345678"`) folded into the
 *   per-key digest `ZA = SM3(ENTLA || ID || a || b || gx || gy || px || py)`.
 *   Signatures are returned as the raw `r || s` 64-byte concatenation.
 * - [za]: exposed for callers that want to precompute or interoperate with
 *   external SM2-DSA implementations.
 */
object Sm2 {

    /** SM2 signature length in bytes: r(32) || s(32). */
    private const val SIGNATURE_SIZE: Int = 64

    /** Coordinate length in bytes for the 256-bit `sm2p256v1` curve. */
    private const val COORD_SIZE: Int = 32

    /** Default user identifier `"1234567812345678"` per GB/T 32918.2 §A.1. */
    private val DEFAULT_ID: ByteArray = "1234567812345678".toByteArray(Charsets.UTF_8)

    private val secureRandom = SecureRandom()

    private val provider: BouncyCastleProvider by lazy { BouncyCastleProvider() }

    private val sm2Spec: ECParameterSpec by lazy {
        val x9 = GMNamedCurves.getByName("sm2p256v1")
        ECParameterSpec(x9.curve, x9.g, x9.n, x9.h, x9.seed)
    }

    private val domain: ECDomainParameters by lazy {
        ECDomainParameters(sm2Spec.curve, sm2Spec.g, sm2Spec.n, sm2Spec.h, sm2Spec.seed)
    }

    data class KeyPair(val publicKey: ECPublicKey, val privateKey: ECPrivateKey)

    fun generateKeyPair(): KeyPair {
        val gen = KeyPairGenerator.getInstance("EC", provider)
        gen.initialize(sm2Spec, secureRandom)
        val kp = gen.generateKeyPair()
        return KeyPair(kp.public as ECPublicKey, kp.private as ECPrivateKey)
    }

    /**
     * SM2 ZA digest per GB/T 32918.2 §5.5:
     * `ZA = SM3(ENTLA || ID || a || b || gx || gy || px || py)`.
     * `ENTLA` is the bit length of `ID` encoded as a 16-bit big-endian value.
     */
    fun za(id: ByteArray, pub: ECPublicKey): ByteArray {
        validateId(id)
        val entlaBits = id.size * 8
        val q = pub.q.normalize()
        val px = unsignedCoord(q.affineXCoord.toBigInteger())
        val py = unsignedCoord(q.affineYCoord.toBigInteger())
        val a = unsignedCoord(domain.curve.a.toBigInteger())
        val b = unsignedCoord(domain.curve.b.toBigInteger())
        val g = domain.g.normalize()
        val gx = unsignedCoord(g.affineXCoord.toBigInteger())
        val gy = unsignedCoord(g.affineYCoord.toBigInteger())

        val digest = SM3Digest()
        digest.update((entlaBits ushr 8).toByte())
        digest.update(entlaBits.toByte())
        digest.update(id, 0, id.size)
        digest.update(a, 0, a.size)
        digest.update(b, 0, b.size)
        digest.update(gx, 0, gx.size)
        digest.update(gy, 0, gy.size)
        digest.update(px, 0, px.size)
        digest.update(py, 0, py.size)
        val out = ByteArray(Sm3.DIGEST_SIZE)
        digest.doFinal(out, 0)
        return out
    }

    /**
     * SM2 hybrid encrypt (GB/T 32918.4) in **C1C3C2** order. The output is
     * `0x04 || X(32) || Y(32) || SM3-hash(32) || ciphertext(plaintext.size)`.
     */
    fun encrypt(plaintext: ByteArray, pub: ECPublicKey): ByteArray {
        val engine = SM2Engine(SM2Engine.Mode.C1C3C2)
        val params = ParametersWithRandom(toLightweight(pub), secureRandom)
        engine.init(true, params)
        return engine.processBlock(plaintext, 0, plaintext.size)
    }

    /**
     * SM2 hybrid decrypt (GB/T 32918.4). Expects the C1C3C2 layout produced
     * by [encrypt]. Throws [CryptoException] (wrapped by the BC engine) on
     * MAC failure or malformed input.
     */
    fun decrypt(ciphertext: ByteArray, priv: ECPrivateKey): ByteArray {
        val engine = SM2Engine(SM2Engine.Mode.C1C3C2)
        engine.init(false, toLightweight(priv))
        return engine.processBlock(ciphertext, 0, ciphertext.size)
    }

    /**
     * SM2-DSA sign over SM3 (GB/T 32918.2). Returns the raw `r || s`
     * concatenation (each component zero-padded to 32 bytes), giving a
     * fixed 64-byte signature regardless of leading-zero variation.
     */
    fun sign(message: ByteArray, priv: ECPrivateKey, id: ByteArray = DEFAULT_ID): ByteArray {
        validateId(id)
        val signer = SM2Signer()
        val keyParams = toLightweight(priv)
        signer.init(true, ParametersWithID(ParametersWithRandom(keyParams, secureRandom), id))
        signer.update(message, 0, message.size)
        val der = try {
            signer.generateSignature()
        } catch (e: CryptoException) {
            throw IllegalStateException("SM2 signing failed", e)
        }
        return derToPlain(der)
    }

    /**
     * SM2-DSA verify (GB/T 32918.2). Accepts the 64-byte `r || s` layout
     * produced by [sign]; returns `false` for a tampered signature, message,
     * or mismatched ID rather than throwing.
     */
    fun verify(
        message: ByteArray,
        sig: ByteArray,
        pub: ECPublicKey,
        id: ByteArray = DEFAULT_ID,
    ): Boolean {
        validateId(id)
        if (sig.size != SIGNATURE_SIZE) return false
        val verifier = SM2Signer()
        verifier.init(false, ParametersWithID(toLightweight(pub), id))
        verifier.update(message, 0, message.size)
        val der = plainToDer(sig)
        return verifier.verifySignature(der)
    }

    private fun toLightweight(pub: ECPublicKey): ECPublicKeyParameters =
        ECPublicKeyParameters(pub.q, domain)

    private fun toLightweight(priv: ECPrivateKey): ECPrivateKeyParameters =
        ECPrivateKeyParameters(priv.d, domain)

    private fun validateId(id: ByteArray) {
        require(id.isNotEmpty()) { "SM2 ID must not be empty" }
        require(id.size <= 0x1FFF) { "SM2 ID too long: ${id.size} bytes (max 8191)" }
    }

    /** Left-pad an unsigned big-integer coordinate to 32 bytes for ZA. */
    private fun unsignedCoord(value: BigInteger): ByteArray {
        val raw = value.toByteArray()
        if (raw.size == COORD_SIZE) return raw
        val out = ByteArray(COORD_SIZE)
        if (raw.size > COORD_SIZE) {
            // Strip the leading zero sign byte that BigInteger adds for high-bit values.
            System.arraycopy(raw, raw.size - COORD_SIZE, out, 0, COORD_SIZE)
        } else {
            System.arraycopy(raw, 0, out, COORD_SIZE - raw.size, raw.size)
        }
        return out
    }

    /**
     * Convert BC's ASN.1 DER `SEQUENCE(INTEGER r, INTEGER s)` signature into
     * the 64-byte `r || s` plain form (each component zero-padded to 32 bytes).
     */
    private fun derToPlain(der: ByteArray): ByteArray {
        val seq = org.bouncycastle.asn1.ASN1Sequence.getInstance(der)
        val r = (seq.getObjectAt(0) as org.bouncycastle.asn1.ASN1Integer).value
        val s = (seq.getObjectAt(1) as org.bouncycastle.asn1.ASN1Integer).value
        val out = ByteArray(SIGNATURE_SIZE)
        unsignedCoord(r).copyInto(out, 0)
        unsignedCoord(s).copyInto(out, COORD_SIZE)
        return out
    }

    /**
     * Convert the 64-byte `r || s` plain signature into BC's expected
     * ASN.1 DER `SEQUENCE(INTEGER r, INTEGER s)` form.
     */
    private fun plainToDer(plain: ByteArray): ByteArray {
        val r = BigInteger(1, plain.copyOfRange(0, COORD_SIZE))
        val s = BigInteger(1, plain.copyOfRange(COORD_SIZE, SIGNATURE_SIZE))
        val v = org.bouncycastle.asn1.ASN1EncodableVector()
        v.add(org.bouncycastle.asn1.ASN1Integer(r))
        v.add(org.bouncycastle.asn1.ASN1Integer(s))
        return org.bouncycastle.asn1.DERSequence(v).getEncoded("DER")
    }

    /**
     * Build a [KeyFactory]-friendly public key from a raw `Q` point — kept
     * internal for now; exposed if/when the V11 PEM/wire interop landing
     * needs it.
     */
    @Suppress("unused")
    private fun publicKeyFromPoint(q: org.bouncycastle.math.ec.ECPoint): ECPublicKey {
        val factory = KeyFactory.getInstance("EC", provider)
        return factory.generatePublic(ECPublicKeySpec(q, sm2Spec)) as ECPublicKey
    }

    @Suppress("unused")
    private fun privateKeyFromScalar(d: BigInteger): ECPrivateKey {
        val factory = KeyFactory.getInstance("EC", provider)
        return factory.generatePrivate(ECPrivateKeySpec(d, sm2Spec)) as ECPrivateKey
    }
}
