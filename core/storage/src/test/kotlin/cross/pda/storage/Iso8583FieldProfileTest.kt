package cross.pda.storage

import cross.pda.iso8583.BitSpec
import cross.pda.iso8583.DataType
import cross.pda.iso8583.Encoding
import cross.pda.iso8583.LengthType
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class Iso8583FieldProfileTest : StringSpec({

    fun spec(name: String) = BitSpec(
        dataType = DataType.N,
        lengthType = LengthType.LLVAR,
        maxLength = 19,
        dataEncoding = Encoding.BCD,
        lengthEncoding = Encoding.BCD,
        name = name,
    )

    "EMPTY profile has no MTI spec, no fields, and no bit names" {
        val p = Iso8583FieldProfile.EMPTY
        p.mtiSpec shouldBe null
        p.fields.isEmpty() shouldBe true
        p.bitNames.isEmpty() shouldBe true
    }

    "rejects field with bit < 2 (bit 0 belongs in mtiSpec, bit 1 is reserved)" {
        shouldThrow<IllegalArgumentException> {
            Iso8583FieldProfile(mtiSpec = null, fields = mapOf(1 to spec("Bitmap")))
        }
    }

    "rejects field with bit > 128" {
        shouldThrow<IllegalArgumentException> {
            Iso8583FieldProfile(mtiSpec = null, fields = mapOf(129 to spec("Out")))
        }
    }

    // ─── bitNames batch accessor (δ in handoff §2) ─────────────────────
    // Replaces ad-hoc `parserSpecs.mapValues { it.value.name }.filterValues
    // { it.isNotBlank() }` at the call sites in NacPage. UI callers want
    // a bit→name map for "Bit nn FieldName = value" rendering and do not
    // want bits whose name is blank to leak through.

    "bitNames returns a bit -> name map for fields with non-blank names" {
        val p = Iso8583FieldProfile(
            mtiSpec = null,
            fields = mapOf(
                2 to spec("Pan"),
                3 to spec("ProcCode"),
                4 to spec("Amount"),
            ),
        )
        p.bitNames shouldBe mapOf(2 to "Pan", 3 to "ProcCode", 4 to "Amount")
    }

    "bitNames drops bits whose name is blank" {
        val p = Iso8583FieldProfile(
            mtiSpec = null,
            fields = mapOf(
                2 to spec("Pan"),
                3 to spec(""), // unnamed
                4 to spec("Amount"),
            ),
        )
        p.bitNames shouldBe mapOf(2 to "Pan", 4 to "Amount")
    }

    "bitNames drops bits whose name is whitespace-only" {
        val p = Iso8583FieldProfile(
            mtiSpec = null,
            fields = mapOf(
                2 to spec("Pan"),
                3 to spec("   "),
                4 to spec("Amount"),
            ),
        )
        p.bitNames shouldBe mapOf(2 to "Pan", 4 to "Amount")
    }

    "bitNames is empty when all fields are unnamed" {
        val p = Iso8583FieldProfile(
            mtiSpec = null,
            fields = mapOf(
                2 to spec(""),
                3 to spec(""),
            ),
        )
        p.bitNames.isEmpty() shouldBe true
    }

    "bitNames is cached: repeated reads return the same map instance" {
        val p = Iso8583FieldProfile(
            mtiSpec = null,
            fields = mapOf(2 to spec("Pan")),
        )
        val first = p.bitNames
        val second = p.bitNames
        // Identity check: lazy initialiser must not rebuild on each access.
        (first === second) shouldBe true
    }

    "bitNames is not part of equals (two profiles with same fields are still equal)" {
        val p1 = Iso8583FieldProfile(mtiSpec = null, fields = mapOf(2 to spec("Pan")))
        val p2 = Iso8583FieldProfile(mtiSpec = null, fields = mapOf(2 to spec("Pan")))
        // Force lazy init on p1 only.
        p1.bitNames
        (p1 == p2) shouldBe true
    }
})
