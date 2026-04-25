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

class LogEntryDirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    "happy path 0B 0A -> SFI=0B max records 10" {
        val out = LogEntryDirectHandler.interpret(h("0B 0A"), lookups)
        out shouldContain "Log Entry"
        out shouldContain "SFI = 0B"
        out shouldContain "Maximum number of records: 10"
    }

    "max byte values 0xFF FF -> SFI=FF, max=255" {
        val out = LogEntryDirectHandler.interpret(h("FF FF"), lookups)
        out shouldContain "SFI = FF"
        out shouldContain "Maximum number of records: 255"
    }

    "wrong length 1 byte -> Length error" {
        LogEntryDirectHandler.interpret(h("0B"), lookups) shouldContain "Length error"
    }

    "wrong length 3 bytes -> Length error" {
        LogEntryDirectHandler.interpret(h("0B 0A 00"), lookups) shouldContain "Length error"
    }

    "empty value -> Length error" {
        LogEntryDirectHandler.interpret(byteArrayOf(), lookups) shouldContain "Length error"
    }
})
