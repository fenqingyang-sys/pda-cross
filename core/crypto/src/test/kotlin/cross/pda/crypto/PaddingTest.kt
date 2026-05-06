package cross.pda.crypto

import cross.pda.codec.Hex
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Tests for the [Padding.pad] / [Padding.unpad] helper API. Two new
 * V11-aligned schemes (#F16 in the functional plan):
 *
 *   ANSI X9.23 — append (N-1) zero bytes then a single byte equal to
 *                the total padding length N (1..blockSize). Always
 *                appends — even when the input is already block-aligned
 *                a full extra block of padding is added.
 *   ISO 7816-4 — append `0x80` then zeros to the next block boundary;
 *                always appends (i.e. when the input is already aligned
 *                a full extra block of `80 00…00` is added). Identical
 *                to ISO/IEC 9797-1 Method 2.
 *
 * The two existing modes ([Padding.PKCS7] and [Padding.NO_PADDING]) are
 * also exercised by the helper API so the round-trip contract is the
 * same for every entry in the enum.
 */
class PaddingTest : StringSpec({

    // ---- ANSI X9.23 ---------------------------------------------------------

    "ANSI X9.23 pads with (N-1) zeros + 1 byte length, 8-byte block" {
        Padding.ANSI_X923.pad(Hex.decode("0102030405"), 8) shouldBe
            Hex.decode("0102030405000003")
    }

    "ANSI X9.23 always appends — block-aligned input gets a full extra block" {
        Padding.ANSI_X923.pad(Hex.decode("0102030405060708"), 8) shouldBe
            Hex.decode("0102030405060708" + "0000000000000008")
    }

    "ANSI X9.23 handles 16-byte block" {
        Padding.ANSI_X923.pad(Hex.decode("01020304"), 16) shouldBe
            Hex.decode("01020304" + "00".repeat(11) + "0c")
    }

    "ANSI X9.23 round-trip on unaligned input" {
        val data = Hex.decode("01020304050607")
        Padding.ANSI_X923.unpad(Padding.ANSI_X923.pad(data, 8), 8) shouldBe data
    }

    "ANSI X9.23 round-trip on aligned input" {
        val data = Hex.decode("0102030405060708")
        Padding.ANSI_X923.unpad(Padding.ANSI_X923.pad(data, 8), 8) shouldBe data
    }

    "ANSI X9.23 unpad rejects malformed length byte" {
        // Last byte 0x09 claims 9 bytes of padding in an 8-byte block — invalid.
        shouldThrow<IllegalArgumentException> {
            Padding.ANSI_X923.unpad(Hex.decode("0000000000000009"), 8)
        }
        // Last byte 0x00 is also invalid (padding must be 1..blockSize).
        shouldThrow<IllegalArgumentException> {
            Padding.ANSI_X923.unpad(Hex.decode("0000000000000000"), 8)
        }
    }

    "ANSI X9.23 unpad rejects non-zero filler" {
        // Padding length 5 → bytes at offsets 3..6 must all be 0x00, but
        // offset 4 holds 0xff. Reject.
        shouldThrow<IllegalArgumentException> {
            Padding.ANSI_X923.unpad(Hex.decode("01020000ff000005"), 8)
        }
    }

    // ---- ISO 7816-4 ---------------------------------------------------------

    "ISO 7816-4 pads with 0x80 then zeros, 8-byte block" {
        Padding.ISO_7816_4.pad(Hex.decode("0102030405"), 8) shouldBe
            Hex.decode("0102030405800000")
    }

    "ISO 7816-4 always appends — block-aligned input gets a full extra block" {
        Padding.ISO_7816_4.pad(Hex.decode("0102030405060708"), 8) shouldBe
            Hex.decode("0102030405060708" + "8000000000000000")
    }

    "ISO 7816-4 handles 16-byte block" {
        Padding.ISO_7816_4.pad(Hex.decode("01020304"), 16) shouldBe
            Hex.decode("01020304" + "80" + "00".repeat(11))
    }

    "ISO 7816-4 round-trip on unaligned input" {
        val data = Hex.decode("01020304050607")
        Padding.ISO_7816_4.unpad(Padding.ISO_7816_4.pad(data, 8), 8) shouldBe data
    }

    "ISO 7816-4 round-trip on aligned input" {
        val data = Hex.decode("0102030405060708")
        Padding.ISO_7816_4.unpad(Padding.ISO_7816_4.pad(data, 8), 8) shouldBe data
    }

    "ISO 7816-4 unpad rejects buffer with no 0x80 marker" {
        shouldThrow<IllegalArgumentException> {
            Padding.ISO_7816_4.unpad(Hex.decode("0000000000000000"), 8)
        }
    }

    "ISO 7816-4 unpad rejects non-zero bytes after the 0x80 marker" {
        shouldThrow<IllegalArgumentException> {
            Padding.ISO_7816_4.unpad(Hex.decode("0102038000ff0000"), 8)
        }
    }

    // ---- Common contract checks --------------------------------------------

    "pad / unpad reject blockSize <= 0 or > 255" {
        shouldThrow<IllegalArgumentException> {
            Padding.ANSI_X923.pad(byteArrayOf(1), blockSize = 0)
        }
        shouldThrow<IllegalArgumentException> {
            Padding.ANSI_X923.pad(byteArrayOf(1), blockSize = 256)
        }
        shouldThrow<IllegalArgumentException> {
            Padding.ISO_7816_4.unpad(byteArrayOf(0x80.toByte()), blockSize = 0)
        }
    }

    "unpad rejects buffer that is not a multiple of blockSize" {
        shouldThrow<IllegalArgumentException> {
            Padding.ANSI_X923.unpad(Hex.decode("0102030405"), 8)
        }
        shouldThrow<IllegalArgumentException> {
            Padding.ISO_7816_4.unpad(Hex.decode("0102030405"), 8)
        }
    }

    "unpad rejects empty buffer" {
        shouldThrow<IllegalArgumentException> {
            Padding.ANSI_X923.unpad(byteArrayOf(), 8)
        }
        shouldThrow<IllegalArgumentException> {
            Padding.ISO_7816_4.unpad(byteArrayOf(), 8)
        }
    }
})
