package cross.pda.app.ui.pages

import cross.pda.app.ui.pages.PageParamEmvTlvParams.Companion.BMI_PARAM_ID
import cross.pda.app.ui.pages.PageParamEmvTlvParams.Companion.PAGE_ID
import cross.pda.app.ui.pages.PageParamEmvTlvParams.Companion.PARAM_BCD_LEN
import cross.pda.app.ui.pages.PageParamEmvTlvParams.Companion.PARAM_EMV_SPEC
import cross.pda.app.ui.pages.PageParamEmvTlvParams.Companion.PARAM_FF_AS_NULL
import cross.pda.app.ui.pages.PageParamEmvTlvParams.Companion.PARAM_ISO_LEN
import cross.pda.app.ui.pages.PageParamEmvTlvParams.Companion.PARAM_ISO_MODE
import cross.pda.app.ui.pages.PageParamEmvTlvParams.Companion.PARAM_SHOW_COMMENT
import cross.pda.storage.Database
import cross.pda.storage.EmvSpec
import cross.pda.storage.PageParam
import cross.pda.storage.PageParamDao
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Round-trip tests for [PageParamEmvTlvParams] against an in-memory
 * SQLite database.
 *
 * The contract:
 *   - Empty DB -> defaults from [EmvTlvParamSet]
 *   - Partial rows -> the missing rows fall back to defaults
 *   - save() then load() -> identity for every field
 *   - "EmvSpec=0" (legacy "not set" sentinel) -> [EmvSpec.GENERAL]
 */
class EmvTlvParamsTest : StringSpec({

    "empty DB returns the default param set" {
        Database.inMemory().use { db ->
            val params = PageParamEmvTlvParams(PageParamDao(db))
            params.load() shouldBe EmvTlvParamSet()
        }
    }

    "partial rows leave the missing fields at their defaults" {
        Database.inMemory().use { db ->
            val dao = PageParamDao(db)
            // Only EmvSpec is stored; the other 5 should fall back.
            dao.upsert(
                PageParam(
                    page = PAGE_ID,
                    paramId = BMI_PARAM_ID,
                    name = PARAM_EMV_SPEC,
                    value = EmvSpec.MASTERCARD.code.toString(),
                ),
            )
            val loaded = PageParamEmvTlvParams(dao).load()
            loaded shouldBe EmvTlvParamSet(emvSpec = EmvSpec.MASTERCARD)
        }
    }

    "round-trip preserves every field" {
        Database.inMemory().use { db ->
            val params = PageParamEmvTlvParams(PageParamDao(db))
            val original = EmvTlvParamSet(
                emvSpec = EmvSpec.AMEX,
                ffAsNull = true,
                isoMode = 2,
                isoLen = 3,
                bcdLen = true,
                showComment = false,
            )
            params.save(original)
            params.load() shouldBe original
        }
    }

    "round-trip overwrites existing rows (no duplicates)" {
        Database.inMemory().use { db ->
            val dao = PageParamDao(db)
            val params = PageParamEmvTlvParams(dao)
            params.save(EmvTlvParamSet(emvSpec = EmvSpec.VISA, ffAsNull = false))
            params.save(EmvTlvParamSet(emvSpec = EmvSpec.JCB, ffAsNull = true))

            params.load() shouldBe EmvTlvParamSet(emvSpec = EmvSpec.JCB, ffAsNull = true)
            // Each of the 6 keys exists exactly once.
            dao.listForPage(PAGE_ID, BMI_PARAM_ID).size shouldBe 6
        }
    }

    "EmvSpec value 0 (legacy not-set sentinel) maps to GENERAL" {
        Database.inMemory().use { db ->
            val dao = PageParamDao(db)
            dao.upsert(PageParam(PAGE_ID, BMI_PARAM_ID, PARAM_EMV_SPEC, "0"))
            PageParamEmvTlvParams(dao).load().emvSpec shouldBe EmvSpec.GENERAL
        }
    }

    "unknown EmvSpec code falls back to default GENERAL" {
        Database.inMemory().use { db ->
            val dao = PageParamDao(db)
            dao.upsert(PageParam(PAGE_ID, BMI_PARAM_ID, PARAM_EMV_SPEC, "999"))
            PageParamEmvTlvParams(dao).load().emvSpec shouldBe EmvSpec.GENERAL
        }
    }

    "boolean params decode 0 as false and any non-zero as true" {
        Database.inMemory().use { db ->
            val dao = PageParamDao(db)
            dao.upsert(PageParam(PAGE_ID, BMI_PARAM_ID, PARAM_FF_AS_NULL, "1"))
            dao.upsert(PageParam(PAGE_ID, BMI_PARAM_ID, PARAM_BCD_LEN, "0"))
            dao.upsert(PageParam(PAGE_ID, BMI_PARAM_ID, PARAM_SHOW_COMMENT, "0"))

            val loaded = PageParamEmvTlvParams(dao).load()
            loaded.ffAsNull shouldBe true
            loaded.bcdLen shouldBe false
            loaded.showComment shouldBe false
        }
    }

    "integer params survive a non-numeric stored value (fall back to default)" {
        Database.inMemory().use { db ->
            val dao = PageParamDao(db)
            dao.upsert(PageParam(PAGE_ID, BMI_PARAM_ID, PARAM_ISO_MODE, "garbage"))
            dao.upsert(PageParam(PAGE_ID, BMI_PARAM_ID, PARAM_ISO_LEN, ""))

            val loaded = PageParamEmvTlvParams(dao).load()
            loaded.isoMode shouldBe 0
            loaded.isoLen shouldBe 0
        }
    }

    "save uses (page=9, paramId) and the documented param names" {
        Database.inMemory().use { db ->
            val dao = PageParamDao(db)
            PageParamEmvTlvParams(dao).save(EmvTlvParamSet())

            val rows = dao.listForPage(PAGE_ID, BMI_PARAM_ID)
            val names = rows.map { it.name }.sorted()
            names shouldBe listOf(
                PARAM_BCD_LEN,
                PARAM_EMV_SPEC,
                PARAM_FF_AS_NULL,
                PARAM_ISO_LEN,
                PARAM_ISO_MODE,
                PARAM_SHOW_COMMENT,
            ).sorted()
        }
    }

    "custom paramId scopes the rows independently from BMI default" {
        Database.inMemory().use { db ->
            val dao = PageParamDao(db)
            PageParamEmvTlvParams(dao, paramId = 99).save(
                EmvTlvParamSet(emvSpec = EmvSpec.DISCOVER),
            )

            // Default-scope BMI is empty.
            PageParamEmvTlvParams(dao).load() shouldBe EmvTlvParamSet()
            // Custom scope sees its own row.
            PageParamEmvTlvParams(dao, paramId = 99).load().emvSpec shouldBe EmvSpec.DISCOVER
        }
    }
})
