package cross.pda.crypto

import cross.pda.codec.Hex
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Tests for the internal padding helper used by the MAC family.
 *
 * The three modes are:
 *  - [MacPadding.NONE]            — data must already be a multiple of the block size
 *  - [MacPadding.ISO9797_METHOD_1] — append zeros; if already aligned, no padding is added
 *  - [MacPadding.ISO9797_METHOD_2] — append `0x80` then zeros; always appends (1..blockSize bytes)
 */
class MacPaddingsTest : StringSpec({

    // ---- NONE ---------------------------------------------------------------

    "NONE returns input unchanged when already block-aligned" {
        val data = Hex.decode("0011223344556677")
        MacPaddings.apply(data, 8, MacPadding.NONE) shouldBe data
    }

    "NONE rejects input that is not a multiple of block size" {
        shouldThrow<IllegalArgumentException> {
            MacPaddings.apply(Hex.decode("00112233"), 8, MacPadding.NONE)
        }
    }

    // ---- ISO 9797-1 Method 1 (zero padding) --------------------------------

    "Method 1 appends zero bytes to fill the next block boundary" {
        MacPaddings.apply(Hex.decode("01020304"), 8, MacPadding.ISO9797_METHOD_1) shouldBe
            Hex.decode("0102030400000000")
    }

    "Method 1 returns input unchanged when already block-aligned" {
        val data = Hex.decode("0102030405060708")
        MacPaddings.apply(data, 8, MacPadding.ISO9797_METHOD_1) shouldBe data
    }

    "Method 1 handles a 16-byte block size" {
        MacPaddings.apply(Hex.decode("0102030405"), 16, MacPadding.ISO9797_METHOD_1) shouldBe
            Hex.decode("01020304050000000000000000000000")
    }

    // ---- ISO 9797-1 Method 2 (bit padding: 0x80 then zeros) ----------------

    "Method 2 appends 0x80 then zeros to fill the next block boundary" {
        MacPaddings.apply(Hex.decode("01020304"), 8, MacPadding.ISO9797_METHOD_2) shouldBe
            Hex.decode("0102030480000000")
    }

    "Method 2 always appends — a block-aligned input gets an extra block of 0x80 || zeros" {
        MacPaddings.apply(Hex.decode("0102030405060708"), 8, MacPadding.ISO9797_METHOD_2) shouldBe
            Hex.decode("01020304050607088000000000000000")
    }

    "Method 2 handles a 16-byte block size" {
        MacPaddings.apply(Hex.decode("0102030405"), 16, MacPadding.ISO9797_METHOD_2) shouldBe
            Hex.decode("01020304058000000000000000000000")
    }

    // ---- Empty input guard --------------------------------------------------

    "rejects empty input for NONE" {
        shouldThrow<IllegalArgumentException> {
            MacPaddings.apply(byteArrayOf(), 8, MacPadding.NONE)
        }
    }

    "rejects empty input for Method 1" {
        shouldThrow<IllegalArgumentException> {
            MacPaddings.apply(byteArrayOf(), 8, MacPadding.ISO9797_METHOD_1)
        }
    }

    "rejects empty input for Method 2" {
        shouldThrow<IllegalArgumentException> {
            MacPaddings.apply(byteArrayOf(), 8, MacPadding.ISO9797_METHOD_2)
        }
    }
})
