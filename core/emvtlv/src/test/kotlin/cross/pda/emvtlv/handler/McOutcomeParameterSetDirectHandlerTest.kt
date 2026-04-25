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

class McOutcomeParameterSetDirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    // Sample (kernel 2 'Approved Online' outcome):
    //   Status=0x03 (Online Request), Start=0x00 (A),
    //   OnlineResp=0x0F (N/A), CVM=0x02 (Online PIN),
    //   Byte5=0xF0 -> high nibble 0x0F (Alt Interface N/A), low nibble 0 (no flags).
    "happy path: online request, alt-interface N/A" {
        val out = McOutcomeParameterSetDirectHandler.interpret(h("03 00 0F 02 F0"), lookups)
        out shouldContain "Status: 3 (Online Request)"
        out shouldContain "Start: 0 (A)"
        out shouldContain "Online Response Data: 15 (N/A)"
        out shouldContain "CVM: 2 (Online PIN)"
        out shouldContain "Alternate Interface: 15 (N/A)"
        out shouldContain "(none set)"
        out shouldNotContain "Extra:"
    }

    // Boundary: 6+ bytes -> trailing bytes appear as Extra hex.
    "extra bytes beyond byte5 surface as Extra" {
        val out = McOutcomeParameterSetDirectHandler.interpret(
            h("01 02 0F 03 F4 AA BB"),
            lookups,
        )
        out shouldContain "Extra: AABB"
    }

    "below 5 bytes yields Length error" {
        McOutcomeParameterSetDirectHandler.interpret(ByteArray(4), lookups) shouldContain "Length error"
    }
})
