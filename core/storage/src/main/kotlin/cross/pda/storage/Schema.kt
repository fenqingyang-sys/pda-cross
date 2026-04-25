package cross.pda.storage

import java.sql.Connection

/**
 * SQLite schema for the PDA-compatible backing store.
 *
 * Column names come from query strings recovered from the reverse-engineered
 * EXE (see `reports/11_sqlite_schema_and_import_decisions.md` in
 * PDA_V10_outputs). Types are intentionally unconstrained — `INTEGER` /
 * `TEXT`, no primary keys, no NOT NULLs — so that raw `.dmp` imports
 * cannot fail from schema mismatches. Editor-level integrity is
 * enforced in the Kotlin DAOs, not the database.
 */
internal object Schema {

    /** Run every DDL; safe to call repeatedly (all `IF NOT EXISTS`). */
    fun bootstrap(conn: Connection) {
        conn.createStatement().use { stmt ->
            DDL.forEach { stmt.execute(it) }
        }
    }

    private val DDL: List<String> = listOf(
        // Profile registry — `.dmp` `01,<id>,<name>` writes here.
        """
        CREATE TABLE IF NOT EXISTS t_sysparam (
            id   INTEGER,
            name TEXT
        )
        """.trimIndent(),

        // General key/value parameters per profile; `page` groups by feature.
        """
        CREATE TABLE IF NOT EXISTS t_paramitem (
            page    INTEGER,
            paramid INTEGER,
            name    TEXT,
            value   TEXT
        )
        """.trimIndent(),

        // ISO 8583 bit definitions — subject of the Field Definition Editor.
        """
        CREATE TABLE IF NOT EXISTS t_iso8583 (
            paramid  INTEGER,
            bitno    INTEGER,
            datatype INTEGER,
            lenattr  INTEGER,
            maxlen   INTEGER,
            name     TEXT,
            align    INTEGER,
            padding  TEXT
        )
        """.trimIndent(),

        // Response rule metadata (`id` is referenced by t_bitdata.dataid / t_rsprule.dataid).
        """
        CREATE TABLE IF NOT EXISTS t_ruledata (
            paramid INTEGER,
            id      INTEGER,
            name    TEXT
        )
        """.trimIndent(),

        // Bit-value generation rules for a given response (dataid).
        """
        CREATE TABLE IF NOT EXISTS t_bitdata (
            paramid INTEGER,
            dataid  INTEGER,
            bitno   INTEGER,
            type    INTEGER,
            data    TEXT
        )
        """.trimIndent(),

        // Response rule entries. `criteria` = Normal/Bitmap/ExtraBit (see
        // reports/12 §6); `length`/`offset`/`data` configure the match value.
        """
        CREATE TABLE IF NOT EXISTS t_rsprule (
            paramid  INTEGER,
            msgcode  TEXT,
            procode  TEXT,
            bitno    INTEGER,
            criteria INTEGER,
            length   INTEGER,
            offset   INTEGER,
            data     TEXT,
            dataid   INTEGER
        )
        """.trimIndent(),

        // ARQC computation factors.
        """
        CREATE TABLE IF NOT EXISTS t_arqc_factor (
            paramid INTEGER,
            item    TEXT,
            value   TEXT,
            flag    INTEGER
        )
        """.trimIndent(),

        // Raw blob storage by type/block (firmware hashes, etc.).
        """
        CREATE TABLE IF NOT EXISTS t_filedata (
            type    INTEGER,
            blockno INTEGER,
            content TEXT
        )
        """.trimIndent(),

        // EMV tag dictionary — seeded once from the bundled TSV.
        // Duplicate prevention on (tag, spec) is enforced by EmvTagDao,
        // not by a UNIQUE constraint, to match the PDA's "no declared
        // keys" convention and keep .dmp imports schema-tolerant.
        """
        CREATE TABLE IF NOT EXISTS t_emvtlv (
            tag    TEXT,
            spec   INTEGER,
            source INTEGER,
            class  INTEGER,
            length TEXT,
            name   TEXT
        )
        """.trimIndent(),
    )
}
