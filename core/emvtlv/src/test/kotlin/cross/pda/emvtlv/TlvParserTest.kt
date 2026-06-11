package cross.pda.emvtlv

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe

/** Hex string to ByteArray helper. Whitespace tolerant. */
private fun h(s: String): ByteArray {
    val clean = s.replace(" ", "").replace("\n", "")
    require(clean.length % 2 == 0) { "odd-length hex: $s" }
    return ByteArray(clean.length / 2) { i ->
        clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}

private fun nestedConstructed(depth: Int): ByteArray {
    var value = h("42 00")
    repeat(depth) {
        val length = if (value.size <= 0x7F) {
            byteArrayOf(value.size.toByte())
        } else {
            byteArrayOf(0x81.toByte(), value.size.toByte())
        }
        value = byteArrayOf(0x70) + length + value
    }
    return value
}

class TlvParserTest : StringSpec({

    // ---- Happy path --------------------------------------------------------

    "empty input produces empty list" {
        TlvParser.parse(ByteArray(0)) shouldBe emptyList()
    }

    "parses single primitive TLV 4F (AID)" {
        val bytes = h("4F 07 A0 00 00 00 03 10 10")
        val nodes = TlvParser.parse(bytes)
        nodes shouldHaveSize 1
        nodes[0].tag shouldBe "4F"
        nodes[0].tagClass shouldBe TlvClass.PRIMITIVE
        nodes[0].value shouldBe h("A0 00 00 00 03 10 10")
        nodes[0].children shouldBe emptyList()
    }

    "parses two-byte multi-byte tag 5F24" {
        val bytes = h("5F 24 03 99 12 31")
        val nodes = TlvParser.parse(bytes)
        nodes shouldHaveSize 1
        nodes[0].tag shouldBe "5F24"
        nodes[0].value shouldBe h("99 12 31")
        nodes[0].tagClass shouldBe TlvClass.PRIMITIVE
    }

    "parses three-byte multi-byte tag DF8301" {
        val bytes = h("DF 83 01 03 AA BB CC")
        val nodes = TlvParser.parse(bytes)
        nodes shouldHaveSize 1
        nodes[0].tag shouldBe "DF8301"
        nodes[0].value shouldBe h("AA BB CC")
    }

    "parses long-form length 0x81 (12 bytes)" {
        val value = ByteArray(12) { 0xAB.toByte() }
        val bytes = byteArrayOf(0x5A, 0x81.toByte(), 0x0C) + value
        val nodes = TlvParser.parse(bytes)
        nodes shouldHaveSize 1
        nodes[0].tag shouldBe "5A"
        nodes[0].value.size shouldBe 12
        nodes[0].value shouldBe value
    }

    "parses long-form length 0x82 (256 bytes)" {
        val value = ByteArray(256) { 0x55 }
        // 0x70 has bit 6 = 1 so it's constructed. But its contents aren't valid
        // TLV if we recurse; so use 0x50 (primitive) instead to keep value opaque.
        val bytes = byteArrayOf(0x50, 0x82.toByte(), 0x01, 0x00) + value
        val nodes = TlvParser.parse(bytes)
        nodes shouldHaveSize 1
        nodes[0].tag shouldBe "50"
        nodes[0].value.size shouldBe 256
    }

    "parses constructed tag 6F with one child" {
        // 6F 09  |  84 07 A0 00 00 00 03 10 10
        val bytes = h("6F 09 84 07 A0 00 00 00 03 10 10")
        val nodes = TlvParser.parse(bytes)
        nodes shouldHaveSize 1
        nodes[0].tag shouldBe "6F"
        nodes[0].tagClass shouldBe TlvClass.CONSTRUCTED
        nodes[0].children shouldHaveSize 1
        val child = nodes[0].children[0]
        child.tag shouldBe "84"
        child.value shouldBe h("A0 00 00 00 03 10 10")
        child.tagClass shouldBe TlvClass.PRIMITIVE
    }

    "parses nested constructed tag 6F containing A5 template" {
        // 6F 15                                   -- 21 bytes of content
        //   84 07 A0 00 00 00 03 10 10            -- 9 bytes (tag+len+7)
        //   A5 0A                                 -- 12 bytes (tag+len+10)
        //     50 04 56 49 53 41
        //     9F 38 01 9F
        val bytes = h("6F 15 84 07 A0 00 00 00 03 10 10 A5 0A 50 04 56 49 53 41 9F 38 01 9F")
        val nodes = TlvParser.parse(bytes)
        nodes shouldHaveSize 1
        val fci = nodes[0]
        fci.tag shouldBe "6F"
        fci.children shouldHaveSize 2
        fci.children[0].tag shouldBe "84"
        val a5 = fci.children[1]
        a5.tag shouldBe "A5"
        a5.tagClass shouldBe TlvClass.CONSTRUCTED
        a5.children shouldHaveSize 2
        a5.children[0].tag shouldBe "50"
        a5.children[0].value shouldBe h("56 49 53 41")
        a5.children[1].tag shouldBe "9F38"
        a5.children[1].value shouldBe h("9F")
    }

    "parses multiple siblings at top level" {
        val bytes = h("42 03 00 00 00 4F 02 12 34")
        val nodes = TlvParser.parse(bytes)
        nodes shouldHaveSize 2
        nodes[0].tag shouldBe "42"
        nodes[0].value shouldBe h("00 00 00")
        nodes[1].tag shouldBe "4F"
        nodes[1].value shouldBe h("12 34")
    }

    "parses primitive with empty value (length 0)" {
        val bytes = h("42 00")
        val nodes = TlvParser.parse(bytes)
        nodes shouldHaveSize 1
        nodes[0].tag shouldBe "42"
        nodes[0].value.size shouldBe 0
        nodes[0].children shouldBe emptyList()
    }

    // ---- FFAsNull ----------------------------------------------------------

    "ffAsNull=true skips leading and trailing FF padding" {
        val bytes = h("FF FF 42 03 00 00 00 FF")
        val nodes = TlvParser.parse(bytes, ffAsNull = true)
        nodes shouldHaveSize 1
        nodes[0].tag shouldBe "42"
    }

    "ffAsNull=false rejects leading FF as malformed tag" {
        val bytes = h("FF 42 03 00 00 00")
        shouldThrow<TlvException.MalformedTag> {
            TlvParser.parse(bytes, ffAsNull = false)
        }
    }

    "ffAsNull=true skips FF padding between siblings" {
        val bytes = h("42 03 00 00 00 FF 4F 02 12 34")
        val nodes = TlvParser.parse(bytes, ffAsNull = true)
        nodes shouldHaveSize 2
        nodes[0].tag shouldBe "42"
        nodes[1].tag shouldBe "4F"
    }

    "ffAsNull=true skips FF padding inside constructed template" {
        // 6F 08
        //   84 05 A0 00 00 03 10
        //   FF (padding inside template)
        val bytes = h("6F 08 84 05 A0 00 00 03 10 FF")
        val nodes = TlvParser.parse(bytes, ffAsNull = true)
        nodes shouldHaveSize 1
        val fci = nodes[0]
        fci.tag shouldBe "6F"
        fci.children shouldHaveSize 1
        fci.children[0].tag shouldBe "84"
        fci.children[0].value shouldBe h("A0 00 00 03 10")
    }

    "ffAsNull=true on empty input still yields empty list" {
        TlvParser.parse(h("FF FF FF"), ffAsNull = true) shouldBe emptyList()
    }

    // ---- Negative ----------------------------------------------------------

    "indefinite length 0x80 is rejected" {
        val bytes = h("42 80 00 00 00")
        shouldThrow<TlvException.IndefiniteLength> {
            TlvParser.parse(bytes)
        }
    }

    "length first byte 0x85 is rejected as malformed length" {
        val bytes = h("42 85 00 00 00 00 00")
        shouldThrow<TlvException.MalformedLength> {
            TlvParser.parse(bytes)
        }
    }

    "multi-byte tag continuation with no terminator is malformed" {
        // 5F alone — low 5 bits = 0x1F, but buffer ends before continuation byte.
        val bytes = h("5F")
        shouldThrow<TlvException.MalformedTag> {
            TlvParser.parse(bytes)
        }
    }

    "length field declares more bytes than remain" {
        val bytes = h("42 05 00 00")
        shouldThrow<TlvException.Truncated> {
            TlvParser.parse(bytes)
        }
    }

    "huge long-form length is reported as truncated instead of overflowing" {
        val bytes = h("42 84 7F FF FF FF")
        shouldThrow<TlvException.Truncated> {
            TlvParser.parse(bytes)
        }
    }

    "constructed nesting beyond parser limit is reported as structural TLV error" {
        val bytes = nestedConstructed(40)
        shouldThrow<TlvException.MalformedTag> {
            TlvParser.parse(bytes)
        }
    }

    "multi-byte tag continuation exceeds cap" {
        // 5F 80 80 80 80 80 ... never terminates.
        val bytes = h("5F 80 80 80 80 80 80 00 01 AA")
        shouldThrow<TlvException.MalformedTag> {
            TlvParser.parse(bytes)
        }
    }

    "malformed child inside constructed tag bubbles up" {
        // 6F 05  |  42 05 00 00   (child claims length 5, only 2 bytes follow)
        val bytes = h("6F 05 42 05 00 00")
        shouldThrow<TlvException> {
            TlvParser.parse(bytes)
        }
    }

    // ---- Structural / round-trip ------------------------------------------

    "constructed node preserves original value bytes byte-for-byte" {
        val bytes = h("6F 09 84 07 A0 00 00 00 03 10 10")
        val nodes = TlvParser.parse(bytes)
        nodes[0].value shouldBe h("84 07 A0 00 00 00 03 10 10")
    }

    "TlvNode equality is structural (content-based ByteArray)" {
        val a = TlvNode("42", TlvClass.PRIMITIVE, byteArrayOf(1, 2, 3), emptyList())
        val b = TlvNode("42", TlvClass.PRIMITIVE, byteArrayOf(1, 2, 3), emptyList())
        (a == b) shouldBe true
        a.hashCode() shouldBe b.hashCode()
    }

    "TlvNode inequality when value bytes differ" {
        val a = TlvNode("42", TlvClass.PRIMITIVE, byteArrayOf(1, 2, 3), emptyList())
        val c = TlvNode("42", TlvClass.PRIMITIVE, byteArrayOf(1, 2, 4), emptyList())
        (a == c) shouldBe false
    }

    "length byte 0x83 (3-byte length) parses correctly" {
        // tag 50, length = 0x000005 = 5, value = 5 bytes
        val bytes = h("50 83 00 00 05 11 22 33 44 55")
        val nodes = TlvParser.parse(bytes)
        nodes shouldHaveSize 1
        nodes[0].value shouldBe h("11 22 33 44 55")
    }
})
