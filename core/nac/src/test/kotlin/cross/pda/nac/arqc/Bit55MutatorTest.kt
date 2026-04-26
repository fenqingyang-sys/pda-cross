package cross.pda.nac.arqc

import cross.pda.codec.Hex
import cross.pda.emvtlv.TlvParser
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe

class Bit55MutatorTest : StringSpec({

    "writeIssuerAuth on empty Bit55 emits 91 + 8A in that order" {
        val arpc = Hex.decode("0102030405060708")
        val arc = "00".toByteArray(Charsets.US_ASCII)
        val out = Bit55Mutator.writeIssuerAuth(byteArrayOf(), arpc, arc)
        val nodes = TlvParser.parse(out)
        nodes.map { it.tag } shouldBe listOf("91", "8A")
        nodes[0].value shouldBe arpc
        nodes[1].value shouldBe arc
    }

    "writeIssuerAuth replaces existing 91 / 8A and keeps other tags" {
        // 9F26 08 AA…(8B)  91 01 FF  8A 02 3530   = original Bit 55 with
        // a stale Tag 91 (1 byte) and a stale Tag 8A ("50") that we want
        // to overwrite.
        val original = Hex.decode("9F2608AAAAAAAAAAAAAAAA9101FF8A023530")
        val arpc = Hex.decode("BBBBBBBBBBBBBBBB")
        val arc = byteArrayOf(0x30, 0x30)
        val out = Bit55Mutator.writeIssuerAuth(original, arpc, arc)
        val nodes = TlvParser.parse(out)
        nodes.map { it.tag } shouldBe listOf("9F26", "91", "8A")
        nodes[1].value shouldBe arpc
        nodes[2].value shouldBe arc
    }

    "writeIssuerAuth is idempotent (calling twice produces the same Bit55)" {
        val arpc = Hex.decode("0102030405060708")
        val arc = byteArrayOf(0x30, 0x30)
        val once = Bit55Mutator.writeIssuerAuth(byteArrayOf(), arpc, arc)
        val twice = Bit55Mutator.writeIssuerAuth(once, arpc, arc)
        twice shouldBe once
    }

    "round-trip: parse(writeIssuerAuth(x)) is well-formed TLV" {
        val out = Bit55Mutator.writeIssuerAuth(byteArrayOf(), ByteArray(8), byteArrayOf(0x30, 0x30))
        val nodes = TlvParser.parse(out)
        nodes shouldHaveSize 2
    }

    "ARPC must be 8 bytes" {
        val ex = runCatching {
            Bit55Mutator.writeIssuerAuth(byteArrayOf(), ByteArray(7), byteArrayOf(0x30, 0x30))
        }.exceptionOrNull()!!
        ex.message!! shouldBe "ARPC must be 8 bytes"
    }

    "ARC must be 1..2 bytes" {
        val ex = runCatching {
            Bit55Mutator.writeIssuerAuth(byteArrayOf(), ByteArray(8), byteArrayOf(0x30, 0x30, 0x30))
        }.exceptionOrNull()!!
        ex.message!! shouldBe "ARC must be 1..2 bytes, got 3"
    }
})
