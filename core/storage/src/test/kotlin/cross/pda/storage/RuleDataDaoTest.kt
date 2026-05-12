package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class RuleDataDaoTest : StringSpec({

    "listForParam is empty on a fresh DB" {
        Database.inMemory().use { db ->
            RuleDataDao(db).listForParam(paramId = 1) shouldBe emptyList()
        }
    }

    "upsert inserts when (paramId, id) is absent" {
        Database.inMemory().use { db ->
            val dao = RuleDataDao(db)
            dao.upsert(RuleData(paramId = 1, id = 1, name = "Normal"))
            dao.findById(1, 1) shouldBe RuleData(1, 1, "Normal")
        }
    }

    "upsert updates name when the key exists (no duplicate row)" {
        Database.inMemory().use { db ->
            val dao = RuleDataDao(db)
            dao.upsert(RuleData(1, 1, "Normal"))
            dao.upsert(RuleData(1, 1, "Normal-renamed"))
            dao.findName(1, 1) shouldBe "Normal-renamed"
            dao.listForParam(1).size shouldBe 1
        }
    }

    "findName returns null for a missing id and trims whitespace on hit" {
        Database.inMemory().use { db ->
            val dao = RuleDataDao(db)
            dao.findName(1, 999) shouldBe null
            db.connection.createStatement().use { stmt ->
                stmt.executeUpdate(
                    "INSERT INTO t_ruledata (paramid, id, name) VALUES (1, 2, '  Foo  ')"
                )
            }
            dao.findName(1, 2) shouldBe "Foo"
        }
    }

    "findById returns null for a missing row" {
        Database.inMemory().use { db ->
            RuleDataDao(db).findById(1, 42) shouldBe null
        }
    }

    "listForParam orders rows by id ascending" {
        Database.inMemory().use { db ->
            val dao = RuleDataDao(db)
            dao.upsert(RuleData(1, 5, "E"))
            dao.upsert(RuleData(1, 1, "A"))
            dao.upsert(RuleData(1, 3, "C"))
            dao.listForParam(1).map { it.id } shouldBe listOf(1, 3, 5)
        }
    }

    "listForParam scopes by paramId" {
        Database.inMemory().use { db ->
            val dao = RuleDataDao(db)
            dao.upsert(RuleData(1, 1, "A"))
            dao.upsert(RuleData(2, 1, "B"))
            dao.listForParam(1).map { it.name } shouldBe listOf("A")
            dao.listForParam(2).map { it.name } shouldBe listOf("B")
        }
    }

    "delete returns true when the row existed and false otherwise" {
        Database.inMemory().use { db ->
            val dao = RuleDataDao(db)
            dao.upsert(RuleData(1, 1, "A"))
            dao.delete(1, 1) shouldBe true
            dao.delete(1, 1) shouldBe false
            dao.findById(1, 1) shouldBe null
        }
    }

    "allocateId returns 1 when empty" {
        Database.inMemory().use { db ->
            RuleDataDao(db).allocateId(1) shouldBe 1
        }
    }

    "allocateId returns max(id) + 1 within the paramId only" {
        Database.inMemory().use { db ->
            val dao = RuleDataDao(db)
            dao.upsert(RuleData(1, 1, "A"))
            dao.upsert(RuleData(1, 5, "B"))
            dao.upsert(RuleData(1, 3, "C"))
            dao.upsert(RuleData(2, 99, "P2-unused"))
            dao.allocateId(1) shouldBe 6
            dao.allocateId(2) shouldBe 100
            dao.allocateId(3) shouldBe 1
        }
    }

    "allocateAndInsert returns 1 and inserts on an empty profile" {
        Database.inMemory().use { db ->
            val dao = RuleDataDao(db)
            dao.allocateAndInsert(paramId = 1, name = "First") shouldBe 1
            dao.findById(1, 1) shouldBe RuleData(1, 1, "First")
        }
    }

    "allocateAndInsert produces strictly increasing ids on repeated calls" {
        // Locks the SELECT-MAX + INSERT pair into one critical section so
        // back-to-back calls cannot resolve to the same id.
        Database.inMemory().use { db ->
            val dao = RuleDataDao(db)
            val id1 = dao.allocateAndInsert(1, "A")
            val id2 = dao.allocateAndInsert(1, "B")
            val id3 = dao.allocateAndInsert(1, "C")
            id1 shouldBe 1
            id2 shouldBe 2
            id3 shouldBe 3
            dao.listForParam(1).map { it.id to it.name } shouldBe listOf(
                1 to "A", 2 to "B", 3 to "C",
            )
        }
    }

    "allocateAndInsert is paramId-scoped" {
        Database.inMemory().use { db ->
            val dao = RuleDataDao(db)
            dao.allocateAndInsert(1, "P1-A") shouldBe 1
            dao.allocateAndInsert(2, "P2-A") shouldBe 1
            dao.allocateAndInsert(1, "P1-B") shouldBe 2
        }
    }
})
