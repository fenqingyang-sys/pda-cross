package cross.pda.app.ui.dialogs

import cross.pda.storage.EmvDataClass
import cross.pda.storage.EmvSource
import cross.pda.storage.EmvSpec
import cross.pda.storage.EmvTag
import cross.pda.storage.EmvTagDao

/**
 * UI-side projection of one `t_emvtlv` row.
 *
 * Mirrors [EmvTag] field-for-field plus an [isSystem] flag derived
 * from the original row's source. Rows seeded from the bundled 330-row
 * dictionary (every row inserted via [cross.pda.storage.EmvTagSeed])
 * are treated as "system" so the dialog can render them with a badge
 * and warn when the user overrides them.
 *
 * The [EmvSource] enum has no `USER` variant — the original PDA
 * dictionary tracks origin per *value* (Terminal / Issuer / ICC / …),
 * not per *row authorship*. To keep the same on-disk schema we
 * reuse that column; user-added rows default to [EmvSource.TERMINAL]
 * and carry `isSystem = false` purely as UI state.
 */
data class EmvTlvRow(
    val tag: String,
    val spec: EmvSpec,
    val source: EmvSource,
    val dataClass: EmvDataClass,
    val length: String,
    val name: String,
    val isSystem: Boolean,
) {
    /** Drop the UI-only [isSystem] flag and return the storage-shaped record. */
    fun toEmvTag(): EmvTag = EmvTag(
        tag = tag,
        spec = spec,
        source = source,
        type = dataClass,
        maxlen = length,
        comment = name,
    )

    companion object {
        /** Wrap a [EmvTag] coming from the DAO and mark it as a system row. */
        fun fromEmvTag(tag: EmvTag): EmvTlvRow = EmvTlvRow(
            tag = tag.tag,
            spec = tag.spec,
            source = tag.source,
            dataClass = tag.type,
            length = tag.maxlen,
            name = tag.comment,
            isSystem = true,
        )

        /** Defaults for a freshly added user row (matches the DIY editor spec). */
        fun blankUserRow(): EmvTlvRow = EmvTlvRow(
            tag = "",
            spec = EmvSpec.GENERAL,
            source = EmvSource.TERMINAL,
            dataClass = EmvDataClass.NUMERIC,
            length = "",
            name = "",
            isSystem = false,
        )
    }
}

/**
 * Pure-logic state holder for the "Set TLV Info" dialog.
 *
 * Acts as the single source of truth for the dialog UI. Compose-free
 * so it can be unit-tested with [cross.pda.storage.Database.inMemory]
 * directly. Mutating methods replace the internal list reference
 * (rather than mutating in place) so previously captured snapshots in
 * Compose state observers stay stable.
 *
 * Persistence model: [save] is a full overwrite — `deleteAll()` then
 * `saveAll(rows)`. The DAO has no row IDs and accepts duplicate
 * `(tag, spec)` rows by design (the 330-row dictionary has 10 legitimate
 * duplicates), so a per-row diff would either drop or duplicate those.
 * Full overwrite inside one transaction keeps the dictionary lossless.
 */
class SetTlvInfoState(private val dao: EmvTagDao) {

    private var _rows: List<EmvTlvRow> = emptyList()
    private var _searchQuery: String = ""

    /** Current in-memory rows (load + edits, not yet persisted). */
    val rows: List<EmvTlvRow> get() = _rows

    /** Current search query; empty means "no filter". */
    val searchQuery: String get() = _searchQuery

    /**
     * [rows] narrowed by [searchQuery]. A non-empty query matches when
     *  - the tag starts with the query (case-insensitive), OR
     *  - the name contains the query as a substring (case-insensitive).
     *
     * An empty query returns the full list.
     */
    val filteredRows: List<EmvTlvRow>
        get() {
            val q = _searchQuery
            if (q.isEmpty()) return _rows
            val lower = q.lowercase()
            return _rows.filter { row ->
                row.tag.lowercase().startsWith(lower) ||
                    row.name.lowercase().contains(lower)
            }
        }

    /** Re-read all rows from the DAO. Discards unsaved in-memory edits. */
    fun load() {
        _rows = dao.listAll().map(EmvTlvRow::fromEmvTag)
    }

    /** Update the search query; [filteredRows] picks it up on next read. */
    fun setSearch(query: String) {
        _searchQuery = query
    }

    /** Append a blank user row at the end of [rows]. */
    fun addRow() {
        _rows = _rows + EmvTlvRow.blankUserRow()
    }

    /** Remove the row at [index]; throws [IndexOutOfBoundsException] when out of range. */
    fun deleteRow(index: Int) {
        if (index !in _rows.indices) {
            throw IndexOutOfBoundsException(
                "deleteRow($index) on list of size ${_rows.size}",
            )
        }
        _rows = _rows.toMutableList().also { it.removeAt(index) }
    }

    /** Replace the row at [index] with [updated]. */
    fun updateRow(index: Int, updated: EmvTlvRow) {
        if (index !in _rows.indices) {
            throw IndexOutOfBoundsException(
                "updateRow($index) on list of size ${_rows.size}",
            )
        }
        _rows = _rows.toMutableList().also { it[index] = updated }
    }

    /**
     * Persist the current [rows] to the DAO inside a single transaction.
     *
     * Validation runs first; on failure, the DB is left untouched and
     * the offending row's index/tag is named in the exception message
     * so the dialog can surface it. Lowercase hex is normalised to
     * uppercase before persistence (defence-in-depth — the text field
     * already uppercases on input).
     *
     * Strategy: full overwrite. See class kdoc for why a per-row diff
     * would corrupt the dictionary's legitimate `(tag, spec)` duplicates.
     */
    fun save() {
        val normalised = _rows.mapIndexed { idx, row -> validateAndNormalise(idx, row) }
        // Re-anchor in-memory state so the dialog reflects the post-save shape.
        _rows = normalised
        val snapshot = normalised.map(EmvTlvRow::toEmvTag)
        dao.deleteAll()
        dao.saveAll(snapshot)
    }

    /**
     * Reject empty/non-hex/odd-length tags and uppercase the rest.
     * Throws [IllegalArgumentException] naming the row index — the
     * dialog catches this and surfaces it inline.
     */
    private fun validateAndNormalise(index: Int, row: EmvTlvRow): EmvTlvRow {
        val raw = row.tag
        require(raw.isNotEmpty()) { "row $index: tag must not be empty" }
        require(raw.length % 2 == 0) {
            "row $index: tag '$raw' must have an even hex length"
        }
        require(raw.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            "row $index: tag '$raw' contains non-hex characters"
        }
        val upper = raw.uppercase()
        return if (upper == raw) row else row.copy(tag = upper)
    }
}
