package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

class AcKeyDaoTest : StringSpec({

    "listAll on empty t_ackey returns empty list" {
        Database.inMemory().use { db ->
            AcKeyDao(db).listAll() shouldBe emptyList()
        }
    }

    "upsert + listAll round-trips a PREFIX key" {
        Database.inMemory().use { db ->
            val dao = AcKeyDao(db)
            val key = AcKey(
                pan = "4761",
                type = AcKeyType.PREFIX,
                keyHex = "0123456789ABCDEFFEDCBA9876543210",
                comment = "ADVT Visa",
            )
            dao.upsert(key)
            dao.listAll() shouldBe listOf(key)
        }
    }

    "upsert with same pan replaces existing row" {
        Database.inMemory().use { db ->
            val dao = AcKeyDao(db)
            dao.upsert(AcKey("4761", AcKeyType.PREFIX, "0".repeat(32), "v1"))
            dao.upsert(AcKey("4761", AcKeyType.EXACT, "F".repeat(32), "v2"))
            val rows = dao.listAll()
            rows shouldHaveSize 1
            rows[0].type shouldBe AcKeyType.EXACT
            rows[0].keyHex shouldBe "F".repeat(32)
        }
    }

    "delete removes row" {
        Database.inMemory().use { db ->
            val dao = AcKeyDao(db)
            dao.upsert(AcKey("4761", AcKeyType.PREFIX, "0".repeat(32), ""))
            dao.delete("4761")
            dao.listAll() shouldBe emptyList()
        }
    }

    "findByPanLongestPrefix picks the longest prefix that matches" {
        Database.inMemory().use { db ->
            val dao = AcKeyDao(db)
            dao.upsert(AcKey("4",        AcKeyType.PREFIX, "1".repeat(32), "any visa"))
            dao.upsert(AcKey("4761",     AcKeyType.PREFIX, "2".repeat(32), "BIN 4761"))
            dao.upsert(AcKey("47617390", AcKeyType.PREFIX, "3".repeat(32), "specific"))

            val match = dao.findByPanLongestPrefix("4761739001010119")
            match shouldNotBe null
            match!!.pan shouldBe "47617390"
            match.keyHex shouldBe "3".repeat(32)
        }
    }

    "findByPanLongestPrefix returns null when no prefix matches" {
        Database.inMemory().use { db ->
            val dao = AcKeyDao(db)
            dao.upsert(AcKey("5", AcKeyType.PREFIX, "1".repeat(32), "MC"))
            dao.findByPanLongestPrefix("4761739001010119").shouldBeNull()
        }
    }

    "computeKcv returns 6 hex chars (3 bytes) of Tdes(key, 0x00...0)" {
        val key = "0123456789ABCDEFFEDCBA9876543210"
        val kcv = AcKeyDao.computeKcv(key)
        kcv.length shouldBe 6
        kcv shouldBe kcv.uppercase()
    }
})
