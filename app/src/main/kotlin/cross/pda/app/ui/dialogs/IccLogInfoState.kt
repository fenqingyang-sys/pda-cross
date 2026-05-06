package cross.pda.app.ui.dialogs

import cross.pda.storage.IccLogAction
import cross.pda.storage.IccLogInfo
import cross.pda.storage.IccLogInfoDao

/**
 * UI-side projection of one `t_iccloginfo` row.
 *
 * Carried as a separate type from [IccLogInfo] so the dialog can hold
 * partially-edited rows (empty `data`, blank `comment`) without
 * round-tripping through the DAO. [toIccLogInfo] performs the final
 * shape-cast at save time.
 */
data class IccLogInfoRow(
    val type: Int,
    val data: String,
    val action: IccLogAction,
    val comment: String,
) {
    fun toIccLogInfo(): IccLogInfo = IccLogInfo(
        type = type,
        data = data,
        action = action,
        comment = comment,
    )

    companion object {
        fun fromIccLogInfo(rule: IccLogInfo): IccLogInfoRow = IccLogInfoRow(
            type = rule.type,
            data = rule.data,
            action = rule.action,
            comment = rule.comment,
        )

        /** Defaults for a freshly added row in the F26 dialog. */
        fun blank(): IccLogInfoRow = IccLogInfoRow(
            type = 1,
            data = "",
            action = IccLogAction.COMMAND,
            comment = "",
        )
    }
}

/**
 * Pure-logic state holder for the F26 IccLogInfoDialog.
 *
 * Mirrors [SetTlvInfoState] field-for-field: load/setSearch/addRow/
 * updateRow/deleteRow/save. Compose-free so it can be unit-tested with
 * an in-memory SQLite DB.
 *
 * Persistence model: full overwrite (`deleteAll()` then `saveAll(rows)`).
 * The DAO has no row IDs, and the `(type, data, action)` triple is
 * not enforced as UNIQUE in the underlying schema (tolerant of
 * `.dmp` re-imports), so a per-row diff would race the natural key
 * during edits.
 *
 * V11 note: the DAO already orders [IccLogInfoDao.listAll] by
 * `length(data) DESC` so longer markers shadow shorter prefixes
 * during ICC log line classification (fix from F3). The dialog
 * preserves that ordering by reading through [IccLogInfoDao.listAll]
 * directly.
 */
class IccLogInfoState(private val dao: IccLogInfoDao) {

    private var _rows: List<IccLogInfoRow> = emptyList()
    private var _searchQuery: String = ""

    val rows: List<IccLogInfoRow> get() = _rows
    val searchQuery: String get() = _searchQuery

    /**
     * [rows] narrowed by [searchQuery]. A non-empty query matches any
     * row whose `data` contains the query as a substring
     * (case-insensitive). Empty query returns the full list.
     */
    val filteredRows: List<IccLogInfoRow>
        get() {
            val q = _searchQuery
            if (q.isEmpty()) return _rows
            val lower = q.lowercase()
            return _rows.filter { it.data.lowercase().contains(lower) }
        }

    /** Re-read all rows from the DAO. Discards unsaved in-memory edits. */
    fun load() {
        _rows = dao.listAll().map(IccLogInfoRow::fromIccLogInfo)
    }

    fun setSearch(query: String) {
        _searchQuery = query
    }

    fun addRow() {
        _rows = _rows + IccLogInfoRow.blank()
    }

    fun deleteRow(index: Int) {
        if (index !in _rows.indices) {
            throw IndexOutOfBoundsException(
                "deleteRow($index) on list of size ${_rows.size}",
            )
        }
        _rows = _rows.toMutableList().also { it.removeAt(index) }
    }

    fun updateRow(index: Int, updated: IccLogInfoRow) {
        if (index !in _rows.indices) {
            throw IndexOutOfBoundsException(
                "updateRow($index) on list of size ${_rows.size}",
            )
        }
        _rows = _rows.toMutableList().also { it[index] = updated }
    }

    /**
     * Persist every row to the DAO inside a single transaction.
     *
     * Validation runs first; on failure the DB is left untouched and
     * the offending row's index/data is named in the exception message.
     */
    fun save() {
        _rows.forEachIndexed { idx, row -> validate(idx, row) }
        val snapshot = _rows.map(IccLogInfoRow::toIccLogInfo)
        dao.deleteAll()
        dao.saveAll(snapshot)
    }

    private fun validate(index: Int, row: IccLogInfoRow) {
        require(row.data.isNotEmpty()) {
            "row $index: data marker must not be empty"
        }
    }
}
