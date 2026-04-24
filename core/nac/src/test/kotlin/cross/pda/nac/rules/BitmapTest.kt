package cross.pda.nac.rules

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class BitmapTest : StringSpec({

    "high bit of first byte is bit 1" {
        parseBitmapBits("8000000000000000") shouldBe setOf(1)
    }

    "second bit of first byte is bit 2" {
        parseBitmapBits("4000000000000000") shouldBe setOf(2)
    }

    "low bit of last byte of 8-byte bitmap is bit 64" {
        parseBitmapBits("0000000000000001") shouldBe setOf(64)
    }

    "multiple bits set across bytes" {
        // 0x80 -> bit 1, 0x40 in byte index 1 -> bit 10
        parseBitmapBits("8040000000000000") shouldBe setOf(1, 10)
    }

    "empty hex produces empty set" {
        parseBitmapBits("") shouldBe emptySet()
    }

    "supports 16-byte bitmaps (secondary extension)" {
        // last byte's low bit is bit 128
        parseBitmapBits("00000000000000000000000000000001") shouldBe setOf(128)
    }

    "rejects odd-length hex" {
        shouldThrow<MatchException> { parseBitmapBits("800") }
    }
})
