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

class IssuerScriptResultsDirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    // Sample: two 5-byte groups.
    //   group1: byte1=0x21 -> result=2 'successful', seq=1; scriptId=AABBCCDD
    //   group2: byte1=0x10 -> result=1 'failed',     seq=0 'Not specified'; scriptId=11223344
    "two groups parsed with result + seq + scriptId" {
        val out = IssuerScriptResultsDirectHandler.interpret(
            h("21 AA BB CC DD 10 11 22 33 44"),
            lookups,
        )
        out shouldContain "Group 1: result=2 (Script processing successful), seq=1, scriptId=AABBCCDD"
        out shouldContain "Group 2: result=1 (Script processing failed), seq=Not specified, scriptId=11223344"
    }

    // Boundary: a single 5-byte group with all-zero is the smallest valid input.
    "single group all zeros" {
        val out = IssuerScriptResultsDirectHandler.interpret(h("00 00 00 00 00"), lookups)
        out shouldContain "result=0 (Script not performed)"
        out shouldContain "scriptId=00000000"
    }

    "non-multiple-of-5 yields Length error" {
        IssuerScriptResultsDirectHandler.interpret(ByteArray(7), lookups) shouldContain "Length error"
    }

    "empty value yields Length error" {
        IssuerScriptResultsDirectHandler.interpret(ByteArray(0), lookups) shouldContain "Length error"
    }
})
