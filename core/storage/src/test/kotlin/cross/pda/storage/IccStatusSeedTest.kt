package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe

/**
 * Smoke tests for the EMV SW1 SW2 dictionary seed.
 *
 * Mirrors the V10 hard-coded subset in `IccPageState.SW_LOOKUP`
 * (10 entries) so the dictionary keeps working once the UI moves
 * its lookup off the hard-coded map and onto the DB.
 */
class IccStatusSeedTest : StringSpec({

    "seedIfEmpty populates a fresh DB with a non-trivial set of EMV codes" {
        Database.inMemory().use { db ->
            val dao = IccStatusDao(db)
            val inserted = IccStatusSeed.seedIfEmpty(dao)
            // V10 hard-coded subset has 10 entries; we want at least that.
            inserted shouldBeGreaterThanOrEqual 10
            dao.count() shouldBe inserted
        }
    }

    "seedIfEmpty is a no-op on a populated DB" {
        Database.inMemory().use { db ->
            val dao = IccStatusDao(db)
            val inserted = IccStatusSeed.seedIfEmpty(dao)
            val snapshot = dao.listAll()
            IccStatusSeed.seedIfEmpty(dao) shouldBe 0
            dao.listAll() shouldBe snapshot
            dao.count() shouldBe inserted
        }
    }

    "seed contains the canonical EMV success and core failure codes" {
        Database.inMemory().use { db ->
            val dao = IccStatusDao(db)
            IccStatusSeed.seedIfEmpty(dao)
            // V10 IccPageState.SW_LOOKUP equivalents must round-trip.
            dao.findByStatus("9000")?.info shouldBe "Process completed (success)"
            dao.findByStatus("6700")?.info shouldBe "Wrong length"
            dao.findByStatus("6982")?.info shouldBe "Security status not satisfied"
            dao.findByStatus("6983")?.info shouldBe "Authentication method blocked"
            dao.findByStatus("6985")?.info shouldBe "Conditions of use not satisfied"
            dao.findByStatus("6A82")?.info shouldBe "File not found"
            dao.findByStatus("6A86")?.info shouldBe "Incorrect parameters P1-P2"
            dao.findByStatus("6D00")?.info shouldBe "Instruction code not supported"
            dao.findByStatus("6E00")?.info shouldBe "Class not supported"
        }
    }

    "seed lookups are case-insensitive (V11 alignment)" {
        Database.inMemory().use { db ->
            val dao = IccStatusDao(db)
            IccStatusSeed.seedIfEmpty(dao)
            dao.findByStatus("6a82")?.info shouldBe dao.findByStatus("6A82")?.info
        }
    }
})
