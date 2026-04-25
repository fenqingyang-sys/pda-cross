package cross.pda.storage

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

class EmvTagSeedTest : StringSpec({

    "seedIfEmpty populates a fresh DB with 331 rows" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            val inserted = EmvTagSeed.seedIfEmpty(dao)
            inserted shouldBe 331
            dao.count() shouldBe 331
        }
    }

    "seedIfEmpty is a no-op on a populated DB" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            EmvTagSeed.seedIfEmpty(dao) shouldBe 331
            val snapshot = dao.listAll()
            EmvTagSeed.seedIfEmpty(dao) shouldBe 0
            dao.listAll() shouldBe snapshot
        }
    }

    "parseBundled returns exactly 331 rows from the packaged resource" {
        val rows = EmvTagSeed.parseBundled()
        rows.size shouldBe 331
        // Spot-check a well-known tag from the head of the TSV.
        val iin = rows.first { it.tag == "42" }
        iin.spec shouldBe EmvSpec.GENERAL
        iin.source shouldBe EmvSource.ICC
        iin.type shouldBe EmvDataClass.NUMERIC
        iin.maxlen shouldBe "3"
        iin.comment shouldContain "Issuer Identification Number"
    }

    "parse round-trips a small hand-built TSV with raw integer codes" {
        val tsv = """
            tag	spec	source	type	maxlen	comment
            42	1	1	1	3	Issuer Identification Number (IIN)
            9F02	1	2	1	6	Amount, Authorised (Numeric)
            DF61	2	1	3	var	分段扣费应用标识(PBOC)
        """.trimIndent()
        val rows = EmvTagSeed.parse(tsv)
        rows.size shouldBe 3
        rows[0].tag shouldBe "42"
        rows[1].comment shouldBe "Amount, Authorised (Numeric)"
        rows[2].comment shouldBe "分段扣费应用标识(PBOC)"
        rows[2].spec shouldBe EmvSpec.PBOC_UP
        rows[1].source shouldBe EmvSource.TERMINAL
        rows[2].source shouldBe EmvSource.ICC
    }

    "parse rejects a malformed row with line number" {
        val tsv = """
            tag	spec	source	type	maxlen	comment
            42	1	1	1	3	IIN
            BADROW	1	1
        """.trimIndent()
        val ex = shouldThrow<IllegalArgumentException> { EmvTagSeed.parse(tsv) }
        // Header is line 1; first data row is line 2; the malformed row is line 3.
        ex.message!! shouldContain "line 3"
    }

    "parse rejects an unknown integer code with line number and offender" {
        val tsv = """
            tag	spec	source	type	maxlen	comment
            42	1	1	1	3	IIN
            99	BOGUS	1	1	3	wrong
        """.trimIndent()
        val ex = shouldThrow<IllegalArgumentException> { EmvTagSeed.parse(tsv) }
        ex.message!! shouldContain "line 3"
        ex.message!! shouldContain "BOGUS"
    }
})
