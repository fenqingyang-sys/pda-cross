package cross.pda.crypto

import cross.pda.codec.Hex
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Known-answer tests for AES-128/192/256 in ECB and CBC modes.
 *
 * Test vectors are the canonical ones published in NIST SP 800-38A,
 * Appendix F ("ECB Example Vectors" and "CBC Example Vectors"). The
 * four-block plaintext and IV are shared across all three key sizes.
 */
class AesTest : StringSpec({

    // NIST SP 800-38A Appendix F shared inputs.
    val plaintext = Hex.decode(
        "6bc1bee22e409f96e93d7e117393172a" +
            "ae2d8a571e03ac9c9eb76fac45af8e51" +
            "30c81c46a35ce411e5fbc1191a0a52ef" +
            "f69f2445df4f9b17ad2b417be66c3710",
    )
    val cbcIv = Hex.decode("000102030405060708090a0b0c0d0e0f")

    val key128 = Hex.decode("2b7e151628aed2a6abf7158809cf4f3c")
    val key192 = Hex.decode("8e73b0f7da0e6452c810f32b809079e562f8ead2522c6b7b")
    val key256 = Hex.decode(
        "603deb1015ca71be2b73aef0857d77811f352c073b6108d72d9810a30914dff4",
    )

    val ecbCt128 = Hex.decode(
        "3ad77bb40d7a3660a89ecaf32466ef97" +
            "f5d3d58503b9699de785895a96fdbaaf" +
            "43b1cd7f598ece23881b00e3ed030688" +
            "7b0c785e27e8ad3f8223207104725dd4",
    )
    val ecbCt192 = Hex.decode(
        "bd334f1d6e45f25ff712a214571fa5cc" +
            "974104846d0ad3ad7734ecb3ecee4eef" +
            "ef7afd2270e2e60adce0ba2face6444e" +
            "9a4b41ba738d6c72fb16691603c18e0e",
    )
    val ecbCt256 = Hex.decode(
        "f3eed1bdb5d2a03c064b5a7e3db181f8" +
            "591ccb10d410ed26dc5ba74a31362870" +
            "b6ed21b99ca6f4f9f153e7b1beafed1d" +
            "23304b7a39f9f3ff067d8d8f9e24ecc7",
    )
    val cbcCt128 = Hex.decode(
        "7649abac8119b246cee98e9b12e9197d" +
            "5086cb9b507219ee95db113a917678b2" +
            "73bed6b8e3c1743b7116e69e22229516" +
            "3ff1caa1681fac09120eca307586e1a7",
    )
    val cbcCt192 = Hex.decode(
        "4f021db243bc633d7178183a9fa071e8" +
            "b4d9ada9ad7dedf4e5e738763f69145a" +
            "571b242012fb7ae07fa9baac3df102e0" +
            "08b0e27988598881d920a9e64f5615cd",
    )
    val cbcCt256 = Hex.decode(
        "f58c4c04d6e5f1ba779eabfb5f7bfbd6" +
            "9cfc4e967edb808d679f777bc6702c7d" +
            "39f23369a9d9bacfa530e26304231461" +
            "b2eb05e2c39be9fcda6c19078c6a9d1b",
    )

    // ---- ECB known-answer tests ---------------------------------------------

    "AES-128 ECB encrypt matches NIST SP 800-38A F.1.1" {
        Aes.encrypt(key128, plaintext, CipherMode.ECB, Padding.NO_PADDING) shouldBe ecbCt128
    }

    "AES-128 ECB decrypt matches NIST SP 800-38A F.1.2" {
        Aes.decrypt(key128, ecbCt128, CipherMode.ECB, Padding.NO_PADDING) shouldBe plaintext
    }

    "AES-192 ECB encrypt matches NIST SP 800-38A F.1.3" {
        Aes.encrypt(key192, plaintext, CipherMode.ECB, Padding.NO_PADDING) shouldBe ecbCt192
    }

    "AES-192 ECB decrypt matches NIST SP 800-38A F.1.4" {
        Aes.decrypt(key192, ecbCt192, CipherMode.ECB, Padding.NO_PADDING) shouldBe plaintext
    }

    "AES-256 ECB encrypt matches NIST SP 800-38A F.1.5" {
        Aes.encrypt(key256, plaintext, CipherMode.ECB, Padding.NO_PADDING) shouldBe ecbCt256
    }

    "AES-256 ECB decrypt matches NIST SP 800-38A F.1.6" {
        Aes.decrypt(key256, ecbCt256, CipherMode.ECB, Padding.NO_PADDING) shouldBe plaintext
    }

    // ---- CBC known-answer tests ---------------------------------------------

    "AES-128 CBC encrypt matches NIST SP 800-38A F.2.1" {
        Aes.encrypt(key128, plaintext, CipherMode.CBC, Padding.NO_PADDING, cbcIv) shouldBe cbcCt128
    }

    "AES-128 CBC decrypt matches NIST SP 800-38A F.2.2" {
        Aes.decrypt(key128, cbcCt128, CipherMode.CBC, Padding.NO_PADDING, cbcIv) shouldBe plaintext
    }

    "AES-192 CBC encrypt matches NIST SP 800-38A F.2.3" {
        Aes.encrypt(key192, plaintext, CipherMode.CBC, Padding.NO_PADDING, cbcIv) shouldBe cbcCt192
    }

    "AES-192 CBC decrypt matches NIST SP 800-38A F.2.4" {
        Aes.decrypt(key192, cbcCt192, CipherMode.CBC, Padding.NO_PADDING, cbcIv) shouldBe plaintext
    }

    "AES-256 CBC encrypt matches NIST SP 800-38A F.2.5" {
        Aes.encrypt(key256, plaintext, CipherMode.CBC, Padding.NO_PADDING, cbcIv) shouldBe cbcCt256
    }

    "AES-256 CBC decrypt matches NIST SP 800-38A F.2.6" {
        Aes.decrypt(key256, cbcCt256, CipherMode.CBC, Padding.NO_PADDING, cbcIv) shouldBe plaintext
    }

    // ---- PKCS7 roundtrip (non-aligned input) --------------------------------

    "PKCS7 ECB encrypts a non-aligned input and decrypts back to it" {
        val msg = "pda-cross crypto!".toByteArray() // 17 bytes — crosses a block boundary
        val ct = Aes.encrypt(key128, msg, CipherMode.ECB, Padding.PKCS7)
        ct.size shouldBe 32 // 17 bytes pads to 32 under PKCS7
        Aes.decrypt(key128, ct, CipherMode.ECB, Padding.PKCS7) shouldBe msg
    }

    "PKCS7 CBC encrypts a non-aligned input and decrypts back to it" {
        val msg = "pda-cross crypto cbc message!".toByteArray() // 29 bytes
        val ct = Aes.encrypt(key128, msg, CipherMode.CBC, Padding.PKCS7, cbcIv)
        ct.size shouldBe 32
        Aes.decrypt(key128, ct, CipherMode.CBC, Padding.PKCS7, cbcIv) shouldBe msg
    }

    "PKCS7 always pads — a block-aligned input grows by one whole block" {
        val aligned = ByteArray(Aes.BLOCK_SIZE) // 16 bytes
        val ct = Aes.encrypt(key128, aligned, CipherMode.ECB, Padding.PKCS7)
        ct.size shouldBe 32
        Aes.decrypt(key128, ct, CipherMode.ECB, Padding.PKCS7) shouldBe aligned
    }

    // ---- Validation -----------------------------------------------------------

    "rejects AES key whose length is not 16, 24 or 32 bytes" {
        shouldThrow<IllegalArgumentException> {
            Aes.encrypt(ByteArray(15), plaintext, CipherMode.ECB, Padding.NO_PADDING)
        }
        shouldThrow<IllegalArgumentException> {
            Aes.decrypt(ByteArray(33), plaintext, CipherMode.ECB, Padding.NO_PADDING)
        }
    }

    "rejects an IV passed in ECB mode" {
        shouldThrow<IllegalArgumentException> {
            Aes.encrypt(key128, plaintext, CipherMode.ECB, Padding.NO_PADDING, cbcIv)
        }
    }

    "rejects CBC mode without an IV" {
        shouldThrow<IllegalArgumentException> {
            Aes.encrypt(key128, plaintext, CipherMode.CBC, Padding.NO_PADDING)
        }
    }

    "rejects a CBC IV whose size is not the block size" {
        shouldThrow<IllegalArgumentException> {
            Aes.encrypt(key128, plaintext, CipherMode.CBC, Padding.NO_PADDING, ByteArray(8))
        }
    }

    "rejects NoPadding plaintext that is not a multiple of the block size" {
        shouldThrow<IllegalArgumentException> {
            Aes.encrypt(key128, ByteArray(15), CipherMode.ECB, Padding.NO_PADDING)
        }
    }

    "rejects ciphertext that is not a multiple of the block size" {
        shouldThrow<IllegalArgumentException> {
            Aes.decrypt(key128, ByteArray(10), CipherMode.ECB, Padding.PKCS7)
        }
    }

    "rejects empty ciphertext on decrypt" {
        shouldThrow<IllegalArgumentException> {
            Aes.decrypt(key128, byteArrayOf(), CipherMode.ECB, Padding.PKCS7)
        }
    }

    "decrypt with the wrong AES key surfaces as IllegalArgumentException" {
        val ct = Aes.encrypt(key128, "secret payload".toByteArray(), CipherMode.ECB, Padding.PKCS7)
        val wrongKey = Hex.decode("00112233445566778899aabbccddeeff")
        shouldThrow<IllegalArgumentException> {
            Aes.decrypt(wrongKey, ct, CipherMode.ECB, Padding.PKCS7)
        }
    }

    "decrypt of tampered PKCS7 ciphertext surfaces as IllegalArgumentException" {
        val ct = Aes.encrypt(key128, "secret payload".toByteArray(), CipherMode.ECB, Padding.PKCS7)
        ct[ct.size - 1] = (ct[ct.size - 1].toInt() xor 0x01).toByte()
        shouldThrow<IllegalArgumentException> {
            Aes.decrypt(key128, ct, CipherMode.ECB, Padding.PKCS7)
        }
    }

    "exposes AES block size as 16 bytes" {
        Aes.BLOCK_SIZE shouldBe 16
    }
})
