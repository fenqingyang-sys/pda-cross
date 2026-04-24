package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldEndWith
import io.kotest.matchers.string.shouldStartWith

class DmpExporterTest : StringSpec({

    "export starts with the canonical 00 header and 01 profile line" {
        Database.inMemory().use { db ->
            SysParamDao(db).upsert(1, "BMI")
            val dump = DmpExporter(db).export(paramId = 1)

            dump shouldStartWith "00,PDA export file, please DO NOT edit!\n01,1,BMI\n"
            dump shouldEndWith "\n"
        }
    }

    "exported INSERTs use %d as the paramid placeholder" {
        Database.inMemory().use { db ->
            SysParamDao(db).upsert(3, "P")
            // Insert one representative row in every table.
            db.connection.createStatement().use { stmt ->
                stmt.execute("INSERT INTO t_paramitem VALUES(1, 3, 'DesAlgo', '1')")
                stmt.execute("INSERT INTO t_iso8583 VALUES(3, 2, 3, 1, 19, 'Pan', 0, '')")
                stmt.execute("INSERT INTO t_ruledata VALUES(3, 7, 'rule7')")
                stmt.execute("INSERT INTO t_bitdata VALUES(3, 7, 2, 1, 'data')")
                stmt.execute("INSERT INTO t_rsprule VALUES(3, '0200', '000000', 2, 1, 16, 0, '', 7)")
                stmt.execute("INSERT INTO t_arqc_factor VALUES(3, 'PAN', '2', 0)")
            }

            val dump = DmpExporter(db).export(paramId = 3)

            dump shouldContain "INSERT INTO t_paramitem VALUES(1, %d, 'DesAlgo', '1');"
            dump shouldContain "INSERT INTO t_iso8583 VALUES(%d, 2, 3, 1, 19, 'Pan', 0, '');"
            dump shouldContain "INSERT INTO t_ruledata VALUES(%d, 7, 'rule7');"
            dump shouldContain "INSERT INTO t_bitdata VALUES(%d, 7, 2, 1, 'data');"
            dump shouldContain "INSERT INTO t_rsprule VALUES(%d, '0200', '000000', 2, 1, 16, 0, '', 7);"
            dump shouldContain "INSERT INTO t_arqc_factor VALUES(%d, 'PAN', '2', 0);"
        }
    }

    "roundtrip: BMI.dmp imports, exports, and re-imports with identical row counts" {
        Database.inMemory().use { db1 ->
            val first = DmpImporter(db1).import(readResource("BMI.dmp"))
            first.success shouldBe true

            val reExported = DmpExporter(db1).export(paramId = first.profileId!!)

            // Re-import into a fresh DB that already has one profile, so
            // the new paramid will be 2 (proving %d substitution re-runs
            // against a different id).
            Database.inMemory().use { db2 ->
                SysParamDao(db2).upsert(1, "Existing")
                val second = DmpImporter(db2).import(reExported)
                second.success shouldBe true
                second.profileId shouldBe 2
                second.profileName shouldBe "BMI"

                countBy(db2, "t_paramitem", 2) shouldBe 108
                countBy(db2, "t_iso8583", 2) shouldBe 37
                countBy(db2, "t_bitdata", 2) shouldBe 615
                countBy(db2, "t_rsprule", 2) shouldBe 70
                countBy(db2, "t_ruledata", 2) shouldBe 55
                countBy(db2, "t_arqc_factor", 2) shouldBe 5
            }
        }
    }

    "single quotes in TEXT columns are escaped by doubling" {
        Database.inMemory().use { db ->
            SysParamDao(db).upsert(1, "Q")
            db.connection.createStatement().use { stmt ->
                stmt.execute("INSERT INTO t_paramitem VALUES(1, 1, 'name''with''quote', 'val')")
            }
            val dump = DmpExporter(db).export(paramId = 1)
            dump shouldContain "'name''with''quote'"

            // Verify roundtrip preserves the embedded quotes.
            Database.inMemory().use { db2 ->
                DmpImporter(db2).import(dump).success shouldBe true
                db2.connection.createStatement().use { stmt ->
                    stmt.executeQuery("SELECT name FROM t_paramitem").use { rs ->
                        rs.next()
                        rs.getString(1) shouldBe "name'with'quote"
                    }
                }
            }
        }
    }

    "NULL TEXT values are emitted as the unquoted keyword NULL" {
        Database.inMemory().use { db ->
            SysParamDao(db).upsert(1, "N")
            db.connection.createStatement().use { stmt ->
                stmt.execute("INSERT INTO t_paramitem VALUES(1, 1, 'key', NULL)")
            }
            val dump = DmpExporter(db).export(paramId = 1)
            dump shouldContain "INSERT INTO t_paramitem VALUES(1, %d, 'key', NULL);"
        }
    }
})

private fun countBy(db: Database, table: String, paramId: Int): Int {
    db.connection.createStatement().use { stmt ->
        stmt.executeQuery("SELECT COUNT(*) FROM $table WHERE paramid = $paramId").use { rs ->
            rs.next()
            return rs.getInt(1)
        }
    }
}

private fun readResource(name: String): String {
    val stream = DmpExporterTest::class.java.classLoader.getResourceAsStream(name)
        ?: error("test resource $name not on classpath")
    return stream.use { it.readBytes() }.toString(Charsets.UTF_8)
}
