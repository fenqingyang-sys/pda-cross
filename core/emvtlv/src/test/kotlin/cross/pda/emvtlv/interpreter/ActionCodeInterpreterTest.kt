package cross.pda.emvtlv.interpreter

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe

/** Hex string to ByteArray helper. */
private fun h(s: String): ByteArray {
    val clean = s.replace(" ", "").replace("\n", "")
    require(clean.length % 2 == 0) { "odd-length hex: $s" }
    return ByteArray(clean.length / 2) { i ->
        clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}

class ActionCodeInterpreterTest : StringSpec({

    "all-zero TVR emits every defined flag with set=false" {
        val decoded = ActionCodeInterpreter.decode(ByteArray(5))
        // All defined flags listed, none set.
        decoded.flags.forEach { it.set shouldBe false }
        // Sanity: we expect a known number of defined (non-RFU) bits.
        // Byte1: 7 (bits 8..2), Byte2: 5 (bits 8..4), Byte3: 6 (bits 8..3),
        // Byte4: 5 (bits 8..4), Byte5: 4 (bits 8..5) = 27 defined bits.
        decoded.flags shouldHaveSize 27
    }

    "byte 1 bit 8 set -> Offline data authentication was not performed" {
        val decoded = ActionCodeInterpreter.decode(h("80 00 00 00 00"))
        val setFlags = decoded.flags.filter { it.set }
        setFlags shouldHaveSize 1
        setFlags[0].byteIndex shouldBe 1
        setFlags[0].bitNumber shouldBe 8
        setFlags[0].name shouldBe "Offline data authentication was not performed"
    }

    "byte 2 bit 7 set -> Expired application" {
        val decoded = ActionCodeInterpreter.decode(h("00 40 00 00 00"))
        val setFlags = decoded.flags.filter { it.set }
        setFlags shouldHaveSize 1
        setFlags[0].byteIndex shouldBe 2
        setFlags[0].bitNumber shouldBe 7
        setFlags[0].name shouldBe "Expired application"
    }

    "byte 4 bit 4 set -> Merchant forced transaction online" {
        val decoded = ActionCodeInterpreter.decode(h("00 00 00 08 00"))
        val setFlags = decoded.flags.filter { it.set }
        setFlags shouldHaveSize 1
        setFlags[0].byteIndex shouldBe 4
        setFlags[0].bitNumber shouldBe 4
        setFlags[0].name shouldBe "Merchant forced transaction online"
    }

    "multiple bits set across bytes" {
        val decoded = ActionCodeInterpreter.decode(h("80 40 00 08 00"))
        val setFlags = decoded.flags.filter { it.set }
        setFlags shouldHaveSize 3
        setFlags.all { it.set } shouldBe true
    }

    "wrong length 4 bytes throws WrongLength" {
        val ex = shouldThrow<InterpretException.WrongLength> {
            ActionCodeInterpreter.decode(ByteArray(4))
        }
        ex.actual shouldBe 4
    }

    "wrong length 6 bytes throws WrongLength" {
        shouldThrow<InterpretException.WrongLength> {
            ActionCodeInterpreter.decode(ByteArray(6))
        }
    }

    "RFU bits are not listed in output" {
        // 0x01 = bit 1 of byte 1, which is RFU. Nothing should be reported.
        val decoded = ActionCodeInterpreter.decode(h("01 00 00 00 00"))
        decoded.flags.filter { it.set }.shouldBeEmpty()
    }

    "ActionCodeBits equals/hashCode uses structural equality on raw" {
        val a = ActionCodeInterpreter.decode(h("80 40 00 08 00"))
        val b = ActionCodeInterpreter.decode(h("80 40 00 08 00"))
        (a == b) shouldBe true
        a.hashCode() shouldBe b.hashCode()
    }
})
