package cross.pda.codec

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll

class BcdTest : StringSpec({

    "encode even-length digits packs two per byte" {
        Bcd.encode("1234") shouldBe byteArrayOf(0x12, 0x34)
    }

    "encode empty is empty bytes" {
        Bcd.encode("") shouldBe byteArrayOf()
    }

    "encode odd-length pads F on right by default" {
        Bcd.encode("123") shouldBe byteArrayOf(0x12, 0x3F.toByte())
    }

    "encode odd-length pads F on left when padOnRight=false" {
        Bcd.encode("123", padOnRight = false) shouldBe byteArrayOf(0xF1.toByte(), 0x23)
    }

    "encode rejects non-digit characters" {
        shouldThrow<IllegalArgumentException> { Bcd.encode("12A4") }
        shouldThrow<IllegalArgumentException> { Bcd.encode("-12") }
    }

    "decode even-length bytes to digits" {
        Bcd.decode(byteArrayOf(0x12, 0x34)) shouldBe "1234"
    }

    "decode strips trailing F padding by default" {
        Bcd.decode(byteArrayOf(0x12, 0x3F.toByte())) shouldBe "123"
    }

    "decode strips leading F padding when padOnRight=false" {
        Bcd.decode(byteArrayOf(0xF1.toByte(), 0x23), padOnRight = false) shouldBe "123"
    }

    "decode rejects non-decimal nibble in payload" {
        shouldThrow<IllegalArgumentException> { Bcd.decode(byteArrayOf(0x1A, 0x23)) }
    }

    "decode with explicit digits returns the head window (padOnRight=true)" {
        Bcd.decode(byteArrayOf(0x12, 0x34, 0xFF.toByte()), digits = 4) shouldBe "1234"
    }

    "decode with explicit digits returns the tail window (padOnRight=false)" {
        Bcd.decode(byteArrayOf(0xFF.toByte(), 0x12, 0x34), digits = 4, padOnRight = false) shouldBe "1234"
    }

    "decode with explicit digits rejects non-decimal in window" {
        shouldThrow<IllegalArgumentException> {
            Bcd.decode(byteArrayOf(0x1A, 0x34), digits = 4)
        }
    }

    "decode with explicit right padding rejects discarded non-padding nibbles" {
        shouldThrow<IllegalArgumentException> {
            Bcd.decode(byteArrayOf(0x12, 0x34), digits = 3)
        }
    }

    "decode with explicit left padding rejects discarded non-padding nibbles" {
        shouldThrow<IllegalArgumentException> {
            Bcd.decode(byteArrayOf(0x12, 0x34), digits = 3, padOnRight = false)
        }
    }

    "decode with explicit digits rejects insufficient bytes" {
        shouldThrow<IllegalArgumentException> {
            Bcd.decode(byteArrayOf(0x12), digits = 4)
        }
    }

    "encodeFixed zero-pads to the left" {
        Bcd.encodeFixed("123", totalDigits = 6) shouldBe byteArrayOf(0x00, 0x01, 0x23)
    }

    "encodeFixed rejects input longer than totalDigits" {
        shouldThrow<IllegalArgumentException> { Bcd.encodeFixed("1234567", totalDigits = 6) }
    }

    "encodeFixed rejects odd totalDigits" {
        shouldThrow<IllegalArgumentException> { Bcd.encodeFixed("12", totalDigits = 3) }
    }

    "encodeFixed rejects non-positive totalDigits" {
        shouldThrow<IllegalArgumentException> { Bcd.encodeFixed("", totalDigits = 0) }
        shouldThrow<IllegalArgumentException> { Bcd.encodeFixed("", totalDigits = -2) }
    }

    "round-trip for even-length digits" {
        val digits = "1234567890"
        Bcd.decode(Bcd.encode(digits)) shouldBe digits
    }

    "round-trip for odd-length digits via expected length overload" {
        val digits = "12345"
        val encoded = Bcd.encode(digits, padOnRight = true)
        Bcd.decode(encoded, digits = digits.length) shouldBe digits
    }

    "property round-trip over random digit strings of any length" {
        val digitString = Arb.list(Arb.int(0..9), 0..24).map { it.joinToString("") }
        checkAll(digitString) { s ->
            // Using explicit-length decode avoids the F-padding ambiguity.
            Bcd.decode(Bcd.encode(s), digits = s.length) shouldBe s
        }
    }
})
