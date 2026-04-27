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

    // ---- BINARY length prefix on variable-length specs ----------------------

    "accepts BINARY lengthEncoding on LLVAR (1 raw byte, 0..255)" {
        // PDA uses BINARY length on Iso8583 LLVAR for the Recv "Hex Len" chip.
        val spec = BitSpec(
            dataType = DataType.N,
            lengthType = LengthType.LLVAR,
            maxLength = 19,
            dataEncoding = Encoding.BCD,
            lengthEncoding = Encoding.BINARY,
        )
        spec.lengthEncoding shouldBe Encoding.BINARY
    }

    "accepts BINARY lengthEncoding on LLLVAR (2 raw bytes BE, 0..65535)" {
        val spec = BitSpec(
            dataType = DataType.ANS,
            lengthType = LengthType.LLLVAR,
            maxLength = 999,
            dataEncoding = Encoding.ASCII,
            lengthEncoding = Encoding.BINARY,
        )
        spec.lengthEncoding shouldBe Encoding.BINARY
    }

    "accepts BINARY lengthEncoding on LLLLVAR (2-byte BE prefix, 0..65535)" {
        // Updated from "rejects" once the codec gained support for the wider
        // BINARY prefixes — see Iso8583LongLengthTest's LLLLVAR BINARY cases.
        val spec = BitSpec(
            dataType = DataType.B,
            lengthType = LengthType.LLLLVAR,
            maxLength = 9999,
            dataEncoding = Encoding.BINARY,
            lengthEncoding = Encoding.BINARY,
        )
        spec.lengthEncoding shouldBe Encoding.BINARY
    }

    "accepts BINARY lengthEncoding on LLLLLVAR (3-byte BE prefix, 0..16777215)" {
        val spec = BitSpec(
            dataType = DataType.B,
            lengthType = LengthType.LLLLLVAR,
            maxLength = 99999,
            dataEncoding = Encoding.BINARY,
            lengthEncoding = Encoding.BINARY,
        )
        spec.lengthEncoding shouldBe Encoding.BINARY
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

    // ---- Metadata additions (phase 4c) --------------------------------------

    "defaults name='', alignment=AUTO, padding=''" {
        val spec = BitSpec(
            dataType = DataType.N,
            lengthType = LengthType.FIXED,
            maxLength = 6,
            dataEncoding = Encoding.BCD,
        )
        spec.name shouldBe ""
        spec.alignment shouldBe Alignment.AUTO
        spec.padding shouldBe ""
    }

    "accepts explicit name / alignment / padding" {
        val spec = BitSpec(
            dataType = DataType.N,
            lengthType = LengthType.FIXED,
            maxLength = 12,
            dataEncoding = Encoding.BCD,
            name = "Amount",
            alignment = Alignment.RIGHT,
            padding = "0",
        )
        spec.name shouldBe "Amount"
        spec.alignment shouldBe Alignment.RIGHT
        spec.padding shouldBe "0"
    }

    "data-class equality reflects name / alignment / padding" {
        val base = BitSpec(
            dataType = DataType.N,
            lengthType = LengthType.FIXED,
            maxLength = 12,
            dataEncoding = Encoding.BCD,
            name = "Amount",
            alignment = Alignment.RIGHT,
            padding = "0",
        )
        // Structural equality: a copy with the same metadata equals base.
        (base == base.copy()) shouldBe true
        // And distinguishes on each new field.
        (base == base.copy(name = "TxnAmount")) shouldBe false
        (base == base.copy(alignment = Alignment.LEFT)) shouldBe false
        (base == base.copy(padding = " ")) shouldBe false
    }
})
