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

class Amex9F71DirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    "0x01 00 02 -> Performed / Not Required / Successful" {
        val out = Amex9F71DirectHandler.interpret(h("01 00 02"), lookups)
        out shouldContain "AMEX Mobile CVM Results"
        out shouldContain "Performed"
        out shouldContain "Not Required"
        out shouldContain "Successful"
    }

    "0x3F 03 03 -> No CVM Performed / Terminal Required CVM / Blocked" {
        val out = Amex9F71DirectHandler.interpret(h("3F 03 03"), lookups)
        out shouldContain "No CVM Performed"
        out shouldContain "Terminal Required CVM"
        out shouldContain "Blocked"
    }

    "unknown byte values fall through to placeholder text" {
        val out = Amex9F71DirectHandler.interpret(h("AA AA AA"), lookups)
        // Bytes are still echoed in hex so the user can see the raw values.
        out shouldContain "Byte1 (CVM Performed): 0xAA"
        out shouldContain "Byte2 (CVM Required): 0xAA"
        out shouldContain "Byte3 (CVM Result): 0xAA"
    }

    "wrong length -> Length error" {
        Amex9F71DirectHandler.interpret(byteArrayOf(), lookups) shouldContain "Length error"
        Amex9F71DirectHandler.interpret(h("01 00"), lookups) shouldContain "Length error"
        Amex9F71DirectHandler.interpret(h("01 00 02 03"), lookups) shouldContain "Length error"
    }
})
