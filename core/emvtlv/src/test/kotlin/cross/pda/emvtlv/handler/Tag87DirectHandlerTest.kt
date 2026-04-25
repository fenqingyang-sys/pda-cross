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

class Tag87DirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    "0x01 -> may be selected, priority 1 highest" {
        val out = Tag87DirectHandler.interpret(h("01"), lookups)
        out shouldContain "may be selected without confirmation"
        out shouldContain "Priority: 1"
        out shouldContain "1 = highest"
    }

    "0x80 -> requires confirmation, no priority assigned" {
        val out = Tag87DirectHandler.interpret(h("80"), lookups)
        out shouldContain "may not be selected without confirmation"
        out shouldContain "Priority: 0"
        out shouldContain "No priority assigned"
    }

    "0x8F -> requires confirmation, priority 15" {
        val out = Tag87DirectHandler.interpret(h("8F"), lookups)
        out shouldContain "may not be selected"
        out shouldContain "Priority: 15"
    }

    "wrong length -> Length error" {
        Tag87DirectHandler.interpret(byteArrayOf(), lookups) shouldContain "Length error"
        Tag87DirectHandler.interpret(byteArrayOf(0, 0), lookups) shouldContain "Length error"
    }
})
