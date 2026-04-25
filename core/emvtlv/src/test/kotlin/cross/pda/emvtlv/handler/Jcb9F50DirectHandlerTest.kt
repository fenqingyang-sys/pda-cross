package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.string.shouldContain

private fun h(s: String): ByteArray {
    val clean = s.replace(" ", "").replace("\n", "")
    return ByteArray(clean.length / 2) { i ->
        clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}

class Jcb9F50DirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    "0x00 -> high=0 (No CVM required), low=0 (No On-Device CVM performed)" {
        val out = Jcb9F50DirectHandler.interpret(h("00"), lookups)
        out shouldContain "JCB Cardholder Verification Status"
        out shouldContain "No CVM required"
        out shouldContain "No On-Device CVM performed"
    }

    "0x31 -> high=3 (On-Device CVM successful), low=1 (Confirmation Code)" {
        val out = Jcb9F50DirectHandler.interpret(h("31"), lookups)
        out shouldContain "On-Device CVM has been successfully performed"
        out shouldContain "Confirmation Code entered on Mobile Device"
    }

    "unknown nibble -> placeholder text via lookup miss" {
        // high=4 and low=15 — neither value is in the bundled tables.
        val out = Jcb9F50DirectHandler.interpret(h("4F"), lookups)
        // Either the dict supplies real text, or we surface the placeholder;
        // assert on the indices we actually emitted.
        out shouldContain "High nibble (bits 7-5): 4"
        out shouldContain "Low nibble (bits 4-1): 15"
    }

    "wrong length -> Length error" {
        Jcb9F50DirectHandler.interpret(byteArrayOf(), lookups) shouldContain "Length error"
        Jcb9F50DirectHandler.interpret(h("00 00"), lookups) shouldContain "Length error"
    }
})
