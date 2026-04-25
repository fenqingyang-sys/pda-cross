package cross.pda.emvtlv.engine

import cross.pda.emvtlv.dict.BitFieldDict
import cross.pda.emvtlv.dict.BitFieldEntry
import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.dict.TagEnumDict
import cross.pda.emvtlv.dict.TagEnumEntry
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

class InterpreterRegistryTest : StringSpec({

    val emptyLookups = InternalLookupDict(
        lookups = emptyMap(),
        bitmasks = emptyMap(),
        arc8a = emptyMap(),
    )

    "step 1: direct handler at (tag, spec) wins over bit-field" {
        val bitDict = BitFieldDict(
            entries = listOf(BitFieldEntry("AA", 1, 1, 8, "from bit-field")),
            specials = emptyList(),
        )
        val direct = DirectHandlerEntry("AA", 1, DirectHandler { _, _ -> "from direct" })
        val reg = InterpreterRegistry(
            direct = listOf(direct),
            bitField = BitFieldHandler(bitDict),
            tagEnum = EnumHandler(TagEnumDict(emptyList())),
            lookups = emptyLookups,
        )
        reg.interpret("AA", 1, byteArrayOf(0x80.toByte())) shouldBe "from direct"
    }

    "step 2: bit-field beats enum when both match" {
        val bitDict = BitFieldDict(
            entries = listOf(BitFieldEntry("AA", 1, 1, 8, "bit eight")),
            specials = emptyList(),
        )
        val enumDict = TagEnumDict(listOf(TagEnumEntry("AA", 1, 0x80, "from-enum")))
        val reg = InterpreterRegistry(
            direct = emptyList(),
            bitField = BitFieldHandler(bitDict),
            tagEnum = EnumHandler(enumDict),
            lookups = emptyLookups,
        )
        val out = reg.interpret("AA", 1, byteArrayOf(0x80.toByte()))!!
        out shouldContain "Byte 1 Bit 8"
    }

    "step 3: enum runs when no direct/bit-field entry matches" {
        val reg = InterpreterRegistry(
            direct = emptyList(),
            bitField = BitFieldHandler(BitFieldDict(emptyList(), emptyList())),
            tagEnum = EnumHandler(TagEnumDict(listOf(TagEnumEntry("AA", 1, 7, "seven")))),
            lookups = emptyLookups,
        )
        reg.interpret("AA", 1, byteArrayOf(0x07)) shouldBe "Value 0x07: seven"
    }

    "step 4: direct fallback to spec=2 then spec=1" {
        val reg = InterpreterRegistry(
            direct = listOf(
                DirectHandlerEntry("AA", 1, DirectHandler { _, _ -> "from spec=1 direct" }),
                DirectHandlerEntry("AA", 2, DirectHandler { _, _ -> "from spec=2 direct" }),
            ),
            bitField = BitFieldHandler(BitFieldDict(emptyList(), emptyList())),
            tagEnum = EnumHandler(TagEnumDict(emptyList())),
            lookups = emptyLookups,
        )
        // currentSpec=4 -> bit-field empty, enum empty, direct[2] wins before direct[1].
        reg.interpret("AA", 4, byteArrayOf(0)) shouldBe "from spec=2 direct"
    }

    "step 4: falls all the way through to spec=1 when spec=2 absent" {
        val reg = InterpreterRegistry(
            direct = listOf(
                DirectHandlerEntry("AA", 1, DirectHandler { _, _ -> "from spec=1 direct" }),
            ),
            bitField = BitFieldHandler(BitFieldDict(emptyList(), emptyList())),
            tagEnum = EnumHandler(TagEnumDict(emptyList())),
            lookups = emptyLookups,
        )
        reg.interpret("AA", 4, byteArrayOf(0)) shouldBe "from spec=1 direct"
    }

    "no match anywhere returns null (UI falls back to generic display)" {
        val reg = InterpreterRegistry(
            direct = emptyList(),
            bitField = BitFieldHandler(BitFieldDict(emptyList(), emptyList())),
            tagEnum = EnumHandler(TagEnumDict(emptyList())),
            lookups = emptyLookups,
        )
        reg.interpret("AA", 1, byteArrayOf(0)) shouldBe null
    }

    "bundled() factory wires up CID and AFL as direct handlers at spec=1" {
        val reg = InterpreterRegistry.bundled()
        // CID 0x40 -> TC
        val cid = reg.interpret("9F27", 1, byteArrayOf(0x40))!!
        cid shouldContain "CID"
        cid shouldContain "TC"
        // AFL valid 4 bytes
        val afl = reg.interpret("94", 1, byteArrayOf(0x08, 0x01, 0x01, 0x00))!!
        afl shouldContain "AFL"
        afl shouldContain "SFI=1"
    }

    "bundled() routes 95 (TVR) through bit-field handler" {
        val reg = InterpreterRegistry.bundled()
        val out = reg.interpret("95", 1, byteArrayOf(0x80.toByte(), 0, 0, 0, 0))!!
        out shouldContain "Byte 1 Bit 8"
    }

    "bundled() routes 9C through enum handler" {
        val reg = InterpreterRegistry.bundled()
        val out = reg.interpret("9C", 1, byteArrayOf(0x00))!!
        out shouldContain "Goods"
    }

    "bundled() supports caller-supplied extra direct handlers" {
        val extra = DirectHandlerEntry("9F02", 1, DirectHandler { _, _ -> "amount handler" })
        val reg = InterpreterRegistry.bundled(extraDirect = listOf(extra))
        reg.interpret("9F02", 1, byteArrayOf(0, 0, 0, 0, 1, 0)) shouldBe "amount handler"
    }
})
