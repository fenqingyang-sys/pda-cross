package cross.pda.iso8583

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Validation tests for [BitSpec] — the per-bit encoding descriptor.
 *
 * Focuses on the `init` contract: accept representative combinations
 * from the ISO 8583 standard and reject combinations that are either
 * mathematically nonsensical (non-positive length) or outside the
 * wire-format conventions (BINARY prefix, BINARY payload for non-B
 * data types).
 */
class BitSpecTest : StringSpec({

    // ---- Accepts representative specs ---------------------------------------

    "accepts a fixed numeric spec (e.g. PAN's N FIXED 12 under BCD)" {
        val spec = BitSpec(
            dataType = DataType.N,
            lengthType = LengthType.FIXED,
            maxLength = 12,
            dataEncoding = Encoding.BCD,
        )
        spec.dataType shouldBe DataType.N
        spec.lengthType shouldBe LengthType.FIXED
        spec.maxLength shouldBe 12
        spec.dataEncoding shouldBe Encoding.BCD
        spec.lengthEncoding shouldBe Encoding.BCD // default
    }

    "accepts an N LLVAR spec (e.g. bit 2 PAN, up to 19 digits, ASCII length prefix)" {
        val spec = BitSpec(
            dataType = DataType.N,
            lengthType = LengthType.LLVAR,
            maxLength = 19,
            dataEncoding = Encoding.BCD,
            lengthEncoding = Encoding.ASCII,
        )
        spec.lengthType shouldBe LengthType.LLVAR
        spec.lengthEncoding shouldBe Encoding.ASCII
    }

    "accepts an ANS LLLVAR spec (e.g. bit 48 additional data, 999 chars ASCII)" {
        val spec = BitSpec(
            dataType = DataType.ANS,
            lengthType = LengthType.LLLVAR,
            maxLength = 999,
            dataEncoding = Encoding.ASCII,
        )
        spec.lengthType shouldBe LengthType.LLLVAR
        spec.dataEncoding shouldBe Encoding.ASCII
    }

    "accepts a B FIXED spec (e.g. bit 64 MAC, 8 raw binary bytes)" {
        val spec = BitSpec(
            dataType = DataType.B,
            lengthType = LengthType.FIXED,
            maxLength = 8,
            dataEncoding = Encoding.BINARY,
        )
        spec.dataType shouldBe DataType.B
        spec.dataEncoding shouldBe Encoding.BINARY
    }

    // ---- Rejects invalid lengths --------------------------------------------

    "rejects maxLength of zero" {
        shouldThrow<IllegalArgumentException> {
            BitSpec(
                dataType = DataType.N,
                lengthType = LengthType.FIXED,
                maxLength = 0,
                dataEncoding = Encoding.BCD,
            )
        }
    }

    "rejects negative maxLength" {
        shouldThrow<IllegalArgumentException> {
            BitSpec(
                dataType = DataType.N,
                lengthType = LengthType.FIXED,
                maxLength = -1,
                dataEncoding = Encoding.BCD,
            )
        }
    }

    // ---- Rejects BINARY payload on non-B types -------------------------------

    "rejects BINARY data encoding on N" {
        shouldThrow<IllegalArgumentException> {
            BitSpec(
                dataType = DataType.N,
                lengthType = LengthType.FIXED,
                maxLength = 4,
                dataEncoding = Encoding.BINARY,
            )
        }
    }

    "rejects BINARY data encoding on A" {
        shouldThrow<IllegalArgumentException> {
            BitSpec(
                dataType = DataType.A,
                lengthType = LengthType.FIXED,
                maxLength = 4,
                dataEncoding = Encoding.BINARY,
            )
        }
    }

    "rejects BINARY data encoding on AN" {
        shouldThrow<IllegalArgumentException> {
            BitSpec(
                dataType = DataType.AN,
                lengthType = LengthType.FIXED,
                maxLength = 4,
                dataEncoding = Encoding.BINARY,
            )
        }
    }

    "rejects BINARY data encoding on ANS" {
        shouldThrow<IllegalArgumentException> {
            BitSpec(
                dataType = DataType.ANS,
                lengthType = LengthType.FIXED,
                maxLength = 4,
                dataEncoding = Encoding.BINARY,
            )
        }
    }

    "rejects BINARY data encoding on Z" {
        shouldThrow<IllegalArgumentException> {
            BitSpec(
                dataType = DataType.Z,
                lengthType = LengthType.FIXED,
                maxLength = 37,
                dataEncoding = Encoding.BINARY,
            )
        }
    }

    // ---- Rejects BINARY length prefix on variable-length specs --------------

    "rejects BINARY lengthEncoding on LLVAR" {
        shouldThrow<IllegalArgumentException> {
            BitSpec(
                dataType = DataType.N,
                lengthType = LengthType.LLVAR,
                maxLength = 19,
                dataEncoding = Encoding.BCD,
                lengthEncoding = Encoding.BINARY,
            )
        }
    }

    "rejects BINARY lengthEncoding on LLLVAR" {
        shouldThrow<IllegalArgumentException> {
            BitSpec(
                dataType = DataType.ANS,
                lengthType = LengthType.LLLVAR,
                maxLength = 999,
                dataEncoding = Encoding.ASCII,
                lengthEncoding = Encoding.BINARY,
            )
        }
    }

    "ignores lengthEncoding=BINARY nonsense check when the field is FIXED" {
        // FIXED fields have no length prefix on the wire, so lengthEncoding is
        // effectively unused. The spec says this check is only enforced for
        // variable-length fields, so FIXED + BINARY prefix must not throw.
        // Use B/BINARY to avoid tripping the data-side BINARY check.
        val spec = BitSpec(
            dataType = DataType.B,
            lengthType = LengthType.FIXED,
            maxLength = 8,
            dataEncoding = Encoding.BINARY,
            lengthEncoding = Encoding.BINARY,
        )
        spec.lengthEncoding shouldBe Encoding.BINARY
    }
})
