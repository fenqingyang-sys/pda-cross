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

class Jcb9F60DirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    "0x00 -> code 0, no RFU" {
        val out = Jcb9F60DirectHandler.interpret(h("00"), lookups)
        out shouldContain "JCB Issuer Update Parameter"
        out shouldContain "Issuer Update is not expected"
        out shouldNotContain "RFU set"
    }

    "0x01 -> code 1 (card kept in field)" {
        val out = Jcb9F60DirectHandler.interpret(h("01"), lookups)
        out shouldContain "card shall be kept in RF field"
    }

    "0xFC -> RFU bits set, code 0 lookup still rendered" {
        val out = Jcb9F60DirectHandler.interpret(h("FC"), lookups)
        out shouldContain "Bits 8-3 RFU set: 0xFC"
        out shouldContain "Bits 2-1: 0"
    }

    "wrong length -> Length error" {
        Jcb9F60DirectHandler.interpret(byteArrayOf(), lookups) shouldContain "Length error"
        Jcb9F60DirectHandler.interpret(h("00 00"), lookups) shouldContain "Length error"
    }
})
