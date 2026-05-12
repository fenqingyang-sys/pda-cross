package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class RspRuleDaoTest : StringSpec({

    fun rule(
        paramId: Int = 1,
        msgCode: String = "0200",
        procCode: String = "000000",
        bitNo: Int = 3,
        offset: Int = 0,
        length: Int = 6,
        criteria: Int = 0,
        value: String = "000000",
        dataId: Int = 1,
    ) = RspRule(paramId, msgCode, procCode, bitNo, offset, length, criteria, value, dataId)

    "listForParam is empty on a fresh DB" {
        Database.inMemory().use { db ->
            RspRuleDao(db).listForParam(paramId = 1) shouldBe emptyList()
        }
    }

    "upsert inserts when the composite key is absent" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule())
            dao.listForParam(1).size shouldBe 1
        }
    }

    "upsert updates length/value/dataId when the composite key matches (no duplicate row)" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule(length = 6, value = "000000", dataId = 1))
            dao.upsert(rule(length = 8, value = "12345678", dataId = 7))
            val rows = dao.listForParam(1)
            rows.size shouldBe 1
            rows[0].length shouldBe 8
            rows[0].value shouldBe "12345678"
            rows[0].dataId shouldBe 7
        }
    }

    "different offset produces a separate row (offset is part of the key)" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule(offset = 0))
            dao.upsert(rule(offset = 2))
            dao.listForParam(1).size shouldBe 2
        }
    }

    "different criteria produces a separate row (criteria is part of the key)" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule(criteria = 0))
            dao.upsert(rule(criteria = 1))
            dao.listForParam(1).size shouldBe 2
        }
    }

    "listForParam orders by msgcode, procode, bitno, criteria" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule(msgCode = "0210", procCode = "000000", bitNo = 3, criteria = 0))
            dao.upsert(rule(msgCode = "0200", procCode = "000000", bitNo = 41, criteria = 0))
            dao.upsert(rule(msgCode = "0200", procCode = "000000", bitNo = 3, criteria = 1))
            dao.upsert(rule(msgCode = "0200", procCode = "000000", bitNo = 3, criteria = 0))
            val keys = dao.listForParam(1).map { Triple(it.msgCode, it.bitNo, it.criteria) }
            keys shouldBe listOf(
                Triple("0200", 3, 0),
                Triple("0200", 3, 1),
                Triple("0200", 41, 0),
                Triple("0210", 3, 0),
            )
        }
    }

    "listByMsgCode scopes correctly" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule(msgCode = "0200"))
            dao.upsert(rule(msgCode = "0210", bitNo = 4))
            dao.listByMsgCode(1, "0200").map { it.msgCode } shouldBe listOf("0200")
            dao.listByMsgCode(1, "0210").map { it.msgCode } shouldBe listOf("0210")
        }
    }

    "listForParam sorts by offset when other key columns tie" {
        // offset participates in the composite key, so rules sharing the
        // same (msgCode, procCode, bitNo, criteria) must appear in a stable
        // offset-ascending order — the rule engine depends on it.
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule(offset = 4))
            dao.upsert(rule(offset = 0))
            dao.upsert(rule(offset = 2))
            dao.listForParam(1).map { it.offset } shouldBe listOf(0, 2, 4)
        }
    }

    "listByMsgCode orders by procode, bitno, criteria, offset" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule(msgCode = "0200", procCode = "200000", bitNo = 4, criteria = 0, offset = 0))
            dao.upsert(rule(msgCode = "0200", procCode = "000000", bitNo = 3, criteria = 0, offset = 2))
            dao.upsert(rule(msgCode = "0200", procCode = "000000", bitNo = 3, criteria = 0, offset = 0))
            dao.upsert(rule(msgCode = "0200", procCode = "000000", bitNo = 3, criteria = 1, offset = 0))
            val order = dao.listByMsgCode(1, "0200").map {
                listOf(it.procCode, it.bitNo, it.criteria, it.offset)
            }
            order shouldBe listOf(
                listOf("000000", 3, 0, 0),
                listOf("000000", 3, 0, 2),
                listOf("000000", 3, 1, 0),
                listOf("200000", 4, 0, 0),
            )
        }
    }

    "delete returns true when a row matched and false otherwise" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule(msgCode = "0200", procCode = "000000", bitNo = 3, criteria = 0, offset = 0))
            dao.delete(1, "0200", "000000", 3, 0, 0) shouldBe true
            dao.delete(1, "0200", "000000", 3, 0, 0) shouldBe false
        }
    }

    "deleteAllForParam removes only the targeted paramId" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule(paramId = 1, msgCode = "0200"))
            dao.upsert(rule(paramId = 1, msgCode = "0210"))
            dao.upsert(rule(paramId = 2, msgCode = "0200"))
            dao.deleteAllForParam(1) shouldBe 2
            dao.listForParam(1) shouldBe emptyList()
            dao.listForParam(2).size shouldBe 1
        }
    }

    "retargetDataId rewrites every matching dataid within the paramId" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule(msgCode = "0200", bitNo = 3, dataId = 5))
            dao.upsert(rule(msgCode = "0210", bitNo = 4, dataId = 5))
            dao.upsert(rule(msgCode = "0220", bitNo = 5, dataId = 7))
            dao.retargetDataId(paramId = 1, oldDataId = 5, newDataId = 0) shouldBe 2
            dao.listForParam(1).map { Triple(it.msgCode, it.bitNo, it.dataId) } shouldBe listOf(
                Triple("0200", 3, 0),
                Triple("0210", 4, 0),
                Triple("0220", 5, 7),
            )
        }
    }

    "retargetDataId leaves other paramId rows untouched" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule(paramId = 1, dataId = 9))
            dao.upsert(rule(paramId = 2, dataId = 9))
            dao.retargetDataId(paramId = 1, oldDataId = 9, newDataId = 0) shouldBe 1
            dao.listForParam(1).first().dataId shouldBe 0
            dao.listForParam(2).first().dataId shouldBe 9
        }
    }

    "retargetDataId returns 0 when no row matches" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule(dataId = 1))
            dao.retargetDataId(paramId = 1, oldDataId = 99, newDataId = 0) shouldBe 0
        }
    }
})
