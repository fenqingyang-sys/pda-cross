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

class AmexCardInterfaceDirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    // Sample: byte1=0x60 -> bit7 'Physical Magnetic Stripe' + bit6 'Contact EMV';
    //         byte2=0x80 -> high-nibble bit8 'Delayed authorisation usage info';
    //         byte2 low nibble = 0.
    "happy path renders byte1 + byte2 high nibble flags" {
        val out = AmexCardInterfaceDirectHandler.interpret(h("60 80"), lookups)
        out shouldContain "Physical Magnetic Stripe Supported"
        out shouldContain "Contact EMV Interface Supported"
        out shouldContain "Delayed authorisation usage information present"
        out shouldContain "Byte2 low nibble: 0x0"
    }

    // Boundary: low nibble non-zero passes through unchanged.
    "byte2 low nibble passes through" {
        val out = AmexCardInterfaceDirectHandler.interpret(h("00 03"), lookups)
        out shouldContain "Byte2 low nibble: 0x3"
    }

    "wrong length yields Length error" {
        AmexCardInterfaceDirectHandler.interpret(ByteArray(1), lookups) shouldContain "Length error"
        AmexCardInterfaceDirectHandler.interpret(ByteArray(3), lookups) shouldContain "Length error"
    }
})
