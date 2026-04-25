package cross.pda.storage

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

class EmvTagSeedTest : StringSpec({

    "seedIfEmpty populates a fresh DB with 330 rows" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            val inserted = EmvTagSeed.seedIfEmpty(dao)
            inserted shouldBe 330
            dao.count() shouldBe 330
        }
    }

    "seedIfEmpty is a no-op on a populated DB" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            EmvTagSeed.seedIfEmpty(dao) shouldBe 330
            val snapshot = dao.listAll()
            EmvTagSeed.seedIfEmpty(dao) shouldBe 0
            dao.listAll() shouldBe snapshot
        }
    }

    "parseBundled returns exactly 330 rows from the packaged resource" {
        val rows = EmvTagSeed.parseBundled()
        rows.size shouldBe 330
        // Spot-check a well-known tag from the head of the TSV.
        val iin = rows.first { it.tag == "42" }
        iin.spec shouldBe EmvSpec.GENERAL
        iin.source shouldBe EmvSource.ISSUER
        iin.dataClass shouldBe EmvDataClass.NUMERIC
        iin.length shouldBe "3"
        iin.name shouldContain "Issuer Identification Number"
        // And a tail row.
        val tailMc = rows.first { it.tag == "FF8106" }
        tailMc.spec shouldBe EmvSpec.MASTERCARD
        tailMc.source shouldBe EmvSource.TERMINAL
        tailMc.dataClass shouldBe EmvDataClass.BINARY
        tailMc.length shouldBe "var"
    }

    "parse round-trips a small hand-built TSV" {
        val tsv = """
            tag	class	source	type	length	name
            42	General	Issuer	Numeric	3	Issuer Identification Number (IIN)
            9F02	General	Terminal	Numeric	6	Amount, Authorised (Numeric)
            DF61	PBOC/UP	ICC	Binary	var	分段扣费应用标识(PBOC)
        """.trimIndent()
        val rows = EmvTagSeed.parse(tsv)
        rows.size shouldBe 3
        rows[0].tag shouldBe "42"
        rows[1].name shouldBe "Amount, Authorised (Numeric)"
        rows[2].name shouldBe "分段扣费应用标识(PBOC)"
        rows[2].spec shouldBe EmvSpec.PBOC_UP
    }

    "parse rejects a malformed row with line number" {
        val tsv = """
            tag	class	source	type	length	name
            42	General	Issuer	Numeric	3	IIN
            BADROW	General	Issuer
        """.trimIndent()
        val ex = shouldThrow<IllegalArgumentException> { EmvTagSeed.parse(tsv) }
        // Header is line 1; first data row is line 2; the malformed row is line 3.
        ex.message!! shouldContain "line 3"
    }

    "parse rejects an unknown enum value with line number and offender" {
        val tsv = """
            tag	class	source	type	length	name
            42	General	Issuer	Numeric	3	IIN
            99	BOGUSSPEC	Issuer	Binary	3	wrong
        """.trimIndent()
        val ex = shouldThrow<IllegalArgumentException> { EmvTagSeed.parse(tsv) }
        ex.message!! shouldContain "line 3"
        ex.message!! shouldContain "BOGUSSPEC"
    }
})
