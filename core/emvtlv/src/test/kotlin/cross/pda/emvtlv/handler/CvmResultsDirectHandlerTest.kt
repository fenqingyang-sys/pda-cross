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

class CvmResultsDirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    // Sample: byte1=0x02 (no chain, CVM=2 'Enciphered PIN verified online'),
    //         byte2=0x00 ('Always'), byte3=0x02 ('Successful')
    "happy path renders rule + successful result" {
        val out = CvmResultsDirectHandler.interpret(h("02 00 02"), lookups)
        out shouldContain "CVM=2 (Enciphered PIN verified online)"
        out shouldContain "Cond=0 (Always)"
        out shouldContain "Result: 2 (Successful)"
    }

    // Boundary: result code 0x00 is not in the lookup table (only 1 and 2 exist).
    "unknown result code renders Unknown" {
        val out = CvmResultsDirectHandler.interpret(h("02 00 00"), lookups)
        out shouldContain "Result: 0 (Unknown)"
    }

    "wrong length yields Length error" {
        CvmResultsDirectHandler.interpret(ByteArray(2), lookups) shouldContain "Length error"
        CvmResultsDirectHandler.interpret(ByteArray(4), lookups) shouldContain "Length error"
    }
})
