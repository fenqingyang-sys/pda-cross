package cross.pda.crypto

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import java.math.BigInteger

/**
 * Tests for [Rsa] — full RSA stack (key generation, encrypt/decrypt,
 * sign/verify, compact key serialization).
 *
 * Coverage targets the V11 algorithm parity points called out in
 * `B_algo_diff.md` §2 / §9: 1024/2048/4096 keygen, PKCS1 + OAEP padding,
 * SHA-1/256/384/512 signature hashes, e=3 license-format keys, and the
 * compact (modulus || exponent length-prefixed) serialization that V11
 * uses on the wire.
 */
class RsaTest : StringSpec({

    // Key generation is expensive; reuse one 2048-bit pair across most tests.
    val sharedKp = Rsa.generateKeyPair(bits = 2048)
    val sampleMsg = "pda-cross RSA round-trip".toByteArray(Charsets.UTF_8)

    "generateKeyPair(1024) produces matching modulus" {
        val kp = Rsa.generateKeyPair(bits = 1024)
        kp.publicKey.modulus shouldBe kp.privateKey.modulus
        kp.publicKey.modulus.bitLength() shouldBe 1024
        kp.publicKey.publicExponent shouldBe BigInteger.valueOf(65537)
    }

    "generateKeyPair(2048) defaults to e=65537" {
        sharedKp.publicKey.modulus.bitLength() shouldBe 2048
        sharedKp.publicKey.publicExponent shouldBe BigInteger.valueOf(65537)
    }

    "generateKeyPair(4096) modulus has the requested length" {
        val kp = Rsa.generateKeyPair(bits = 4096)
        kp.publicKey.modulus.bitLength() shouldBe 4096
    }

    "encrypt/decrypt round-trip with PKCS1 padding" {
        val ct = Rsa.encrypt(sampleMsg, sharedKp.publicKey, Rsa.Padding.PKCS1)
        val pt = Rsa.decrypt(ct, sharedKp.privateKey, Rsa.Padding.PKCS1)
        pt shouldBe sampleMsg
    }

    "encrypt/decrypt round-trip with OAEP padding (SHA-1)" {
        val ct = Rsa.encrypt(sampleMsg, sharedKp.publicKey, Rsa.Padding.OAEP)
        val pt = Rsa.decrypt(ct, sharedKp.privateKey, Rsa.Padding.OAEP)
        pt shouldBe sampleMsg
    }

    "encrypt/decrypt round-trip with NONE (raw textbook RSA)" {
        // Raw RSA requires plaintext < modulus length; pad with leading zeros to
        // exactly modulus byte length.
        val modBytes = (sharedKp.publicKey.modulus.bitLength() + 7) / 8
        val padded = ByteArray(modBytes)
        sampleMsg.copyInto(padded, destinationOffset = modBytes - sampleMsg.size)
        val ct = Rsa.encrypt(padded, sharedKp.publicKey, Rsa.Padding.NONE)
        val pt = Rsa.decrypt(ct, sharedKp.privateKey, Rsa.Padding.NONE)
        pt shouldBe padded
    }

    "PKCS1 ciphertext for the same plaintext is non-deterministic" {
        // PKCS1 v1.5 mixes a fresh random pad each call.
        val a = Rsa.encrypt(sampleMsg, sharedKp.publicKey, Rsa.Padding.PKCS1)
        val b = Rsa.encrypt(sampleMsg, sharedKp.publicKey, Rsa.Padding.PKCS1)
        a shouldNotBe b
    }

    "sign/verify round-trip with SHA-1" {
        val sig = Rsa.sign(sampleMsg, sharedKp.privateKey, Rsa.HashAlg.SHA1)
        Rsa.verify(sampleMsg, sig, sharedKp.publicKey, Rsa.HashAlg.SHA1).shouldBeTrue()
    }

    "sign/verify round-trip with SHA-256" {
        val sig = Rsa.sign(sampleMsg, sharedKp.privateKey, Rsa.HashAlg.SHA256)
        Rsa.verify(sampleMsg, sig, sharedKp.publicKey, Rsa.HashAlg.SHA256).shouldBeTrue()
    }

    "sign/verify round-trip with SHA-384" {
        val sig = Rsa.sign(sampleMsg, sharedKp.privateKey, Rsa.HashAlg.SHA384)
        Rsa.verify(sampleMsg, sig, sharedKp.publicKey, Rsa.HashAlg.SHA384).shouldBeTrue()
    }

    "sign/verify round-trip with SHA-512" {
        val sig = Rsa.sign(sampleMsg, sharedKp.privateKey, Rsa.HashAlg.SHA512)
        Rsa.verify(sampleMsg, sig, sharedKp.publicKey, Rsa.HashAlg.SHA512).shouldBeTrue()
    }

    "verify rejects a tampered signature" {
        val sig = Rsa.sign(sampleMsg, sharedKp.privateKey, Rsa.HashAlg.SHA256)
        sig[0] = (sig[0].toInt() xor 0x01).toByte()
        Rsa.verify(sampleMsg, sig, sharedKp.publicKey, Rsa.HashAlg.SHA256).shouldBeFalse()
    }

    "verify rejects a tampered message" {
        val sig = Rsa.sign(sampleMsg, sharedKp.privateKey, Rsa.HashAlg.SHA256)
        val tampered = sampleMsg.copyOf().also { it[0] = (it[0].toInt() xor 0x01).toByte() }
        Rsa.verify(tampered, sig, sharedKp.publicKey, Rsa.HashAlg.SHA256).shouldBeFalse()
    }

    "generateKeyPairLowExp3 yields e=3 keys (V11 license format)" {
        val kp = Rsa.generateKeyPairLowExp3(bits = 2048)
        kp.publicKey.publicExponent shouldBe BigInteger.valueOf(3)
        kp.publicKey.modulus.bitLength() shouldBe 2048
        // Sign/verify must still work with the small exponent.
        val sig = Rsa.sign(sampleMsg, kp.privateKey, Rsa.HashAlg.SHA256)
        Rsa.verify(sampleMsg, sig, kp.publicKey, Rsa.HashAlg.SHA256).shouldBeTrue()
    }

    "compact public key round-trip preserves modulus and exponent" {
        val bytes = Rsa.publicKeyToCompact(sharedKp.publicKey)
        bytes.size shouldNotBe 0
        val recovered = Rsa.publicKeyFromCompact(bytes)
        recovered.modulus shouldBe sharedKp.publicKey.modulus
        recovered.publicExponent shouldBe sharedKp.publicKey.publicExponent
    }

    "compact private key round-trip preserves modulus and private exponent" {
        val bytes = Rsa.privateKeyToCompact(sharedKp.privateKey)
        bytes.size shouldNotBe 0
        val recovered = Rsa.privateKeyFromCompact(bytes)
        recovered.modulus shouldBe sharedKp.privateKey.modulus
        recovered.privateExponent shouldBe sharedKp.privateKey.privateExponent
    }

    "compact key round-trip end-to-end: serialize, restore, then encrypt/decrypt" {
        val pubBytes = Rsa.publicKeyToCompact(sharedKp.publicKey)
        val privBytes = Rsa.privateKeyToCompact(sharedKp.privateKey)
        val pub2 = Rsa.publicKeyFromCompact(pubBytes)
        val priv2 = Rsa.privateKeyFromCompact(privBytes)

        val ct = Rsa.encrypt(sampleMsg, pub2, Rsa.Padding.PKCS1)
        val pt = Rsa.decrypt(ct, priv2, Rsa.Padding.PKCS1)
        pt shouldBe sampleMsg
    }

    "compact public key round-trip works with e=3 license keys" {
        val kp = Rsa.generateKeyPairLowExp3(bits = 2048)
        val recovered = Rsa.publicKeyFromCompact(Rsa.publicKeyToCompact(kp.publicKey))
        recovered.publicExponent shouldBe BigInteger.valueOf(3)
        recovered.modulus shouldBe kp.publicKey.modulus
    }

    "compact public key rejects trailing garbage" {
        val bytes = Rsa.publicKeyToCompact(sharedKp.publicKey) + byteArrayOf(0x00)
        shouldThrow<IllegalArgumentException> {
            Rsa.publicKeyFromCompact(bytes)
        }
    }

    "compact private key rejects trailing garbage" {
        val bytes = Rsa.privateKeyToCompact(sharedKp.privateKey) + byteArrayOf(0x00)
        shouldThrow<IllegalArgumentException> {
            Rsa.privateKeyFromCompact(bytes)
        }
    }

    "generateKeyPair rejects bit lengths below 512" {
        shouldThrow<IllegalArgumentException> { Rsa.generateKeyPair(bits = 256) }
    }

    "generateKeyPair rejects an even public exponent" {
        shouldThrow<IllegalArgumentException> {
            Rsa.generateKeyPair(bits = 2048, e = BigInteger.valueOf(4))
        }
    }
})
