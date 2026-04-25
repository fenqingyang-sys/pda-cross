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

class KernelIdentifierDirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    // Sample: 0x02 -> kernel-type=0 (international), short ID=2 (Kernel 2 - Mastercard).
    "1-byte international kernel" {
        val out = KernelIdentifierDirectHandler.interpret(h("02"), lookups)
        out shouldContain "Kernel ID Type: 0 (An international kernel"
        out shouldContain "Short Kernel ID: 2"
        out shouldNotContain "Extended Kernel ID"
    }

    // Sample: 3-byte form.
    //   byte1=0x82 -> type=2 (domestic EMVCo), short=2; bytes 2-3 = 0xAA 0xBB.
    "3-byte domestic EMVCo form renders extended id" {
        val out = KernelIdentifierDirectHandler.interpret(h("82 AA BB"), lookups)
        out shouldContain "Kernel ID Type: 2"
        out shouldContain "Short Kernel ID: 2"
        out shouldContain "Extended Kernel ID: AABB"
        out shouldNotContain "RFU"
    }

    // Boundary: max length 8 bytes -> RFU section appears.
    "8 bytes -> 5 RFU bytes appended" {
        val out = KernelIdentifierDirectHandler.interpret(
            h("C2 11 22 33 44 55 66 77"),
            lookups,
        )
        out shouldContain "Kernel ID Type: 3"
        out shouldContain "Extended Kernel ID: 1122"
        out shouldContain "RFU: 3344556677"
    }

    "length 2 is rejected" {
        KernelIdentifierDirectHandler.interpret(ByteArray(2), lookups) shouldContain "Length error"
    }

    "length 9 is rejected" {
        KernelIdentifierDirectHandler.interpret(ByteArray(9), lookups) shouldContain "Length error"
    }

    "empty value is rejected" {
        KernelIdentifierDirectHandler.interpret(ByteArray(0), lookups) shouldContain "Length error"
    }
})
