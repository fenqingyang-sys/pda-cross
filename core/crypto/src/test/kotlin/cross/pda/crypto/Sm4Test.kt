package cross.pda.crypto

import cross.pda.codec.Hex
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Known-answer and validation tests for SM4 in ECB and CBC modes.
 *
 * The single-block KAT is taken from GB/T 32907-2016 Appendix A.1, which
 * uses identical bytes for both key and plaintext and produces a widely
 * replicated ciphertext. The CBC and PKCS7 tests are roundtrip-only since
 * the standard does not publish an SM4-CBC vector.
 */
class Sm4Test : StringSpec({

    // GB/T 32907-2016 Appendix A.1 — key equals plaintext.
    val key = Hex.decode("0123456789abcdeffedcba9876543210")
    val plaintext = Hex.decode("0123456789abcdeffedcba9876543210")
    val ecbCt = Hex.decode("681edf34d206965e86b3e94f536e4246")

    val cbcIv = Hex.decode("00112233445566778899aabbccddeeff")

    // ---- Single-block known-answer tests ------------------------------------

    "SM4 ECB encrypt matches GB/T 32907-2016 Appendix A single-block vector" {
        Sm4.encrypt(key, plaintext, CipherMode.ECB, Padding.NO_PADDING) shouldBe ecbCt
    }

    "SM4 ECB decrypt matches GB/T 32907-2016 Appendix A single-block vector" {
        Sm4.decrypt(key, ecbCt, CipherMode.ECB, Padding.NO_PADDING) shouldBe plaintext
    }

    // ---- CBC roundtrip ------------------------------------------------------

    "SM4 CBC roundtrips a two-block deterministic plaintext" {
        val msg = "pda-cross SM4 CBC test message!!".toByteArray() // 32 bytes = 2 blocks
        msg.size shouldBe 32
        val ct = Sm4.encrypt(key, msg, CipherMode.CBC, Padding.NO_PADDING, cbcIv)
        ct.size shouldBe 32
        Sm4.decrypt(key, ct, CipherMode.CBC, Padding.NO_PADDING, cbcIv) shouldBe msg
    }

    // ---- PKCS7 roundtrip (non-aligned input) --------------------------------

    "PKCS7 ECB encrypts a non-aligned input and decrypts back to it" {
        val msg = "pda-cross SM4!!!!".toByteArray() // 17 bytes — crosses a block boundary
        msg.size shouldBe 17
        val ct = Sm4.encrypt(key, msg, CipherMode.ECB, Padding.PKCS7)
        ct.size shouldBe 32
        Sm4.decrypt(key, ct, CipherMode.ECB, Padding.PKCS7) shouldBe msg
    }

    "PKCS7 CBC encrypts a non-aligned input and decrypts back to it" {
        val msg = "pda-cross SM4 cbc pkcs7 msg!!".toByteArray() // 29 bytes
        val ct = Sm4.encrypt(key, msg, CipherMode.CBC, Padding.PKCS7, cbcIv)
        ct.size shouldBe 32
        Sm4.decrypt(key, ct, CipherMode.CBC, Padding.PKCS7, cbcIv) shouldBe msg
    }

    "PKCS7 always pads — a block-aligned input grows by one whole block" {
        val aligned = ByteArray(Sm4.BLOCK_SIZE) // 16 bytes
        val ct = Sm4.encrypt(key, aligned, CipherMode.ECB, Padding.PKCS7)
        ct.size shouldBe 32
        Sm4.decrypt(key, ct, CipherMode.ECB, Padding.PKCS7) shouldBe aligned
    }

    // ---- Validation ---------------------------------------------------------

    "rejects SM4 key whose length is not 16 bytes" {
        shouldThrow<IllegalArgumentException> {
            Sm4.encrypt(ByteArray(15), plaintext, CipherMode.ECB, Padding.NO_PADDING)
        }
        shouldThrow<IllegalArgumentException> {
            Sm4.encrypt(ByteArray(17), plaintext, CipherMode.ECB, Padding.NO_PADDING)
        }
        shouldThrow<IllegalArgumentException> {
            Sm4.encrypt(ByteArray(24), plaintext, CipherMode.ECB, Padding.NO_PADDING)
        }
        shouldThrow<IllegalArgumentException> {
            Sm4.decrypt(ByteArray(32), plaintext, CipherMode.ECB, Padding.NO_PADDING)
        }
    }

    "rejects an IV passed in ECB mode" {
        shouldThrow<IllegalArgumentException> {
            Sm4.encrypt(key, plaintext, CipherMode.ECB, Padding.NO_PADDING, cbcIv)
        }
    }

    "rejects CBC mode without an IV" {
        shouldThrow<IllegalArgumentException> {
            Sm4.encrypt(key, plaintext, CipherMode.CBC, Padding.NO_PADDING)
        }
    }

    "rejects a CBC IV whose size is not the block size" {
        shouldThrow<IllegalArgumentException> {
            Sm4.encrypt(key, plaintext, CipherMode.CBC, Padding.NO_PADDING, ByteArray(8))
        }
    }

    "rejects NoPadding plaintext that is not a multiple of the block size" {
        shouldThrow<IllegalArgumentException> {
            Sm4.encrypt(key, ByteArray(15), CipherMode.ECB, Padding.NO_PADDING)
        }
    }

    "decrypt with the wrong SM4 key surfaces as IllegalArgumentException" {
        val ct = Sm4.encrypt(key, "secret payload".toByteArray(), CipherMode.ECB, Padding.PKCS7)
        val wrongKey = Hex.decode("00112233445566778899aabbccddeeff")
        shouldThrow<IllegalArgumentException> {
            Sm4.decrypt(wrongKey, ct, CipherMode.ECB, Padding.PKCS7)
        }
    }

    "exposes SM4 block size as 16 bytes" {
        Sm4.BLOCK_SIZE shouldBe 16
    }
})
