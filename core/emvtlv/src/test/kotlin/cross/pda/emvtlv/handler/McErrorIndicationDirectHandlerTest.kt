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

class McErrorIndicationDirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    // Sample (kernel 2 spec, "all OK" terminal record):
    //   L1=0, L2=0, L3=0, SW12=0x9000, MsgOnError=0xFF (N/A).
    "happy path: all OK with SW12=9000, MsgOnError=N/A" {
        val out = McErrorIndicationDirectHandler.interpret(h("00 00 00 90 00 FF"), lookups)
        out shouldContain "L1: 0 (OK)"
        out shouldContain "L2: 0 (OK)"
        out shouldContain "L3: 0 (OK)"
        out shouldContain "SW12: 9000"
        out shouldContain "Msg On Error: 255 (N/A)"
    }

    // Boundary: real error path -> L1 timeout, SW12=6A82, MsgOnError=Try Again.
    "error path: L1=Timeout, MsgOnError=Try Again" {
        val out = McErrorIndicationDirectHandler.interpret(h("01 00 00 6A 82 21"), lookups)
        out shouldContain "L1: 1 (Timeout Error)"
        out shouldContain "SW12: 6A82"
        out shouldContain "Msg On Error: 33 (Try Again)"
    }

    "wrong length yields Length error" {
        McErrorIndicationDirectHandler.interpret(ByteArray(5), lookups) shouldContain "Length error"
        McErrorIndicationDirectHandler.interpret(ByteArray(7), lookups) shouldContain "Length error"
    }
})
