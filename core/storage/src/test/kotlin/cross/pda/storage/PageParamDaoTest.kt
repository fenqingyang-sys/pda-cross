package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class PageParamDaoTest : StringSpec({

    "listForPage is empty on a fresh DB" {
        Database.inMemory().use { db ->
            PageParamDao(db).listForPage(page = 4, paramId = 1) shouldBe emptyList()
        }
    }

    "upsert inserts when the (page, paramId, name) key is absent" {
        Database.inMemory().use { db ->
            val dao = PageParamDao(db)
            dao.upsert(PageParam(page = 4, paramId = 1, name = "Host", value = "10.0.0.1"))
            dao.findValue(4, 1, "Host") shouldBe "10.0.0.1"
        }
    }

    "upsert updates the value when the key already exists (no duplicate row)" {
        Database.inMemory().use { db ->
            val dao = PageParamDao(db)
            dao.upsert(PageParam(4, 1, "Host", "10.0.0.1"))
            dao.upsert(PageParam(4, 1, "Host", "10.0.0.2"))
            dao.findValue(4, 1, "Host") shouldBe "10.0.0.2"
            dao.listForPage(4, 1).size shouldBe 1
        }
    }

    "findValue returns null when the key is absent" {
        Database.inMemory().use { db ->
            PageParamDao(db).findValue(4, 1, "Nope") shouldBe null
        }
    }

    "findValue trims the returned value (mirrors EXE SELECT trim(value))" {
        // Note: EXE's trim is on name for identifier columns; for t_paramitem EXE
        // uses SELECT trim(value). We follow the EXE pattern.
        Database.inMemory().use { db ->
            db.connection.createStatement().use { stmt ->
                stmt.executeUpdate(
                    "INSERT INTO t_paramitem (page, paramid, name, value) " +
                        "VALUES (4, 1, 'Host', '  10.0.0.1  ')"
                )
            }
            PageParamDao(db).findValue(4, 1, "Host") shouldBe "10.0.0.1"
        }
    }

    "listForPage trims value consistently with findValue for the same row" {
        Database.inMemory().use { db ->
            db.connection.createStatement().use { stmt ->
                stmt.executeUpdate(
                    "INSERT INTO t_paramitem (page, paramid, name, value) " +
                        "VALUES (4, 1, 'Host', '  10.0.0.1  ')"
                )
            }
            val dao = PageParamDao(db)
            dao.listForPage(4, 1).single().value shouldBe "10.0.0.1"
            dao.findValue(4, 1, "Host") shouldBe "10.0.0.1"
        }
    }

    "findValue matches name case-insensitively" {
        Database.inMemory().use { db ->
            val dao = PageParamDao(db)
            dao.upsert(PageParam(4, 1, "Host", "10.0.0.1"))
            dao.findValue(4, 1, "host") shouldBe "10.0.0.1"
            dao.findValue(4, 1, "HOST") shouldBe "10.0.0.1"
        }
    }

    "upsert matches existing rows case-insensitively (no duplicate on case change)" {
        Database.inMemory().use { db ->
            val dao = PageParamDao(db)
            dao.upsert(PageParam(4, 1, "Host", "10.0.0.1"))
            dao.upsert(PageParam(4, 1, "HOST", "10.0.0.2"))
            dao.listForPage(4, 1).size shouldBe 1
            dao.findValue(4, 1, "Host") shouldBe "10.0.0.2"
        }
    }

    "listForPage returns only rows for the given (page, paramId) pair" {
        Database.inMemory().use { db ->
            val dao = PageParamDao(db)
            dao.upsert(PageParam(4, 1, "A", "a"))
            dao.upsert(PageParam(4, 1, "B", "b"))
            dao.upsert(PageParam(4, 2, "C", "c"))
            dao.upsert(PageParam(5, 1, "D", "d"))
            dao.listForPage(4, 1).map { it.name }.sorted() shouldBe listOf("A", "B")
        }
    }

    "listForParam returns rows across pages for the paramId" {
        Database.inMemory().use { db ->
            val dao = PageParamDao(db)
            dao.upsert(PageParam(4, 1, "A", "a"))
            dao.upsert(PageParam(5, 1, "B", "b"))
            dao.upsert(PageParam(4, 2, "C", "c"))
            dao.listForParam(1).map { it.name }.sorted() shouldBe listOf("A", "B")
        }
    }

    "delete returns true when a matching row existed" {
        Database.inMemory().use { db ->
            val dao = PageParamDao(db)
            dao.upsert(PageParam(4, 1, "Host", "10.0.0.1"))
            dao.delete(4, 1, "Host") shouldBe true
            dao.findValue(4, 1, "Host") shouldBe null
        }
    }

    "delete returns false when no matching row existed" {
        Database.inMemory().use { db ->
            PageParamDao(db).delete(4, 1, "absent") shouldBe false
        }
    }

    "deleteAllForParam removes every row for the paramId and returns the count" {
        Database.inMemory().use { db ->
            val dao = PageParamDao(db)
            dao.upsert(PageParam(4, 1, "A", "a"))
            dao.upsert(PageParam(5, 1, "B", "b"))
            dao.upsert(PageParam(4, 2, "C", "c"))
            dao.deleteAllForParam(1) shouldBe 2
            dao.listForParam(1) shouldBe emptyList()
            dao.listForParam(2).size shouldBe 1
        }
    }
})
