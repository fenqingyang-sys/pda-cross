package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

private fun h(s: String): ByteArray {
    val clean = s.replace(" ", "").replace("\n", "")
    return ByteArray(clean.length / 2) { i ->
        clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}

class AflDirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    "single entry 10 01 03 02 -> SFI=2 first=1 last=3 offline=2" {
        val afl = AflDirectHandler.decode(h("10 01 03 02"))
        afl.entries shouldHaveSize 1
        val e = afl.entries[0]
        e.sfi shouldBe 2
        e.firstRecord shouldBe 1
        e.lastRecord shouldBe 3
        e.offlineAuthRecords shouldBe 2
    }

    "two entries parsed" {
        val afl = AflDirectHandler.decode(h("10 01 03 02 18 01 01 00"))
        afl.entries shouldHaveSize 2
        afl.entries[0].sfi shouldBe 2
        afl.entries[1].sfi shouldBe 3
        afl.entries[1].firstRecord shouldBe 1
        afl.entries[1].lastRecord shouldBe 1
        afl.entries[1].offlineAuthRecords shouldBe 0
    }

    "zero-length input -> empty entries" {
        val afl = AflDirectHandler.decode(ByteArray(0))
        afl.entries.shouldBeEmpty()
    }

    "3 bytes (not multiple of 4) reported via interpret() with Length error" {
        AflDirectHandler.interpret(ByteArray(3), lookups) shouldContain "Length error"
    }

    "decode rejects 3-byte input with IllegalArgumentException" {
        shouldThrow<IllegalArgumentException> {
            AflDirectHandler.decode(ByteArray(3))
        }
    }

    "first > last -> Malformed (decode throws / interpret returns string)" {
        shouldThrow<IllegalArgumentException> {
            AflDirectHandler.decode(h("10 05 03 00"))
        }
        AflDirectHandler.interpret(h("10 05 03 00"), lookups) shouldContain "AFL malformed"
    }

    "SFI=0 rejected (RFU)" {
        shouldThrow<IllegalArgumentException> {
            AflDirectHandler.decode(h("00 01 01 00"))
        }
    }

    "SFI=31 rejected (out of range)" {
        shouldThrow<IllegalArgumentException> {
            AflDirectHandler.decode(h("F8 01 01 00"))
        }
    }

    "low 3 bits of first byte must be 000" {
        shouldThrow<IllegalArgumentException> {
            AflDirectHandler.decode(h("11 01 01 00"))
        }
    }

    "offlineAuthRecords greater than record span -> Malformed" {
        shouldThrow<IllegalArgumentException> {
            AflDirectHandler.decode(h("10 01 03 05"))
        }
    }

    "interpret renders entries with SFI labels" {
        val out = AflDirectHandler.interpret(h("10 01 03 02"), lookups)
        out shouldContain "AFL"
        out shouldContain "SFI=2"
        out shouldContain "records 1..3"
    }
})
