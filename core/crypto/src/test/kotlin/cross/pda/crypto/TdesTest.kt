package cross.pda.crypto

import cross.pda.codec.Hex
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Known-answer tests for Triple DES (DESede / TDEA) in ECB and CBC modes.
 *
 * The ECB single-block KAT is taken from NIST SP 800-67 Rev 2, Appendix B.
 * For CBC we pair a roundtrip over a three-block message with the
 * "first-block = ECB(P1) when IV is zero" identity, since P1 XOR 0 = P1
 * forces the first CBC block to match the ECB vector. A dedicated 2-key
 * case validates that the 16-byte form is transparently expanded to
 * K1||K2||K1 before the JCA call.
 */
class TdesTest : StringSpec({

    // NIST SP 800-67 Rev 2, Appendix B — shared inputs.
    val key3 = Hex.decode(
        "0123456789ABCDEF" +
            "23456789ABCDEF01" +
            "456789ABCDEF0123",
    )
    val ecbPlaintext = Hex.decode("5468652071756663") // "The quic"
    val ecbCiphertext = Hex.decode("A826FD8CE53B855F")

    val cbcIv = Hex.decode("0000000000000000")
    val cbcPlaintext = Hex.decode(
        "5468652071756663" +
            "6B2062726F776E20" +
            "666F78206A756D70",
    ) // "The quick brown fox jump"

    // ---- ECB known-answer tests ---------------------------------------------

    "3-key TDES ECB encrypt matches NIST SP 800-67 single-block vector" {
        Tdes.encrypt(key3, ecbPlaintext, CipherMode.ECB, Padding.NO_PADDING) shouldBe ecbCiphertext
    }

    "3-key TDES ECB decrypt matches NIST SP 800-67 single-block vector" {
        Tdes.decrypt(key3, ecbCiphertext, CipherMode.ECB, Padding.NO_PADDING) shouldBe ecbPlaintext
    }

    // ---- CBC: roundtrip + first-block equivalence when IV = 0 --------------

    "3-key TDES CBC with zero IV reduces first block to ECB of first plaintext block" {
        val ct = Tdes.encrypt(key3, cbcPlaintext, CipherMode.CBC, Padding.NO_PADDING, cbcIv)
        // With IV = 0 and NoPadding, P1 XOR 0 = P1, so the first ciphertext
        // block must equal ECB(P1) — the NIST single-block vector above.
        ct.copyOfRange(0, Tdes.BLOCK_SIZE) shouldBe ecbCiphertext
    }

    "3-key TDES CBC roundtrips a three-block plaintext" {
        val ct = Tdes.encrypt(key3, cbcPlaintext, CipherMode.CBC, Padding.NO_PADDING, cbcIv)
        Tdes.decrypt(key3, ct, CipherMode.CBC, Padding.NO_PADDING, cbcIv) shouldBe cbcPlaintext
    }

    // ---- 2-key expansion parity ---------------------------------------------

    "2-key and 3-key-expanded forms produce identical output on the same plaintext" {
        // 2-key form: K1||K2. Must expand to K1||K2||K1 internally.
        val key2 = Hex.decode("0123456789ABCDEFFEDCBA9876543210")
        val expanded = Hex.decode(
            "0123456789ABCDEF" +
                "FEDCBA9876543210" +
                "0123456789ABCDEF",
        )
        val msg = ByteArray(Tdes.BLOCK_SIZE) // all-zero single block
        val fromShort = Tdes.encrypt(key2, msg, CipherMode.ECB, Padding.NO_PADDING)
        val fromLong = Tdes.encrypt(expanded, msg, CipherMode.ECB, Padding.NO_PADDING)
        fromShort shouldBe fromLong
        // And the roundtrip through the 16-byte form must be an identity.
        Tdes.decrypt(key2, fromShort, CipherMode.ECB, Padding.NO_PADDING) shouldBe msg
    }

    // ---- PKCS7 roundtrip (non-aligned input) --------------------------------

    "PKCS7 ECB encrypts a non-aligned input and decrypts back to it" {
        val msg = "pda-cross!".toByteArray() // 10 bytes — crosses an 8-byte boundary
        val ct = Tdes.encrypt(key3, msg, CipherMode.ECB, Padding.PKCS7)
        ct.size shouldBe 16 // 10 bytes pads to 16 under PKCS7
        Tdes.decrypt(key3, ct, CipherMode.ECB, Padding.PKCS7) shouldBe msg
    }

    "PKCS7 CBC encrypts a non-aligned input and decrypts back to it" {
        val msg = "pda-cross crypto cbc".toByteArray() // 20 bytes
        val ct = Tdes.encrypt(key3, msg, CipherMode.CBC, Padding.PKCS7, cbcIv)
        ct.size shouldBe 24
        Tdes.decrypt(key3, ct, CipherMode.CBC, Padding.PKCS7, cbcIv) shouldBe msg
    }

    "PKCS7 always pads — a block-aligned input grows by one whole block" {
        val aligned = ByteArray(Tdes.BLOCK_SIZE) // 8 bytes
        val ct = Tdes.encrypt(key3, aligned, CipherMode.ECB, Padding.PKCS7)
        ct.size shouldBe 16
        Tdes.decrypt(key3, ct, CipherMode.ECB, Padding.PKCS7) shouldBe aligned
    }

    // ---- Validation ----------------------------------------------------------

    "rejects 3DES key whose length is not 16 or 24 bytes" {
        shouldThrow<IllegalArgumentException> {
            Tdes.encrypt(ByteArray(8), ecbPlaintext, CipherMode.ECB, Padding.NO_PADDING)
        }
        shouldThrow<IllegalArgumentException> {
            Tdes.encrypt(ByteArray(15), ecbPlaintext, CipherMode.ECB, Padding.NO_PADDING)
        }
        shouldThrow<IllegalArgumentException> {
            Tdes.encrypt(ByteArray(17), ecbPlaintext, CipherMode.ECB, Padding.NO_PADDING)
        }
        shouldThrow<IllegalArgumentException> {
            Tdes.encrypt(ByteArray(23), ecbPlaintext, CipherMode.ECB, Padding.NO_PADDING)
        }
        shouldThrow<IllegalArgumentException> {
            Tdes.encrypt(ByteArray(25), ecbPlaintext, CipherMode.ECB, Padding.NO_PADDING)
        }
    }

    "rejects an IV passed in ECB mode" {
        shouldThrow<IllegalArgumentException> {
            Tdes.encrypt(key3, ecbPlaintext, CipherMode.ECB, Padding.NO_PADDING, cbcIv)
        }
    }

    "rejects CBC mode without an IV" {
        shouldThrow<IllegalArgumentException> {
            Tdes.encrypt(key3, cbcPlaintext, CipherMode.CBC, Padding.NO_PADDING)
        }
    }

    "rejects a CBC IV whose size is not the block size" {
        shouldThrow<IllegalArgumentException> {
            Tdes.encrypt(key3, cbcPlaintext, CipherMode.CBC, Padding.NO_PADDING, ByteArray(16))
        }
    }

    "rejects NoPadding plaintext that is not a multiple of 8 bytes" {
        shouldThrow<IllegalArgumentException> {
            Tdes.encrypt(key3, ByteArray(7), CipherMode.ECB, Padding.NO_PADDING)
        }
    }

    "decrypt with the wrong 3DES key surfaces as IllegalArgumentException" {
        val ct = Tdes.encrypt(key3, "secret!".toByteArray(), CipherMode.ECB, Padding.PKCS7)
        val wrongKey = Hex.decode(
            "FEDCBA9876543210" +
                "FEDCBA9876543210" +
                "FEDCBA9876543210",
        )
        shouldThrow<IllegalArgumentException> {
            Tdes.decrypt(wrongKey, ct, CipherMode.ECB, Padding.PKCS7)
        }
    }

    "exposes 3DES block size as 8 bytes" {
        Tdes.BLOCK_SIZE shouldBe 8
    }
})
