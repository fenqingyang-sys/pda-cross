package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

class DmpImporterTest : StringSpec({

    "empty content imports successfully with no SQL executed" {
        Database.inMemory().use { db ->
            val report = DmpImporter(db).import("")
            report.success shouldBe true
            report.executedCount shouldBe 0
            report.profileId shouldBe null
            report.profileName shouldBe null
        }
    }

    "positional t_rsprule INSERT lands criteria/length/offset in legacy PDA column order" {
        // Legacy PDA stores t_rsprule columns as
        //   (paramid, msgcode, procode, bitno, criteria, length, offset, data, dataid)
        // (reports/16 §3.1, EXE column-read at 0x40db10). Real .dmp scripts
        // (BMI.dmp, SBI.dmp) emit positional `INSERT INTO t_rsprule VALUES(...)`
        // statements in that order. Importing must land each value in the
        // matching RspRule field — not silently swap criteria with offset.
        Database.inMemory().use { db ->
            val script = """
                01,1,SBI
                INSERT INTO t_rsprule VALUES(%d, '0200', '000000', -1, -1, 0, 0, '', 2);
                INSERT INTO t_rsprule VALUES(%d, '0100', '000000', 63, 0, 7, 0, 'TTDCCSD', 33);
            """.trimIndent()

            val report = DmpImporter(db).import(script)
            report.success shouldBe true
            report.profileId shouldNotBe null

            val rules = RspRuleDao(db).listForParam(report.profileId!!)
            rules.size shouldBe 2

            val sale = rules.first { it.msgCode == "0200" }
            sale.procCode shouldBe "000000"
            sale.bitNo shouldBe -1
            sale.criteria shouldBe -1   // Normal — currently lands as offset
            sale.length shouldBe 0
            sale.offset shouldBe 0
            sale.value shouldBe ""
            sale.dataId shouldBe 2

            val dcc = rules.first { it.msgCode == "0100" }
            dcc.bitNo shouldBe 63
            dcc.criteria shouldBe 0     // ExtraBit
            dcc.length shouldBe 7       // matches len('TTDCCSD')
            dcc.offset shouldBe 0
            dcc.value shouldBe "TTDCCSD"
            dcc.dataId shouldBe 33
        }
    }

    "BMI.dmp fixture imports cleanly and populates every expected table" {
        Database.inMemory().use { db ->
            val content = readResource("BMI.dmp")
            val report = DmpImporter(db).import(content)

            report.success shouldBe true
            // 892 lines, 1 is the `00,...` comment = 891 non-Ignore lines.
            // 1 of those is the `01,...` profile header; the remaining 890
            // are SQL. Per table: 108+37+615+70+55+5 = 890.
            report.executedCount shouldBe 890
            report.profileId shouldBe 1
            report.profileName shouldBe "BMI"

            countRows(db, "t_sysparam", paramId = 1, column = "id") shouldBe 1
            countRows(db, "t_paramitem") shouldBe 108
            countRows(db, "t_iso8583") shouldBe 37
            countRows(db, "t_bitdata") shouldBe 615
            countRows(db, "t_rsprule") shouldBe 70
            countRows(db, "t_ruledata") shouldBe 55
            countRows(db, "t_arqc_factor") shouldBe 5

            // Profile-id substitution actually happened: no row should
            // still carry a literal %d marker in a TEXT column.
            countRowsRaw(db, "SELECT COUNT(*) FROM t_paramitem WHERE value LIKE '%\\%d%' ESCAPE '\\'") shouldBe 0
        }
    }

    "Update.dmp applies as a bare SQL script with no profile header" {
        Database.inMemory().use { db ->
            val content = readResource("Update.dmp")
            val report = DmpImporter(db).import(content)

            report.success shouldBe true
            report.profileId shouldBe null
            // 1 `00,...` comment + 1 DELETE + 1 INSERT → 2 executed statements.
            report.executedCount shouldBe 2
            countRows(db, "t_filedata") shouldBe 1
        }
    }

    "malformed SQL rolls back the entire import" {
        Database.inMemory().use { db ->
            val content = buildString {
                appendLine("01,99,Broken")
                appendLine("INSERT INTO t_paramitem VALUES(1, %d, 'A', 'a');")
                appendLine("INSERT INTO nonexistent_table VALUES(1);")
            }
            val report = DmpImporter(db).import(content)

            report.success shouldBe false
            report.failedLine shouldBe 3
            report.failedSql shouldNotBe null
            report.errorMessage shouldNotBe null

            // Transaction rolled back: no rows survived.
            countRows(db, "t_paramitem") shouldBe 0
            // t_sysparam upsert also rolled back.
            countRowsRaw(db, "SELECT COUNT(*) FROM t_sysparam") shouldBe 0
            // Failure must not advertise a profileId that no longer exists.
            report.profileId shouldBe null
            report.profileName shouldBe null
        }
    }

    "SQL with stray percent signs (no %d marker) executes without String.format errors" {
        Database.inMemory().use { db ->
            // t_paramitem row carries a `%Y` and `%m` in the value (but
            // NOT a `%d`). The importer must NOT invoke String.format
            // when no `%d` marker is present — otherwise the stray `%Y`
            // would blow up as IllegalFormatException.
            val content = buildString {
                appendLine("INSERT INTO t_paramitem VALUES(1, 1, 'DateFmt', '%Y-%m');")
            }
            val report = DmpImporter(db).import(content)

            report.success shouldBe true
            report.executedCount shouldBe 1
            countRowsRaw(db, "SELECT COUNT(*) FROM t_paramitem WHERE value = '%Y-%m'") shouldBe 1
        }
    }

    "profile-id substitution does not rewrite literal TEXT values containing percent d" {
        Database.inMemory().use { db ->
            val content = buildString {
                appendLine("01,10,LiteralPercentD")
                appendLine("INSERT INTO t_paramitem VALUES(1, %d, 'K', 'literal %d token');")
            }
            val report = DmpImporter(db).import(content)

            report.success shouldBe true
            countRowsRaw(
                db,
                "SELECT COUNT(*) FROM t_paramitem WHERE paramid = 1 AND value = 'literal %d token'",
            ) shouldBe 1
        }
    }

    "payload mixing %d and literal %% survives verbatim except for the paramid slot" {
        Database.inMemory().use { db ->
            // A plain `String.format` path would silently collapse `%%` to
            // `%`; the importer uses `String.replace("%d", id)` to avoid
            // that. The literal `%%` must survive into the stored value.
            val content = buildString {
                appendLine("01,10,MixTest")
                appendLine("INSERT INTO t_paramitem VALUES(1, %d, 'K', '100%% full');")
            }
            val report = DmpImporter(db).import(content)

            report.success shouldBe true
            countRowsRaw(db, "SELECT COUNT(*) FROM t_paramitem WHERE value = '100%% full'") shouldBe 1
        }
    }

    "profile-id allocation continues from existing t_sysparam max id" {
        Database.inMemory().use { db ->
            SysParamDao(db).upsert(7, "Existing")
            val content = buildString {
                appendLine("01,42,Second")
                appendLine("INSERT INTO t_paramitem VALUES(1, %d, 'K', 'V');")
            }
            val report = DmpImporter(db).import(content)

            report.success shouldBe true
            report.profileId shouldBe 8
            countRowsRaw(db, "SELECT COUNT(*) FROM t_paramitem WHERE paramid = 8") shouldBe 1
        }
    }

    "empty profile name in header falls back to New Parameter" {
        Database.inMemory().use { db ->
            val content = buildString {
                appendLine("01,9,")
                appendLine("INSERT INTO t_paramitem VALUES(1, %d, 'K', 'V');")
            }
            val report = DmpImporter(db).import(content)

            report.success shouldBe true
            report.profileName shouldBe "New Parameter"
            SysParamDao(db).findById(report.profileId!!)!!.name shouldBe "New Parameter"
        }
    }

    "dangerous SQL statements are rejected before execution" {
        val cases = listOf(
            "DROP TABLE t_paramitem;",
            "ALTER TABLE t_paramitem ADD COLUMN injected TEXT;",
            "PRAGMA foreign_keys = OFF;",
            "ATTACH DATABASE 'evil.db' AS evil;",
        )

        cases.forEach { sql ->
            Database.inMemory().use { db ->
                db.connection.createStatement().use { stmt ->
                    stmt.execute("INSERT INTO t_paramitem VALUES(1, 1, 'K', 'V')")
                }

                val report = DmpImporter(db).import(sql)

                report.success shouldBe false
                report.failedLine shouldBe 1
                report.failedSql shouldBe sql
                report.errorMessage shouldContain "not allowed"
                countRowsRaw(db, "SELECT COUNT(*) FROM t_paramitem WHERE name = 'K'") shouldBe 1
            }
        }
    }

    "multiple SQL statements on one line are rejected" {
        Database.inMemory().use { db ->
            val report = DmpImporter(db).import(
                "INSERT INTO t_paramitem VALUES(1, 1, 'A', 'a'); INSERT INTO t_paramitem VALUES(1, 1, 'B', 'b');"
            )

            report.success shouldBe false
            report.failedLine shouldBe 1
            report.errorMessage shouldContain "multiple"
            countRows(db, "t_paramitem") shouldBe 0
        }
    }

    "unknown target tables are rejected without relying on JDBC errors" {
        Database.inMemory().use { db ->
            val report = DmpImporter(db).import("INSERT INTO t_not_legacy VALUES(1);")

            report.success shouldBe false
            report.failedLine shouldBe 1
            report.failedSql shouldBe "INSERT INTO t_not_legacy VALUES(1);"
            report.errorMessage shouldContain "not allowed"
        }
    }

    "closed connection reports import failure instead of success" {
        val db = Database.inMemory()
        db.close()

        val report = DmpImporter(db).import("")

        report.success shouldBe false
        report.failedLine shouldBe null
        report.errorMessage shouldNotBe null
    }

    "nested transaction reports import failure instead of success" {
        Database.inMemory().use { db ->
            db.withTransaction {
                val report = DmpImporter(db).import("")

                report.success shouldBe false
                report.failedLine shouldBe null
                report.errorMessage shouldContain "nesting"
            }
        }
    }
})

/** Count rows, restricted to a single paramid when supplied. */
private fun countRows(db: Database, table: String, paramId: Int? = null, column: String = "paramid"): Int {
    val sql = if (paramId == null) {
        "SELECT COUNT(*) FROM $table"
    } else {
        "SELECT COUNT(*) FROM $table WHERE $column = $paramId"
    }
    return countRowsRaw(db, sql)
}

private fun countRowsRaw(db: Database, sql: String): Int {
    db.connection.createStatement().use { stmt ->
        stmt.executeQuery(sql).use { rs ->
            rs.next()
            return rs.getInt(1)
        }
    }
}

private fun readResource(name: String): String {
    val stream = DmpImporterTest::class.java.classLoader.getResourceAsStream(name)
        ?: error("test resource $name not on classpath")
    return stream.use { it.readBytes() }.toString(Charsets.UTF_8)
}
