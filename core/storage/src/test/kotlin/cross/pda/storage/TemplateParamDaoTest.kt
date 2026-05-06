package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe

/**
 * V11 SQL operations covered (reports/03 §2.2):
 *   INSERT OR REPLACE INTO t_template_param (paramid, func_id, name, value) VALUES (?,?,?,?)
 *   SELECT name, value FROM t_template_param WHERE paramid=? AND func_id=?
 *   DELETE FROM t_template_param WHERE paramid=?
 *
 * The CASCADE test relies on the schema-level FK
 *   FOREIGN KEY (func_id) REFERENCES t_template_func(func_id) ON DELETE CASCADE
 * which requires `PRAGMA foreign_keys = ON` for the connection — the
 * Database boot must enable it.
 */
class TemplateParamDaoTest : StringSpec({

    "count and listByFunc are empty on a fresh DB" {
        Database.inMemory().use { db ->
            val dao = TemplateParamDao(db)
            dao.count() shouldBe 0
            dao.listByFunc(paramid = 1, funcId = 1) shouldBe emptyList()
        }
    }

    "upsert inserts a new (paramid, func_id, name) row" {
        Database.inMemory().use { db ->
            val funcDao = TemplateFuncDao(db)
            val paramDao = TemplateParamDao(db)
            val funcId = funcDao.insert(paramid = 1, funcCode = "PROXY_LEFT_PORT")
            paramDao.upsert(paramid = 1, funcId = funcId, name = "host", value = "127.0.0.1")
            paramDao.listByFunc(paramid = 1, funcId = funcId) shouldBe listOf(
                TemplateParam(paramid = 1, funcId = funcId, name = "host", value = "127.0.0.1"),
            )
        }
    }

    "upsert replaces value when (paramid, func_id, name) already exists" {
        // INSERT OR REPLACE — same primary key, value updated, no duplicate row.
        Database.inMemory().use { db ->
            val funcDao = TemplateFuncDao(db)
            val paramDao = TemplateParamDao(db)
            val funcId = funcDao.insert(1, "PROXY_LEFT_PORT")
            paramDao.upsert(1, funcId, "host", "127.0.0.1")
            paramDao.upsert(1, funcId, "host", "10.0.0.1")
            paramDao.count() shouldBe 1
            paramDao.listByFunc(1, funcId).single().value shouldBe "10.0.0.1"
        }
    }

    "upsert preserves null value (V11 schema allows NULL)" {
        Database.inMemory().use { db ->
            val funcDao = TemplateFuncDao(db)
            val paramDao = TemplateParamDao(db)
            val funcId = funcDao.insert(1, "ARQC")
            paramDao.upsert(1, funcId, "key", null)
            paramDao.listByFunc(1, funcId).single().value shouldBe null
        }
    }

    "listByFunc filters by both paramid and func_id" {
        Database.inMemory().use { db ->
            val funcDao = TemplateFuncDao(db)
            val paramDao = TemplateParamDao(db)
            val a = funcDao.insert(1, "A")
            val b = funcDao.insert(1, "B")
            val c = funcDao.insert(2, "C")
            paramDao.upsert(1, a, "k1", "vA1")
            paramDao.upsert(1, a, "k2", "vA2")
            paramDao.upsert(1, b, "k1", "vB1")
            paramDao.upsert(2, c, "k1", "vC1")
            paramDao.listByFunc(1, a).map { it.name } shouldBe listOf("k1", "k2")
            paramDao.listByFunc(1, b).map { it.value } shouldBe listOf("vB1")
            paramDao.listByFunc(2, c).map { it.value } shouldBe listOf("vC1")
        }
    }

    "deleteByParamId removes only that paramid's rows and returns count" {
        Database.inMemory().use { db ->
            val funcDao = TemplateFuncDao(db)
            val paramDao = TemplateParamDao(db)
            val a = funcDao.insert(1, "A")
            val c = funcDao.insert(2, "C")
            paramDao.upsert(1, a, "k1", "v1")
            paramDao.upsert(1, a, "k2", "v2")
            paramDao.upsert(2, c, "k1", "v1")
            paramDao.deleteByParamId(1) shouldBe 2
            paramDao.listByFunc(1, a) shouldBe emptyList()
            paramDao.listByFunc(2, c) shouldHaveSize 1
        }
    }

    "deleting a t_template_func row cascades to its t_template_param rows" {
        // Schema declares ON DELETE CASCADE on the FK; this only fires
        // when SQLite has `PRAGMA foreign_keys = ON` for the connection.
        Database.inMemory().use { db ->
            val funcDao = TemplateFuncDao(db)
            val paramDao = TemplateParamDao(db)
            val funcId = funcDao.insert(1, "PROXY_LEFT_PORT")
            paramDao.upsert(1, funcId, "host", "127.0.0.1")
            paramDao.upsert(1, funcId, "port", "8000")

            funcDao.deleteByParamId(1) shouldBe 1
            paramDao.listByFunc(1, funcId) shouldBe emptyList()
            paramDao.count() shouldBe 0
        }
    }
})
