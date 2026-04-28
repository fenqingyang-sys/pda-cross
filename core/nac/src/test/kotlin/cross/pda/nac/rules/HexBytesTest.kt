package cross.pda.nac.rules

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class HexBytesTest : StringSpec({

    "parses a simple two-byte hex string" {
        parseHexToBytes("1234") shouldBe byteArrayOf(0x12, 0x34)
    }

    "accepts uppercase hex" {
        parseHexToBytes("1A2B") shouldBe byteArrayOf(0x1A, 0x2B)
    }

    "accepts lowercase hex" {
        parseHexToBytes("1a2b") shouldBe byteArrayOf(0x1A, 0x2B)
    }

    "returns empty array for empty input" {
        parseHexToBytes("") shouldBe ByteArray(0)
    }

    "rejects odd-length input" {
        shouldThrow<MatchException> { parseHexToBytes("123") }
    }

    "rejects non-hex characters" {
        shouldThrow<MatchException> { parseHexToBytes("12ZZ") }
    }

    // Mirrors the BitDataGenerator.HexBytes fix: dmp files (e.g.
    // BITMAP-criteria rules importable from legacy Windows PDA) may
    // store hex literals with whitespace separators. The matcher must
    // tolerate them too — the strict parser used to throw MatchException
    // and short-circuit the rule scan.
    "tolerates whitespace in hex literal" {
        parseHexToBytes("12 34 AB CD") shouldBe byteArrayOf(0x12, 0x34, 0xAB.toByte(), 0xCD.toByte())
    }

    "tolerates leading and trailing whitespace" {
        parseHexToBytes("  12 34  ") shouldBe byteArrayOf(0x12, 0x34)
    }

    "still rejects odd-length input after whitespace strip" {
        shouldThrow<MatchException> { parseHexToBytes("1 2 3") }
    }

    "still rejects non-hex chars after whitespace strip" {
        shouldThrow<MatchException> { parseHexToBytes("12 ZZ") }
    }
})
