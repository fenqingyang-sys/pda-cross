package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain

private fun h(s: String): ByteArray {
    val clean = s.replace(" ", "").replace("\n", "")
    return ByteArray(clean.length / 2) { i ->
        clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}

class McDsAcTypeDirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    "0x00 -> AAC, no RFU" {
        val out = McDsAcTypeDirectHandler.interpret(h("00"), lookups)
        out shouldContain "MC DS AC Type"
        out shouldContain "AAC"
        out shouldNotContain "RFU set"
    }

    "0x80 -> ARQC" {
        McDsAcTypeDirectHandler.interpret(h("80"), lookups) shouldContain "ARQC"
    }

    "0x40 -> TC" {
        McDsAcTypeDirectHandler.interpret(h("40"), lookups) shouldContain "TC"
    }

    "0x3F -> AAC + RFU bits 6-1 set" {
        val out = McDsAcTypeDirectHandler.interpret(h("3F"), lookups)
        out shouldContain "AAC"
        out shouldContain "Bits 6-1 RFU set: 0x3F"
    }

    "wrong length -> Length error" {
        McDsAcTypeDirectHandler.interpret(byteArrayOf(), lookups) shouldContain "Length error"
        McDsAcTypeDirectHandler.interpret(h("00 00"), lookups) shouldContain "Length error"
    }
})
