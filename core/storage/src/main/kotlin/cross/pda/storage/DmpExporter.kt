package cross.pda.storage

import java.sql.ResultSet
import java.sql.Types

/**
 * Produces a legacy-PDA-compatible `.dmp` text dump for a single profile.
 *
 * Output shape (reports/09 §6):
 * ```
 * 00,PDA export file, please DO NOT edit!
 * 01,<paramId>,<profileName>
 * INSERT INTO t_paramitem   VALUES(page, %d, 'name', 'value');
 * INSERT INTO t_iso8583     VALUES(%d, bitno, datatype, ...);
 * INSERT INTO t_ruledata    VALUES(%d, id, 'name');
 * INSERT INTO t_bitdata     VALUES(%d, dataid, bitno, genrule, 'bitdata');
 * INSERT INTO t_rsprule     VALUES(%d, 'msgcode', 'procode', ...);
 * INSERT INTO t_arqc_factor VALUES(%d, 'item', 'value', type);
 * ```
 *
 * The paramid column is emitted as the literal token `%d`, not the
 * actual numeric id — this lets a later [DmpImporter.import] re-run
 * `%d` substitution and land the profile under whatever id is free in
 * the destination DB.
 */
class DmpExporter(private val database: Database) {

    fun export(paramId: Int): String = database.withLock {
        val profileName = SysParamDao(database).findById(paramId)?.name ?: ""
        val out = StringBuilder()
        out.append("00,PDA export file, please DO NOT edit!\n")
        out.append("01,").append(paramId).append(',').append(profileName).append('\n')

        dumpTable(out, paramId, T_PARAMITEM)
        dumpTable(out, paramId, T_ISO8583)
        dumpTable(out, paramId, T_RULEDATA)
        dumpTable(out, paramId, T_BITDATA)
        dumpTable(out, paramId, T_RSPRULE)
        dumpTable(out, paramId, T_ARQC_FACTOR)

        out.toString()
    }

    private fun dumpTable(out: StringBuilder, paramId: Int, spec: TableSpec) {
        val columnList = spec.columns.joinToString(", ")
        val sql = "SELECT $columnList FROM ${spec.name} WHERE paramid = ? ORDER BY ${spec.orderBy}"
        database.connection.prepareStatement(sql).use { ps ->
            ps.setInt(1, paramId)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    out.append("INSERT INTO ").append(spec.name).append(" VALUES(")
                    appendValues(out, rs, spec)
                    out.append(");\n")
                }
            }
        }
    }

    private fun appendValues(out: StringBuilder, rs: ResultSet, spec: TableSpec) {
        for (i in spec.columns.indices) {
            if (i > 0) out.append(", ")
            val column = spec.columns[i]
            if (column == "paramid") {
                // Emit the %d placeholder instead of the actual paramid
                // so the dump is portable across DBs (reports/09 §6).
                out.append("%d")
                // Advance the ResultSet cursor consistently; we still
                // read the column so JDBC tracks wasNull correctly.
                rs.getObject(i + 1)
                continue
            }
            val value = rs.getObject(i + 1)
            if (value == null || rs.wasNull()) {
                out.append("NULL")
                continue
            }
            val metaType = rs.metaData.getColumnType(i + 1)
            when (metaType) {
                Types.INTEGER, Types.BIGINT, Types.SMALLINT, Types.TINYINT -> out.append(value.toString())
                else -> {
                    // For SQLite's affinity-based typing, non-INTEGER
                    // columns may still surface as Long; emit strings
                    // quoted and numbers bare based on runtime type.
                    when (value) {
                        is Number -> out.append(value.toString())
                        else -> appendQuoted(out, value.toString())
                    }
                }
            }
        }
    }

    private fun appendQuoted(out: StringBuilder, text: String) {
        out.append('\'')
        // SQL escape: single quote becomes two single quotes.
        for (ch in text) {
            if (ch == '\'') out.append("''") else out.append(ch)
        }
        out.append('\'')
    }

    private data class TableSpec(
        val name: String,
        val columns: List<String>,
        val orderBy: String,
    )

    private companion object {
        // Column order matches the legacy CREATE TABLE column order,
        // which the original exporter also relies on (reports/09 §6).
        val T_PARAMITEM = TableSpec(
            name = "t_paramitem",
            columns = listOf("page", "paramid", "name", "value"),
            orderBy = "page, name",
        )
        val T_ISO8583 = TableSpec(
            name = "t_iso8583",
            columns = listOf("paramid", "bitno", "datatype", "lenattr", "maxlen", "name", "align", "padding"),
            orderBy = "abs(bitno)",
        )
        val T_RULEDATA = TableSpec(
            name = "t_ruledata",
            columns = listOf("paramid", "id", "name"),
            orderBy = "id",
        )
        val T_BITDATA = TableSpec(
            name = "t_bitdata",
            columns = listOf("paramid", "dataid", "bitno", "genrule", "bitdata"),
            orderBy = "dataid, bitno",
        )
        val T_RSPRULE = TableSpec(
            name = "t_rsprule",
            // Legacy PDA column order — see Schema.kt KDoc.
            columns = listOf("paramid", "msgcode", "procode", "bitno", "criteria", "length", "offset", "value", "dataid"),
            orderBy = "msgcode, procode, bitno, criteria",
        )
        val T_ARQC_FACTOR = TableSpec(
            name = "t_arqc_factor",
            columns = listOf("paramid", "item", "value", "type"),
            orderBy = "item",
        )
    }
}
