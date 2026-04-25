package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain

class ArcDirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    // Sample: ASCII "Y1" = bytes 0x59 0x31 — the canonical offline-approved ARC.
    "Y1 renders code plus offline-approved label" {
        val out = ArcDirectHandler.interpret(byteArrayOf(0x59, 0x31), lookups)
        out shouldContain "\"Y1\""
        out shouldContain "Offline approved"
    }

    // Boundary: an issuer-supplied ARC "00" is not in the offline table -> no label.
    "00 renders raw code without parenthesised label" {
        val out = ArcDirectHandler.interpret(byteArrayOf(0x30, 0x30), lookups)
        out shouldContain "\"00\""
        out shouldNotContain "("
    }

    "wrong length surfaces Length error" {
        ArcDirectHandler.interpret(byteArrayOf(0x59), lookups) shouldContain "Length error"
        ArcDirectHandler.interpret(byteArrayOf(0x59, 0x31, 0x32), lookups) shouldContain "Length error"
    }
})
