package cross.pda.storage

import java.sql.Connection

/**
 * SQLite schema for the PDA-compatible backing store.
 *
 * Column names come from the decrypted Windows PDA `pda.db`
 * (originally 24 user tables, 32k rows; pda-cross keeps the
 * subset still in use by V11 plus 2 V11-introduced template
 * tables). Types are intentionally unconstrained — `INTEGER`
 * / `TEXT`, no primary keys, no NOT NULLs — so that raw
 * `.dmp` imports cannot fail from schema mismatches. Editor-
 * level integrity is enforced in the Kotlin DAOs, not the
 * database, except for the V11 template tables which use
 * proper PK / FK constraints (no `.dmp` import path).
 */
internal object Schema {

    /** Run every DDL; safe to call repeatedly (all `IF NOT EXISTS`). */
    fun bootstrap(conn: Connection) {
        conn.createStatement().use { stmt ->
            DDL.forEach { stmt.execute(it) }
        }
        migrateRspRuleColumnOrder(conn)
        migrateIccStatusInfoColumn(conn)
        conn.createStatement().use { stmt ->
            INDEX_DDL.forEach { stmt.execute(it) }
        }
    }

    /**
     * Pre-fix builds shipped t_rsprule with
     *   (paramid, msgcode, procode, bitno, **offset**, length, **criteria**, value, dataid)
     * which doesn't match the legacy PDA column order
     * (reports/16 §3.1, EXE column-read at 0x40db10):
     *   (paramid, msgcode, procode, bitno, **criteria**, length, **offset**, value, dataid).
     *
     * The mismatch caused .dmp imports to land each `criteria` value into
     * the local `offset` slot and vice versa — Sale auto-replies failed.
     * Fixing the schema in [DDL] is necessary but not sufficient: any
     * existing `pda.db` already has the old table, and `CREATE TABLE IF
     * NOT EXISTS` is a no-op against it.
     *
     * This method detects the old column order via `pragma table_info`
     * and rewrites the table in place by:
     *   1. renaming the legacy table to `t_rsprule_legacy`,
     *   2. recreating `t_rsprule` with the correct column order,
     *   3. copying rows over while remapping the swapped columns:
     *      - new.criteria ← legacy.offset (old slot held criteria values)
     *      - new.offset   ← legacy.criteria (old slot held offset values)
     *   4. dropping the staging table.
     *
     * Wrapped in a single transaction so a crash mid-migration leaves
     * the original table untouched.
     */
    private fun migrateRspRuleColumnOrder(conn: Connection) {
        val columns = inspectColumns(conn, "t_rsprule")
        // Detect old layout: 5th column (cid=4) was `offset` in pre-fix
        // builds, must be `criteria` in the legacy-correct order.
        val needsMigration = columns.size > 4 &&
            columns[4].equals("offset", ignoreCase = true)
        if (!needsMigration) return

        val previousAutoCommit = conn.autoCommit
        conn.autoCommit = false
        try {
            conn.createStatement().use { stmt ->
                stmt.execute("ALTER TABLE t_rsprule RENAME TO t_rsprule_legacy")
                stmt.execute(RSPRULE_DDL)
                // The SELECT pulls columns by their OLD names, the INSERT
                // writes them under the NEW names; the criteria/offset
                // pair therefore swaps into the right slots.
                stmt.execute(
                    """
                    INSERT INTO t_rsprule (paramid, msgcode, procode, bitno, criteria, length, offset, value, dataid)
                    SELECT paramid, msgcode, procode, bitno, offset, length, criteria, value, dataid
                    FROM t_rsprule_legacy
                    """.trimIndent()
                )
                stmt.execute("DROP TABLE t_rsprule_legacy")
            }
            conn.commit()
        } catch (t: Throwable) {
            try { conn.rollback() } catch (_: Throwable) { /* best-effort */ }
            throw t
        } finally {
            conn.autoCommit = previousAutoCommit
        }
    }

    /**
     * Legacy-PDA-correct t_rsprule schema (reports/16 §3.1, EXE
     * column-read at 0x40db10):
     *   (paramid, msgcode, procode, bitno, criteria, length, offset, value, dataid)
     *
     * Real BMI.dmp / SBI.dmp scripts emit positional INSERTs in that
     * order; reordering locally lands values in the wrong fields.
     */
    private val RSPRULE_DDL: String = """
        CREATE TABLE t_rsprule (
            paramid  INTEGER,
            msgcode  TEXT,
            procode  TEXT,
            bitno    INTEGER,
            criteria INTEGER,
            length   INTEGER,
            offset   INTEGER,
            value    TEXT,
            dataid   INTEGER
        )
    """.trimIndent()

    /** [RSPRULE_DDL] with `IF NOT EXISTS` for use in the boot DDL list. */
    private val RSPRULE_DDL_IF_NOT_EXISTS: String =
        RSPRULE_DDL.replaceFirst("CREATE TABLE", "CREATE TABLE IF NOT EXISTS")

    private val ICCSTATUS_DDL: String = """
        CREATE TABLE t_iccstatus (
            status TEXT,
            info   TEXT
        )
    """.trimIndent()

    private val ICCSTATUS_DDL_IF_NOT_EXISTS: String =
        ICCSTATUS_DDL.replaceFirst("CREATE TABLE", "CREATE TABLE IF NOT EXISTS")

    private fun migrateIccStatusInfoColumn(conn: Connection) {
        val columns = inspectColumns(conn, "t_iccstatus")
        val hasInfo = columns.any { it.equals("info", ignoreCase = true) }
        val hasComment = columns.any { it.equals("comment", ignoreCase = true) }
        if (hasInfo || !hasComment) return

        val previousAutoCommit = conn.autoCommit
        conn.autoCommit = false
        try {
            conn.createStatement().use { stmt ->
                stmt.execute("ALTER TABLE t_iccstatus RENAME TO t_iccstatus_legacy")
                stmt.execute(ICCSTATUS_DDL)
                stmt.execute(
                    """
                    INSERT INTO t_iccstatus (status, info)
                    SELECT status, comment
                    FROM t_iccstatus_legacy
                    """.trimIndent()
                )
                stmt.execute("DROP TABLE t_iccstatus_legacy")
            }
            conn.commit()
        } catch (t: Throwable) {
            try { conn.rollback() } catch (_: Throwable) { /* best-effort */ }
            throw t
        } finally {
            conn.autoCommit = previousAutoCommit
        }
    }

    private fun inspectColumns(conn: Connection, table: String): List<String> {
        val cols = mutableListOf<String>()
        conn.createStatement().use { stmt ->
            stmt.executeQuery("PRAGMA table_info('$table')").use { rs ->
                while (rs.next()) cols += rs.getString("name")
            }
        }
        return cols
    }

    private val INDEX_DDL: List<String> = listOf(
        "CREATE INDEX IF NOT EXISTS idx_sysparam_id ON t_sysparam(id)",
        "CREATE INDEX IF NOT EXISTS idx_paramitem_param_page_name ON t_paramitem(paramid, page, name)",
        "CREATE INDEX IF NOT EXISTS idx_iso8583_param_bit ON t_iso8583(paramid, bitno)",
        "CREATE INDEX IF NOT EXISTS idx_ruledata_param_id ON t_ruledata(paramid, id)",
        "CREATE INDEX IF NOT EXISTS idx_bitdata_param_data_bit ON t_bitdata(paramid, dataid, bitno)",
        "CREATE INDEX IF NOT EXISTS idx_rsprule_param_msg_proc ON t_rsprule(paramid, msgcode, procode)",
        "CREATE INDEX IF NOT EXISTS idx_arqc_factor_param_item ON t_arqc_factor(paramid, item)",
        "CREATE INDEX IF NOT EXISTS idx_emvtlv_tag_spec ON t_emvtlv(tag, spec)",
        "CREATE INDEX IF NOT EXISTS idx_ackey_pan ON t_ackey(pan)",
        "CREATE INDEX IF NOT EXISTS idx_iccloginfo_key ON t_iccloginfo(type, data, action)",
        "CREATE INDEX IF NOT EXISTS idx_iccstatus_status ON t_iccstatus(status)",
        "CREATE INDEX IF NOT EXISTS idx_plugin_id ON t_plugin(id)",
    )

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

        // App-local settings that are not part of legacy PDA `.dmp` exports.
        """
        CREATE TABLE IF NOT EXISTS t_appsetting (
            name  TEXT,
            value TEXT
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
        // Real schema columns: paramid, dataid, bitno, genrule, bitdata.
        """
        CREATE TABLE IF NOT EXISTS t_bitdata (
            paramid INTEGER,
            dataid  INTEGER,
            bitno   INTEGER,
            genrule INTEGER,
            bitdata TEXT
        )
        """.trimIndent(),

        // Response rule entries — see [RSPRULE_DDL] for the legacy-PDA
        // column order rationale.
        RSPRULE_DDL_IF_NOT_EXISTS,

        // ARQC computation factors. Real schema column is `type`, not `flag`.
        """
        CREATE TABLE IF NOT EXISTS t_arqc_factor (
            paramid INTEGER,
            item    TEXT,
            value   TEXT,
            type    INTEGER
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
        // Real schema columns: tag, spec, source, type, maxlen, comment.
        // Duplicate prevention on (tag, spec) is enforced by EmvTagDao,
        // not by a UNIQUE constraint, to match the PDA's "no declared
        // keys" convention and keep .dmp imports schema-tolerant.
        """
        CREATE TABLE IF NOT EXISTS t_emvtlv (
            tag     TEXT,
            spec    INTEGER,
            source  INTEGER,
            type    INTEGER,
            maxlen  TEXT,
            comment TEXT
        )
        """.trimIndent(),

        // ---- additional real-DB user tables ---------------------------

        // AC key per PAN.
        """
        CREATE TABLE IF NOT EXISTS t_ackey (
            pan     TEXT,
            type    INTEGER,
            data    TEXT,
            comment TEXT
        )
        """.trimIndent(),

        // Default ARQC factor template (seed for new profiles).
        """
        CREATE TABLE IF NOT EXISTS t_def_arqc_factor (
            item  TEXT,
            value TEXT,
            type  INTEGER
        )
        """.trimIndent(),

        // ICC log line classifier rules.
        """
        CREATE TABLE IF NOT EXISTS t_iccloginfo (
            type    INTEGER,
            data    TEXT,
            action  INTEGER,
            comment TEXT
        )
        """.trimIndent(),

        // ICC SW1/SW2 status code dictionary. V11 reads via
        //   SELECT info FROM t_iccstatus WHERE upper(status)=upper(?)
        // so the descriptive column is `info` (renamed from V10's `comment`).
        ICCSTATUS_DDL_IF_NOT_EXISTS,

        // Plugin registry.
        """
        CREATE TABLE IF NOT EXISTS t_plugin (
            id     INTEGER,
            name   TEXT,
            ver    TEXT,
            author TEXT,
            mail   TEXT
        )
        """.trimIndent(),

        // Template function registry — V11 introduces a per-paramid template
        // system that maps to one or more `func_code` entries. DAOs land in
        // F30/F31; schema must precede them so other agents can build in
        // parallel without racing on Schema.kt.
        """
        CREATE TABLE IF NOT EXISTS t_template_func (
            func_id   INTEGER PRIMARY KEY AUTOINCREMENT,
            paramid   INTEGER NOT NULL,
            func_code TEXT    NOT NULL
        )
        """.trimIndent(),

        // Index lookup by paramid (most queries filter by current profile).
        "CREATE INDEX IF NOT EXISTS idx_template_func_paramid ON t_template_func(paramid)",

        // Per-(paramid, func) named values; FK CASCADE keeps params consistent
        // when a func row is removed.
        """
        CREATE TABLE IF NOT EXISTS t_template_param (
            paramid   INTEGER NOT NULL,
            func_id   INTEGER NOT NULL,
            name      TEXT    NOT NULL,
            value     TEXT,
            PRIMARY KEY (paramid, func_id, name),
            FOREIGN KEY (func_id) REFERENCES t_template_func(func_id) ON DELETE CASCADE
        )
        """.trimIndent(),

        "CREATE INDEX IF NOT EXISTS idx_template_param_paramid ON t_template_param(paramid)",
    )
}
