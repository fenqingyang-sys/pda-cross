package cross.pda.codec

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.byte
import io.kotest.property.arbitrary.byteArray
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll

class XorTest : StringSpec({

    "xor two equal-length arrays byte by byte" {
        Xor.xor(byteArrayOf(0x01, 0x02, 0x03), byteArrayOf(0x10, 0x20, 0x30)) shouldBe
            byteArrayOf(0x11, 0x22, 0x33)
    }

    "xor two empty arrays" {
        Xor.xor(byteArrayOf(), byteArrayOf()) shouldBe byteArrayOf()
    }

    "xor rejects mismatched lengths" {
        shouldThrow<IllegalArgumentException> {
            Xor.xor(byteArrayOf(0x01, 0x02), byteArrayOf(0x10))
        }
    }

    "xor is its own inverse" {
        val a = byteArrayOf(0x12, 0x34, 0x56)
        val b = byteArrayOf(0x78, 0x9A.toByte(), 0xBC.toByte())
        Xor.xor(Xor.xor(a, b), b) shouldBe a
    }

    "xorWithKey cycles a shorter key" {
        Xor.xorWithKey(
            data = byteArrayOf(0x00, 0x11, 0x22, 0x33, 0x44),
            key = byteArrayOf(0xFF.toByte(), 0x0F),
        ) shouldBe byteArrayOf(0xFF.toByte(), 0x1E, 0xDD.toByte(), 0x3C, 0xBB.toByte())
    }

    "xorWithKey handles single-byte key" {
        Xor.xorWithKey(byteArrayOf(0x00, 0x11, 0x22), byteArrayOf(0xFF.toByte())) shouldBe
            byteArrayOf(0xFF.toByte(), 0xEE.toByte(), 0xDD.toByte())
    }

    "xorWithKey rejects empty key" {
        shouldThrow<IllegalArgumentException> {
            Xor.xorWithKey(byteArrayOf(0x01), byteArrayOf())
        }
    }

    "xorWithKey with empty data returns empty" {
        Xor.xorWithKey(byteArrayOf(), byteArrayOf(0x01)) shouldBe byteArrayOf()
    }

    "property: xorWithKey is self-inverse" {
        checkAll(
            Arb.byteArray(Arb.int(0..64), Arb.byte()),
            Arb.byteArray(Arb.int(1..16), Arb.byte()),
        ) { data, key ->
            Xor.xorWithKey(Xor.xorWithKey(data, key), key) shouldBe data
        }
    }
})
