package cross.pda.app.ui.dialogs

import cross.pda.iso8583.Alignment
import cross.pda.iso8583.BitSpec
import cross.pda.iso8583.DataType
import cross.pda.iso8583.Encoding
import cross.pda.iso8583.LengthType
import cross.pda.storage.Database
import cross.pda.storage.DmpExporter
import cross.pda.storage.Iso8583FieldDao
import cross.pda.storage.Iso8583FieldProfile
import cross.pda.storage.SysParamDao
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.contain
import io.kotest.matchers.should
import java.nio.file.Files

/**
 * Pure-logic tests for [FieldEditorState].
 *
 * The state holder is intentionally Compose-free so it can be exercised
 * with plain JVM tests and reused from any UI shell. Tests cover the
 * load/edit/save round-trip plus DMP import/export.
 */
class FieldEditorStateTest : StringSpec({

    // ---------------------------------------------------------------
    // Fixtures
    // ---------------------------------------------------------------

    fun seededDb(): Database {
        val db = Database.inMemory()
        SysParamDao(db).upsert(1, "TestProfile")
        val dao = Iso8583FieldDao(db)
        val profile = Iso8583FieldProfile(
            mtiSpec = BitSpec(
                dataType = DataType.N,
                lengthType = LengthType.FIXED,
                maxLength = 4,
                dataEncoding = Encoding.BCD,
                lengthEncoding = Encoding.BCD,
                name = "MsgCode",
            ),
            fields = mapOf(
                2 to BitSpec(
                    dataType = DataType.N,
                    lengthType = LengthType.LLVAR,
                    maxLength = 19,
                    dataEncoding = Encoding.BCD,
                    lengthEncoding = Encoding.BCD,
                    name = "Pan",
                ),
                3 to BitSpec(
                    dataType = DataType.N,
                    lengthType = LengthType.FIXED,
                    maxLength = 6,
                    dataEncoding = Encoding.BCD,
                    lengthEncoding = Encoding.BCD,
                    name = "ProcCode",
                ),
            ),
        )
        dao.saveProfile(1, profile)
        return db
    }

    // ---------------------------------------------------------------
    // load()
    // ---------------------------------------------------------------

    "load populates rows from t_iso8583 in bit-ascending order" {
        seededDb().use { db ->
            val state = FieldEditorState(db, paramId = 1)
            state.load()

            val bits = state.rows.map { it.bit }
            bits shouldBe listOf(0, 2, 3)
            state.rows[0].name shouldBe "MsgCode"
            state.rows[1].name shouldBe "Pan"
            state.rows[1].lengthType shouldBe LengthType.LLVAR
            state.rows[2].maxLength shouldBe 6
        }
    }

    "load on a paramid that has no rows yields an empty state without throwing" {
        Database.inMemory().use { db ->
            val state = FieldEditorState(db, paramId = 999)
            state.load()
            state.rows shouldBe emptyList()
            state.error shouldBe null
        }
    }

    // ---------------------------------------------------------------
    // addRow / deleteRow / updateRow
    // ---------------------------------------------------------------

    "addRow appends a row whose bit is the smallest free bit >= 2" {
        seededDb().use { db ->
            val state = FieldEditorState(db, paramId = 1)
            state.load()
            // Existing bits: 0, 2, 3; first free is 4.
            state.addRow()
            state.rows.last().bit shouldBe 4

            // After another add, 5 is free.
            state.addRow()
            state.rows.last().bit shouldBe 5
        }
    }

    "addRow on an empty profile picks bit 2 (bit 1 is reserved)" {
        Database.inMemory().use { db ->
            SysParamDao(db).upsert(1, "Empty")
            val state = FieldEditorState(db, paramId = 1)
            state.load()
            state.addRow()
            state.rows.single().bit shouldBe 2
        }
    }

    "deleteRow removes the row at the given index" {
        seededDb().use { db ->
            val state = FieldEditorState(db, paramId = 1)
            state.load()
            // Drop bit 2 (Pan).
            state.deleteRow(1)
            state.rows.map { it.bit } shouldBe listOf(0, 3)
        }
    }

    "deleteRow with an out-of-range index is a no-op" {
        seededDb().use { db ->
            val state = FieldEditorState(db, paramId = 1)
            state.load()
            val before = state.rows.toList()
            state.deleteRow(99)
            state.rows shouldBe before
            state.deleteRow(-1)
            state.rows shouldBe before
        }
    }

    "updateRow replaces the row at the given index" {
        seededDb().use { db ->
            val state = FieldEditorState(db, paramId = 1)
            state.load()
            val edited = state.rows[1].copy(name = "PanRenamed", maxLength = 25)
            state.updateRow(1, edited)
            state.rows[1].name shouldBe "PanRenamed"
            state.rows[1].maxLength shouldBe 25
        }
    }

    "updateRow with an out-of-range index is a no-op" {
        seededDb().use { db ->
            val state = FieldEditorState(db, paramId = 1)
            state.load()
            val before = state.rows.toList()
            state.updateRow(42, state.rows[0].copy(name = "X"))
            state.rows shouldBe before
        }
    }

    // ---------------------------------------------------------------
    // save()
    // ---------------------------------------------------------------

    "save persists the current rows so a fresh DAO read sees them" {
        seededDb().use { db ->
            val state = FieldEditorState(db, paramId = 1)
            state.load()

            // Rename bit 2 and add bit 4.
            state.updateRow(1, state.rows[1].copy(name = "Pan2"))
            state.addRow()
            state.updateRow(state.rows.lastIndex, state.rows.last().copy(name = "NewField"))
            state.save()

            val reloaded = Iso8583FieldDao(db).loadProfile(1)
            reloaded.mtiSpec?.name shouldBe "MsgCode"
            reloaded.fields[2]?.name shouldBe "Pan2"
            reloaded.fields[4]?.name shouldBe "NewField"
        }
    }

    "save on an empty rows list clears t_iso8583 for that paramid" {
        seededDb().use { db ->
            val state = FieldEditorState(db, paramId = 1)
            state.load()
            // Delete every row, then save.
            while (state.rows.isNotEmpty()) state.deleteRow(0)
            state.save()

            val reloaded = Iso8583FieldDao(db).loadProfile(1)
            reloaded shouldBe Iso8583FieldProfile.EMPTY
        }
    }

    "save rejects rows with duplicate bit numbers and surfaces the error" {
        seededDb().use { db ->
            val state = FieldEditorState(db, paramId = 1)
            state.load()
            // Force a duplicate bit by editing row 2 to use bit 2.
            state.updateRow(2, state.rows[2].copy(bit = 2))
            state.save()
            state.error shouldNotBe null
            state.error!! should contain("duplicate")
            // DB unchanged: bit 3 still exists.
            Iso8583FieldDao(db).loadProfile(1).fields.keys shouldContain 3
        }
    }

    "save rejects a row with maxLength <= 0 and surfaces the error" {
        seededDb().use { db ->
            val state = FieldEditorState(db, paramId = 1)
            state.load()
            state.updateRow(1, state.rows[1].copy(maxLength = 0))
            state.save()
            state.error shouldNotBe null
            state.error!!.lowercase() should contain("maxlength")
        }
    }

    "save rejects a row whose bit is outside 0..128 and surfaces the error" {
        seededDb().use { db ->
            val state = FieldEditorState(db, paramId = 1)
            state.load()
            state.updateRow(1, state.rows[1].copy(bit = 200))
            state.save()
            state.error shouldNotBe null
            state.error!! should contain("bit")
        }
    }

    "save rejects bit 1 (reserved for the secondary-bitmap flag)" {
        seededDb().use { db ->
            val state = FieldEditorState(db, paramId = 1)
            state.load()
            state.updateRow(1, state.rows[1].copy(bit = 1))
            state.save()
            state.error shouldNotBe null
            state.error!! should contain("reserved")
        }
    }

    "save persists rows with B / ANS / Z data types via default encodings" {
        Database.inMemory().use { db ->
            SysParamDao(db).upsert(1, "Mixed")
            val state = FieldEditorState(db, paramId = 1)
            state.load()
            state.addRow() // bit 2 (default N/LLVAR/maxLength=1)
            state.updateRow(
                state.rows.lastIndex,
                state.rows.last().copy(
                    name = "Iccdata",
                    dataType = DataType.B,
                    lengthType = LengthType.LLLVAR,
                    maxLength = 255,
                ),
            )
            state.addRow() // bit 3
            state.updateRow(
                state.rows.lastIndex,
                state.rows.last().copy(
                    name = "TermID",
                    dataType = DataType.ANS,
                    lengthType = LengthType.FIXED,
                    maxLength = 8,
                ),
            )
            state.addRow() // bit 4
            state.updateRow(
                state.rows.lastIndex,
                state.rows.last().copy(
                    name = "Track2",
                    dataType = DataType.Z,
                    lengthType = LengthType.LLVAR,
                    maxLength = 37,
                ),
            )
            state.save()
            state.error shouldBe null

            val reloaded = Iso8583FieldDao(db).loadProfile(1)
            reloaded.fields[2]?.dataType shouldBe DataType.B
            reloaded.fields[2]?.dataEncoding shouldBe Encoding.BINARY
            reloaded.fields[3]?.dataType shouldBe DataType.ANS
            reloaded.fields[3]?.dataEncoding shouldBe Encoding.ASCII
            reloaded.fields[4]?.dataType shouldBe DataType.Z
            reloaded.fields[4]?.dataEncoding shouldBe Encoding.BCD
        }
    }

    "save clears a previous error on success" {
        seededDb().use { db ->
            val state = FieldEditorState(db, paramId = 1)
            state.load()
            // Trigger an error first.
            state.updateRow(1, state.rows[1].copy(maxLength = 0))
            state.save()
            state.error shouldNotBe null
            // Fix the row and save again.
            state.updateRow(1, state.rows[1].copy(maxLength = 19))
            state.save()
            state.error shouldBe null
        }
    }

    // ---------------------------------------------------------------
    // importDmp / exportDmp
    // ---------------------------------------------------------------

    "exportDmp writes a .dmp file that DmpExporter would produce" {
        seededDb().use { db ->
            val state = FieldEditorState(db, paramId = 1)
            state.load()
            val tmp = Files.createTempFile("fe-export", ".dmp").toFile()
            try {
                state.exportDmp(tmp)
                val written = tmp.readText()
                val expected = DmpExporter(db).export(1)
                written shouldBe expected
                // Sanity: header is present.
                written should contain("01,1,TestProfile")
                written should contain("INSERT INTO t_iso8583")
            } finally {
                tmp.delete()
            }
        }
    }

    "importDmp loads a .dmp into a fresh paramid and reloads state" {
        seededDb().use { sourceDb ->
            // Export the seeded BMI-like profile to a .dmp file.
            val dmp = DmpExporter(sourceDb).export(1)
            val file = Files.createTempFile("fe-import", ".dmp").toFile()
            try {
                file.writeText(dmp)

                // Fresh database; state initially has no rows under paramId 1.
                Database.inMemory().use { destDb ->
                    val state = FieldEditorState(destDb, paramId = 1)
                    state.load()
                    state.rows shouldBe emptyList()

                    val report = state.importDmp(file)
                    report.success shouldBe true
                    report.profileName shouldBe "TestProfile"
                    // Importer allocates a fresh id (=1 here, since destDb was empty).
                    report.profileId shouldBe 1
                    state.paramId shouldBe report.profileId
                    // State reloaded after import.
                    state.rows.map { it.bit } shouldBe listOf(0, 2, 3)
                    state.error shouldBe null
                }
            } finally {
                file.delete()
            }
        }
    }

    "importDmp followed by exportDmp produces the same .dmp content (round-trip)" {
        seededDb().use { sourceDb ->
            val original = DmpExporter(sourceDb).export(1)
            val inFile = Files.createTempFile("fe-rt-in", ".dmp").toFile()
            val outFile = Files.createTempFile("fe-rt-out", ".dmp").toFile()
            try {
                inFile.writeText(original)
                Database.inMemory().use { destDb ->
                    val state = FieldEditorState(destDb, paramId = 1)
                    state.importDmp(inFile)
                    state.exportDmp(outFile)
                    outFile.readText() shouldBe original
                }
            } finally {
                inFile.delete()
                outFile.delete()
            }
        }
    }

    "importDmp on a malformed file leaves state untouched and reports the failure" {
        seededDb().use { db ->
            val state = FieldEditorState(db, paramId = 1)
            state.load()
            val before = state.rows.toList()

            val bad = Files.createTempFile("fe-bad", ".dmp").toFile()
            try {
                // Provide a profile header so allocateId runs, then a busted SQL.
                bad.writeText("01,99,Broken\nINSERT INTO nonexistent_table VALUES(1);\n")
                val report = state.importDmp(bad)
                report.success shouldBe false
                report.errorMessage shouldNotBe null
                // Rows did not change (still pointing at the original paramId).
                state.rows.map { it.bit } shouldBe before.map { it.bit }
                state.paramId shouldBe 1
            } finally {
                bad.delete()
            }
        }
    }
})
