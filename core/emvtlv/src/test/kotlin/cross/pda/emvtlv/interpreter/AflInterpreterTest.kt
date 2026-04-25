package cross.pda.emvtlv.interpreter

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe

private fun h(s: String): ByteArray {
    val clean = s.replace(" ", "").replace("\n", "")
    return ByteArray(clean.length / 2) { i ->
        clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}

class AflInterpreterTest : StringSpec({

    "single entry 10 01 03 02 -> SFI=2 first=1 last=3 offline=2" {
        val afl = AflInterpreter.decode(h("10 01 03 02"))
        afl.entries shouldHaveSize 1
        val e = afl.entries[0]
        e.sfi shouldBe 2
        e.firstRecord shouldBe 1
        e.lastRecord shouldBe 3
        e.offlineAuthRecords shouldBe 2
    }

    "two entries parsed" {
        val afl = AflInterpreter.decode(h("10 01 03 02 18 01 01 00"))
        afl.entries shouldHaveSize 2
        afl.entries[0].sfi shouldBe 2
        afl.entries[1].sfi shouldBe 3
        afl.entries[1].firstRecord shouldBe 1
        afl.entries[1].lastRecord shouldBe 1
        afl.entries[1].offlineAuthRecords shouldBe 0
    }

    "zero-length input -> empty entries" {
        val afl = AflInterpreter.decode(ByteArray(0))
        afl.entries.shouldBeEmpty()
    }

    "3 bytes (not multiple of 4) -> WrongLength" {
        shouldThrow<InterpretException.WrongLength> {
            AflInterpreter.decode(ByteArray(3))
        }
    }

    "first > last -> Malformed" {
        shouldThrow<InterpretException.Malformed> {
            AflInterpreter.decode(h("10 05 03 00"))
        }
    }

    "SFI=0 rejected as Malformed (RFU)" {
        shouldThrow<InterpretException.Malformed> {
            AflInterpreter.decode(h("00 01 01 00"))
        }
    }

    "SFI=31 rejected as Malformed (out of range)" {
        shouldThrow<InterpretException.Malformed> {
            // 0xF8 = 11111000 -> SFI = 31
            AflInterpreter.decode(h("F8 01 01 00"))
        }
    }

    "low 3 bits of first byte must be 000" {
        shouldThrow<InterpretException.Malformed> {
            // 0x11 = 00010001 -> SFI=2 but low bits not zero
            AflInterpreter.decode(h("11 01 01 00"))
        }
    }

    "offlineAuthRecords greater than record span -> Malformed" {
        shouldThrow<InterpretException.Malformed> {
            // span = 3-1+1 = 3; offline = 5 exceeds it
            AflInterpreter.decode(h("10 01 03 05"))
        }
    }
})
