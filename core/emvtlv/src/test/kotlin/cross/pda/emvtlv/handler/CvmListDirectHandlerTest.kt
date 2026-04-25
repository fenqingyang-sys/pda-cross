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

class CvmListDirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    // Sample (EMV Book 3 §10.5):
    //   Amount X = 1000 (0x000003E8), Amount Y = 5000 (0x00001388)
    //   Rule 1: byte1=0x42 (apply next on fail, CVM=2 'Online PIN'),
    //           byte2=0x03 ('If terminal supports CVM')
    //   Rule 2: byte1=0x1F (no chain, CVM=0x1F 'No CVM required'),
    //           byte2=0x00 ('Always')
    "happy path renders amounts and two rules" {
        val out = CvmListDirectHandler.interpret(
            h("00 00 03 E8 00 00 13 88 42 03 1F 00"),
            lookups,
        )
        out shouldContain "Amount X: 1000"
        out shouldContain "Amount Y: 5000"
        out shouldContain "Rule 1: CVM=2 (Enciphered PIN verified online)"
        out shouldContain "Cond=3 (If terminal supports the CVM)"
        out shouldContain "Apply succeeding CV rule"
        out shouldContain "Rule 2: CVM=31 (No CVM required)"
        out shouldContain "Fail cardholder verification"
    }

    "minimum 8 bytes (just amounts, no rules) is accepted" {
        val out = CvmListDirectHandler.interpret(h("00 00 00 00 00 00 00 00"), lookups)
        out shouldContain "Amount X: 0"
        out shouldContain "Amount Y: 0"
    }

    "length below 8 yields Length error" {
        CvmListDirectHandler.interpret(ByteArray(7), lookups) shouldContain "Length error"
    }

    "odd rules region (9 bytes total) yields Length error" {
        CvmListDirectHandler.interpret(ByteArray(9), lookups) shouldContain "Length error"
    }
})
