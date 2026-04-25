package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.BitFieldDict
import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.BitFieldHandler
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain

private fun h(s: String): ByteArray {
    val clean = s.replace(" ", "").replace("\n", "")
    return ByteArray(clean.length / 2) { i ->
        clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}

class Card9F69DirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()
    val bitField = BitFieldHandler(BitFieldDict.loadBundled())
    val handler = Card9F69DirectHandler(bitField)

    "rejects lengths other than 7 or 8" {
        handler.interpret(ByteArray(6), lookups) shouldContain "Length error"
        handler.interpret(ByteArray(9), lookups) shouldContain "Length error"
    }

    "7-byte path: parses fDDA / UN / CTQ without RFU byte" {
        // Version=01, UN=11 22 33 44, CTQ=80 80
        // CTQ byte 1 bit 8 -> 9F6C spec=1 byte1 bit8 = "Online PIN Required"
        // CTQ byte 2 bit 8 -> 9F6C spec=1 byte2 bit8 = "Consumer Device CVM(CDCVM) Performed"
        val out = handler.interpret(h("01 11 22 33 44 80 80"), lookups)
        out shouldContain "Card Authentication Related Data"
        out shouldContain "Version of fDDA = 01"
        out shouldContain "Unpredictable Number = 11223344"
        out shouldContain "CTQ (8080)"
        out shouldContain "Online PIN Required"
        out shouldContain "Consumer Device CVM(CDCVM) Performed"
        out shouldNotContain "Byte 8 RFU"
    }

    "8-byte path: emits trailing RFU byte" {
        val out = handler.interpret(h("02 AA BB CC DD 00 00 FF"), lookups)
        out shouldContain "Version of fDDA = 02"
        out shouldContain "Unpredictable Number = AABBCCDD"
        out shouldContain "Byte 8 RFU = FF"
    }

    "CTQ with no defined bits set still surfaces the BitFieldHandler special line" {
        // CTQ 0x00 0x00 -> no bits set, but 9F6C has a special note (CDCVM not performed
        // when spec=EMV/qPBOC and Byte2 Bit8 is unset). The recursion preserves it.
        val out = handler.interpret(h("00 00 00 00 00 00 00"), lookups)
        out shouldContain "CDCVM"
    }

    "CTQ output is indented under the parent line" {
        val out = handler.interpret(h("01 00 00 00 00 80 00"), lookups)
        // Recursed bit-field lines should be indented (4 spaces) under the CTQ heading.
        out shouldContain "    Byte 1 Bit 8"
    }
})
