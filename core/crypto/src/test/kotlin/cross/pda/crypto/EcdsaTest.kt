package cross.pda.crypto

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

/**
 * Tests for [Ecdsa] — ECDSA over a configurable suite of NIST/SECG/Brainpool
 * curves with selectable hash algorithms.
 *
 * Coverage:
 * - keypair generation + sign/verify round-trip per supported curve
 *   (sample of every curve in [Ecdsa.Curve]).
 * - default hash (SHA-256) and explicit alternates (SHA-1/384/512/SHA3-256).
 * - tampered signature must fail.
 * - cross-curve verification fails (either returns false or throws).
 */
class EcdsaTest : StringSpec({

    val sampleMsg = "pda-cross ECDSA round-trip".toByteArray(Charsets.UTF_8)

    "listSupportedCurves exposes all 10 mainstream curves" {
        val supported = Ecdsa.listSupportedCurves()
        supported.size shouldBe 10
        supported shouldContainAll Ecdsa.Curve.entries
    }

    Ecdsa.Curve.entries.forEach { curve ->
        "generateKeyPair($curve) + sign/verify round-trip" {
            val kp = Ecdsa.generateKeyPair(curve)
            kp.curve shouldBe curve
            val sig = Ecdsa.sign(sampleMsg, kp.privateKey)
            sig.isNotEmpty().shouldBeTrue()
            Ecdsa.verify(sampleMsg, sig, kp.publicKey).shouldBeTrue()
        }
    }

    "default keypair generator uses SECP256R1" {
        val kp = Ecdsa.generateKeyPair()
        kp.curve shouldBe Ecdsa.Curve.SECP256R1
    }

    "sign/verify round-trip with SHA-1" {
        val kp = Ecdsa.generateKeyPair(Ecdsa.Curve.SECP256R1)
        val sig = Ecdsa.sign(sampleMsg, kp.privateKey, Ecdsa.HashAlg.SHA1)
        Ecdsa.verify(sampleMsg, sig, kp.publicKey, Ecdsa.HashAlg.SHA1).shouldBeTrue()
    }

    "sign/verify round-trip with SHA-384 on secp384r1" {
        val kp = Ecdsa.generateKeyPair(Ecdsa.Curve.SECP384R1)
        val sig = Ecdsa.sign(sampleMsg, kp.privateKey, Ecdsa.HashAlg.SHA384)
        Ecdsa.verify(sampleMsg, sig, kp.publicKey, Ecdsa.HashAlg.SHA384).shouldBeTrue()
    }

    "sign/verify round-trip with SHA-512 on secp521r1" {
        val kp = Ecdsa.generateKeyPair(Ecdsa.Curve.SECP521R1)
        val sig = Ecdsa.sign(sampleMsg, kp.privateKey, Ecdsa.HashAlg.SHA512)
        Ecdsa.verify(sampleMsg, sig, kp.publicKey, Ecdsa.HashAlg.SHA512).shouldBeTrue()
    }

    "sign/verify round-trip with SHA3-256" {
        val kp = Ecdsa.generateKeyPair(Ecdsa.Curve.SECP256R1)
        val sig = Ecdsa.sign(sampleMsg, kp.privateKey, Ecdsa.HashAlg.SHA3_256)
        Ecdsa.verify(sampleMsg, sig, kp.publicKey, Ecdsa.HashAlg.SHA3_256).shouldBeTrue()
    }

    "sign/verify round-trip on secp256k1 (BTC/ETH curve)" {
        val kp = Ecdsa.generateKeyPair(Ecdsa.Curve.SECP256K1)
        val sig = Ecdsa.sign(sampleMsg, kp.privateKey)
        Ecdsa.verify(sampleMsg, sig, kp.publicKey).shouldBeTrue()
    }

    "sign/verify round-trip on brainpoolP256r1" {
        val kp = Ecdsa.generateKeyPair(Ecdsa.Curve.BRAINPOOLP256R1)
        val sig = Ecdsa.sign(sampleMsg, kp.privateKey)
        Ecdsa.verify(sampleMsg, sig, kp.publicKey).shouldBeTrue()
    }

    "sign/verify round-trip on brainpoolP512r1" {
        val kp = Ecdsa.generateKeyPair(Ecdsa.Curve.BRAINPOOLP512R1)
        val sig = Ecdsa.sign(sampleMsg, kp.privateKey)
        Ecdsa.verify(sampleMsg, sig, kp.publicKey).shouldBeTrue()
    }

    "verify rejects a tampered signature" {
        val kp = Ecdsa.generateKeyPair()
        val sig = Ecdsa.sign(sampleMsg, kp.privateKey)
        sig[sig.size / 2] = (sig[sig.size / 2].toInt() xor 0x01).toByte()
        // ECDSA verify may either return false or throw on a malformed DER —
        // both are acceptable rejections.
        runCatching { Ecdsa.verify(sampleMsg, sig, kp.publicKey) }
            .getOrDefault(false)
            .shouldBeFalse()
    }

    "verify rejects a tampered message" {
        val kp = Ecdsa.generateKeyPair()
        val sig = Ecdsa.sign(sampleMsg, kp.privateKey)
        val tampered = sampleMsg.copyOf().also { it[0] = (it[0].toInt() xor 0x01).toByte() }
        Ecdsa.verify(tampered, sig, kp.publicKey).shouldBeFalse()
    }

    "two keypairs on the same curve produce distinct private scalars" {
        val a = Ecdsa.generateKeyPair(Ecdsa.Curve.SECP256R1)
        val b = Ecdsa.generateKeyPair(Ecdsa.Curve.SECP256R1)
        a.privateKey.s shouldNotBe b.privateKey.s
    }

    "verify with mismatched curve key fails or throws" {
        val signKp = Ecdsa.generateKeyPair(Ecdsa.Curve.SECP256R1)
        val otherKp = Ecdsa.generateKeyPair(Ecdsa.Curve.SECP384R1)
        val sig = Ecdsa.sign(sampleMsg, signKp.privateKey)
        runCatching { Ecdsa.verify(sampleMsg, sig, otherKp.publicKey) }
            .getOrDefault(false)
            .shouldBeFalse()
    }
})
