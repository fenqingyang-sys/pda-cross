package cross.pda.storage

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.shouldBe

/**
 * V11 SQL operations covered (reports/03 §2.2):
 *   INSERT INTO t_template_func (paramid, func_code) VALUES (?,?)
 *   SELECT func_id, func_code FROM t_template_func WHERE paramid=?
 *   DELETE FROM t_template_func WHERE paramid=?
 */
class TemplateFuncDaoTest : StringSpec({

    "count and listByParamId are empty on a fresh DB" {
        Database.inMemory().use { db ->
            val dao = TemplateFuncDao(db)
            dao.count() shouldBe 0
            dao.listByParamId(1) shouldBe emptyList()
        }
    }

    "insert returns the AUTOINCREMENT func_id and persists the row" {
        Database.inMemory().use { db ->
            val dao = TemplateFuncDao(db)
            val funcId = dao.insert(paramid = 1, funcCode = "ARQC")
            funcId shouldBeGreaterThan 0L
            dao.count() shouldBe 1
            dao.listByParamId(1) shouldBe listOf(
                TemplateFunc(funcId = funcId, paramid = 1, funcCode = "ARQC"),
            )
        }
    }

    "insert hands out monotonically increasing func_id values" {
        Database.inMemory().use { db ->
            val dao = TemplateFuncDao(db)
            val a = dao.insert(1, "ARQC")
            val b = dao.insert(1, "PROXY_LEFT_PORT")
            val c = dao.insert(2, "SOCKET")
            b shouldBeGreaterThan a
            c shouldBeGreaterThan b
        }
    }

    "listByParamId returns only the rows for the given paramid" {
        Database.inMemory().use { db ->
            val dao = TemplateFuncDao(db)
            dao.insert(1, "ARQC")
            dao.insert(1, "PROXY_LEFT_PORT")
            dao.insert(2, "SOCKET")
            dao.listByParamId(1).map { it.funcCode } shouldBe listOf("ARQC", "PROXY_LEFT_PORT")
            dao.listByParamId(2).map { it.funcCode } shouldBe listOf("SOCKET")
            dao.listByParamId(99) shouldBe emptyList()
        }
    }

    "deleteByParamId removes only the rows for that paramid and returns the count" {
        Database.inMemory().use { db ->
            val dao = TemplateFuncDao(db)
            dao.insert(1, "ARQC")
            dao.insert(1, "PROXY_LEFT_PORT")
            dao.insert(2, "SOCKET")
            dao.deleteByParamId(1) shouldBe 2
            dao.listByParamId(1) shouldBe emptyList()
            dao.listByParamId(2) shouldHaveSize 1
        }
    }

    "deleteByParamId returns 0 when no rows matched" {
        Database.inMemory().use { db ->
            TemplateFuncDao(db).deleteByParamId(99) shouldBe 0
        }
    }

    "TemplateFunc rejects blank funcCode" {
        shouldThrow<IllegalArgumentException> {
            TemplateFunc(funcId = 1, paramid = 1, funcCode = "")
        }
    }
})
