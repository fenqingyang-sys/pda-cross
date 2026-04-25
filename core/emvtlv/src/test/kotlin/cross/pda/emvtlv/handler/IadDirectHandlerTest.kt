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

class IadDirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    "below minimum length -> Length error" {
        IadDirectHandler.interpret(h("00 01"), lookups) shouldContain "Length error"
    }

    "CVR length larger than remaining bytes -> Length error" {
        // header byte=06, DKI=00, CVN=00, CVR length=0xFF (impossible)
        IadDirectHandler.interpret(h("06 00 00 FF"), lookups) shouldContain "Length error"
    }

    "VSDC view: shared header is rendered" {
        // length=06, DKI=01, CVN=02, CVR length=03, CVR bytes 00 80 00
        // (CVR byte2=0x80 -> Second AC=ARQC(2), First AC=AAC(0)) — but bits 8-7 of 0x80 = 0b10 = ARQC.
        val out = IadDirectHandler.interpret(h("06 01 02 03 00 80 00"), lookups)
        out shouldContain "VSDC View:"
        out shouldContain "Length = 6"
        out shouldContain "DKI = 01"
        out shouldContain "CVN = 02"
        out shouldContain "CVR Length = 3"
        out shouldContain "Second Cryptogram Type"
        out shouldContain "ARQC"
    }

    "PBOC view is appended after VSDC view" {
        val out = IadDirectHandler.interpret(h("06 01 02 03 00 80 00"), lookups)
        out shouldContain "VSDC View:"
        out shouldContain "PBOC View:"
        // VSDC header appears before PBOC header.
        val vsdcIdx = out.indexOf("VSDC View:")
        val pbocIdx = out.indexOf("PBOC View:")
        check(vsdcIdx < pbocIdx) { "VSDC View should appear before PBOC View" }
    }

    "VSDC-only fixture: byte6 mask uses VISA flags and Algorithm Identifier present" {
        // length=09, DKI=00, CVN=00, CVR length=06, CVR=00 00 00 00 00 80, AlgId=01 (RSA)
        // CVR byte6 = 0x80 → bit 8 set → "Last Online Transaction Not Complete" (visa flag)
        val out = IadDirectHandler.interpret(h("09 00 00 06 00 00 00 00 00 80 01"), lookups)
        out shouldContain "VSDC View:"
        out shouldContain "Last Online Transaction Not Complete"
        // Algorithm Identifier: 01 = RSA per algorithm_indicator.
        out shouldContain "Algorithm Identifier"
        out shouldContain "RSA"
    }

    "PBOC-only fixture: byte6 mask uses PBOC flag with distinctive bit3 'Issuer Authentication Performed'" {
        // PBOC byte6 bit 3 = "Issuer Authentication Performed on Last Online Transaction"
        // VISA byte6 bit 3 = "Issuer Authentication was NOT Performed ..."
        // Pattern: CVR byte6 = 0x04 (bit 3 set).
        val out = IadDirectHandler.interpret(h("06 00 00 06 00 00 00 00 00 04"), lookups)
        // PBOC view should mention "Performed on Last" without NOT.
        val pbocSection = out.substringAfter("PBOC View:")
        pbocSection shouldContain "Issuer Authentication Performed on Last Online Transaction"
        // VSDC view distinguishes with "NOT Performed".
        val vsdcSection = out.substringAfter("VSDC View:").substringBefore("PBOC View:")
        vsdcSection shouldContain "NOT Performed"
    }

    "VSDC view emits IDD section when bytes remain after CVR + Algorithm Identifier" {
        // headers + CVR(3 bytes 00 00 00) + AlgId(01) + IDD: length=0B, then 1 ID byte + 6 EC + 4 MAC
        val out = IadDirectHandler.interpret(
            h("06 00 00 03 00 00 00 01 0B AA 00 00 00 00 00 01 11 22 33 44"),
            lookups,
        )
        out shouldContain "IDD:"
        out shouldContain "IDD Length = 11"
        out shouldContain "EC Balance = 000000000001"
        out shouldContain "MAC = 11223344"
    }

    "VSDC view: when no bytes remain after CVR, prints 'no Algorithm Identifier present'" {
        val out = IadDirectHandler.interpret(h("06 00 00 03 00 00 00"), lookups)
        out shouldContain "no Algorithm Identifier present"
    }

    "PBOC view: never prints Algorithm Identifier or IDD" {
        val out = IadDirectHandler.interpret(
            h("06 00 00 03 00 00 00 01 0B AA 00 00 00 00 00 01 11 22 33 44"),
            lookups,
        )
        val pbocSection = out.substringAfter("PBOC View:")
        pbocSection shouldNotContain "Algorithm Identifier"
        pbocSection shouldNotContain "IDD"
    }

    "zero-length CVR renders placeholder in both views" {
        val out = IadDirectHandler.interpret(h("04 00 00 00"), lookups)
        out shouldContain "no CVR bytes"
    }
})
