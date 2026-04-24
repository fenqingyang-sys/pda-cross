package cross.pda.codec

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class AsciiTest : StringSpec({

    "encode basic string" {
        Ascii.encode("Hello") shouldBe byteArrayOf(0x48, 0x65, 0x6C, 0x6C, 0x6F)
    }

    "encode empty" {
        Ascii.encode("") shouldBe byteArrayOf()
    }

    "encode rejects non-ASCII characters" {
        shouldThrow<IllegalArgumentException> { Ascii.encode("héllo") }
        shouldThrow<IllegalArgumentException> { Ascii.encode("中") }
    }

    "encode accepts control characters and DEL - documented lenient behavior" {
        // Use explicit Char codes to avoid embedding raw control bytes in source.
        val nul = 0x00.toChar().toString()
        val tab = 0x09.toChar().toString()
        val lf = 0x0A.toChar().toString()
        val cr = 0x0D.toChar().toString()
        val us = 0x1F.toChar().toString()
        val del = 0x7F.toChar().toString()
        Ascii.encode(nul) shouldBe byteArrayOf(0x00)
        Ascii.encode(tab) shouldBe byteArrayOf(0x09)
        Ascii.encode(lf) shouldBe byteArrayOf(0x0A)
        Ascii.encode(cr) shouldBe byteArrayOf(0x0D)
        Ascii.encode(us) shouldBe byteArrayOf(0x1F)
        Ascii.encode(del) shouldBe byteArrayOf(0x7F)
    }

    "decode basic bytes" {
        Ascii.decode(byteArrayOf(0x48, 0x65, 0x6C, 0x6C, 0x6F)) shouldBe "Hello"
    }

    "decode empty" {
        Ascii.decode(byteArrayOf()) shouldBe ""
    }

    "decode rejects bytes above 0x7F" {
        shouldThrow<IllegalArgumentException> { Ascii.decode(byteArrayOf(0x48, 0x80.toByte())) }
    }

    "decode accepts control bytes and DEL - documented lenient behavior" {
        val decoded = Ascii.decode(byteArrayOf(0x00, 0x0A, 0x1F, 0x7F))
        decoded.length shouldBe 4
        decoded[0].code shouldBe 0x00
        decoded[1].code shouldBe 0x0A
        decoded[2].code shouldBe 0x1F
        decoded[3].code shouldBe 0x7F
    }

    "round-trip ASCII-only strings" {
        val input = "The quick brown fox 0123456789!@#\$%"
        Ascii.decode(Ascii.encode(input)) shouldBe input
    }
})
