package cross.pda.codec

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Known-answer tests for the V11 LogicPage 6-op set
 * (`→ 01_FUNCTIONAL_PLAN.md F14`, `→ B_algo_diff.md §5`,
 * `→ 01_app_so_dart_ui_reverse.md §3.6.4`).
 *
 * Existing XOR/NOT helpers live in [Xor]; this spec drives [Logic] which
 * adds AND, OR, LSHIFT, RSHIFT and re-exposes XOR/NOT with the equal-length
 * byte-stream contract used by the XorPage.
 */
class LogicTest : StringSpec({

    "AND of two equal-length arrays is bytewise" {
        Logic.and(byteArrayOf(0xF0.toByte()), byteArrayOf(0x0F)) shouldBe byteArrayOf(0x00)
        Logic.and(byteArrayOf(0xFF.toByte()), byteArrayOf(0xAA.toByte())) shouldBe
            byteArrayOf(0xAA.toByte())
        Logic.and(
            byteArrayOf(0x12, 0x34, 0x56),
            byteArrayOf(0xFF.toByte(), 0x0F, 0xF0.toByte()),
        ) shouldBe byteArrayOf(0x12, 0x04, 0x50)
    }

    "AND rejects mismatched lengths" {
        shouldThrow<IllegalArgumentException> {
            Logic.and(byteArrayOf(0x01, 0x02), byteArrayOf(0x10))
        }
    }

    "OR of two equal-length arrays is bytewise" {
        Logic.or(byteArrayOf(0xF0.toByte()), byteArrayOf(0x0F)) shouldBe byteArrayOf(0xFF.toByte())
        Logic.or(byteArrayOf(0x00), byteArrayOf(0xAA.toByte())) shouldBe byteArrayOf(0xAA.toByte())
        Logic.or(
            byteArrayOf(0x12, 0x34),
            byteArrayOf(0x80.toByte(), 0x40),
        ) shouldBe byteArrayOf(0x92.toByte(), 0x74)
    }

    "OR rejects mismatched lengths" {
        shouldThrow<IllegalArgumentException> {
            Logic.or(byteArrayOf(0x01), byteArrayOf(0x10, 0x20))
        }
    }

    "XOR delegates to Xor.xor and stays self-inverse" {
        Logic.xor(byteArrayOf(0xF0.toByte()), byteArrayOf(0x0F)) shouldBe byteArrayOf(0xFF.toByte())
        val a = byteArrayOf(0x12, 0x34, 0x56)
        val b = byteArrayOf(0x78, 0x9A.toByte(), 0xBC.toByte())
        Logic.xor(Logic.xor(a, b), b) shouldBe a
    }

    "NOT of 0xAA is 0x55 (bytewise complement)" {
        Logic.not(byteArrayOf(0xAA.toByte())) shouldBe byteArrayOf(0x55)
        Logic.not(byteArrayOf(0x00, 0xFF.toByte())) shouldBe byteArrayOf(0xFF.toByte(), 0x00)
    }

    "LSHIFT 0x01 by 1 bit is 0x02 (within byte)" {
        Logic.lshift(byteArrayOf(0x01), 1) shouldBe byteArrayOf(0x02)
    }

    "LSHIFT 0xFF by 4 bits keeps array length, drops top nibble" {
        // big-endian byte stream, in-place width: 0xFF << 4 = 0xF0 (top 4 bits drop off MSB)
        Logic.lshift(byteArrayOf(0xFF.toByte()), 4) shouldBe byteArrayOf(0xF0.toByte())
    }

    "LSHIFT carries across byte boundary" {
        // 0x01 0x80 << 1 = 0x03 0x00 (high bit of low byte carries into low bit of high byte)
        Logic.lshift(byteArrayOf(0x01, 0x80.toByte()), 1) shouldBe byteArrayOf(0x03, 0x00)
    }

    "LSHIFT by 8 bits is whole-byte shift" {
        // 0x12 0x34 << 8 = 0x34 0x00
        Logic.lshift(byteArrayOf(0x12, 0x34), 8) shouldBe byteArrayOf(0x34, 0x00)
    }

    "LSHIFT by 0 returns equivalent bytes" {
        Logic.lshift(byteArrayOf(0xAB.toByte(), 0xCD.toByte()), 0) shouldBe
            byteArrayOf(0xAB.toByte(), 0xCD.toByte())
    }

    "LSHIFT rejects negative shift" {
        shouldThrow<IllegalArgumentException> {
            Logic.lshift(byteArrayOf(0x01), -1)
        }
    }

    "RSHIFT 0xF0 by 4 bits is 0x0F (within byte)" {
        Logic.rshift(byteArrayOf(0xF0.toByte()), 4) shouldBe byteArrayOf(0x0F)
    }

    "RSHIFT carries across byte boundary" {
        // 0x01 0x80 >> 1 = 0x00 0xC0 (low bit of high byte carries into high bit of low byte)
        Logic.rshift(byteArrayOf(0x01, 0x80.toByte()), 1) shouldBe byteArrayOf(0x00, 0xC0.toByte())
    }

    "RSHIFT by 8 bits is whole-byte shift" {
        // 0x12 0x34 >> 8 = 0x00 0x12
        Logic.rshift(byteArrayOf(0x12, 0x34), 8) shouldBe byteArrayOf(0x00, 0x12)
    }

    "RSHIFT by 0 returns equivalent bytes" {
        Logic.rshift(byteArrayOf(0xAB.toByte(), 0xCD.toByte()), 0) shouldBe
            byteArrayOf(0xAB.toByte(), 0xCD.toByte())
    }

    "RSHIFT rejects negative shift" {
        shouldThrow<IllegalArgumentException> {
            Logic.rshift(byteArrayOf(0x01), -1)
        }
    }

    "shift round-trip when no bits drop preserves original" {
        val a = byteArrayOf(0x00, 0x12, 0x34)
        // shift left by 4, then right by 4 — top byte was 0x00 so nothing drops.
        Logic.rshift(Logic.lshift(a, 4), 4) shouldBe a
    }
})
