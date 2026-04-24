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
})
