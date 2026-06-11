package cross.pda.crypto

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

/**
 * Tests for [Sm2] — Chinese national SM2 elliptic curve algorithm
 * (GB/T 32918, curve `sm2p256v1`).
 *
 * Coverage:
 * - Key generation (sm2p256v1 = 256-bit prime field).
 * - C1C3C2 encrypt/decrypt round-trip (GB/T 32918.4).
 * - SM2-DSA + SM3 sign/verify with default ID and a custom ID
 *   (GB/T 32918.2 §6, ZA = SM3(ENTLA || ID || a || b || gx || gy || px || py)).
 * - ZA digest is deterministic and 32 bytes.
 * - Tampered signature must fail verification.
 */
class Sm2Test : StringSpec({

    val sharedKp = Sm2.generateKeyPair()
    val sampleMsg = "pda-cross SM2 round-trip".toByteArray(Charsets.UTF_8)

    "generateKeyPair returns 256-bit sm2p256v1 keys" {
        sharedKp.publicKey.parameters.curve.fieldSize shouldBe 256
        sharedKp.privateKey.parameters.curve.fieldSize shouldBe 256
        // Public Q = d*G — the W point must lie on the curve and not be infinity.
        sharedKp.publicKey.q.isInfinity.shouldBeFalse()
    }

    "generateKeyPair produces distinct pairs across calls" {
        val a = Sm2.generateKeyPair()
        val b = Sm2.generateKeyPair()
        a.privateKey.d shouldNotBe b.privateKey.d
    }

    "encrypt/decrypt round-trip (C1C3C2)" {
        val ct = Sm2.encrypt(sampleMsg, sharedKp.publicKey)
        val pt = Sm2.decrypt(ct, sharedKp.privateKey)
        pt shouldBe sampleMsg
    }

    "encrypt output starts with uncompressed point marker 0x04" {
        val ct = Sm2.encrypt(sampleMsg, sharedKp.publicKey)
        ct[0] shouldBe 0x04.toByte()
        // 04 || X(32) || Y(32) || hash(32) || cipher(len)
        ct.size shouldBe (1 + 64 + 32 + sampleMsg.size)
    }

    "encrypt is non-deterministic (fresh ephemeral k per call)" {
        val a = Sm2.encrypt(sampleMsg, sharedKp.publicKey)
        val b = Sm2.encrypt(sampleMsg, sharedKp.publicKey)
        a shouldNotBe b
    }

    "sign/verify round-trip with default ID" {
        val sig = Sm2.sign(sampleMsg, sharedKp.privateKey)
        sig shouldHaveSize 64
        Sm2.verify(sampleMsg, sig, sharedKp.publicKey).shouldBeTrue()
    }

    "sign/verify round-trip with custom ID" {
        val customId = "alice@example.com".toByteArray(Charsets.UTF_8)
        val sig = Sm2.sign(sampleMsg, sharedKp.privateKey, customId)
        Sm2.verify(sampleMsg, sig, sharedKp.publicKey, customId).shouldBeTrue()
    }

    "verify fails when ID differs from signing ID" {
        val signId = "alice@example.com".toByteArray(Charsets.UTF_8)
        val verifyId = "bob@example.com".toByteArray(Charsets.UTF_8)
        val sig = Sm2.sign(sampleMsg, sharedKp.privateKey, signId)
        Sm2.verify(sampleMsg, sig, sharedKp.publicKey, verifyId).shouldBeFalse()
    }

    "sign rejects empty and overlong IDs consistently with ZA" {
        shouldThrow<IllegalArgumentException> {
            Sm2.sign(sampleMsg, sharedKp.privateKey, ByteArray(0))
        }
        shouldThrow<IllegalArgumentException> {
            Sm2.sign(sampleMsg, sharedKp.privateKey, ByteArray(8192))
        }
    }

    "verify rejects empty and overlong IDs consistently with ZA" {
        val sig = Sm2.sign(sampleMsg, sharedKp.privateKey)
        shouldThrow<IllegalArgumentException> {
            Sm2.verify(sampleMsg, sig, sharedKp.publicKey, ByteArray(0))
        }
        shouldThrow<IllegalArgumentException> {
            Sm2.verify(sampleMsg, sig, sharedKp.publicKey, ByteArray(8192))
        }
    }

    "verify rejects a tampered signature" {
        val sig = Sm2.sign(sampleMsg, sharedKp.privateKey)
        sig[0] = (sig[0].toInt() xor 0x01).toByte()
        Sm2.verify(sampleMsg, sig, sharedKp.publicKey).shouldBeFalse()
    }

    "verify rejects a tampered message" {
        val sig = Sm2.sign(sampleMsg, sharedKp.privateKey)
        val tampered = sampleMsg.copyOf().also { it[0] = (it[0].toInt() xor 0x01).toByte() }
        Sm2.verify(tampered, sig, sharedKp.publicKey).shouldBeFalse()
    }

    "ZA is 32 bytes (SM3 digest length) and deterministic" {
        val id = "1234567812345678".toByteArray(Charsets.UTF_8)
        val z1 = Sm2.za(id, sharedKp.publicKey)
        val z2 = Sm2.za(id, sharedKp.publicKey)
        z1 shouldHaveSize 32
        z1 shouldBe z2
    }

    "ZA differs when ID changes" {
        val z1 = Sm2.za("1234567812345678".toByteArray(Charsets.UTF_8), sharedKp.publicKey)
        val z2 = Sm2.za("ABCDEFGHABCDEFGH".toByteArray(Charsets.UTF_8), sharedKp.publicKey)
        z1 shouldNotBe z2
    }

    "ZA differs when public key changes" {
        val id = "1234567812345678".toByteArray(Charsets.UTF_8)
        val other = Sm2.generateKeyPair()
        Sm2.za(id, sharedKp.publicKey) shouldNotBe Sm2.za(id, other.publicKey)
    }

    "decrypt rejects ciphertext encrypted under a different key" {
        val other = Sm2.generateKeyPair()
        val ct = Sm2.encrypt(sampleMsg, other.publicKey)
        runCatching { Sm2.decrypt(ct, sharedKp.privateKey) }.isFailure.shouldBeTrue()
    }
})
