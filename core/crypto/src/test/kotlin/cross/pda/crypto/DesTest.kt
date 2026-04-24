package cross.pda.crypto

import cross.pda.codec.Hex
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Known-answer tests for single-key DES in ECB and CBC modes.
 *
 * Test vectors are the canonical ones from NIST FIPS PUB 81 (Dec 1980,
 * "DES Modes of Operation"). The 24-byte plaintext "Now is the time for
 * all " and the key `0123456789abcdef` are shared across both modes.
 */
@Suppress("DEPRECATION")
class DesTest : StringSpec({

    // FIPS 81 shared inputs.
    val key = Hex.decode("0123456789abcdef")
    val plaintext = Hex.decode("4e6f77206973207468652074696d6520666f7220616c6c20")

    val ecbCt = Hex.decode("3fa40e8a984d48156a271787ab8883f9893d51ec4b563b53")

    val cbcIv = Hex.decode("1234567890abcdef")
    val cbcCt = Hex.decode("e5c7cdde872bf27c43e934008c389c0f683788499a7c05f6")

    // ---- ECB known-answer tests ---------------------------------------------

    "DES ECB encrypt matches FIPS 81 Appendix A" {
        Des.encrypt(key, plaintext, CipherMode.ECB, Padding.NO_PADDING) shouldBe ecbCt
    }

    "DES ECB decrypt matches FIPS 81 Appendix A" {
        Des.decrypt(key, ecbCt, CipherMode.ECB, Padding.NO_PADDING) shouldBe plaintext
    }

    // ---- CBC known-answer tests ---------------------------------------------

    "DES CBC encrypt matches FIPS 81 section 5.2" {
        Des.encrypt(key, plaintext, CipherMode.CBC, Padding.NO_PADDING, cbcIv) shouldBe cbcCt
    }

    "DES CBC decrypt matches FIPS 81 section 5.2" {
        Des.decrypt(key, cbcCt, CipherMode.CBC, Padding.NO_PADDING, cbcIv) shouldBe plaintext
    }

    // ---- PKCS7 roundtrip (non-aligned input) --------------------------------

    "PKCS7 ECB encrypts a non-aligned input and decrypts back to it" {
        val msg = "pda-cross!".toByteArray() // 10 bytes — crosses a block boundary
        val ct = Des.encrypt(key, msg, CipherMode.ECB, Padding.PKCS7)
        ct.size shouldBe 16 // 10 bytes pads to 16 under PKCS7
        Des.decrypt(key, ct, CipherMode.ECB, Padding.PKCS7) shouldBe msg
    }

    "PKCS7 CBC encrypts a non-aligned input and decrypts back to it" {
        val msg = "pda-cross!".toByteArray() // 10 bytes
        val ct = Des.encrypt(key, msg, CipherMode.CBC, Padding.PKCS7, cbcIv)
        ct.size shouldBe 16
        Des.decrypt(key, ct, CipherMode.CBC, Padding.PKCS7, cbcIv) shouldBe msg
    }

    "PKCS7 always pads — a block-aligned input grows by one whole block" {
        val aligned = ByteArray(Des.BLOCK_SIZE) // 8 bytes
        val ct = Des.encrypt(key, aligned, CipherMode.ECB, Padding.PKCS7)
        ct.size shouldBe 16
        Des.decrypt(key, ct, CipherMode.ECB, Padding.PKCS7) shouldBe aligned
    }

    // ---- Validation -----------------------------------------------------------

    "rejects a DES key whose length is not 8 bytes" {
        shouldThrow<IllegalArgumentException> {
            Des.encrypt(ByteArray(7), plaintext, CipherMode.ECB, Padding.NO_PADDING)
        }
        shouldThrow<IllegalArgumentException> {
            Des.encrypt(ByteArray(16), plaintext, CipherMode.ECB, Padding.NO_PADDING)
        }
    }

    "rejects an IV passed in ECB mode" {
        shouldThrow<IllegalArgumentException> {
            Des.encrypt(key, plaintext, CipherMode.ECB, Padding.NO_PADDING, cbcIv)
        }
    }

    "rejects CBC mode without an IV" {
        shouldThrow<IllegalArgumentException> {
            Des.encrypt(key, plaintext, CipherMode.CBC, Padding.NO_PADDING)
        }
    }

    "rejects a CBC IV whose size is not the block size" {
        shouldThrow<IllegalArgumentException> {
            Des.encrypt(key, plaintext, CipherMode.CBC, Padding.NO_PADDING, ByteArray(16))
        }
    }

    "rejects NoPadding plaintext that is not a multiple of the block size" {
        shouldThrow<IllegalArgumentException> {
            Des.encrypt(key, ByteArray(7), CipherMode.ECB, Padding.NO_PADDING)
        }
    }

    "decrypt with the wrong DES key surfaces as IllegalArgumentException" {
        val ct = Des.encrypt(key, "secret!".toByteArray(), CipherMode.ECB, Padding.PKCS7)
        val wrongKey = Hex.decode("fedcba9876543210")
        shouldThrow<IllegalArgumentException> {
            Des.decrypt(wrongKey, ct, CipherMode.ECB, Padding.PKCS7)
        }
    }

    "exposes DES block size as 8 bytes" {
        Des.BLOCK_SIZE shouldBe 8
    }
})
