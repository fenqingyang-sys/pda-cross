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

class PhoneMessageTable9F8131DirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    "non-multiple of 8 -> Length error" {
        PhoneMessageTable9F8131DirectHandler.interpret(ByteArray(7), lookups) shouldContain "Length error"
        PhoneMessageTable9F8131DirectHandler.interpret(ByteArray(15), lookups) shouldContain "Length error"
    }

    "empty input -> 'no entries' placeholder" {
        val out = PhoneMessageTable9F8131DirectHandler.interpret(ByteArray(0), lookups)
        out shouldContain "Phone Message Table"
        out shouldContain "no entries"
    }

    "single entry path: PCII Mask + Value + Message Identifier + Status decoded" {
        // Mask=AA BB CC, Value=11 22 33, MessageId=0x03 (Approved), Status=0x01 (Idle)
        val v = h("AA BB CC 11 22 33 03 01")
        val out = PhoneMessageTable9F8131DirectHandler.interpret(v, lookups)
        out shouldContain "Entry 1:"
        out shouldContain "PCII Mask = AABBCC"
        out shouldContain "PCII Value = 112233"
        out shouldContain "Message Identifier = Approved"
        out shouldContain "Status = Idle"
        out shouldNotContain "Entry 2:"
    }

    "multi-entry path: two 8-byte groups parsed independently" {
        // Entry 1: messageId=0x07 (Declined), status=0x04 (Card Read Successfully)
        // Entry 2: messageId=0xFF (N/A), status=0xFF (N/A)
        val v = h("00 00 00 00 00 00 07 04   FF FF FF FF FF FF FF FF")
        val out = PhoneMessageTable9F8131DirectHandler.interpret(v, lookups)
        out shouldContain "Entry 1:"
        out shouldContain "Entry 2:"
        // Entry 1 substring should contain Declined.
        val entry1 = out.substringAfter("Entry 1:").substringBefore("Entry 2:")
        entry1 shouldContain "Declined"
        entry1 shouldContain "Card Read Successfully"
        val entry2 = out.substringAfter("Entry 2:")
        entry2 shouldContain "Message Identifier = N/A"
        entry2 shouldContain "Status = N/A"
    }

    "unknown message identifier surfaces missing-lookup placeholder" {
        // 0xAB is not in the message_identifier table.
        val v = h("00 00 00 00 00 00 AB 00")
        val out = PhoneMessageTable9F8131DirectHandler.interpret(v, lookups)
        out shouldContain "Message Identifier = <lookup 'message_identifier' missing>"
    }
})
