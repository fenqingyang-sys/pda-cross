package cross.pda.crypto

import cross.pda.codec.Hex
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

/**
 * Tests for CBC-MAC (ISO/IEC 9797-1 Algorithm 1) across all four supported
 * ciphers. Single-block vectors are derived from the Phase 3a ECB known
 * answers — with a zero IV, CBC-MAC of one block is exactly `ECB(block)` —
 * so they inherit their provenance from NIST SP 800-38A, FIPS PUB 81,
 * NIST SP 800-67 Rev 2 and GB/T 32907-2016. Multi-block and padding cases
 * chain off the Phase 3a AES implementation, which is itself NIST-verified.
 */
class CbcMacTest : StringSpec({

    // ---- Single-block KATs (zero IV ⇒ CBC-MAC == ECB of the block) ---------

    "DES CBC-MAC of a single block with zero IV matches FIPS 81 Appendix A first block" {
        val key = Hex.decode("0123456789abcdef")
        val block = Hex.decode("4e6f772069732074")
        val expected = Hex.decode("3fa40e8a984d4815")
        CbcMac.compute(MacCipher.DES, key, block, MacPadding.NONE) shouldBe expected
    }

    "3DES CBC-MAC of a single block matches NIST SP 800-67 Rev 2 Appendix B" {
        val key = Hex.decode(
            "0123456789ABCDEF" +
                "23456789ABCDEF01" +
                "456789ABCDEF0123",
        )
        val block = Hex.decode("5468652071756663")
        val expected = Hex.decode("A826FD8CE53B855F")
        CbcMac.compute(MacCipher.TDES, key, block, MacPadding.NONE) shouldBe expected
    }

    "AES-128 CBC-MAC of a single block matches NIST SP 800-38A F.1.1 block 1" {
        val key = Hex.decode("2b7e151628aed2a6abf7158809cf4f3c")
        val block = Hex.decode("6bc1bee22e409f96e93d7e117393172a")
        val expected = Hex.decode("3ad77bb40d7a3660a89ecaf32466ef97")
        CbcMac.compute(MacCipher.AES, key, block, MacPadding.NONE) shouldBe expected
    }

    "SM4 CBC-MAC of a single block matches GB/T 32907-2016 Appendix A.1" {
        val key = Hex.decode("0123456789abcdeffedcba9876543210")
        val block = Hex.decode("0123456789abcdeffedcba9876543210")
        val expected = Hex.decode("681edf34d206965e86b3e94f536e4246")
        CbcMac.compute(MacCipher.SM4, key, block, MacPadding.NONE) shouldBe expected
    }

    // ---- Multi-block consistency (MAC == last block of full CBC encryption) -

    "AES CBC-MAC of the 4-block NIST plaintext equals the last block of Aes.encrypt with zero IV" {
        val key = Hex.decode("2b7e151628aed2a6abf7158809cf4f3c")
        val data = Hex.decode(
            "6bc1bee22e409f96e93d7e117393172a" +
                "ae2d8a571e03ac9c9eb76fac45af8e51" +
                "30c81c46a35ce411e5fbc1191a0a52ef" +
                "f69f2445df4f9b17ad2b417be66c3710",
        )
        val cbcCt = Aes.encrypt(key, data, CipherMode.CBC, Padding.NO_PADDING, ByteArray(16))
        val expected = cbcCt.copyOfRange(cbcCt.size - 16, cbcCt.size)
        CbcMac.compute(MacCipher.AES, key, data, MacPadding.NONE) shouldBe expected
    }

    // ---- Padding --------------------------------------------------------------

    "CBC-MAC with Method 1 pads unaligned input with zeros before encryption" {
        val key = Hex.decode("2b7e151628aed2a6abf7158809cf4f3c")
        val data = Hex.decode("0102030405")
        val padded = Hex.decode("01020304050000000000000000000000")
        val expected = Aes.encrypt(key, padded, CipherMode.ECB, Padding.NO_PADDING)
        CbcMac.compute(MacCipher.AES, key, data, MacPadding.ISO9797_METHOD_1) shouldBe expected
    }

    "CBC-MAC with Method 2 appends 0x80 then zeros before encryption" {
        val key = Hex.decode("2b7e151628aed2a6abf7158809cf4f3c")
        val data = Hex.decode("0102030405")
        val padded = Hex.decode("01020304058000000000000000000000")
        val expected = Aes.encrypt(key, padded, CipherMode.ECB, Padding.NO_PADDING)
        CbcMac.compute(MacCipher.AES, key, data, MacPadding.ISO9797_METHOD_2) shouldBe expected
    }

    "Method 1 and Method 2 produce different MACs on a block-aligned input" {
        val key = Hex.decode("2b7e151628aed2a6abf7158809cf4f3c")
        val data = Hex.decode("0102030405060708090a0b0c0d0e0f10")
        CbcMac.compute(MacCipher.AES, key, data, MacPadding.ISO9797_METHOD_1) shouldNotBe
            CbcMac.compute(MacCipher.AES, key, data, MacPadding.ISO9797_METHOD_2)
    }

    // ---- IV override -------------------------------------------------------

    "CBC-MAC accepts a non-zero IV override" {
        val key = Hex.decode("2b7e151628aed2a6abf7158809cf4f3c")
        val data = Hex.decode("6bc1bee22e409f96e93d7e117393172a")
        val iv = Hex.decode("000102030405060708090a0b0c0d0e0f")
        val cbcCt = Aes.encrypt(key, data, CipherMode.CBC, Padding.NO_PADDING, iv)
        val expected = cbcCt.copyOfRange(cbcCt.size - 16, cbcCt.size)
        CbcMac.compute(MacCipher.AES, key, data, MacPadding.NONE, iv) shouldBe expected
    }

    // ---- Validation ---------------------------------------------------------

    "rejects an IV whose size differs from the block size" {
        val key = Hex.decode("2b7e151628aed2a6abf7158809cf4f3c")
        val data = Hex.decode("0102030405060708090a0b0c0d0e0f10")
        shouldThrow<IllegalArgumentException> {
            CbcMac.compute(MacCipher.AES, key, data, MacPadding.NONE, iv = ByteArray(8))
        }
    }

    "rejects empty input" {
        val key = Hex.decode("2b7e151628aed2a6abf7158809cf4f3c")
        shouldThrow<IllegalArgumentException> {
            CbcMac.compute(MacCipher.AES, key, byteArrayOf(), MacPadding.NONE)
        }
    }

    "rejects NONE padding on unaligned input" {
        val key = Hex.decode("2b7e151628aed2a6abf7158809cf4f3c")
        shouldThrow<IllegalArgumentException> {
            CbcMac.compute(MacCipher.AES, key, Hex.decode("0102030405"), MacPadding.NONE)
        }
    }

    "rejects an invalid key size via the underlying cipher" {
        shouldThrow<IllegalArgumentException> {
            CbcMac.compute(MacCipher.DES, ByteArray(7), Hex.decode("4e6f772069732074"), MacPadding.NONE)
        }
    }
})
