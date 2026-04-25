package cross.pda.storage

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class IccLogInfoSeedTest : StringSpec({

    "seedIfEmpty populates a fresh DB with 35 rows" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            val inserted = IccLogInfoSeed.seedIfEmpty(dao)
            inserted shouldBe 35
            dao.count() shouldBe 35
        }
    }

    "seedIfEmpty is a no-op on a populated DB" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            IccLogInfoSeed.seedIfEmpty(dao) shouldBe 35
            val snapshot = dao.listAll()
            IccLogInfoSeed.seedIfEmpty(dao) shouldBe 0
            dao.listAll() shouldBe snapshot
        }
    }

    "parseBundled returns 35 rows from the packaged resource" {
        val rows = IccLogInfoSeed.parseBundled()
        rows.size shouldBe 35
        // Spot-check: the `APDU SEND:` marker maps to COMMAND under type=1.
        val send = rows.first { it.data == "APDU SEND:" }
        send.type shouldBe 1
        send.action shouldBe IccLogAction.COMMAND
    }

    "parse round-trips a small hand-built TSV" {
        val tsv = """
            type	data	action	comment
            1	APDU SEND:	2	command marker
            1	APDU RESP:	3	response marker
            2	5357413D	4	hex status marker
        """.trimIndent()
        val rows = IccLogInfoSeed.parse(tsv)
        rows.size shouldBe 3
        rows[0].action shouldBe IccLogAction.COMMAND
        rows[1].action shouldBe IccLogAction.RESPONSE
        rows[2].type shouldBe 2
        rows[2].action shouldBe IccLogAction.STATUS
    }

    "parse rejects non-integer codes with line number" {
        val tsv = """
            type	data	action	comment
            BAD	x	2	c
        """.trimIndent()
        shouldThrow<IllegalArgumentException> { IccLogInfoSeed.parse(tsv) }
    }
})
