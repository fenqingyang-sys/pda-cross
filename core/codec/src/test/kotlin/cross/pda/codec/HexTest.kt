package cross.pda.codec

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.byte
import io.kotest.property.arbitrary.byteArray
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll

class HexTest : StringSpec({

    "encode empty is empty string" {
        Hex.encode(byteArrayOf()) shouldBe ""
    }

    "encode uppercase by default" {
        Hex.encode(byteArrayOf(0x00, 0x01, 0x02, 0xFF.toByte())) shouldBe "000102FF"
    }

    "encode lowercase when requested" {
        Hex.encode(byteArrayOf(0xAB.toByte(), 0xCD.toByte()), uppercase = false) shouldBe "abcd"
    }

    "decode empty is empty bytes" {
        Hex.decode("") shouldBe byteArrayOf()
    }

    "decode is case insensitive" {
        Hex.decode("aBcDeF") shouldBe byteArrayOf(0xAB.toByte(), 0xCD.toByte(), 0xEF.toByte())
    }

    "decode strips whitespace and common separators" {
        Hex.decode("AB CD") shouldBe byteArrayOf(0xAB.toByte(), 0xCD.toByte())
        Hex.decode("AB-CD-EF") shouldBe byteArrayOf(0xAB.toByte(), 0xCD.toByte(), 0xEF.toByte())
        Hex.decode("AB:CD:EF") shouldBe byteArrayOf(0xAB.toByte(), 0xCD.toByte(), 0xEF.toByte())
        Hex.decode("  AB\nCD\tEF  ") shouldBe byteArrayOf(0xAB.toByte(), 0xCD.toByte(), 0xEF.toByte())
    }

    "decode rejects odd length after strip" {
        shouldThrow<IllegalArgumentException> { Hex.decode("ABC") }
    }

    "decode rejects non-hex characters" {
        shouldThrow<IllegalArgumentException> { Hex.decode("AG") }
        shouldThrow<IllegalArgumentException> { Hex.decode("XX") }
    }

    "round-trip encode/decode preserves data" {
        checkAll(Arb.byteArray(Arb.int(0..128), Arb.byte())) { bytes ->
            Hex.decode(Hex.encode(bytes)) shouldBe bytes
        }
    }
})
