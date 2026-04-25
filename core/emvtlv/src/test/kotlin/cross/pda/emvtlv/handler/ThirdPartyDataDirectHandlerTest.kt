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

class ThirdPartyDataDirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    // Sample: bytes 1-2 = 0x0348 -> binary 840 (ISO 3166 numeric for US),
    // uniqueId=0001, deviceType=0002, plus 2 bytes proprietary 0xCAFE.
    // Note: per spec the country code field is a binary integer, NOT BCD.
    "happy path renders country/uniqueId/device/proprietary" {
        val out = ThirdPartyDataDirectHandler.interpret(
            h("03 48 00 01 00 02 CA FE"),
            lookups,
        )
        out shouldContain "Country Code: 0840"
        out shouldContain "Unique Identifier: 0001"
        out shouldContain "Device Type: 0002"
        out shouldContain "Proprietary: CAFE"
    }

    // Boundary: minimum 6 bytes (no proprietary section). 0x0056 = 86 -> "0086".
    "minimum 6 bytes omits Proprietary line" {
        val out = ThirdPartyDataDirectHandler.interpret(h("00 56 00 02 00 03"), lookups)
        out shouldContain "Country Code: 0086"
        out shouldNotContain "Proprietary"
    }

    "below minimum 6 bytes yields Length error" {
        ThirdPartyDataDirectHandler.interpret(ByteArray(5), lookups) shouldContain "Length error"
    }
})
