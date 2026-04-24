package cross.pda.iso8583

import cross.pda.codec.Hex
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class BitmapTest : StringSpec({

    "screenshot KAT bits {3, 12, 13, 24, 41} encodes to 2018010000800000" {
        val bitmap = Bitmap(setOf(3, 12, 13, 24, 41))
        val expected = Hex.decode("2018010000800000")
        bitmap.encode() shouldBe expected

        val (decoded, consumed) = Bitmap.decode(expected)
        decoded shouldBe bitmap
        consumed shouldBe 8
    }

    "constructing with bit 1 is rejected (reserved secondary flag)" {
        shouldThrow<IllegalArgumentException> { Bitmap(setOf(1)) }
        shouldThrow<IllegalArgumentException> { Bitmap(setOf(1, 3, 12)) }
    }

    "constructing with out-of-range bit numbers is rejected" {
        shouldThrow<IllegalArgumentException> { Bitmap(setOf(0)) }
        shouldThrow<IllegalArgumentException> { Bitmap(setOf(129)) }
        shouldThrow<IllegalArgumentException> { Bitmap(setOf(-1)) }
    }

    "empty bitmap encodes to 8 zero bytes" {
        Bitmap(emptySet()).encode() shouldBe ByteArray(8)
    }

    "secondary-only edge case: bit 65 sets secondary flag plus first bit of secondary" {
        val encoded = Bitmap(setOf(65)).encode()
        encoded shouldBe Hex.decode("80000000000000008000000000000000")
    }

    "bit 128 sets last byte to 0x01 plus the secondary flag" {
        val encoded = Bitmap(setOf(128)).encode()
        encoded shouldBe Hex.decode("80000000000000000000000000000001")
    }

    "round-trip multi-byte bitmap covering bits 2, 64, 65, 128" {
        val bitmap = Bitmap(setOf(2, 64, 65, 128))
        val encoded = bitmap.encode()
        encoded.size shouldBe 16
        val (decoded, consumed) = Bitmap.decode(encoded)
        decoded shouldBe bitmap
        consumed shouldBe 16
    }

    "decode honors offset (skip leading aabb prefix)" {
        val buffer = Hex.decode("aabb2018010000800000")
        val (decoded, consumed) = Bitmap.decode(buffer, offset = 2)
        decoded shouldBe Bitmap(setOf(3, 12, 13, 24, 41))
        consumed shouldBe 8
    }

    "decode rejects truncated primary (7 bytes)" {
        shouldThrow<IllegalArgumentException> {
            Bitmap.decode(ByteArray(7))
        }
    }

    "decode rejects truncated secondary (flag set but only 12 bytes)" {
        // 0x80 top bit of byte 0 -> claims a secondary block follows, but we
        // only have 12 bytes total (8 primary + 4 secondary), so the decoder
        // must reject.
        val truncated = Hex.decode("800000000000000000000000")
        shouldThrow<IllegalArgumentException> { Bitmap.decode(truncated) }
    }

    "decode strips secondary flag; primary-only 0x80... with no secondary throws" {
        // Byte 0 top bit set means "secondary follows", but the caller only
        // passed 8 bytes. This is by design: the flag is a metadata bit and
        // does not round-trip as a data bit (bit 1 is reserved at
        // construction). Decoder refuses rather than silently returning an
        // empty bitmap with a dangling flag.
        val primaryOnlyWithFlag = Hex.decode("8000000000000000")
        shouldThrow<IllegalArgumentException> { Bitmap.decode(primaryOnlyWithFlag) }
    }
})
