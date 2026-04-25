package cross.pda.app.ui.dialogs

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import cross.pda.iso8583.Alignment
import cross.pda.iso8583.BitSpec
import cross.pda.iso8583.DataType
import cross.pda.iso8583.Encoding
import cross.pda.iso8583.LengthType
import cross.pda.storage.Database
import cross.pda.storage.DmpExporter
import cross.pda.storage.DmpImporter
import cross.pda.storage.ImportReport
import cross.pda.storage.Iso8583FieldDao
import cross.pda.storage.Iso8583FieldProfile
import java.io.File

/**
 * UI-friendly view of one `t_iso8583` row.
 *
 * Wire-encoding fields ([dataEncoding] / [lengthEncoding]) are not stored
 * in the table — [Iso8583FieldDao] re-derives them from `datatype` on
 * load. We mirror that lossy projection here: editing UI only exposes
 * the seven user-visible columns (bit, name, dataType, lengthType,
 * maxLength, alignment, padding).
 *
 * Bit numbers follow the original PDA convention:
 *  - `0` is the MTI / MsgCode pseudo-field (mapped to [BitSpec] via
 *    [Iso8583FieldProfile.mtiSpec]);
 *  - `1` is reserved for the secondary-bitmap flag and is never edited;
 *  - `2..128` are normal data fields.
 */
data class FieldRow(
    val bit: Int,
    val name: String,
    val dataType: DataType,
    val lengthType: LengthType,
    val maxLength: Int,
    val alignment: Alignment,
    val padding: String,
)

/**
 * Pure-logic state holder for the ISO 8583 Field Editor dialog.
 *
 * Compose-free by design: the dialog is a thin renderer over this
 * object's [rows] list, [error] message, and CRUD methods, which means
 * every editing path can be exercised under a plain JVM unit test.
 *
 * Lifecycle:
 *  1. Construct with the [Database] handle and the initial [paramId].
 *  2. Call [load] to populate [rows] from `t_iso8583`.
 *  3. UI mutates rows via [addRow] / [deleteRow] / [updateRow].
 *  4. [save] validates and persists via [Iso8583FieldDao.saveProfile].
 *  5. [importDmp] / [exportDmp] do `.dmp` text round-trips. After a
 *     successful import the editor latches onto the freshly-allocated
 *     `paramId` (importer convention) and reloads its rows.
 *
 * Validation errors do not throw — they land in [error] so the dialog
 * can render them inline. The DB is left untouched on validation
 * failure; on the partial-write path [Iso8583FieldDao.saveProfile]
 * rolls back via [Database.withTransaction].
 */
class FieldEditorState(
    private val database: Database,
    paramId: Int,
) {

    // Compose-observable so the dialog recomposes on mutation. The state
    // primitives are JVM-friendly — plain unit tests read them directly.
    var paramId: Int by mutableStateOf(paramId)
        private set

    private val mutableRows = mutableStateListOf<FieldRow>()

    /** Current rows, in display order (bit-ascending). */
    val rows: List<FieldRow> get() = mutableRows

    /** Last validation / persistence error, or `null` if the last operation succeeded. */
    var error: String? by mutableStateOf<String?>(null)
        private set

    private val dao: Iso8583FieldDao get() = Iso8583FieldDao(database)

    // ------------------------------------------------------------------
    // load
    // ------------------------------------------------------------------

    /**
     * Reload [rows] from the current [paramId]. Existing UI edits are
     * discarded; pair this with a "discard changes?" confirmation in the
     * caller if needed.
     */
    fun load() {
        val profile = dao.loadProfile(paramId)
        mutableRows.clear()
        mutableRows.addAll(toRows(profile))
        error = null
    }

    // ------------------------------------------------------------------
    // mutators
    // ------------------------------------------------------------------

    /**
     * Append a new row using the smallest free bit number in `2..128`.
     * The default shape (`N` / `LLVAR` / `maxLength=1`) is a safe
     * placeholder that the user is expected to edit before saving.
     */
    fun addRow() {
        val used = mutableRows.map { it.bit }.toSet()
        val nextBit = (2..128).firstOrNull { it !in used } ?: return
        mutableRows.add(
            FieldRow(
                bit = nextBit,
                name = "",
                dataType = DataType.N,
                lengthType = LengthType.LLVAR,
                maxLength = 1,
                alignment = Alignment.AUTO,
                padding = "",
            ),
        )
        // Keep the user-facing list bit-sorted so freshly-added rows
        // settle into the natural ascending order on the next render.
        sortRows()
    }

    /** Remove the row at [index]; out-of-range values are a no-op. */
    fun deleteRow(index: Int) {
        if (index !in mutableRows.indices) return
        mutableRows.removeAt(index)
    }

    /** Replace the row at [index] with [row]; out-of-range values are a no-op. */
    fun updateRow(index: Int, row: FieldRow) {
        if (index !in mutableRows.indices) return
        mutableRows[index] = row
        // Re-sort defensively in case the user changed [FieldRow.bit].
        sortRows()
    }

    private fun sortRows() {
        // Bit ordering: ascending by absolute value, matching the PDA's
        // `ORDER BY abs(bitno) ASC` query.
        val sorted = mutableRows.sortedBy { kotlin.math.abs(it.bit) }
        mutableRows.clear()
        mutableRows.addAll(sorted)
    }

    // ------------------------------------------------------------------
    // save
    // ------------------------------------------------------------------

    /**
     * Persist the current [rows] to `t_iso8583`. Validation runs first;
     * a failure populates [error] and leaves the DB untouched. Success
     * clears [error].
     */
    fun save() {
        val validationError = validate(mutableRows)
        if (validationError != null) {
            error = validationError
            return
        }
        try {
            val profile = toProfile(mutableRows)
            dao.saveProfile(paramId, profile)
            error = null
        } catch (t: Throwable) {
            // Iso8583FieldProfile.init or JDBC may still reject content
            // that the cheap front-line checks let through.
            error = t.message ?: t.javaClass.simpleName
        }
    }

    // ------------------------------------------------------------------
    // .dmp import / export
    // ------------------------------------------------------------------

    /**
     * Import [file] as a `.dmp` script. On success, switches [paramId] to
     * the freshly-allocated profile id (per [DmpImporter] convention)
     * and reloads [rows]. On failure, state is left untouched.
     */
    fun importDmp(file: File): ImportReport {
        val content = file.readText()
        val report = DmpImporter(database).import(content)
        if (report.success && report.profileId != null) {
            paramId = report.profileId!!
            load()
            error = null
        } else if (!report.success) {
            error = report.errorMessage ?: "import failed"
        }
        return report
    }

    /**
     * Export the current [paramId]'s tables as a PDA-compatible `.dmp`
     * text dump and write to [file]. Note that this dumps the database
     * state — call [save] first if you want unsaved row edits to land
     * in the export.
     */
    fun exportDmp(file: File) {
        val content = DmpExporter(database).export(paramId)
        file.writeText(content)
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private fun toRows(profile: Iso8583FieldProfile): List<FieldRow> {
        val out = mutableListOf<FieldRow>()
        profile.mtiSpec?.let { out.add(rowOf(0, it)) }
        for ((bit, spec) in profile.fields.toSortedMap(compareBy { kotlin.math.abs(it) })) {
            out.add(rowOf(bit, spec))
        }
        return out
    }

    private fun rowOf(bit: Int, spec: BitSpec): FieldRow = FieldRow(
        bit = bit,
        name = spec.name,
        dataType = spec.dataType,
        lengthType = spec.lengthType,
        maxLength = spec.maxLength,
        alignment = spec.alignment,
        padding = spec.padding,
    )

    private fun toProfile(rows: List<FieldRow>): Iso8583FieldProfile {
        val mtiRow = rows.firstOrNull { it.bit == 0 }
        val mtiSpec = mtiRow?.let { specOf(it) }
        val fieldRows = rows.filter { it.bit != 0 }
        val fields = LinkedHashMap<Int, BitSpec>()
        for (row in fieldRows) {
            fields[row.bit] = specOf(row)
        }
        return Iso8583FieldProfile(mtiSpec = mtiSpec, fields = fields)
    }

    private fun specOf(row: FieldRow): BitSpec = BitSpec(
        dataType = row.dataType,
        lengthType = row.lengthType,
        maxLength = row.maxLength,
        // Re-derive default encodings from datatype to mirror the DAO's
        // round-trip behaviour. Custom encodings are not user-editable
        // because t_iso8583 doesn't have columns for them.
        dataEncoding = defaultDataEncoding(row.dataType),
        lengthEncoding = defaultLengthEncoding(row.dataType),
        name = row.name,
        alignment = row.alignment,
        padding = row.padding,
    )

    private fun defaultDataEncoding(t: DataType): Encoding = when (t) {
        DataType.A, DataType.AN, DataType.ANS -> Encoding.ASCII
        DataType.B -> Encoding.BINARY
        DataType.N, DataType.Z -> Encoding.BCD
    }

    private fun defaultLengthEncoding(t: DataType): Encoding = when (t) {
        DataType.A, DataType.AN, DataType.ANS -> Encoding.ASCII
        DataType.B, DataType.N, DataType.Z -> Encoding.BCD
    }

    /**
     * Cheap pre-flight checks that produce user-friendly errors before
     * we hand the rows to [Iso8583FieldProfile]. Returns `null` when the
     * rows are acceptable.
     */
    private fun validate(rows: List<FieldRow>): String? {
        val seen = mutableSetOf<Int>()
        for (row in rows) {
            if (row.bit !in 0..128) {
                return "bit ${row.bit}: out of range (must be 0..128)"
            }
            if (row.bit == 1) {
                return "bit 1 is reserved for the secondary-bitmap flag"
            }
            if (!seen.add(row.bit)) {
                return "bit ${row.bit}: duplicate row"
            }
            if (row.maxLength <= 0) {
                return "bit ${row.bit}: maxLength must be positive (got ${row.maxLength})"
            }
        }
        return null
    }
}
