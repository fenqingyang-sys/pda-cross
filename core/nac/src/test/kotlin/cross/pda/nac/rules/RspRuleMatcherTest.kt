package cross.pda.nac.rules

import cross.pda.iso8583.Iso8583Message
import cross.pda.storage.Database
import cross.pda.storage.RspRule
import cross.pda.storage.RspRuleDao
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe

/**
 * Test helpers: a `paramId` of 1 and MTI of "0200" are the defaults everywhere
 * so each test only states what it cares about. `procCode` in the request is
 * encoded as ASCII in bit 3, matching reports/12 §6.
 */
private const val PARAM = 1
private const val MTI = "0200"

private fun procCode(ascii: String): ByteArray = ascii.toByteArray(Charsets.US_ASCII)

private fun rule(
    msgCode: String = MTI,
    procCode: String = "",
    bitNo: Int = 0,
    criteria: Int = Criteria.NORMAL.code,
    length: Int = 0,
    offset: Int = 0,
    data: String = "",
    dataId: Int = 1,
) = RspRule(
    paramId = PARAM,
    msgCode = msgCode,
    procCode = procCode,
    bitNo = bitNo,
    offset = offset,
    length = length,
    criteria = criteria,
    value = data,
    dataId = dataId,
)

private fun message(fields: Map<Int, ByteArray> = emptyMap()): Iso8583Message =
    Iso8583Message(mti = MTI, fields = fields)

class RspRuleMatcherTest : StringSpec({

    "returns null when there are no rules at all" {
        Database.inMemory().use { db ->
            val matcher = RspRuleMatcher(RspRuleDao(db))
            matcher.match(MatchInput(message(), PARAM)).shouldBeNull()
        }
    }

    "normal rule matches when bit bytes equal rule.value" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(
                rule(
                    bitNo = 3, length = 3, offset = 0,
                    data = "310000", dataId = 42,
                )
            )
            val req = message(mapOf(3 to byteArrayOf(0x31, 0x00, 0x00)))
            val res = RspRuleMatcher(dao).match(MatchInput(req, PARAM))
            res.shouldNotBeNull()
            res.rule.dataId shouldBe 42
            res.criteria shouldBe Criteria.NORMAL
        }
    }

    "normal rule does not match when bit bytes differ" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule(bitNo = 3, length = 3, offset = 0, data = "310000"))
            val req = message(mapOf(3 to byteArrayOf(0x99.toByte(), 0x00, 0x00)))
            RspRuleMatcher(dao).match(MatchInput(req, PARAM)).shouldBeNull()
        }
    }

    "normal rule does not match when the bit is absent" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule(bitNo = 3, length = 3, offset = 0, data = "310000"))
            RspRuleMatcher(dao).match(MatchInput(message(), PARAM)).shouldBeNull()
        }
    }

    "normal rule does not match when the slice would run past end of bit" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule(bitNo = 3, length = 3, offset = 0, data = "310000"))
            val req = message(mapOf(3 to byteArrayOf(0x31, 0x00))) // only 2 bytes
            RspRuleMatcher(dao).match(MatchInput(req, PARAM)).shouldBeNull()
        }
    }

    "bitmap rule matches when every mandatory bit is present" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            // bits 3, 4, 11 set -> first byte 0x30, second byte 0x20
            dao.upsert(
                rule(
                    criteria = Criteria.BITMAP.code,
                    data = "3020000000000000",
                    dataId = 7,
                )
            )
            val req = message(
                mapOf(
                    3 to byteArrayOf(1),
                    4 to byteArrayOf(2),
                    11 to byteArrayOf(3),
                )
            )
            val res = RspRuleMatcher(dao).match(MatchInput(req, PARAM))
            res.shouldNotBeNull()
            res.rule.dataId shouldBe 7
            res.criteria shouldBe Criteria.BITMAP
        }
    }

    "bitmap rule does not match if a mandatory bit is missing" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule(criteria = Criteria.BITMAP.code, data = "3020000000000000"))
            val req = message(mapOf(3 to byteArrayOf(1), 4 to byteArrayOf(2))) // bit 11 missing
            RspRuleMatcher(dao).match(MatchInput(req, PARAM)).shouldBeNull()
        }
    }

    "bitmap rule tolerates extra bits in the request" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            // only bit 3 mandatory
            dao.upsert(rule(criteria = Criteria.BITMAP.code, data = "2000000000000000", dataId = 9))
            val req = message(mapOf(3 to byteArrayOf(1), 4 to byteArrayOf(2), 11 to byteArrayOf(3)))
            val res = RspRuleMatcher(dao).match(MatchInput(req, PARAM))
            res.shouldNotBeNull()
            res.rule.dataId shouldBe 9
        }
    }

    "empty bitmap rule data matches any request" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule(criteria = Criteria.BITMAP.code, data = "", dataId = 11))
            val res = RspRuleMatcher(dao).match(MatchInput(message(), PARAM))
            res.shouldNotBeNull()
            res.rule.dataId shouldBe 11
        }
    }

    "extrabit with blank data matches when the bit is absent" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(
                rule(
                    criteria = Criteria.EXTRABIT.code,
                    bitNo = 55, length = 0, offset = 0,
                    data = "", dataId = 3,
                )
            )
            val res = RspRuleMatcher(dao).match(MatchInput(message(), PARAM))
            res.shouldNotBeNull()
            res.rule.dataId shouldBe 3
        }
    }

    "extrabit with blank data fails when the bit is present" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(
                rule(
                    criteria = Criteria.EXTRABIT.code,
                    bitNo = 55, length = 0, offset = 0,
                    data = "",
                )
            )
            val req = message(mapOf(55 to byteArrayOf(1, 2, 3)))
            RspRuleMatcher(dao).match(MatchInput(req, PARAM)).shouldBeNull()
        }
    }

    "extrabit with non-blank data matches when leading bytes agree" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(
                rule(
                    criteria = Criteria.EXTRABIT.code,
                    bitNo = 55, length = 2, offset = 0,
                    data = "9F10", dataId = 77,
                )
            )
            val req = message(mapOf(55 to byteArrayOf(0x9F.toByte(), 0x10, 0x00, 0x01)))
            val res = RspRuleMatcher(dao).match(MatchInput(req, PARAM))
            res.shouldNotBeNull()
            res.rule.dataId shouldBe 77
        }
    }

    "procedure-code gating skips rules with mismatched procCode" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(
                rule(
                    procCode = "200000",
                    bitNo = 3, length = 6, offset = 0,
                    data = "303030303030", // "000000"
                )
            )
            val req = message(mapOf(3 to procCode("000000")))
            RspRuleMatcher(dao).match(MatchInput(req, PARAM)).shouldBeNull()
        }
    }

    "blank procCode on the rule matches regardless of request" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(
                rule(
                    procCode = "",
                    bitNo = 3, length = 3, offset = 0,
                    data = "313233", dataId = 55,
                )
            )
            val req = message(mapOf(3 to byteArrayOf(0x31, 0x32, 0x33)))
            val res = RspRuleMatcher(dao).match(MatchInput(req, PARAM))
            res.shouldNotBeNull()
            res.rule.dataId shouldBe 55
        }
    }

    "cascade: msg+proc+bit wins over msg+bit" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            // less specific: msg + bit (no procCode constraint)
            dao.upsert(
                rule(
                    procCode = "",
                    bitNo = 4, length = 3, offset = 0,
                    data = "313233", dataId = 1,
                )
            )
            // more specific: msg + proc + bit
            dao.upsert(
                rule(
                    procCode = "200000",
                    bitNo = 4, length = 3, offset = 0,
                    data = "313233", dataId = 2,
                )
            )
            val req = message(
                mapOf(
                    3 to procCode("200000"),
                    4 to byteArrayOf(0x31, 0x32, 0x33),
                )
            )
            val res = RspRuleMatcher(dao).match(MatchInput(req, PARAM))
            res.shouldNotBeNull()
            res.rule.dataId shouldBe 2
            // bitData bonus (1) shl 1 | procCode bonus (1) = 3
            res.specificity shouldBe 3
        }
    }

    "cascade: msg+bit beats msg+proc (reports/12 §6.3 bit-data > proc-code)" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            // msg+proc rule (procCode match, no bit-data condition)
            dao.upsert(
                rule(
                    procCode = "200000",
                    bitNo = 0, length = 0, offset = 0,
                    data = "", dataId = 10,
                )
            )
            // msg+bit rule (no procCode, but has bit-data condition)
            dao.upsert(
                rule(
                    procCode = "",
                    bitNo = 4, length = 3, offset = 0,
                    data = "313233", dataId = 20,
                )
            )
            val req = message(
                mapOf(
                    3 to procCode("200000"),
                    4 to byteArrayOf(0x31, 0x32, 0x33),
                )
            )
            val res = RspRuleMatcher(dao).match(MatchInput(req, PARAM))
            res.shouldNotBeNull()
            res.rule.dataId shouldBe 20
            res.specificity shouldBe 2 // bitBonus (1) shl 1 | procBonus (0) = 2
        }
    }

    "procCode gate: non-blank rule procCode rejects request missing bit 3" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(
                rule(
                    procCode = "200000",
                    bitNo = 0, length = 0, offset = 0,
                    data = "", dataId = 1,
                )
            )
            // Request has no bit 3 at all.
            val req = message(mapOf(4 to byteArrayOf(0x00)))
            RspRuleMatcher(dao).match(MatchInput(req, PARAM)) shouldBe null
        }
    }

    "ExtraBit with blank data matches when the bit is absent even if zero-length values exist on other bits" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(
                rule(
                    criteria = Criteria.EXTRABIT.code,
                    bitNo = 55, length = 0, offset = 0,
                    data = "", dataId = 77,
                )
            )
            // Bit 55 is absent; bit 4 is present but empty.
            val req = message(mapOf(4 to ByteArray(0)))
            val res = RspRuleMatcher(dao).match(MatchInput(req, PARAM))
            res.shouldNotBeNull()
            res.rule.dataId shouldBe 77
        }
    }

    "criteria priority: bitmap beats normal when both match" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            // Normal matches
            dao.upsert(
                rule(
                    bitNo = 3, length = 3, offset = 0,
                    data = "313233", dataId = 100,
                    criteria = Criteria.NORMAL.code,
                )
            )
            // Bitmap also matches (bit 3 must be present)
            dao.upsert(
                rule(
                    criteria = Criteria.BITMAP.code,
                    data = "2000000000000000", dataId = 200,
                )
            )
            val req = message(mapOf(3 to byteArrayOf(0x31, 0x32, 0x33)))
            val res = RspRuleMatcher(dao).match(MatchInput(req, PARAM))
            res.shouldNotBeNull()
            res.rule.dataId shouldBe 200
            res.criteria shouldBe Criteria.BITMAP
        }
    }

    "unknown criteria code is ignored, not thrown" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule(criteria = 99, bitNo = 3, length = 3, data = "313233", dataId = 1))
            dao.upsert(
                rule(
                    bitNo = 3, length = 3, offset = 0,
                    data = "313233", dataId = 2,
                    criteria = Criteria.NORMAL.code,
                )
            )
            val req = message(mapOf(3 to byteArrayOf(0x31, 0x32, 0x33)))
            val res = RspRuleMatcher(dao).match(MatchInput(req, PARAM))
            res.shouldNotBeNull()
            res.rule.dataId shouldBe 2
        }
    }

    "malformed hex in normal rule data raises MatchException" {
        Database.inMemory().use { db ->
            val dao = RspRuleDao(db)
            dao.upsert(rule(bitNo = 3, length = 2, offset = 0, data = "ZZ", dataId = 1))
            val req = message(mapOf(3 to byteArrayOf(0x31, 0x32, 0x33)))
            shouldThrow<MatchException> {
                RspRuleMatcher(dao).match(MatchInput(req, PARAM))
            }
        }
    }
})
