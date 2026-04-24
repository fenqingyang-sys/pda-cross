package cross.pda.crypto

import cross.pda.codec.Hex
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Tests for the "Fast mode" MAC exposed by the original PDA — every block
 * is XOR-folded together, and the single resulting block is encrypted
 * under the given cipher in ECB mode.
 *
 * Single-block KATs are equivalent to the Phase 3a ECB vectors (XOR of
 * one block is that block). Multi-block cases chain off the Phase 3a AES
 * implementation.
 */
class FastMacTest : StringSpec({

    // ---- Single-block degenerate case (XOR of one block ⇒ block itself) ----

    "DES Fast MAC of a single block matches the FIPS 81 DES ECB first block" {
        val key = Hex.decode("0123456789abcdef")
        val block = Hex.decode("4e6f772069732074")
        val expected = Hex.decode("3fa40e8a984d4815")
        FastMac.compute(MacCipher.DES, key, block, MacPadding.NONE) shouldBe expected
    }

    "AES-128 Fast MAC of a single block matches NIST SP 800-38A F.1.1 block 1" {
        val key = Hex.decode("2b7e151628aed2a6abf7158809cf4f3c")
        val block = Hex.decode("6bc1bee22e409f96e93d7e117393172a")
        val expected = Hex.decode("3ad77bb40d7a3660a89ecaf32466ef97")
        FastMac.compute(MacCipher.AES, key, block, MacPadding.NONE) shouldBe expected
    }

    "SM4 Fast MAC of a single block matches GB/T 32907-2016 Appendix A.1" {
        val key = Hex.decode("0123456789abcdeffedcba9876543210")
        val block = Hex.decode("0123456789abcdeffedcba9876543210")
        val expected = Hex.decode("681edf34d206965e86b3e94f536e4246")
        FastMac.compute(MacCipher.SM4, key, block, MacPadding.NONE) shouldBe expected
    }

    // ---- Multi-block: MAC == ECB(block1 XOR block2 XOR ...) ----------------

    "AES Fast MAC of two blocks equals AES-ECB of the XOR of the two blocks" {
        val key = Hex.decode("2b7e151628aed2a6abf7158809cf4f3c")
        val block1 = Hex.decode("6bc1bee22e409f96e93d7e117393172a")
        val block2 = Hex.decode("ae2d8a571e03ac9c9eb76fac45af8e51")
        val xored = ByteArray(16) { i -> (block1[i].toInt() xor block2[i].toInt()).toByte() }
        val expected = Aes.encrypt(key, xored, CipherMode.ECB, Padding.NO_PADDING)
        FastMac.compute(MacCipher.AES, key, block1 + block2, MacPadding.NONE) shouldBe expected
    }

    "AES Fast MAC of four identical blocks equals AES-ECB of an all-zero block" {
        // Four copies of the same block XOR to zero; encrypting a zero block
        // gives the AES output of zeros, which we compute for cross-check.
        val key = Hex.decode("2b7e151628aed2a6abf7158809cf4f3c")
        val block = Hex.decode("6bc1bee22e409f96e93d7e117393172a")
        val data = block + block + block + block
        val expected = Aes.encrypt(key, ByteArray(16), CipherMode.ECB, Padding.NO_PADDING)
        FastMac.compute(MacCipher.AES, key, data, MacPadding.NONE) shouldBe expected
    }

    // ---- Padding ------------------------------------------------------------

    "Fast MAC with Method 1 pads unaligned input with zeros before the fold" {
        val key = Hex.decode("2b7e151628aed2a6abf7158809cf4f3c")
        val data = Hex.decode("0102030405")
        val padded = Hex.decode("01020304050000000000000000000000")
        val expected = Aes.encrypt(key, padded, CipherMode.ECB, Padding.NO_PADDING)
        FastMac.compute(MacCipher.AES, key, data, MacPadding.ISO9797_METHOD_1) shouldBe expected
    }

    "Fast MAC with Method 2 appends a whole extra block on aligned input" {
        val key = Hex.decode("2b7e151628aed2a6abf7158809cf4f3c")
        val block = Hex.decode("6bc1bee22e409f96e93d7e117393172a") // 16 bytes aligned
        val padBlock = Hex.decode("80000000000000000000000000000000")
        val xored = ByteArray(16) { i -> (block[i].toInt() xor padBlock[i].toInt()).toByte() }
        val expected = Aes.encrypt(key, xored, CipherMode.ECB, Padding.NO_PADDING)
        FastMac.compute(MacCipher.AES, key, block, MacPadding.ISO9797_METHOD_2) shouldBe expected
    }

    // ---- Validation ---------------------------------------------------------

    "rejects empty input" {
        val key = Hex.decode("2b7e151628aed2a6abf7158809cf4f3c")
        shouldThrow<IllegalArgumentException> {
            FastMac.compute(MacCipher.AES, key, byteArrayOf(), MacPadding.NONE)
        }
    }

    "rejects NONE padding on unaligned input" {
        val key = Hex.decode("2b7e151628aed2a6abf7158809cf4f3c")
        shouldThrow<IllegalArgumentException> {
            FastMac.compute(MacCipher.AES, key, Hex.decode("0102030405"), MacPadding.NONE)
        }
    }

    "rejects an invalid key size via the underlying cipher" {
        shouldThrow<IllegalArgumentException> {
            FastMac.compute(MacCipher.DES, ByteArray(7), Hex.decode("4e6f772069732074"), MacPadding.NONE)
        }
    }
})
