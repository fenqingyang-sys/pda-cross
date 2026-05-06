package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe

/**
 * Tests for [FileDataDao] — backs `t_filedata` access used by the
 * V11 NAC PEM cert loader (`SELECT trim(content) FROM t_filedata
 * WHERE type=?`).
 *
 * The schema column order is `(type, blockno, content)` per
 * [Schema] — the DAO surfaces `name: String?` (the `blockno` text
 * representation) so callers don't depend on the legacy column
 * naming. Tests pin:
 *
 *  - [FileDataDao.findByType] returns content with surrounding
 *    whitespace stripped (matches V11's `trim(content)`).
 *  - [FileDataDao.listAll] preserves insertion order.
 *  - Missing types resolve to `null`.
 *  - [FileDataDao.deleteByType] returns the deleted row count.
 */
class FileDataDaoTest : StringSpec({

    "insert + findByType returns content with trim() applied" {
        Database.inMemory().use { db ->
            val dao = FileDataDao(db.connection)
            dao.insert(type = 6, name = "0", content = "  HELLO_PEM  \n")

            val row = dao.findByType(6)
            row.shouldNotBeNull()
            row.type shouldBe 6
            row.content shouldBe "HELLO_PEM"
        }
    }

    "findByType returns null when type missing" {
        Database.inMemory().use { db ->
            val dao = FileDataDao(db.connection)
            dao.findByType(99) shouldBe null
        }
    }

    "listAll returns all rows in insertion order" {
        Database.inMemory().use { db ->
            val dao = FileDataDao(db.connection)
            dao.insert(type = 1, name = "0", content = "a")
            dao.insert(type = 2, name = "0", content = "b")
            dao.insert(type = 3, name = "0", content = "c")

            val all = dao.listAll()
            all shouldHaveSize 3
            all[0].type shouldBe 1
            all[1].type shouldBe 2
            all[2].type shouldBe 3
        }
    }

    "count reflects inserted rows" {
        Database.inMemory().use { db ->
            val dao = FileDataDao(db.connection)
            dao.count() shouldBe 0
            dao.insert(type = 1, name = null, content = "x")
            dao.insert(type = 2, name = null, content = "y")
            dao.count() shouldBe 2
        }
    }

    "deleteByType removes matching rows and returns count" {
        Database.inMemory().use { db ->
            val dao = FileDataDao(db.connection)
            dao.insert(type = 1, name = null, content = "x")
            dao.insert(type = 2, name = null, content = "y")
            dao.insert(type = 1, name = null, content = "x2") // duplicate type

            val deleted = dao.deleteByType(1)
            deleted shouldBe 2
            dao.count() shouldBe 1
            dao.findByType(1) shouldBe null
            dao.findByType(2).shouldNotBeNull()
        }
    }

    "insert with null name stores 0 blockno (default) without crash" {
        Database.inMemory().use { db ->
            val dao = FileDataDao(db.connection)
            dao.insert(type = 7, name = null, content = "PEM-BODY")
            val row = dao.findByType(7)
            row.shouldNotBeNull()
            row.content shouldBe "PEM-BODY"
        }
    }
})
