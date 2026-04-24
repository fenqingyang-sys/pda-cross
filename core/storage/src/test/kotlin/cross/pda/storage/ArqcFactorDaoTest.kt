package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class ArqcFactorDaoTest : StringSpec({

    "listForParam is empty on a fresh DB" {
        Database.inMemory().use { db ->
            ArqcFactorDao(db).listForParam(paramId = 1) shouldBe emptyList()
        }
    }

    "upsert inserts when (paramId, item) is absent" {
        Database.inMemory().use { db ->
            val dao = ArqcFactorDao(db)
            dao.upsert(ArqcFactor(paramId = 1, item = "Amount", value = "9F02", flag = 0))
            dao.findByItem(1, "Amount") shouldBe ArqcFactor(1, "Amount", "9F02", 0)
        }
    }

    "upsert updates value/flag when the key exists (no duplicate row)" {
        Database.inMemory().use { db ->
            val dao = ArqcFactorDao(db)
            dao.upsert(ArqcFactor(1, "Amount", "9F02", 0))
            dao.upsert(ArqcFactor(1, "Amount", "9F03", 1))
            dao.findByItem(1, "Amount") shouldBe ArqcFactor(1, "Amount", "9F03", 1)
            dao.listForParam(1).size shouldBe 1
        }
    }

    "findByItem matches item case-insensitively" {
        Database.inMemory().use { db ->
            val dao = ArqcFactorDao(db)
            dao.upsert(ArqcFactor(1, "Amount", "9F02", 0))
            dao.findByItem(1, "amount")?.value shouldBe "9F02"
            dao.findByItem(1, "AMOUNT")?.value shouldBe "9F02"
        }
    }

    "upsert de-duplicates case-insensitively" {
        Database.inMemory().use { db ->
            val dao = ArqcFactorDao(db)
            dao.upsert(ArqcFactor(1, "Amount", "9F02", 0))
            dao.upsert(ArqcFactor(1, "AMOUNT", "9F03", 0))
            dao.listForParam(1).size shouldBe 1
            dao.findByItem(1, "Amount")?.value shouldBe "9F03"
        }
    }

    "findByItem returns null when absent" {
        Database.inMemory().use { db ->
            ArqcFactorDao(db).findByItem(1, "missing") shouldBe null
        }
    }

    "listForParam orders rows by item ascending and scopes by paramId" {
        Database.inMemory().use { db ->
            val dao = ArqcFactorDao(db)
            dao.upsert(ArqcFactor(1, "CID", "9F27", 0))
            dao.upsert(ArqcFactor(1, "Amount", "9F02", 0))
            dao.upsert(ArqcFactor(1, "ATC", "9F36", 0))
            dao.upsert(ArqcFactor(2, "Other", "xx", 0))
            // SQLite default BINARY collation: 'T' (0x54) < 'm' (0x6D) so "ATC" < "Amount"
            dao.listForParam(1).map { it.item } shouldBe listOf("ATC", "Amount", "CID")
            dao.listForParam(2).map { it.item } shouldBe listOf("Other")
        }
    }

    "findByItem trims the returned item string" {
        Database.inMemory().use { db ->
            db.connection.createStatement().use { stmt ->
                stmt.executeUpdate(
                    "INSERT INTO t_arqc_factor (paramid, item, value, flag) " +
                        "VALUES (1, '  Amount  ', '9F02', 0)"
                )
            }
            ArqcFactorDao(db).findByItem(1, "Amount") shouldBe ArqcFactor(1, "Amount", "9F02", 0)
        }
    }

    "delete returns true when a row matched and false otherwise" {
        Database.inMemory().use { db ->
            val dao = ArqcFactorDao(db)
            dao.upsert(ArqcFactor(1, "Amount", "9F02", 0))
            dao.delete(1, "amount") shouldBe true
            dao.delete(1, "Amount") shouldBe false
        }
    }

    "deleteAllForParam returns the count and removes only the targeted paramId" {
        Database.inMemory().use { db ->
            val dao = ArqcFactorDao(db)
            dao.upsert(ArqcFactor(1, "A", "a", 0))
            dao.upsert(ArqcFactor(1, "B", "b", 0))
            dao.upsert(ArqcFactor(2, "C", "c", 0))
            dao.deleteAllForParam(1) shouldBe 2
            dao.listForParam(1) shouldBe emptyList()
            dao.listForParam(2).size shouldBe 1
        }
    }
})
