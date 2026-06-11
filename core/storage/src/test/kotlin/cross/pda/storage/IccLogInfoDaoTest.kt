package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe

class IccLogInfoDaoTest : StringSpec({

    fun sample(
        type: Int = 1,
        data: String = "APDU SEND:",
        action: IccLogAction = IccLogAction.COMMAND,
        comment: String = "",
    ) = IccLogInfo(type, data, action, comment)

    "count and listAll are empty on a fresh DB" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            dao.count() shouldBe 0
            dao.listAll() shouldBe emptyList()
        }
    }

    "upsert inserts when (type, data, action) is absent" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            val row = sample()
            dao.upsert(row)
            dao.count() shouldBe 1
            dao.find(1, "APDU SEND:", IccLogAction.COMMAND) shouldBe row
        }
    }

    "upsert updates the comment in place when the key exists" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            dao.upsert(sample(comment = "old"))
            dao.upsert(sample(comment = "new"))
            dao.count() shouldBe 1
            dao.find(1, "APDU SEND:", IccLogAction.COMMAND)?.comment shouldBe "new"
        }
    }

    "same (type, data) coexists across different actions" {
        // Real seed file has e.g. `recv` mapped to RESPONSE; the DAO must
        // allow another rule with the same data text under a different action.
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            dao.upsert(sample(action = IccLogAction.COMMAND))
            dao.upsert(sample(action = IccLogAction.RESPONSE))
            dao.count() shouldBe 2
        }
    }

    "find returns null when the key is absent" {
        Database.inMemory().use { db ->
            IccLogInfoDao(db).find(1, "missing", IccLogAction.COMMAND) shouldBe null
        }
    }

    "listAll orders by length(data) DESC (V11 alignment)" {
        // V11 reads t_iccloginfo with `ORDER BY length(data) DESC` so that
        // longer markers shadow shorter prefixes during line classification
        // (e.g. "APDU SEND:" must beat a hypothetical "APDU"). The DAO must
        // emit rows in descending length order.
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            dao.upsert(sample(type = 1, data = "12", action = IccLogAction.COMMAND))
            dao.upsert(sample(type = 1, data = "12345678", action = IccLogAction.RESPONSE))
            dao.upsert(sample(type = 1, data = "1234", action = IccLogAction.STATUS))
            dao.listAll().map { it.data } shouldBe listOf("12345678", "1234", "12")
        }
    }

    "delete returns true when a row matched and false otherwise" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            dao.upsert(sample())
            dao.delete(1, "APDU SEND:", IccLogAction.COMMAND) shouldBe true
            dao.delete(1, "APDU SEND:", IccLogAction.COMMAND) shouldBe false
        }
    }

    "deleteAll wipes the table and returns the prior row count" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            dao.upsert(sample(data = "a"))
            dao.upsert(sample(data = "b"))
            dao.upsert(sample(data = "c"))
            dao.deleteAll() shouldBe 3
            dao.count() shouldBe 0
            dao.deleteAll() shouldBe 0
        }
    }

    "saveAll bulk-inserts inside a transaction" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            val rows = listOf(
                sample(data = "A"),
                sample(data = "B"),
                sample(data = "C"),
            )
            dao.saveAll(rows)
            dao.count() shouldBe 3
        }
    }

    "replaceAll rolls back the delete when an insert fails" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            dao.saveAll(listOf(sample(data = "ORIGINAL", comment = "original")))
            db.connection.createStatement().use { stmt ->
                stmt.execute(
                    """
                    CREATE TRIGGER fail_iccloginfo_insert
                    BEFORE INSERT ON t_iccloginfo
                    WHEN NEW.data = 'DEAD'
                    BEGIN
                        SELECT RAISE(ABORT, 'iccloginfo insert failed');
                    END
                    """.trimIndent()
                )
            }

            shouldThrow<Exception> {
                dao.replaceAll(
                    listOf(
                        sample(data = "NEXT", comment = "new"),
                        sample(data = "DEAD", comment = "boom"),
                    ),
                )
            }

            dao.listAll().map { it.data } shouldBe listOf("ORIGINAL")
            dao.find(1, "ORIGINAL", IccLogAction.COMMAND)?.comment shouldBe "original"
        }
    }

    "round-trips IccLogAction codes 1..4" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            IccLogAction.entries.forEach { action ->
                dao.upsert(IccLogInfo(1, "marker-${action.code}", action, ""))
            }
            dao.listAll().map { it.action } shouldBe listOf(
                IccLogAction.IGNORE,
                IccLogAction.COMMAND,
                IccLogAction.RESPONSE,
                IccLogAction.STATUS,
            )
        }
    }
})
