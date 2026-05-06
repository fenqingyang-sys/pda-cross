package cross.pda.app.ui.dialogs

import cross.pda.storage.Database
import cross.pda.storage.EmvDataClass
import cross.pda.storage.EmvSource
import cross.pda.storage.EmvSpec
import cross.pda.storage.EmvTag
import cross.pda.storage.EmvTagDao
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

/**
 * Pure-logic tests for the F25 EmvTlvSettingDialog (a.k.a. "DIY tags"
 * editor for `t_emvtlv`).
 *
 * The dialog reuses [SetTlvInfoState] — it already wraps the DAO and
 * supports add/update/delete/save round-trips. These tests focus on
 * the *contract* the EmvtlvPage button relies on:
 *
 *  1. add → save persists a new row via the DAO.
 *  2. update → save persists in-place comment/name edits.
 *  3. delete → save removes the row.
 *  4. Input validation rejects empty / non-hex tags so a corrupt row
 *     can never reach the DAO.
 *
 * Each test uses an in-memory SQLite DB so the path matches production.
 */
class EmvTlvSettingDialogStateTest : StringSpec({

    fun seed(
        tag: String,
        name: String,
        source: EmvSource = EmvSource.TERMINAL,
        spec: EmvSpec = EmvSpec.GENERAL,
        dataClass: EmvDataClass = EmvDataClass.NUMERIC,
        length: String = "6",
    ) = EmvTag(tag, spec, source, dataClass, length, name)

    // ---------------------------------------------------------------
    // CRUD: add → save → DAO.insert observed
    // ---------------------------------------------------------------

    "addRow then save persists a brand-new row to the DAO" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(listOf(seed("42", "IIN")))

            val state = SetTlvInfoState(dao)
            state.load()
            state.addRow()
            state.updateRow(
                state.rows.lastIndex,
                state.rows.last().copy(tag = "DF7F", name = "DIY Tag"),
            )
            state.save()

            // Fresh DAO observes the persisted row.
            val persisted = EmvTagDao(db).listAll().map { it.tag to it.comment }
            persisted shouldContainExactlyInAnyOrder listOf(
                "42" to "IIN",
                "DF7F" to "DIY Tag",
            )
        }
    }

    // ---------------------------------------------------------------
    // CRUD: update → save persists in place
    // ---------------------------------------------------------------

    "updateRow then save persists name edits to the DAO" {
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

    // ---------------------------------------------------------------
    // CRUD: delete → save removes from DAO
    // ---------------------------------------------------------------

    "deleteRow then save removes the row from the DAO" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(
                listOf(
                    seed("42", "IIN"),
                    seed("9F02", "Amount"),
                ),
            )

            val state = SetTlvInfoState(dao)
            state.load()
            state.deleteRow(0)
            state.save()

            EmvTagDao(db).listAll().map { it.tag } shouldBe listOf("9F02")
        }
    }

    // ---------------------------------------------------------------
    // Input validation: tag must be hex and non-empty
    // ---------------------------------------------------------------

    "save rejects rows with an empty tag (validation, no DAO write)" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            val state = SetTlvInfoState(dao)
            state.load()
            state.addRow()
            // Blank user row has tag = "" — must not reach the DAO.
            val ex = shouldThrow<IllegalArgumentException> { state.save() }
            ex.message!! shouldContain "tag"
            // DB unchanged.
            EmvTagDao(db).count() shouldBe 0
        }
    }

    "save rejects rows whose tag contains non-hex characters" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            val state = SetTlvInfoState(dao)
            state.load()
            state.addRow()
            state.updateRow(0, state.rows[0].copy(tag = "ZZ", name = "bad"))

            shouldThrow<IllegalArgumentException> { state.save() }
            EmvTagDao(db).count() shouldBe 0
        }
    }

    "save rejects rows whose tag has an odd hex length" {
        // EMV tags are always whole bytes; an odd-length hex string is
        // never a valid tag. The validation matches BER-TLV encoding.
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            val state = SetTlvInfoState(dao)
            state.load()
            state.addRow()
            state.updateRow(0, state.rows[0].copy(tag = "9F0", name = "bad"))

            shouldThrow<IllegalArgumentException> { state.save() }
            EmvTagDao(db).count() shouldBe 0
        }
    }

    "save accepts valid uppercase hex tags after edit" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            val state = SetTlvInfoState(dao)
            state.load()
            state.addRow()
            state.updateRow(0, state.rows[0].copy(tag = "DF8301", name = "Custom"))
            state.save()

            EmvTagDao(db).listAll().single().tag shouldBe "DF8301"
        }
    }

    "save accepts lowercase hex by normalising to uppercase" {
        // The dialog's text-field uppercases on input, but defence in
        // depth: the validator must accept "9f02" and persist "9F02".
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            val state = SetTlvInfoState(dao)
            state.load()
            state.addRow()
            state.updateRow(0, state.rows[0].copy(tag = "9f02", name = "lower"))
            state.save()

            EmvTagDao(db).listAll().single().tag shouldBe "9F02"
        }
    }
})
