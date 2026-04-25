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

class PciiDirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    // Sample (M/Chip Advance): version=0x01, byte2=0x11 -> bit 5 'Offline PIN
    // verification successful' + bit 1 'PIN required'; byte3=0x00 RFU.
    "happy path renders version, set bits, RFU" {
        val out = PciiDirectHandler.interpret(h("01 11 00"), lookups)
        out shouldContain "Version Number: 1"
        out shouldContain "Offline PIN verification successful"
        out shouldContain "PIN required"
        out shouldContain "Byte3 RFU: 0x00"
    }

    // Boundary: byte2 = 0x00 means no flags set.
    "no flags renders (none)" {
        val out = PciiDirectHandler.interpret(h("00 00 00"), lookups)
        out shouldContain "(none)"
    }

    "wrong length yields Length error" {
        PciiDirectHandler.interpret(ByteArray(2), lookups) shouldContain "Length error"
        PciiDirectHandler.interpret(ByteArray(4), lookups) shouldContain "Length error"
    }
})
