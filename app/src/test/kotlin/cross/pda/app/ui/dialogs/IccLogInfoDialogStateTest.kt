package cross.pda.app.ui.dialogs

import cross.pda.storage.Database
import cross.pda.storage.IccLogAction
import cross.pda.storage.IccLogInfo
import cross.pda.storage.IccLogInfoDao
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain

/**
 * Pure-logic tests for [IccLogInfoState] — the F26 ICC log classifier
 * editor backing `t_iccloginfo`.
 *
 * Mirrors the SetTlvInfoState contract (load/setSearch/addRow/updateRow
 * /deleteRow/save) so the dialog UI can layer on top with the same
 * shape. The DAO has no row IDs, so [save] is a full overwrite — the
 * `(type, data, action)` triple uniquely identifies a logical row.
 */
class IccLogInfoDialogStateTest : StringSpec({

    fun rule(
        type: Int = 1,
        data: String = "APDU SEND:",
        action: IccLogAction = IccLogAction.COMMAND,
        comment: String = "",
    ) = IccLogInfo(type, data, action, comment)

    // ---------------------------------------------------------------
    // load + listAll wiring
    // ---------------------------------------------------------------

    "load() reads all rows from the DAO" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            dao.saveAll(
                listOf(
                    rule(data = "APDU SEND:", action = IccLogAction.COMMAND),
                    rule(data = "APDU RECV:", action = IccLogAction.RESPONSE),
                ),
            )
            val state = IccLogInfoState(dao)
            state.load()
            state.rows.map { it.data } shouldContainExactlyInAnyOrder
                listOf("APDU SEND:", "APDU RECV:")
        }
    }

    // ---------------------------------------------------------------
    // CRUD: add → save observed by DAO
    // ---------------------------------------------------------------

    "addRow then save persists a new classifier rule" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            dao.saveAll(listOf(rule(data = "APDU SEND:", action = IccLogAction.COMMAND)))

            val state = IccLogInfoState(dao)
            state.load()
            state.addRow()
            state.updateRow(
                state.rows.lastIndex,
                state.rows.last().copy(
                    type = 1,
                    data = "APDU RECV:",
                    action = IccLogAction.RESPONSE,
                    comment = "Response marker",
                ),
            )
            state.save()

            IccLogInfoDao(db).listAll().map { it.data } shouldContainExactlyInAnyOrder
                listOf("APDU SEND:", "APDU RECV:")
        }
    }

    // ---------------------------------------------------------------
    // CRUD: update → save persists comment edits
    // ---------------------------------------------------------------

    "updateRow then save persists edits to comment" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            dao.saveAll(listOf(rule(comment = "old")))

            val state = IccLogInfoState(dao)
            state.load()
            state.updateRow(0, state.rows[0].copy(comment = "new"))
            state.save()

            IccLogInfoDao(db).listAll().single().comment shouldBe "new"
        }
    }

    // ---------------------------------------------------------------
    // CRUD: delete → save removes from DAO
    // ---------------------------------------------------------------

    "deleteRow then save removes the row from the DAO" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            dao.saveAll(
                listOf(
                    rule(data = "A", action = IccLogAction.COMMAND),
                    rule(data = "B", action = IccLogAction.RESPONSE),
                ),
            )

            val state = IccLogInfoState(dao)
            state.load()
            state.deleteRow(0)
            state.save()

            IccLogInfoDao(db).listAll().map { it.data } shouldBe listOf("B")
        }
    }

    // ---------------------------------------------------------------
    // Validation: data marker must not be empty
    // ---------------------------------------------------------------

    "save rejects rows with an empty data marker" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            val state = IccLogInfoState(dao)
            state.load()
            state.addRow()
            // Default blank user row leaves data = ""
            val ex = shouldThrow<IllegalArgumentException> { state.save() }
            ex.message!! shouldContain "data"
            IccLogInfoDao(db).count() shouldBe 0
        }
    }

    "save accepts a valid row" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            val state = IccLogInfoState(dao)
            state.load()
            state.addRow()
            state.updateRow(
                0,
                state.rows[0].copy(
                    type = 1,
                    data = "STATUS:",
                    action = IccLogAction.STATUS,
                    comment = "Status marker",
                ),
            )
            state.save()

            IccLogInfoDao(db).listAll() shouldHaveSize 1
        }
    }

    // ---------------------------------------------------------------
    // Search filter
    // ---------------------------------------------------------------

    "setSearch filters rows by data substring (case-insensitive)" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            dao.saveAll(
                listOf(
                    rule(data = "APDU SEND:", action = IccLogAction.COMMAND),
                    rule(data = "APDU RECV:", action = IccLogAction.RESPONSE),
                    rule(data = "STATUS:", action = IccLogAction.STATUS),
                ),
            )
            val state = IccLogInfoState(dao)
            state.load()

            state.setSearch("apdu")
            state.filteredRows.map { it.data } shouldContainExactlyInAnyOrder
                listOf("APDU SEND:", "APDU RECV:")

            state.setSearch("")
            state.filteredRows shouldHaveSize 3
        }
    }

    // ---------------------------------------------------------------
    // Snapshot immutability — same contract as SetTlvInfoState
    // ---------------------------------------------------------------

    "rows snapshot is independent across mutations" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            dao.saveAll(listOf(rule()))
            val state = IccLogInfoState(dao)
            state.load()

            val before = state.rows
            state.addRow()
            before shouldHaveSize 1
            state.rows shouldHaveSize 2
            state.rows shouldNotBe before
        }
    }

    // ---------------------------------------------------------------
    // Reload picks up DAO changes (refresh after save)
    // ---------------------------------------------------------------

    "save then reload returns the same in-memory data the DAO holds" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            dao.saveAll(listOf(rule()))
            val state = IccLogInfoState(dao)
            state.load()

            state.addRow()
            state.updateRow(
                state.rows.lastIndex,
                state.rows.last().copy(
                    type = 2,
                    data = "DEAD",
                    action = IccLogAction.IGNORE,
                    comment = "Hex marker",
                ),
            )
            state.save()
            val before = state.rows.map { it.toIccLogInfo() }

            state.load()
            state.rows.map { it.toIccLogInfo() } shouldContainExactlyInAnyOrder before
        }
    }

    "save rolls back the full overwrite when an insert fails" {
        Database.inMemory().use { db ->
            val dao = IccLogInfoDao(db)
            dao.saveAll(listOf(rule(data = "ORIGINAL", comment = "original")))
            db.connection.createStatement().use { stmt ->
                stmt.execute(
                    """
                    CREATE TRIGGER fail_iccloginfo_state_insert
                    BEFORE INSERT ON t_iccloginfo
                    WHEN NEW.data = 'DEAD'
                    BEGIN
                        SELECT RAISE(ABORT, 'iccloginfo insert failed');
                    END
                    """.trimIndent()
                )
            }

            val state = IccLogInfoState(dao)
            state.load()
            state.updateRow(0, state.rows[0].copy(data = "NEXT", comment = "new"))
            state.addRow()
            state.updateRow(state.rows.lastIndex, state.rows.last().copy(data = "DEAD", comment = "boom"))

            shouldThrow<Exception> { state.save() }

            val rows = IccLogInfoDao(db).listAll()
            rows.single().data shouldBe "ORIGINAL"
            rows.single().comment shouldBe "original"
        }
    }
})
