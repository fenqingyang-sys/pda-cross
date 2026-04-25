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

class McUiRequestDataDirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    // Sample (M/Chip UI Request after approval):
    //   MsgId=0x03 (Approved), Status=0x04 (Card Read Successfully),
    //   HoldTime=00 00 0D, Language="en" + 0x00 padding (6 bytes),
    //   ValueQualifier=0x01 (Amount), Value=000000001000, Currency=0840 (USD).
    "happy path renders all 22-byte fields" {
        val out = McUiRequestDataDirectHandler.interpret(
            h("03 04 00 00 0D 65 6E 00 00 00 00 00 00 01 00 00 00 00 10 00 08 40"),
            lookups,
        )
        out shouldContain "Message Identifier: 3 (Approved)"
        out shouldContain "Status: 4 (Card Read Successfully)"
        out shouldContain "Hold Time: 00:00:0D"
        out shouldContain "Language Preference: \"en\""
        out shouldContain "Value Qualifier: 1 (Amount)"
        out shouldContain "Value: 000000001000"
        out shouldContain "Currency Code: 0840"
    }

    // Boundary: language preference fully populated 8 ASCII chars (no NUL pad).
    "fully populated language preference" {
        val out = McUiRequestDataDirectHandler.interpret(
            h("FF 00 00 00 00 65 6E 65 73 66 72 64 00 00 00 00 00 00 00 00 00 00"),
            lookups,
        )
        out shouldContain "Language Preference: \"enesfrd\""
    }

    "wrong length yields Length error" {
        McUiRequestDataDirectHandler.interpret(ByteArray(21), lookups) shouldContain "Length error"
        McUiRequestDataDirectHandler.interpret(ByteArray(23), lookups) shouldContain "Length error"
    }
})
