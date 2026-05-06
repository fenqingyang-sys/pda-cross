package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe

/**
 * DAO-level contract tests for the `t_iccstatus` SW1/SW2 dictionary.
 *
 * V11 reads it as
 * `SELECT info FROM t_iccstatus WHERE upper(status)=upper(?)` (reports/03 §2.2),
 * so the lookup must be case-insensitive on `status`.
 */
class IccStatusDaoTest : StringSpec({

    "count and listAll are empty on a fresh DB" {
        Database.inMemory().use { db ->
            val dao = IccStatusDao(db)
            dao.count() shouldBe 0
            dao.listAll() shouldBe emptyList()
        }
    }

    "insert then findByStatus returns the stored info" {
        Database.inMemory().use { db ->
            val dao = IccStatusDao(db)
            dao.insert("9000", "Process completed (success)")
            dao.findByStatus("9000") shouldBe IccStatus("9000", "Process completed (success)")
        }
    }

    "findByStatus is case-insensitive on the status code (V11 upper(status)=upper(?))" {
        Database.inMemory().use { db ->
            val dao = IccStatusDao(db)
            dao.insert("6A82", "File not found")
            // V11 SQL: WHERE upper(status)=upper(?). All four spellings
            // must hit the same row.
            dao.findByStatus("6A82")?.info shouldBe "File not found"
            dao.findByStatus("6a82")?.info shouldBe "File not found"
            dao.findByStatus("6A82".lowercase())?.info shouldBe "File not found"
            dao.findByStatus("6a82".uppercase())?.info shouldBe "File not found"
        }
    }

    "findByStatus is case-insensitive even when the row was inserted lowercase" {
        Database.inMemory().use { db ->
            val dao = IccStatusDao(db)
            dao.insert("6a86", "Incorrect P1 P2")
            dao.findByStatus("6A86")?.info shouldBe "Incorrect P1 P2"
        }
    }

    "findByStatus returns null when the code is absent" {
        Database.inMemory().use { db ->
            val dao = IccStatusDao(db)
            dao.insert("9000", "Success")
            dao.findByStatus("XXXX") shouldBe null
        }
    }

    "listAll returns every inserted row" {
        Database.inMemory().use { db ->
            val dao = IccStatusDao(db)
            dao.insert("9000", "Success")
            dao.insert("6700", "Wrong length")
            dao.insert("6A82", "File not found")
            dao.count() shouldBe 3
            dao.listAll().map { it.status } shouldContainExactlyInAnyOrder
                listOf("9000", "6700", "6A82")
        }
    }

    "saveAll bulk-inserts inside a transaction" {
        Database.inMemory().use { db ->
            val dao = IccStatusDao(db)
            dao.saveAll(
                listOf(
                    IccStatus("9000", "Success"),
                    IccStatus("6700", "Wrong length"),
                    IccStatus("6982", "Security status not satisfied"),
                ),
            )
            dao.count() shouldBe 3
            dao.findByStatus("6982")?.info shouldBe "Security status not satisfied"
        }
    }

    "deleteAll wipes the table and returns the prior row count" {
        Database.inMemory().use { db ->
            val dao = IccStatusDao(db)
            dao.insert("9000", "a")
            dao.insert("6700", "b")
            dao.deleteAll() shouldBe 2
            dao.count() shouldBe 0
            dao.deleteAll() shouldBe 0
        }
    }
})
