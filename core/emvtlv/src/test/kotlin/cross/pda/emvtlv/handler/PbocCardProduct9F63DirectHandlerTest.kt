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

class PbocCardProduct9F63DirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    "below minimum length -> Length error" {
        PbocCardProduct9F63DirectHandler.interpret(ByteArray(8), lookups) shouldContain "Length error"
    }

    "standard card path: byte 10 = 0x0A (product type 1, version 2) -> 'Standard Card'" {
        // BIN(8) + cap(0x81) + byte10=0x0A (product 0x01 << 3 | 0x02)
        // + byte11=0x00 (standard form code) + byte12=0x01 (manufacturer Huawei)
        // + byte13=0x80 (Device Password) + byte14=0xFF + bytes15-16=AA BB
        val v = h("00 11 22 33 44 55 66 77 81 0A 00 01 80 FF AA BB")
        val out = PbocCardProduct9F63DirectHandler.interpret(v, lookups)
        out shouldContain "PBOC Card Product Identification"
        out shouldContain "BIN: 0011223344556677"
        out shouldContain "Standard Card"
        out shouldContain "Version: 2"
        out shouldContain "Standard form 0x00"
        out shouldContain "Huawei"
        out shouldContain "Device Password"
        // Byte 9 = 0x81 -> bit 8 (Citizen Card) and bit 1 (Payment Cards) set
        out shouldContain "Citizen Card"
        out shouldContain "Payment Cards"
        // Standard card path must NOT print mobile sub-flags.
        out shouldNotContain "SE Participation"
    }

    "mobile/wearable path: byte 10 = 0x20 (product type 4, HCE) emits SE/Token/TEE/Cloud flags" {
        // byte10=0x20 -> productType = 0x20 >> 3 = 4 -> "Mobile Device Card Based On HCE Technology"
        // byte11=0x97 -> high nibble 0x9 (SE+Cloud), low nibble 0x7 (HCE form)
        val v = h("AA BB CC DD EE FF 00 11 00 20 97 00 00 FF AA BB")
        val out = PbocCardProduct9F63DirectHandler.interpret(v, lookups)
        out shouldContain "Mobile Device Card Based On HCE Technology"
        out shouldContain "HCE"
        out shouldContain "SE Participation: Yes"
        out shouldContain "Token Participation: No"
        out shouldContain "TEE Participation: No"
        out shouldContain "Cloud Participation: Yes"
    }

    "mobile/wearable path with form code 0x05 -> 'Full Phone'" {
        // byte10=0x10 -> product type = 2 (Innovative based on standard form)
        // byte11=0x05 -> low nibble 5 = Full Phone, no flags set
        val v = h("00 00 00 00 00 00 00 00 00 10 05 00 00 00 00 00")
        val out = PbocCardProduct9F63DirectHandler.interpret(v, lookups)
        out shouldContain "Innovative Card Based On Standard Card Form"
        out shouldContain "Full Phone"
        out shouldContain "SE Participation: No"
    }

    "byte 12 manufacturer high nibble RFU is ignored" {
        // byte12 high nibble F + low nibble 0 -> Apple
        val v = h("00 00 00 00 00 00 00 00 00 0A 00 F0 00 FF AA BB")
        val out = PbocCardProduct9F63DirectHandler.interpret(v, lookups)
        out shouldContain "Apple"
    }

    "13-byte minimum input still parses without trailing RFU lines" {
        val v = h("00 00 00 00 00 00 00 00 00 0A 00 00 00")
        val out = PbocCardProduct9F63DirectHandler.interpret(v, lookups)
        out shouldContain "PBOC Card Product Identification"
        out shouldNotContain "Byte 14"
        out shouldNotContain "Bytes 15-16"
    }
})
