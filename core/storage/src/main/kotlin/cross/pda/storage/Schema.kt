package cross.pda.storage

import java.sql.Connection

/**
 * SQLite schema for the PDA-compatible backing store.
 *
 * Column names come from the decrypted Windows PDA `pda.db`
 * (24 user tables, 32k rows). Types are intentionally
 * unconstrained — `INTEGER` / `TEXT`, no primary keys, no
 * NOT NULLs — so that raw `.dmp` imports cannot fail from
 * schema mismatches. Editor-level integrity is enforced in
 * the Kotlin DAOs, not the database.
 */
internal object Schema {

    /** Run every DDL; safe to call repeatedly (all `IF NOT EXISTS`). */
    fun bootstrap(conn: Connection) {
        conn.createStatement().use { stmt ->
            DDL.forEach { stmt.execute(it) }
        }
        migrateRspRuleColumnOrder(conn)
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

    private fun inspectColumns(conn: Connection, table: String): List<String> {
        val cols = mutableListOf<String>()
        conn.createStatement().use { stmt ->
            stmt.executeQuery("PRAGMA table_info('$table')").use { rs ->
                while (rs.next()) cols += rs.getString("name")
            }
        }
        return cols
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

        // ---- additional real-DB user tables (15) -----------------------

        // AC key per PAN.
        """
        CREATE TABLE IF NOT EXISTS t_ackey (
            pan     TEXT,
            type    INTEGER,
            data    TEXT,
            comment TEXT
        )
        """.trimIndent(),

        // AC master derivation key per PAN.
        """
        CREATE TABLE IF NOT EXISTS t_acmdk (
            pan     TEXT,
            type    INTEGER,
            mdk     TEXT,
            comment TEXT
        )
        """.trimIndent(),

        // AID dictionary (terminal application configuration).
        """
        CREATE TABLE IF NOT EXISTS t_aidinfo (
            AID             TEXT,
            AppName         TEXT,
            SelFlag         INTEGER,
            Priority        INTEGER,
            TargetPer       INTEGER,
            MaxTargetPer    INTEGER,
            FloorLimitCheck INTEGER,
            RandTransSel    INTEGER,
            VelocityCheck   INTEGER,
            FloorLimit      INTEGER,
            Threshold       INTEGER,
            TACDenial       TEXT,
            TACOnline       TEXT,
            TACDefault      TEXT,
            AcquierId       TEXT,
            dDOL            TEXT,
            tDOL            TEXT,
            AppVer          TEXT,
            RiskManData     TEXT,
            OnlinePIN       INTEGER
        )
        """.trimIndent(),

        // Singleton row of basic terminal info.
        """
        CREATE TABLE IF NOT EXISTS t_basicinfo (
            defparam   INTEGER,
            license    TEXT,
            instdate   TEXT,
            recenttime TEXT,
            sntphost   TEXT
        )
        """.trimIndent(),

        // CA public keys per (rid, keyidx).
        """
        CREATE TABLE IF NOT EXISTS t_capkinfo (
            rid      TEXT,
            keyidx   TEXT,
            hashid   TEXT,
            algoid   TEXT,
            exponent TEXT,
            expdate  TEXT,
            modul    TEXT,
            checksum TEXT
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

        // Default bit-data template (seed for new datasets).
        """
        CREATE TABLE IF NOT EXISTS t_defbitdata (
            bitno   INTEGER,
            genrule INTEGER,
            bitdata TEXT
        )
        """.trimIndent(),

        // Default ISO8583 field template (seed for new profiles).
        """
        CREATE TABLE IF NOT EXISTS t_defiso8583 (
            paramid  INTEGER,
            bitno    INTEGER,
            datatype INTEGER,
            lenattr  INTEGER,
            maxlen   INTEGER,
            name     TEXT
        )
        """.trimIndent(),

        // ICC log extension info — multi-row notes per (type, command).
        """
        CREATE TABLE IF NOT EXISTS t_iccextinfo (
            type    INTEGER,
            command TEXT,
            sno     INTEGER,
            info    TEXT
        )
        """.trimIndent(),

        // ICC log command dictionary.
        """
        CREATE TABLE IF NOT EXISTS t_iccinfo (
            type    INTEGER,
            command TEXT,
            alias   TEXT,
            name    TEXT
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

        // ICC SW1/SW2 status code dictionary.
        """
        CREATE TABLE IF NOT EXISTS t_iccstatus (
            status  TEXT,
            comment TEXT
        )
        """.trimIndent(),

        // Page id → human label map.
        """
        CREATE TABLE IF NOT EXISTS t_pages (
            id   INTEGER,
            name TEXT
        )
        """.trimIndent(),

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

        // Plugin parameters per (name, param).
        """
        CREATE TABLE IF NOT EXISTS t_plugin_param (
            name  TEXT,
            param TEXT,
            data  TEXT
        )
        """.trimIndent(),
    )
}
