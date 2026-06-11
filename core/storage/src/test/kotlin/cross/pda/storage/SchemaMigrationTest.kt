package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import java.sql.Connection
import java.sql.DriverManager

/**
 * Pins the in-place migration that converts a pre-existing `t_rsprule`
 * with the (paramid, msgcode, procode, bitno, **offset**, length,
 * **criteria**, value, dataid) layout — what early pda-cross builds
 * shipped — into the legacy-PDA-correct
 * (paramid, msgcode, procode, bitno, **criteria**, length, **offset**,
 * value, dataid) order.
 *
 * Without this migration, every pda.db file from before the schema fix
 * stays broken: `CREATE TABLE IF NOT EXISTS` is a no-op against the
 * pre-existing table, so SBI.dmp re-imports keep landing values in the
 * wrong columns and Sale auto-replies fail. Users would have to delete
 * `pda.db` by hand to recover, which is unacceptable.
 */
class SchemaMigrationTest : StringSpec({

    "Schema.bootstrap rewrites a pre-existing old-layout t_rsprule into the new column order" {
        rawConnection().use { conn ->
            seedOldLayoutTable(conn)

            // Two SBI-shape rows under the OLD layout — values land in the
            // legacy positional slots, so column-named "offset" actually
            // holds the criteria value, etc.
            conn.createStatement().use { stmt ->
                // SALE OK fallback: dmp position 5 = -1 (criteria=Normal),
                // position 6 = 0 (length), position 7 = 0 (offset).
                stmt.execute(
                    "INSERT INTO t_rsprule VALUES(1, '0200', '000000', -1, -1, 0, 0, '', 2)"
                )
                // BMI bit 63 ExtraBit: position 5 = 0 (criteria=ExtraBit),
                // position 6 = 7 (length), position 7 = 0 (offset).
                stmt.execute(
                    "INSERT INTO t_rsprule VALUES(1, '0100', '000000', 63, 0, 7, 0, 'TTDCCSD', 33)"
                )
            }

            Schema.bootstrap(conn)

            // The migrated table exposes columns in the new order; the
            // DAO reads them by name so the fields land correctly.
            val rows = RspRuleDao(Database(conn)).listForParam(1)
            rows.size shouldBe 2

            val sale = rows.first { it.msgCode == "0200" }
            sale.bitNo shouldBe -1
            sale.criteria shouldBe -1   // Normal
            sale.length shouldBe 0
            sale.offset shouldBe 0
            sale.value shouldBe ""
            sale.dataId shouldBe 2

            val dcc = rows.first { it.msgCode == "0100" }
            dcc.bitNo shouldBe 63
            dcc.criteria shouldBe 0      // ExtraBit
            dcc.length shouldBe 7
            dcc.offset shouldBe 0
            dcc.value shouldBe "TTDCCSD"
            dcc.dataId shouldBe 33
        }
    }

    "Schema.bootstrap is a no-op against a fresh DB already on the new layout" {
        rawConnection().use { conn ->
            Schema.bootstrap(conn)
            // Run twice — must stay idempotent.
            Schema.bootstrap(conn)
            tableColumns(conn, "t_rsprule") shouldBe listOf(
                "paramid", "msgcode", "procode", "bitno",
                "criteria", "length", "offset", "value", "dataid",
            )
        }
    }

    "Schema.bootstrap drops the staging table after a successful migration" {
        rawConnection().use { conn ->
            seedOldLayoutTable(conn)
            Schema.bootstrap(conn)
            tableExists(conn, "t_rsprule_legacy") shouldBe false
            tableExists(conn, "t_rsprule") shouldBe true
        }
    }

    "Schema.bootstrap migrates old t_iccstatus comment column to info" {
        rawConnection().use { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute(
                    """
                    CREATE TABLE t_iccstatus (
                        status  TEXT,
                        comment TEXT
                    )
                    """.trimIndent()
                )
                stmt.execute("INSERT INTO t_iccstatus VALUES('9000', 'Legacy success')")
            }

            Schema.bootstrap(conn)

            tableColumns(conn, "t_iccstatus") shouldBe listOf("status", "info")
            IccStatusDao(Database(conn)).findByStatus("9000") shouldBe
                IccStatus("9000", "Legacy success")
        }
    }
})

private fun rawConnection(): Connection =
    DriverManager.getConnection("jdbc:sqlite::memory:")

private fun seedOldLayoutTable(conn: Connection) {
    // Recreate the column order pda-cross shipped before the schema fix.
    conn.createStatement().use { stmt ->
        stmt.execute(
            """
            CREATE TABLE t_rsprule (
                paramid  INTEGER,
                msgcode  TEXT,
                procode  TEXT,
                bitno    INTEGER,
                offset   INTEGER,
                length   INTEGER,
                criteria INTEGER,
                value    TEXT,
                dataid   INTEGER
            )
            """.trimIndent()
        )
    }
}

private fun tableColumns(conn: Connection, table: String): List<String> {
    val out = mutableListOf<String>()
    conn.createStatement().use { stmt ->
        stmt.executeQuery("PRAGMA table_info('$table')").use { rs ->
            while (rs.next()) out += rs.getString("name")
        }
    }
    return out
}

private fun tableExists(conn: Connection, table: String): Boolean {
    conn.createStatement().use { stmt ->
        stmt.executeQuery(
            "SELECT name FROM sqlite_master WHERE type='table' AND name='$table'"
        ).use { rs ->
            return rs.next()
        }
    }
}
