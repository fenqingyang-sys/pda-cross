package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe

/**
 * DAO-level contract tests for the `t_emvtlv` dictionary table.
 */
class EmvTagDaoTest : StringSpec({

    fun sample(
        tag: String = "9F02",
        spec: EmvSpec = EmvSpec.GENERAL,
        source: EmvSource = EmvSource.TERMINAL,
        type: EmvDataClass = EmvDataClass.NUMERIC,
        maxlen: String = "6",
        comment: String = "Amount, Authorised (Numeric)",
    ) = EmvTag(tag, spec, source, type, maxlen, comment)

    "count and listAll are empty on a fresh DB" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.count() shouldBe 0
            dao.listAll() shouldBe emptyList()
        }
    }

    "upsert inserts when (tag, spec) is absent" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            val row = sample()
            dao.upsert(row)
            dao.count() shouldBe 1
            dao.find("9F02", EmvSpec.GENERAL) shouldBe row
        }
    }

    "upsert updates in place on duplicate (tag, spec) — no duplicate row" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.upsert(sample(comment = "old"))
            dao.upsert(sample(comment = "new"))
            dao.count() shouldBe 1
            dao.find("9F02", EmvSpec.GENERAL)?.comment shouldBe "new"
        }
    }

    "same tag with different spec coexists" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.upsert(sample(tag = "9F10", spec = EmvSpec.GENERAL, comment = "IAD"))
            dao.upsert(sample(tag = "9F10", spec = EmvSpec.MASTERCARD, comment = "IAD-MC"))
            dao.findByTag("9F10").map { it.spec } shouldContainExactly listOf(
                EmvSpec.GENERAL,
                EmvSpec.MASTERCARD,
            )
        }
    }

    "findByTag returns empty list for an unknown tag" {
        Database.inMemory().use { db ->
            EmvTagDao(db).findByTag("DEADBEEF") shouldBe emptyList()
        }
    }

    "findByTag is case-insensitive on the tag input (V11 UPPER(tag)=UPPER(?))" {
        // V11 SQL: WHERE UPPER(tag) = UPPER(?). The seeded dictionary
        // uses upper-case hex tags, but a user typing `9f02` must still
        // resolve. Mirrors D_emv_icc_diff.md §1 (#F6).
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.upsert(sample(tag = "9F02", spec = EmvSpec.GENERAL))
            dao.findByTag("9f02").map { it.tag } shouldContainExactly listOf("9F02")
            dao.findByTag("9F02").map { it.tag } shouldContainExactly listOf("9F02")
            dao.findByTag("9F02".lowercase()).single().tag shouldBe "9F02"
        }
    }

    "findByTag matches when row was inserted lowercase but queried uppercase" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.upsert(sample(tag = "df8301", spec = EmvSpec.PBOC_UP))
            dao.findByTag("DF8301").single().tag shouldBe "df8301"
        }
    }

    "find returns null for a missing (tag, spec)" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.upsert(sample())
            dao.find("9F02", EmvSpec.VISA) shouldBe null
            dao.find("UNKNOWN", EmvSpec.GENERAL) shouldBe null
        }
    }

    "searchByName is case-insensitive and matches substrings" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.upsert(sample(tag = "50", comment = "Application Label"))
            dao.upsert(sample(tag = "9F12", comment = "Application Preferred Name"))
            dao.upsert(sample(tag = "9A", comment = "Transaction Date"))

            dao.searchByName("application").map { it.tag } shouldContainExactlyInAnyOrder
                listOf("50", "9F12")
            dao.searchByName("DATE").map { it.tag } shouldContainExactly listOf("9A")
            dao.searchByName("zzzz") shouldBe emptyList()
        }
    }

    "searchByName with empty keyword returns listAll" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.upsert(sample(tag = "50", comment = "Application Label"))
            dao.upsert(sample(tag = "9A", comment = "Transaction Date"))
            dao.searchByName("") shouldBe dao.listAll()
        }
    }

    "listBySpecMask with 0 returns empty" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.upsert(sample())
            dao.listBySpecMask(0) shouldBe emptyList()
        }
    }

    "listBySpecMask with a single-bit mask filters to that spec" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.upsert(sample(tag = "9F02", spec = EmvSpec.GENERAL))
            dao.upsert(sample(tag = "DF01", spec = EmvSpec.MASTERCARD))
            dao.upsert(sample(tag = "DF02", spec = EmvSpec.VISA))

            val mc = dao.listBySpecMask(EmvSpec.MASTERCARD.code)
            mc.map { it.tag } shouldContainExactly listOf("DF01")
        }
    }

    "listBySpecMask with combined mask returns union" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.upsert(sample(tag = "9F02", spec = EmvSpec.GENERAL))
            dao.upsert(sample(tag = "DF01", spec = EmvSpec.MASTERCARD))
            dao.upsert(sample(tag = "DF02", spec = EmvSpec.VISA))
            dao.upsert(sample(tag = "DF03", spec = EmvSpec.JCB))

            val mask = EmvSpec.MASTERCARD.code or EmvSpec.VISA.code
            dao.listBySpecMask(mask).map { it.tag }
                .shouldContainExactlyInAnyOrder(listOf("DF01", "DF02"))
        }
    }

    "listBySpecMask with 0xFF returns every row" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.upsert(sample(tag = "9F02", spec = EmvSpec.GENERAL))
            dao.upsert(sample(tag = "DF01", spec = EmvSpec.MASTERCARD))
            dao.upsert(sample(tag = "DF02", spec = EmvSpec.DISCOVER))
            dao.listBySpecMask(0xFF).size shouldBe 3
        }
    }

    "delete returns true when a row existed, false otherwise" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.upsert(sample())
            dao.delete("9F02", EmvSpec.GENERAL) shouldBe true
            dao.delete("9F02", EmvSpec.GENERAL) shouldBe false
            dao.count() shouldBe 0
        }
    }

    "deleteAll wipes the table and returns the prior row count" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.upsert(sample(tag = "9F02", spec = EmvSpec.GENERAL))
            dao.upsert(sample(tag = "9F03", spec = EmvSpec.GENERAL))
            dao.upsert(sample(tag = "9F04", spec = EmvSpec.GENERAL))
            dao.deleteAll() shouldBe 3
            dao.count() shouldBe 0
            dao.deleteAll() shouldBe 0
        }
    }

    "saveAll bulk-inserts inside a transaction" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            val rows = listOf(
                sample(tag = "50", comment = "Application Label"),
                sample(tag = "57", comment = "Track 2 Equivalent Data"),
                sample(tag = "5A", comment = "Application PAN"),
            )
            dao.saveAll(rows)
            dao.count() shouldBe 3
        }
    }

    "saveAll keeps duplicate (tag, spec) rows (dictionary allows them)" {
        // The real PDA dictionary has 10 legitimate (tag, spec) duplicates
        // — same tag and scheme but unrelated meanings (e.g. 9F5C JCB).
        // saveAll must NOT dedupe; both rows survive the bulk insert.
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            val rows = listOf(
                sample(tag = "9F02", spec = EmvSpec.GENERAL, comment = "a"),
                sample(tag = "9F02", spec = EmvSpec.GENERAL, comment = "b"),
            )
            dao.saveAll(rows)
            dao.count() shouldBe 2
            dao.findByTag("9F02").map { it.comment }.sorted() shouldBe listOf("a", "b")
        }
    }

    "replaceAll rolls back the delete when an insert fails" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(listOf(sample(tag = "42", comment = "original")))
            db.connection.createStatement().use { stmt ->
                stmt.execute(
                    """
                    CREATE TRIGGER fail_emvtlv_insert
                    BEFORE INSERT ON t_emvtlv
                    WHEN NEW.tag = 'DEAD'
                    BEGIN
                        SELECT RAISE(ABORT, 'emvtlv insert failed');
                    END
                    """.trimIndent()
                )
            }

            shouldThrow<Exception> {
                dao.replaceAll(
                    listOf(
                        sample(tag = "9F02", comment = "new"),
                        sample(tag = "DEAD", comment = "boom"),
                    ),
                )
            }

            dao.listAll().map { it.tag } shouldBe listOf("42")
            dao.find("42", EmvSpec.GENERAL)?.comment shouldBe "original"
        }
    }

    "listAll orders by length(tag) then tag ASC" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.upsert(sample(tag = "5F24", spec = EmvSpec.GENERAL))
            dao.upsert(sample(tag = "42", spec = EmvSpec.GENERAL))
            dao.upsert(sample(tag = "DF8301", spec = EmvSpec.PBOC_UP))
            dao.upsert(sample(tag = "9F02", spec = EmvSpec.GENERAL))
            dao.upsert(sample(tag = "4F", spec = EmvSpec.GENERAL))

            dao.listAll().map { it.tag } shouldContainExactly listOf(
                "42", "4F", "5F24", "9F02", "DF8301",
            )
        }
    }

    "findByTag orders by spec ASC" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.upsert(sample(tag = "9F10", spec = EmvSpec.MASTERCARD))
            dao.upsert(sample(tag = "9F10", spec = EmvSpec.GENERAL))
            dao.upsert(sample(tag = "9F10", spec = EmvSpec.VISA))
            dao.findByTag("9F10").map { it.spec } shouldContainExactly listOf(
                EmvSpec.GENERAL,
                EmvSpec.MASTERCARD,
                EmvSpec.VISA,
            )
        }
    }

    "round-trip preserves Chinese characters and commas in comment" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            val row = sample(tag = "DF61", spec = EmvSpec.PBOC_UP, comment = "分段扣费应用标识(PBOC)")
            dao.upsert(row)
            dao.find("DF61", EmvSpec.PBOC_UP) shouldBe row

            val commaRow = sample(tag = "9F02", comment = "Amount, Authorised (Numeric)")
            dao.upsert(commaRow)
            dao.find("9F02", EmvSpec.GENERAL)?.comment shouldBe "Amount, Authorised (Numeric)"
        }
    }
})
