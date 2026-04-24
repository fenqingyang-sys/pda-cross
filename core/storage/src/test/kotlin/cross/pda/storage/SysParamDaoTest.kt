package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class SysParamDaoTest : StringSpec({

    "listAll is empty on a fresh DB" {
        Database.inMemory().use { db ->
            SysParamDao(db).listAll() shouldBe emptyList()
        }
    }

    "upsert inserts when id is absent" {
        Database.inMemory().use { db ->
            val dao = SysParamDao(db)
            dao.upsert(1, "BMI")
            dao.findById(1) shouldBe SysParam(1, "BMI")
        }
    }

    "upsert updates name when id already exists (no duplicate row)" {
        Database.inMemory().use { db ->
            val dao = SysParamDao(db)
            dao.upsert(1, "BMI")
            dao.upsert(1, "BMI-renamed")
            dao.findById(1) shouldBe SysParam(1, "BMI-renamed")
            dao.listAll().count { it.id == 1 } shouldBe 1
        }
    }

    "findById returns null for a missing id" {
        Database.inMemory().use { db ->
            SysParamDao(db).findById(999) shouldBe null
        }
    }

    "findByName returns the matching row, or null" {
        Database.inMemory().use { db ->
            val dao = SysParamDao(db)
            dao.upsert(1, "BMI")
            dao.upsert(2, "Other")
            dao.findByName("BMI") shouldBe SysParam(1, "BMI")
            dao.findByName("nonexistent") shouldBe null
        }
    }

    "allocateId returns 1 on an empty table" {
        Database.inMemory().use { db ->
            SysParamDao(db).allocateId() shouldBe 1
        }
    }

    "allocateId returns max(id) + 1 regardless of insertion order" {
        Database.inMemory().use { db ->
            val dao = SysParamDao(db)
            dao.upsert(1, "A")
            dao.upsert(5, "B")
            dao.upsert(3, "C")
            dao.allocateId() shouldBe 6
        }
    }

    "listAll orders rows by id ascending" {
        Database.inMemory().use { db ->
            val dao = SysParamDao(db)
            dao.upsert(5, "C")
            dao.upsert(1, "A")
            dao.upsert(3, "B")
            dao.listAll() shouldBe listOf(
                SysParam(1, "A"),
                SysParam(3, "B"),
                SysParam(5, "C"),
            )
        }
    }

    "delete removes the matching row" {
        Database.inMemory().use { db ->
            val dao = SysParamDao(db)
            dao.upsert(1, "A")
            dao.upsert(2, "B")
            dao.delete(1)
            dao.listAll() shouldBe listOf(SysParam(2, "B"))
        }
    }
})
