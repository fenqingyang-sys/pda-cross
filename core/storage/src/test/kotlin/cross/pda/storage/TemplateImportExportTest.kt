package cross.pda.storage

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

class TemplateImportExportTest : StringSpec({

    val sample = TemplateSnapshot(
        paramid = 5,
        funcs = listOf(
            TemplateFuncEntry(
                funcCode = "PROXY_LEFT_PORT",
                params = listOf(
                    NameValue("host", "127.0.0.1"),
                    NameValue("port", "8000"),
                ),
            ),
            TemplateFuncEntry(
                funcCode = "ARQC",
                params = listOf(NameValue("key", null)),
            ),
        ),
    )

    "toJson includes version, paramid, and the funcs array" {
        val json = TemplateImportExport.toJson(sample)
        json shouldContain "\"version\":1"
        json shouldContain "\"paramid\":5"
        json shouldContain "\"PROXY_LEFT_PORT\""
        json shouldContain "\"127.0.0.1\""
        json shouldContain "\"ARQC\""
        // Null value preserved as JSON null, not as empty string.
        json shouldContain "\"value\":null"
    }

    "fromJson(toJson(snapshot)) is value-equal to the input (round-trip)" {
        val json = TemplateImportExport.toJson(sample)
        TemplateImportExport.fromJson(json) shouldBe sample
    }

    "fromJson handles an empty funcs list" {
        val json = TemplateImportExport.toJson(TemplateSnapshot(7, emptyList()))
        TemplateImportExport.fromJson(json) shouldBe TemplateSnapshot(7, emptyList())
    }

    "fromJson handles strings containing escapable characters (quote, backslash, newline)" {
        val tricky = TemplateSnapshot(
            paramid = 1,
            funcs = listOf(
                TemplateFuncEntry(
                    funcCode = "SCRIPT",
                    params = listOf(
                        NameValue("body", "line1\nline2"),
                        NameValue("quote", "say \"hi\""),
                        NameValue("path", "C:\\Windows\\foo"),
                    ),
                ),
            ),
        )
        TemplateImportExport.fromJson(TemplateImportExport.toJson(tricky)) shouldBe tricky
    }

    "fromJson rejects malformed JSON with a clear message" {
        val ex = shouldThrow<TemplateImportException> {
            TemplateImportExport.fromJson("{not valid json")
        }
        ex.message!! shouldContain "JSON"
    }

    "fromJson rejects missing required field 'paramid'" {
        val ex = shouldThrow<TemplateImportException> {
            TemplateImportExport.fromJson("""{"version":1,"funcs":[]}""")
        }
        ex.message!! shouldContain "paramid"
    }

    "fromJson rejects missing required field 'funcs'" {
        val ex = shouldThrow<TemplateImportException> {
            TemplateImportExport.fromJson("""{"version":1,"paramid":5}""")
        }
        ex.message!! shouldContain "funcs"
    }

    "fromJson rejects a func entry without func_code" {
        val ex = shouldThrow<TemplateImportException> {
            TemplateImportExport.fromJson(
                """{"version":1,"paramid":5,"funcs":[{"params":[]}]}"""
            )
        }
        ex.message!! shouldContain "func_code"
    }

    "fromJson rejects a param entry without name" {
        val ex = shouldThrow<TemplateImportException> {
            TemplateImportExport.fromJson(
                """{"version":1,"paramid":5,"funcs":[{"func_code":"X","params":[{"value":"v"}]}]}"""
            )
        }
        ex.message!! shouldContain "name"
    }

    "TemplateRepo round-trip via export/import (DB → JSON → DB)" {
        Database.inMemory().use { db ->
            val repo = TemplateRepo(TemplateFuncDao(db), TemplateParamDao(db))
            repo.save(sample)
            val exported = TemplateImportExport.toJson(repo.loadAll(5))

            // Wipe the table and re-import.
            repo.deleteAll(5)
            repo.save(TemplateImportExport.fromJson(exported))

            val reloaded = repo.loadAll(5)
            reloaded shouldBe sample
        }
    }
})
