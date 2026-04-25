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

class MagStripeCvmCapabilityDirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    "0x00 -> No CVM, no RFU" {
        val out = MagStripeCvmCapabilityDirectHandler.interpret(h("00"), lookups)
        out shouldContain "Mag-stripe CVM Capability"
        out shouldContain "No CVM"
        out shouldNotContain "RFU"
    }

    "0x10 -> Obtain Signature" {
        MagStripeCvmCapabilityDirectHandler.interpret(h("10"), lookups) shouldContain "Obtain Signature"
    }

    "0x20 -> Online PIN" {
        MagStripeCvmCapabilityDirectHandler.interpret(h("20"), lookups) shouldContain "Online PIN"
    }

    "0xF0 -> N/A" {
        MagStripeCvmCapabilityDirectHandler.interpret(h("F0"), lookups) shouldContain "N/A"
    }

    "0x0F -> low nibble RFU set, high=0 (No CVM)" {
        val out = MagStripeCvmCapabilityDirectHandler.interpret(h("0F"), lookups)
        out shouldContain "No CVM"
        out shouldContain "Low nibble RFU set: 0xF"
    }

    "wrong length -> Length error" {
        MagStripeCvmCapabilityDirectHandler.interpret(byteArrayOf(), lookups) shouldContain "Length error"
        MagStripeCvmCapabilityDirectHandler.interpret(h("00 00"), lookups) shouldContain "Length error"
    }
})
