package cross.pda.storage

import cross.pda.iso8583.Alignment
import cross.pda.iso8583.DataType
import cross.pda.iso8583.Encoding
import cross.pda.iso8583.LengthType
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class EnumMappersTest : StringSpec({

    // ---- datatype -----------------------------------------------------------

    "codeToDataType covers 1..4 -> ANS/B/N/Z" {
        EnumMappers.codeToDataType(1) shouldBe DataType.ANS
        EnumMappers.codeToDataType(2) shouldBe DataType.B
        EnumMappers.codeToDataType(3) shouldBe DataType.N
        EnumMappers.codeToDataType(4) shouldBe DataType.Z
    }

    "A / AN / ANS all encode to datatype = 1 (lossy)" {
        EnumMappers.dataTypeToCode(DataType.A) shouldBe 1
        EnumMappers.dataTypeToCode(DataType.AN) shouldBe 1
        EnumMappers.dataTypeToCode(DataType.ANS) shouldBe 1
    }

    "codeToDataType rejects unknown codes" {
        shouldThrow<IllegalArgumentException> { EnumMappers.codeToDataType(99) }
        shouldThrow<IllegalArgumentException> { EnumMappers.codeToDataType(0) }
        shouldThrow<IllegalArgumentException> { EnumMappers.codeToDataType(-1) }
    }

    // ---- lenattr ------------------------------------------------------------

    "codeToLengthType covers 1..5 -> LLVAR/LLLVAR/FIXED/LLLLVAR/LLLLLVAR" {
        EnumMappers.codeToLengthType(1) shouldBe LengthType.LLVAR
        EnumMappers.codeToLengthType(2) shouldBe LengthType.LLLVAR
        EnumMappers.codeToLengthType(3) shouldBe LengthType.FIXED
        EnumMappers.codeToLengthType(4) shouldBe LengthType.LLLLVAR
        EnumMappers.codeToLengthType(5) shouldBe LengthType.LLLLLVAR
    }

    "LengthType roundtrip is total" {
        LengthType.entries.forEach { t ->
            EnumMappers.codeToLengthType(EnumMappers.lengthTypeToCode(t)) shouldBe t
        }
    }

    "codeToLengthType rejects unknown codes (0 and 6)" {
        shouldThrow<IllegalArgumentException> { EnumMappers.codeToLengthType(0) }
        shouldThrow<IllegalArgumentException> { EnumMappers.codeToLengthType(6) }
    }

    // ---- alignment ----------------------------------------------------------

    "codeToAlignment covers 0..2 -> AUTO/LEFT/RIGHT" {
        EnumMappers.codeToAlignment(0) shouldBe Alignment.AUTO
        EnumMappers.codeToAlignment(1) shouldBe Alignment.LEFT
        EnumMappers.codeToAlignment(2) shouldBe Alignment.RIGHT
    }

    "Alignment roundtrip is total" {
        Alignment.entries.forEach { a ->
            EnumMappers.codeToAlignment(EnumMappers.alignmentToCode(a)) shouldBe a
        }
    }

    "codeToAlignment rejects unknown codes" {
        shouldThrow<IllegalArgumentException> { EnumMappers.codeToAlignment(3) }
        shouldThrow<IllegalArgumentException> { EnumMappers.codeToAlignment(-1) }
    }

    // ---- default wire encodings --------------------------------------------

    "defaultDataEncoding: ASCII for a/an/ans, BINARY for b, BCD for n/z" {
        EnumMappers.defaultDataEncoding(1) shouldBe Encoding.ASCII
        EnumMappers.defaultDataEncoding(2) shouldBe Encoding.BINARY
        EnumMappers.defaultDataEncoding(3) shouldBe Encoding.BCD
        EnumMappers.defaultDataEncoding(4) shouldBe Encoding.BCD
    }

    "defaultLengthEncoding: legacy PDA uses BCD length prefixes for all datatypes" {
        EnumMappers.defaultLengthEncoding(1) shouldBe Encoding.BCD
        EnumMappers.defaultLengthEncoding(2) shouldBe Encoding.BCD
        EnumMappers.defaultLengthEncoding(3) shouldBe Encoding.BCD
        EnumMappers.defaultLengthEncoding(4) shouldBe Encoding.BCD
    }

    "defaultDataEncoding rejects unknown codes (0, -1, 5)" {
        shouldThrow<IllegalArgumentException> { EnumMappers.defaultDataEncoding(0) }
        shouldThrow<IllegalArgumentException> { EnumMappers.defaultDataEncoding(-1) }
        shouldThrow<IllegalArgumentException> { EnumMappers.defaultDataEncoding(5) }
    }

    "defaultLengthEncoding rejects unknown codes (0, -1, 5)" {
        shouldThrow<IllegalArgumentException> { EnumMappers.defaultLengthEncoding(0) }
        shouldThrow<IllegalArgumentException> { EnumMappers.defaultLengthEncoding(-1) }
        shouldThrow<IllegalArgumentException> { EnumMappers.defaultLengthEncoding(5) }
    }
})
