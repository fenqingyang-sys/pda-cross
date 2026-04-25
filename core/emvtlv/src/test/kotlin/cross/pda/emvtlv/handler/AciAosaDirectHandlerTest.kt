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

class AciAosaDirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    // Sample (kernel 2 reference): byte1=0x01 (ACI ver 0 + DSV 1),
    //   byte2=0x07 (field-off=true, balance=true, CDA-over-arqc bit=true),
    //   byte3=0x01 (SDS Scheme '32 bytes').
    "happy path: ACI v0 DSV1, all byte2 flags, SDS 32B" {
        val out = AciAosaDirectHandler.interpret(h("01 07 01"), lookups)
        out shouldContain "ACI Version: 0 (Version 0)"
        out shouldContain "Data Storage Version: 1 (Versoin 1)"
        out shouldContain "Field-off detection supported: true"
        out shouldContain "Balance reading supported: true"
        out shouldContain "CDA Supported Over TC, ARQC and AAC"
        out shouldContain "SDS Scheme Indicator: 1 (All 10 tags 32 bytes)"
    }

    // Boundary: byte2=0x00 -> CDA "As in EMV" branch + all flags false.
    "byte2 zero renders CDA As in EMV and false flags" {
        val out = AciAosaDirectHandler.interpret(h("00 00 00"), lookups)
        out shouldContain "CDA Supported As in EMV"
        out shouldContain "Field-off detection supported: false"
        out shouldContain "Balance reading supported: false"
    }

    "wrong length yields Length error" {
        AciAosaDirectHandler.interpret(ByteArray(2), lookups) shouldContain "Length error"
        AciAosaDirectHandler.interpret(ByteArray(4), lookups) shouldContain "Length error"
    }
})
