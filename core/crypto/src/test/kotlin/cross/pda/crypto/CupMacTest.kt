package cross.pda.crypto

import cross.pda.codec.Hex
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Tests for the UnionPay/PBOC "CUP" MAC pipeline recovered in
 * reports/07:
 *
 *   1. XOR-fold every (padded) block into a single block.
 *   2. Encode that block as uppercase ASCII HEX.
 *   3. Split into two halves (each of `blockSize` bytes).
 *   4. Encrypt the left half under the selected cipher.
 *   5. XOR with the right half.
 *   6. Encrypt again.
 *   7. Optionally (Bcd2Asc) return the first `blockSize/2` bytes as
 *      ASCII HEX, otherwise return all `blockSize` bytes.
 *
 * There is no independent reference implementation we can cross-check
 * against, so every assertion chains off the Phase 3a NIST-verified
 * block cipher primitives.
 */
class CupMacTest : StringSpec({

    // ---- DES CUP MAC, single-block input, zero IV --------------------------

    "DES CUP MAC of a single block chains off the Phase 3a DES ECB primitive" {
        val key = Hex.decode("0123456789abcdef")
        val data = Hex.decode("4e6f772069732074") // "Now is t"

        // Hand-walk the pipeline:
        // state = 0 XOR data = data
        val state = data
        // ascii_hex = HEX_UPPER(state)
        val asciiHex = Hex.encode(state, uppercase = true).toByteArray(Charsets.US_ASCII)
        asciiHex.size shouldBe 16
        val left = asciiHex.copyOfRange(0, 8)
        val right = asciiHex.copyOfRange(8, 16)
        @Suppress("DEPRECATION")
        val encLeft = Des.encrypt(key, left, CipherMode.ECB, Padding.NO_PADDING)
        val xored = ByteArray(8) { i -> (encLeft[i].toInt() xor right[i].toInt()).toByte() }
        @Suppress("DEPRECATION")
        val expected = Des.encrypt(key, xored, CipherMode.ECB, Padding.NO_PADDING)

        CupMac.compute(MacCipher.DES, key, data, MacPadding.NONE) shouldBe expected
    }

    // ---- SM4 CUP MAC, single-block input, zero IV --------------------------

    "SM4 CUP MAC of a single block chains off the Phase 3a SM4 ECB primitive" {
        val key = Hex.decode("0123456789abcdeffedcba9876543210")
        val data = Hex.decode("0123456789abcdeffedcba9876543210")

        val state = data
        val asciiHex = Hex.encode(state, uppercase = true).toByteArray(Charsets.US_ASCII)
        asciiHex.size shouldBe 32
        val left = asciiHex.copyOfRange(0, 16)
        val right = asciiHex.copyOfRange(16, 32)
        val encLeft = Sm4.encrypt(key, left, CipherMode.ECB, Padding.NO_PADDING)
        val xored = ByteArray(16) { i -> (encLeft[i].toInt() xor right[i].toInt()).toByte() }
        val expected = Sm4.encrypt(key, xored, CipherMode.ECB, Padding.NO_PADDING)

        CupMac.compute(MacCipher.SM4, key, data, MacPadding.NONE) shouldBe expected
    }

    // ---- Multi-block XOR fold prior to pipeline ----------------------------

    "CUP MAC XOR-folds all blocks before the ASCII HEX pipeline step" {
        val key = Hex.decode("2b7e151628aed2a6abf7158809cf4f3c")
        val block1 = Hex.decode("6bc1bee22e409f96e93d7e117393172a")
        val block2 = Hex.decode("ae2d8a571e03ac9c9eb76fac45af8e51")
        val foldedState = ByteArray(16) { i ->
            (block1[i].toInt() xor block2[i].toInt()).toByte()
        }

        // Feeding the manually-folded single block should yield the same MAC
        // as feeding the two original blocks — if and only if the fold runs
        // before the HEX pipeline.
        val singleBlock = CupMac.compute(MacCipher.AES, key, foldedState, MacPadding.NONE)
        val twoBlocks = CupMac.compute(MacCipher.AES, key, block1 + block2, MacPadding.NONE)
        singleBlock shouldBe twoBlocks
    }

    // ---- Bcd2Asc post-processing -------------------------------------------

    "Bcd2Asc returns the first blockSize/2 bytes of the MAC as ASCII hex" {
        val key = Hex.decode("0123456789abcdef")
        val data = Hex.decode("4e6f772069732074")
        val raw = CupMac.compute(MacCipher.DES, key, data, MacPadding.NONE, bcd2Asc = false)
        val transformed = CupMac.compute(MacCipher.DES, key, data, MacPadding.NONE, bcd2Asc = true)

        raw.size shouldBe 8 // block size
        transformed.size shouldBe 8 // 4 raw bytes → 8 ASCII chars
        val expected = Hex.encode(raw.copyOfRange(0, 4), uppercase = true)
            .toByteArray(Charsets.US_ASCII)
        transformed shouldBe expected
    }

    "Bcd2Asc with SM4 produces 16 ASCII bytes (half of the 16-byte block)" {
        val key = Hex.decode("0123456789abcdeffedcba9876543210")
        val data = Hex.decode("0123456789abcdeffedcba9876543210")
        val raw = CupMac.compute(MacCipher.SM4, key, data, MacPadding.NONE, bcd2Asc = false)
        val transformed = CupMac.compute(MacCipher.SM4, key, data, MacPadding.NONE, bcd2Asc = true)

        raw.size shouldBe 16
        transformed.size shouldBe 16
        val expected = Hex.encode(raw.copyOfRange(0, 8), uppercase = true)
            .toByteArray(Charsets.US_ASCII)
        transformed shouldBe expected
    }

    // ---- IV override -------------------------------------------------------

    "non-zero IV changes the MAC output" {
        val key = Hex.decode("0123456789abcdef")
        val data = Hex.decode("4e6f772069732074")
        val zeroIv = CupMac.compute(MacCipher.DES, key, data, MacPadding.NONE)
        val nonZeroIv = CupMac.compute(
            MacCipher.DES, key, data, MacPadding.NONE,
            iv = Hex.decode("1122334455667788"),
        )
        (zeroIv.contentEquals(nonZeroIv)) shouldBe false
    }

    // ---- Padding -----------------------------------------------------------

    "Method 1 pads with zeros before the fold" {
        val key = Hex.decode("0123456789abcdef")
        val data = Hex.decode("0102030405") // 5 bytes
        val padded = Hex.decode("0102030405000000") // 8 bytes
        CupMac.compute(MacCipher.DES, key, data, MacPadding.ISO9797_METHOD_1) shouldBe
            CupMac.compute(MacCipher.DES, key, padded, MacPadding.NONE)
    }

    // ---- Validation --------------------------------------------------------

    "rejects an IV whose size differs from the block size" {
        val key = Hex.decode("0123456789abcdef")
        val data = Hex.decode("4e6f772069732074")
        shouldThrow<IllegalArgumentException> {
            CupMac.compute(MacCipher.DES, key, data, MacPadding.NONE, iv = ByteArray(16))
        }
    }

    "rejects empty input" {
        val key = Hex.decode("0123456789abcdef")
        shouldThrow<IllegalArgumentException> {
            CupMac.compute(MacCipher.DES, key, byteArrayOf(), MacPadding.NONE)
        }
    }

    "rejects NONE padding on unaligned input" {
        val key = Hex.decode("0123456789abcdef")
        shouldThrow<IllegalArgumentException> {
            CupMac.compute(MacCipher.DES, key, Hex.decode("0102030405"), MacPadding.NONE)
        }
    }

    "rejects an invalid key size via the underlying cipher" {
        shouldThrow<IllegalArgumentException> {
            CupMac.compute(MacCipher.DES, ByteArray(7), Hex.decode("4e6f772069732074"), MacPadding.NONE)
        }
    }
})
