package cross.pda.emvtlv.engine

import cross.pda.emvtlv.dict.BitFieldDict
import cross.pda.emvtlv.dict.BitFieldEntry
import cross.pda.emvtlv.dict.BitFieldSpecial
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

private fun h(s: String): ByteArray {
    val clean = s.replace(" ", "").replace("\n", "")
    return ByteArray(clean.length / 2) { i ->
        clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}

class BitFieldHandlerTest : StringSpec({

    val handler = BitFieldHandler(BitFieldDict.loadBundled())

    "TVR with bit 1.8 set produces a single line" {
        val out = handler.interpret("95", 1, h("80 00 00 00 00"))!!
        out shouldBe "Byte 1 Bit 8: Offline data authentication was not performed"
    }

    "TVR with multiple bits across bytes lists each set bit" {
        // Byte1 bit8 + Byte2 bit7 + Byte4 bit4
        val out = handler.interpret("95", 1, h("80 40 00 08 00"))!!
        out shouldContain "Byte 1 Bit 8: Offline data authentication was not performed"
        out shouldContain "Byte 2 Bit 7: Expired application"
        out shouldContain "Byte 4 Bit 4: Merchant forced transaction online"
    }

    "TVR all-zero falls through to the no-bits sentinel" {
        val out = handler.interpret("95", 1, h("00 00 00 00 00"))!!
        out shouldBe "(no defined bits set)"
    }

    "TVR renders set RFU bits like the legacy PDA graph view" {
        // 0x01 in byte 1 of TVR is RFU. The original PDA still shows it
        // when the RFU bit is set instead of treating it as unparsed data.
        val out = handler.interpret("95", 1, h("01 00 00 00 00"))!!
        out shouldBe "Byte 1 Bit 1: RFU"
    }

    "TVR all-ones includes trailing byte 5 RFU rows" {
        val out = handler.interpret("95", 1, h("FF FF FF FF FF"))!!
        out shouldContain "Byte 5 Bit 5: Script processing failed after final Generate AC"
        out shouldContain "Byte 5 Bit 4: RFU"
        out shouldContain "Byte 5 Bit 1: RFU"
    }

    "AIP (82, spec=1) emits the magstripe special unconditionally" {
        // AIP byte1 bit7 (SDA supported) set, byte2 zero.
        val out = handler.interpret("82", 1, h("40 00"))!!
        out shouldContain "Byte 1 Bit 7: SDA supported"
        // Special is always appended (the conditional logic in the source
        // is encoded in Chinese prose; renderers print it verbatim).
        out shouldContain "Magstripe Mode has been selected"
    }

    "wrong length surfaces a Length error string instead of throwing" {
        val out = handler.interpret("95", 1, h("00 00"))!!
        out shouldContain "Length error"
        out shouldContain "expects 5 byte"
    }

    "missing (tag, spec) returns null so the caller can fall through" {
        // 95 is only registered at spec=1; there's nothing at spec=99.
        handler.interpret("95", 99, h("00 00 00 00 00")) shouldBe null
        // 9F02 has no entry at any spec.
        handler.interpret("9F02", 1, h("00")) shouldBe null
    }

    "in-memory dict with a special exercises the appended-line path" {
        val mem = BitFieldDict(
            entries = listOf(
                BitFieldEntry("AA", 1, 1, 8, "flag eight"),
                BitFieldEntry("AA", 1, 1, 7, "RFU"),
            ),
            specials = listOf(
                BitFieldSpecial("AA", 1, "extra rule line"),
            ),
        )
        val h = BitFieldHandler(mem)
        val out = h.interpret("AA", 1, byteArrayOf(0xC0.toByte()))!!
        // Bit 7 is RFU and is rendered when set; special appended.
        out shouldBe "Byte 1 Bit 8: flag eight\nByte 1 Bit 7: RFU\nextra rule line"
    }
})
