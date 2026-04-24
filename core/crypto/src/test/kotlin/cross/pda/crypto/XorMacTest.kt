package cross.pda.crypto

import cross.pda.codec.Hex
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Tests for the pure-XOR MAC exposed by the original PDA (Mac Calculator
 * Dialog 137, mode = Xor). Unlike [FastMac] this path does NOT encrypt the
 * folded state — the returned MAC is literally `IV XOR data[0..B) XOR
 * data[B..2B) XOR …`.
 *
 * Expected values can be computed by hand, so every test pins a
 * concrete byte sequence; no chain-of-trust through the block ciphers
 * is needed.
 */
class XorMacTest : StringSpec({

    // ---- 8-byte block size --------------------------------------------------

    "single block with zero IV returns the block itself" {
        val data = Hex.decode("0102030405060708")
        XorMac.compute(data, blockSize = 8, padding = MacPadding.NONE) shouldBe data
    }

    "two blocks XOR together pairwise" {
        val data = Hex.decode("0102030405060708" + "090a0b0c0d0e0f10")
        val expected = Hex.decode("080808080808080808".substring(0, 16))
        // 01^09=08, 02^0a=08, 03^0b=08, 04^0c=08, 05^0d=08, 06^0e=08, 07^0f=08, 08^10=18
        val hand = ByteArray(8) { i ->
            (data[i].toInt() xor data[i + 8].toInt()).toByte()
        }
        XorMac.compute(data, 8, MacPadding.NONE) shouldBe hand
    }

    "non-zero IV XORs into the result" {
        val data = Hex.decode("0102030405060708")
        val iv = Hex.decode("ff00ff00ff00ff00")
        val expected = ByteArray(8) { i ->
            (data[i].toInt() xor iv[i].toInt()).toByte()
        }
        XorMac.compute(data, 8, MacPadding.NONE, iv) shouldBe expected
    }

    // ---- 16-byte block size -------------------------------------------------

    "works with a 16-byte block size" {
        val data = Hex.decode("00112233445566778899aabbccddeeff") +
            Hex.decode("ffeeddccbbaa99887766554433221100")
        // XOR to all 0xff
        XorMac.compute(data, 16, MacPadding.NONE) shouldBe ByteArray(16) { 0xff.toByte() }
    }

    // ---- Padding ------------------------------------------------------------

    "Method 1 pads unaligned input with zeros before the fold" {
        val data = Hex.decode("0102030405") // 5 bytes
        val padded = Hex.decode("0102030405000000") // 8 bytes
        XorMac.compute(data, 8, MacPadding.ISO9797_METHOD_1) shouldBe padded
    }

    "Method 2 appends 0x80 then zeros (even on aligned input)" {
        val data = Hex.decode("0102030405060708") // aligned
        // Padding appends a full block of 80 00..00, so the XOR is data XOR 80 00..00.
        val expected = Hex.decode("8102030405060708")
        XorMac.compute(data, 8, MacPadding.ISO9797_METHOD_2) shouldBe expected
    }

    // ---- Validation ---------------------------------------------------------

    "rejects empty input" {
        shouldThrow<IllegalArgumentException> {
            XorMac.compute(byteArrayOf(), 8, MacPadding.NONE)
        }
    }

    "rejects NONE padding on unaligned input" {
        shouldThrow<IllegalArgumentException> {
            XorMac.compute(Hex.decode("0102030405"), 8, MacPadding.NONE)
        }
    }

    "rejects an IV whose size differs from the block size" {
        shouldThrow<IllegalArgumentException> {
            XorMac.compute(
                Hex.decode("0102030405060708"),
                blockSize = 8,
                padding = MacPadding.NONE,
                iv = ByteArray(16),
            )
        }
    }

    "rejects a non-positive block size" {
        shouldThrow<IllegalArgumentException> {
            XorMac.compute(Hex.decode("01"), blockSize = 0, padding = MacPadding.NONE)
        }
    }
})
