package cross.pda.app.ui.dialogs

import cross.pda.storage.Database
import cross.pda.storage.EmvDataClass
import cross.pda.storage.EmvSource
import cross.pda.storage.EmvSpec
import cross.pda.storage.EmvTag
import cross.pda.storage.EmvTagDao
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

/**
 * Pure-logic tests for the "Set TLV Info" dialog state holder.
 *
 * Each test uses an in-memory SQLite DB seeded by hand so the test
 * stays independent of the bundled 330-row TSV. Tests assert the
 * state-holder API (load/setSearch/addRow/updateRow/deleteRow/save)
 * matches the spec in `reports/13_emvtlv_tab_function_reverse.md`.
 */
class SetTlvInfoStateTest : StringSpec({

    fun seed(
        tag: String,
        name: String,
        source: EmvSource = EmvSource.TERMINAL,
        spec: EmvSpec = EmvSpec.GENERAL,
        dataClass: EmvDataClass = EmvDataClass.NUMERIC,
        length: String = "6",
    ) = EmvTag(
        tag = tag,
        spec = spec,
        source = source,
        type = dataClass,
        maxlen = length,
        comment = name,
    )

    "load() reads all rows from DAO and exposes them in listAll order" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(
                listOf(
                    seed("9F02", "Amount, Authorised"),
                    seed("42", "IIN"),
                    seed("9F03", "Amount, Other"),
                ),
            )
            val state = SetTlvInfoState(dao)
            state.load()
            // EmvTagDao.listAll orders by length(tag), tag ASC.
            state.rows.map { it.tag } shouldContainExactly listOf("42", "9F02", "9F03")
            state.filteredRows.map { it.tag } shouldContainExactly listOf("42", "9F02", "9F03")
        }
    }

    "load() flags rows whose source != USER as system entries" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(
                listOf(
                    seed("42", "IIN", source = EmvSource.TERMINAL),
                    seed("9F02", "Amount", source = EmvSource.ICC),
                ),
            )
            val state = SetTlvInfoState(dao)
            state.load()
            // EmvSource has no USER variant — every seeded row is "system".
            state.rows.all { it.isSystem } shouldBe true
        }
    }

    "setSearch(\"9F\") filters to tags starting with 9F (case-insensitive)" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(
                listOf(
                    seed("42", "IIN"),
                    seed("9F02", "Amount, Authorised"),
                    seed("9F03", "Amount, Other"),
                    seed("DF01", "Proprietary"),
                ),
            )
            val state = SetTlvInfoState(dao)
            state.load()

            state.setSearch("9F")
            state.searchQuery shouldBe "9F"
            state.filteredRows.map { it.tag } shouldContainExactly listOf("9F02", "9F03")

            // Lowercase query still matches (case-insensitive prefix).
            state.setSearch("9f")
            state.filteredRows.map { it.tag } shouldContainExactly listOf("9F02", "9F03")
        }
    }

    "setSearch matches tag prefix OR name substring" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(
                listOf(
                    seed("42", "IIN"),
                    seed("9F02", "Amount, Authorised"),
                    seed("9F03", "Amount, Other"),
                    seed("50", "Application Label"),
                ),
            )
            val state = SetTlvInfoState(dao)
            state.load()

            state.setSearch("amount")
            state.filteredRows.map { it.tag } shouldContainExactly listOf("9F02", "9F03")
        }
    }

    "setSearch with empty query restores full row list" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(listOf(seed("42", "IIN"), seed("9F02", "Amount")))
            val state = SetTlvInfoState(dao)
            state.load()

            state.setSearch("9F")
            state.filteredRows shouldHaveSize 1

            state.setSearch("")
            state.filteredRows shouldHaveSize 2
        }
    }

    "addRow() appends a blank user row marked editable" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(listOf(seed("42", "IIN")))
            val state = SetTlvInfoState(dao)
            state.load()
            state.rows shouldHaveSize 1

            state.addRow()
            state.rows shouldHaveSize 2

            val added = state.rows.last()
            added.tag shouldBe ""
            added.name shouldBe ""
            added.source shouldBe EmvSource.TERMINAL
            added.isSystem shouldBe false
        }
    }

    "addRow() shows up in filteredRows when search is empty" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            val state = SetTlvInfoState(dao)
            state.load()

            state.addRow()
            state.filteredRows shouldHaveSize 1
        }
    }

    "updateRow(index, updated) modifies in-memory rows without touching DB" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(listOf(seed("42", "IIN")))
            val state = SetTlvInfoState(dao)
            state.load()

            val updated = state.rows[0].copy(name = "Renamed", tag = "9F02")
            state.updateRow(0, updated)

            state.rows[0].tag shouldBe "9F02"
            state.rows[0].name shouldBe "Renamed"
            // DB unchanged until save().
            dao.listAll().single().comment shouldBe "IIN"
            dao.listAll().single().tag shouldBe "42"
        }
    }

    "updateRow keeps system flag so UI can warn on user override" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(listOf(seed("42", "IIN", source = EmvSource.TERMINAL)))
            val state = SetTlvInfoState(dao)
            state.load()

            val before = state.rows[0]
            before.isSystem shouldBe true

            // User edits a system row — flag must persist so UI can mark it.
            state.updateRow(0, before.copy(name = "Edited"))
            state.rows[0].isSystem shouldBe true
            state.rows[0].name shouldBe "Edited"
        }
    }

    "deleteRow(index) removes the row from the in-memory list" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(listOf(seed("42", "IIN"), seed("9F02", "Amount")))
            val state = SetTlvInfoState(dao)
            state.load()
            state.rows shouldHaveSize 2

            state.deleteRow(0)
            state.rows shouldHaveSize 1
            state.rows[0].tag shouldBe "9F02"
            // DB unchanged until save().
            dao.count() shouldBe 2
        }
    }

    "deleteRow on out-of-range index throws IndexOutOfBoundsException" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            val state = SetTlvInfoState(dao)
            state.load()
            try {
                state.deleteRow(0)
                throw AssertionError("expected IndexOutOfBoundsException")
            } catch (_: IndexOutOfBoundsException) {
                // ok
            }
        }
    }

    "save() persists added rows; reload from a fresh DAO returns the same data" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(listOf(seed("42", "IIN")))

            val state = SetTlvInfoState(dao)
            state.load()
            state.addRow()
            state.updateRow(
                state.rows.lastIndex,
                state.rows.last().copy(tag = "DF01", name = "Custom"),
            )
            state.save()

            // Fresh DAO → DB-only view.
            val freshDao = EmvTagDao(db)
            val persisted = freshDao.listAll()
            persisted.map { it.tag }.sorted() shouldContainExactly listOf("42", "DF01")
            persisted.first { it.tag == "DF01" }.comment shouldBe "Custom"
        }
    }

    "save() persists row deletes; reload from fresh DAO confirms removal" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(
                listOf(
                    seed("42", "IIN"),
                    seed("9F02", "Amount"),
                    seed("9F03", "Other"),
                ),
            )
            val state = SetTlvInfoState(dao)
            state.load()
            state.rows shouldHaveSize 3

            // Delete the middle row.
            state.deleteRow(1)
            state.save()

            val freshDao = EmvTagDao(db)
            freshDao.listAll().map { it.tag } shouldContainExactly listOf("42", "9F03")
        }
    }

    "save() persists in-place edits to existing rows" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(listOf(seed("9F02", "Old Name")))
            val state = SetTlvInfoState(dao)
            state.load()

            state.updateRow(0, state.rows[0].copy(name = "New Name"))
            state.save()

            EmvTagDao(db).listAll().single().comment shouldBe "New Name"
        }
    }

    "save() preserves duplicate (tag, spec) rows from the original dictionary" {
        // The 330-row dictionary has 10 legitimate (tag, spec) duplicates.
        // save() must not collapse them.
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(
                listOf(
                    seed("9F5C", "JCB-meaning-A", spec = EmvSpec.JCB),
                    seed("9F5C", "JCB-meaning-B", spec = EmvSpec.JCB),
                ),
            )
            val state = SetTlvInfoState(dao)
            state.load()
            state.rows shouldHaveSize 2

            // Save without changes — duplicates must survive.
            state.save()
            EmvTagDao(db).count() shouldBe 2
        }
    }

    "save() rolls back the full overwrite when an insert fails" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(listOf(seed("42", "original")))
            db.connection.createStatement().use { stmt ->
                stmt.execute(
                    """
                    CREATE TRIGGER fail_emvtlv_state_insert
                    BEFORE INSERT ON t_emvtlv
                    WHEN NEW.tag = 'DEAD'
                    BEGIN
                        SELECT RAISE(ABORT, 'emvtlv insert failed');
                    END
                    """.trimIndent()
                )
            }

            val state = SetTlvInfoState(dao)
            state.load()
            state.updateRow(0, state.rows[0].copy(tag = "9F02", name = "new"))
            state.addRow()
            state.updateRow(state.rows.lastIndex, state.rows.last().copy(tag = "DEAD", name = "boom"))

            shouldThrow<Exception> { state.save() }

            EmvTagDao(db).listAll().single().let { row ->
                row.tag shouldBe "42"
                row.comment shouldBe "original"
            }
        }
    }

    "save() then load() returns the same EmvTag content (isSystem reset)" {
        // After save + reload every row is sourced from the DAO again, so
        // `isSystem` flips back to true. The persisted EMV data must match
        // the in-memory snapshot regardless.
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(listOf(seed("42", "IIN")))
            val state = SetTlvInfoState(dao)
            state.load()

            state.addRow()
            state.updateRow(
                state.rows.lastIndex,
                state.rows.last().copy(tag = "DF01", name = "Custom"),
            )
            state.save()

            val tagContentBefore = state.rows.map { it.toEmvTag() }
            state.load()
            state.rows.map { it.toEmvTag() } shouldBe tagContentBefore
            // Reloaded user row is classified as system (DAO has no USER source).
            state.rows.all { it.isSystem } shouldBe true
        }
    }

    "filteredRows reflects rows added after a search is set" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            val state = SetTlvInfoState(dao)
            state.load()
            state.setSearch("DF")

            state.addRow()
            state.updateRow(0, state.rows[0].copy(tag = "DF01", name = "Match"))
            state.filteredRows shouldHaveSize 1

            state.updateRow(0, state.rows[0].copy(tag = "9F02"))
            state.filteredRows shouldHaveSize 0
        }
    }

    "EmvTlvRow.toEmvTag() converts cleanly back to the storage record" {
        val row = EmvTlvRow(
            tag = "9F02",
            spec = EmvSpec.GENERAL,
            source = EmvSource.TERMINAL,
            dataClass = EmvDataClass.NUMERIC,
            length = "6",
            name = "Amount",
            isSystem = false,
        )
        row.toEmvTag() shouldBe EmvTag(
            tag = "9F02",
            spec = EmvSpec.GENERAL,
            source = EmvSource.TERMINAL,
            type = EmvDataClass.NUMERIC,
            maxlen = "6",
            comment = "Amount",
        )
    }

    "EmvTlvRow.fromEmvTag uses isSystem=true (DAO has no USER source)" {
        val tag = EmvTag(
            tag = "9F02",
            spec = EmvSpec.GENERAL,
            source = EmvSource.TERMINAL,
            type = EmvDataClass.NUMERIC,
            maxlen = "6",
            comment = "Amount",
        )
        val row = EmvTlvRow.fromEmvTag(tag)
        row.isSystem shouldBe true
        row.toEmvTag() shouldBe tag
    }

    "rows snapshot is independent of the previous list (immutability)" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(listOf(seed("42", "IIN")))
            val state = SetTlvInfoState(dao)
            state.load()

            val snapshotBefore = state.rows
            state.addRow()
            // The captured reference must NOT have been mutated.
            snapshotBefore shouldHaveSize 1
            state.rows shouldHaveSize 2
            state.rows shouldNotBe snapshotBefore
        }
    }
})
