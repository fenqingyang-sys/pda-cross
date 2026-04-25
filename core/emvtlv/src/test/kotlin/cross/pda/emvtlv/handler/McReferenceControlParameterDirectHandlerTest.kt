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

class McReferenceControlParameterDirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    "0x00 -> AAC, CDA Not Requested, no RFU" {
        val out = McReferenceControlParameterDirectHandler.interpret(h("00"), lookups)
        out shouldContain "MC Reference Control Parameter"
        out shouldContain "AAC"
        out shouldContain "CDA Signature Not Requested"
        out shouldNotContain "RFU bits set"
    }

    "0x90 -> ARQC, CDA Signature Requested" {
        val out = McReferenceControlParameterDirectHandler.interpret(h("90"), lookups)
        out shouldContain "ARQC"
        out shouldContain "CDA Signature Requested"
    }

    "0x50 -> TC, CDA Requested" {
        val out = McReferenceControlParameterDirectHandler.interpret(h("50"), lookups)
        out shouldContain "TC"
        out shouldContain "CDA Signature Requested"
    }

    "0x2F -> RFU bits set" {
        val out = McReferenceControlParameterDirectHandler.interpret(h("2F"), lookups)
        out shouldContain "AAC"
        out shouldContain "CDA Signature Not Requested"
        out shouldContain "RFU bits set: 0x2F"
    }

    "wrong length -> Length error" {
        McReferenceControlParameterDirectHandler.interpret(byteArrayOf(), lookups) shouldContain "Length error"
        McReferenceControlParameterDirectHandler.interpret(h("00 00"), lookups) shouldContain "Length error"
    }
})
