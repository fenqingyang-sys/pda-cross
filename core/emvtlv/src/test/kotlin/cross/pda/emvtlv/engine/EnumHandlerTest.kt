package cross.pda.emvtlv.engine

import cross.pda.emvtlv.dict.TagEnumDict
import cross.pda.emvtlv.dict.TagEnumEntry
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

class EnumHandlerTest : StringSpec({

    val handler = EnumHandler(TagEnumDict.loadBundled())

    "9C value 0x00 -> Goods/Service" {
        handler.interpret("9C", 1, byteArrayOf(0x00)) shouldBe "Value 0x00: Goods/Service"
    }

    "9C value 0x09 -> Cashback" {
        handler.interpret("9C", 1, byteArrayOf(0x09)) shouldBe "Value 0x09: Cashback"
    }

    "9C value 0x70 -> Other" {
        handler.interpret("9C", 1, byteArrayOf(0x70)) shouldBe "Value 0x70: Other"
    }

    "9C value not in dict -> Unknown" {
        handler.interpret("9C", 1, byteArrayOf(0xAB.toByte())) shouldBe "Value 0xAB: Unknown"
    }

    "value of wrong length yields a Length error string" {
        val out = handler.interpret("9C", 1, byteArrayOf(0x00, 0x00))!!
        out shouldContain "Length error"
    }

    "tag with no enum entry returns null" {
        handler.interpret("9F02", 1, byteArrayOf(0)) shouldBe null
    }

    "spec fallback: requesting at spec=4 with only spec=1 entries falls back to 1" {
        // 9C only exists at spec=1; asking spec=4 should still resolve via the
        // current -> 2 -> 1 chain.
        handler.interpret("9C", 4, byteArrayOf(0x00)) shouldBe "Value 0x00: Goods/Service"
    }

    "spec fallback: spec=2 entries are reachable from spec=4" {
        // DF06 only exists at spec=2.
        val out = handler.interpret("DF06", 4, byteArrayOf(0x01))!!
        out shouldContain "SHA-1"
    }

    "in-memory dict: explicit (tag, spec) match wins over fallback" {
        val mem = TagEnumDict(
            listOf(
                TagEnumEntry("AA", 1, 0, "from-spec-1"),
                TagEnumEntry("AA", 4, 0, "from-spec-4"),
            ),
        )
        val h = EnumHandler(mem)
        h.interpret("AA", 4, byteArrayOf(0)) shouldBe "Value 0x00: from-spec-4"
        h.interpret("AA", 1, byteArrayOf(0)) shouldBe "Value 0x00: from-spec-1"
    }
})
