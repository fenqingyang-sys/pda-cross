package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Round-trip coverage for [ProxyPageParamDao] — the page=5 wrapper
 * around `t_paramitem` that stores Proxy UI state (left listener +
 * right forwarder) per profile.
 *
 * The DAO normalises mixed-type values into String columns:
 *  - Booleans map to "0" / "1"
 *  - Ints map to base-10 strings
 *  - The `-1` sentinel for unset RS232 ports survives the round trip.
 */
class ProxyPageParamDaoTest : StringSpec({

    "load returns Snapshot defaults when t_paramitem has no rows for the profile" {
        Database.inMemory().use { db ->
            val dao = ProxyPageParamDao(PageParamDao(db), db)
            dao.load(paramId = 1) shouldBe ProxyPageParam.Snapshot()
        }
    }

    "Snapshot defaults match the BMI.dmp baseline (TCP, port 0, RS232 unset)" {
        val s = ProxyPageParam.Snapshot()
        s.leftCommType shouldBe 1
        s.leftRs232Port shouldBe -1
        s.leftTcpPort shouldBe 0
        s.rightCommType shouldBe 1
        s.rightRs232Port shouldBe -1
        s.rightServerPort shouldBe 0
        s.rightTcpReSend shouldBe false
        // 10 advanced boolean flags all default to false (BMI baseline).
        s.checkBitmap shouldBe false
        s.isLeftNoRsp shouldBe false
        s.leftBcdLength shouldBe false
        s.leftIsNacFormat shouldBe false
        s.leftNoLength shouldBe false
        s.leftNoRsp shouldBe false
        s.leftSkipLength shouldBe false
        s.rightBcdLength shouldBe false
        s.rightCloseAfterRecv shouldBe false
        s.rightNoLength shouldBe false
    }

    "save then load round-trips all 10 advanced boolean flags" {
        Database.inMemory().use { db ->
            val dao = ProxyPageParamDao(PageParamDao(db), db)
            val snap = ProxyPageParam.Snapshot(
                checkBitmap = true,
                isLeftNoRsp = true,
                leftBcdLength = true,
                leftIsNacFormat = true,
                leftNoLength = true,
                leftNoRsp = true,
                leftSkipLength = true,
                rightBcdLength = true,
                rightCloseAfterRecv = true,
                rightNoLength = true,
            )
            dao.save(paramId = 11, snap = snap)
            dao.load(paramId = 11) shouldBe snap
        }
    }

    "save writes the 10 advanced boolean keys verbatim as 0/1 strings" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = ProxyPageParamDao(pageDao, db)
            dao.save(
                7,
                ProxyPageParam.Snapshot(
                    checkBitmap = true,
                    isLeftNoRsp = false,
                    leftBcdLength = true,
                    leftIsNacFormat = false,
                    leftNoLength = true,
                    leftNoRsp = false,
                    leftSkipLength = true,
                    rightBcdLength = false,
                    rightCloseAfterRecv = true,
                    rightNoLength = false,
                ),
            )
            pageDao.findValue(ProxyPageParam.PAGE, 7, "CheckBitmap") shouldBe "1"
            pageDao.findValue(ProxyPageParam.PAGE, 7, "IsLeftNoRsp") shouldBe "0"
            pageDao.findValue(ProxyPageParam.PAGE, 7, "LeftBcdLength") shouldBe "1"
            pageDao.findValue(ProxyPageParam.PAGE, 7, "LeftIsNacFormat") shouldBe "0"
            pageDao.findValue(ProxyPageParam.PAGE, 7, "LeftNoLength") shouldBe "1"
            pageDao.findValue(ProxyPageParam.PAGE, 7, "LeftNoRsp") shouldBe "0"
            pageDao.findValue(ProxyPageParam.PAGE, 7, "LeftSkipLength") shouldBe "1"
            pageDao.findValue(ProxyPageParam.PAGE, 7, "RightBcdLength") shouldBe "0"
            pageDao.findValue(ProxyPageParam.PAGE, 7, "RightCloseAfterRecv") shouldBe "1"
            pageDao.findValue(ProxyPageParam.PAGE, 7, "RightNoLength") shouldBe "0"
        }
    }

    "save then load round-trips every field" {
        Database.inMemory().use { db ->
            val dao = ProxyPageParamDao(PageParamDao(db), db)
            val snap = ProxyPageParam.Snapshot(
                leftCommType = 0,
                leftRs232Port = 4,
                leftTcpPort = 7007,
                rightCommType = 1,
                rightRs232Port = -1,
                rightServerPort = 9100,
                rightTcpReSend = true,
            )
            dao.save(paramId = 7, snap = snap)
            dao.load(paramId = 7) shouldBe snap
        }
    }

    "save writes the BMI key names verbatim" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = ProxyPageParamDao(pageDao, db)
            dao.save(
                7,
                ProxyPageParam.Snapshot(
                    leftCommType = 1,
                    leftRs232Port = -1,
                    leftTcpPort = 7007,
                    rightCommType = 1,
                    rightRs232Port = -1,
                    rightServerPort = 7007,
                    rightTcpReSend = false,
                ),
            )
            pageDao.findValue(ProxyPageParam.PAGE, 7, "LeftCommType") shouldBe "1"
            pageDao.findValue(ProxyPageParam.PAGE, 7, "LeftRS232Port") shouldBe "-1"
            pageDao.findValue(ProxyPageParam.PAGE, 7, "LeftTcpPort") shouldBe "7007"
            pageDao.findValue(ProxyPageParam.PAGE, 7, "RightCommType") shouldBe "1"
            pageDao.findValue(ProxyPageParam.PAGE, 7, "RightRS232Port") shouldBe "-1"
            pageDao.findValue(ProxyPageParam.PAGE, 7, "RightServerPort") shouldBe "7007"
            pageDao.findValue(ProxyPageParam.PAGE, 7, "RightTcpReSend") shouldBe "0"
        }
    }

    "save preserves RS232 -1 sentinel (PDA convention for 'unset')" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = ProxyPageParamDao(pageDao, db)
            dao.save(7, ProxyPageParam.Snapshot(leftRs232Port = -1, rightRs232Port = -1))
            pageDao.findValue(ProxyPageParam.PAGE, 7, "LeftRS232Port") shouldBe "-1"
            pageDao.findValue(ProxyPageParam.PAGE, 7, "RightRS232Port") shouldBe "-1"
            val loaded = dao.load(7)
            loaded.leftRs232Port shouldBe -1
            loaded.rightRs232Port shouldBe -1
        }
    }

    "save writes RightTcpReSend=1 for true and 0 for false" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = ProxyPageParamDao(pageDao, db)
            dao.save(7, ProxyPageParam.Snapshot(rightTcpReSend = true))
            pageDao.findValue(ProxyPageParam.PAGE, 7, "RightTcpReSend") shouldBe "1"
            dao.save(8, ProxyPageParam.Snapshot(rightTcpReSend = false))
            pageDao.findValue(ProxyPageParam.PAGE, 8, "RightTcpReSend") shouldBe "0"
        }
    }

    "setSingle LeftTcpPort updates only that key" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = ProxyPageParamDao(pageDao, db)
            dao.save(
                7,
                ProxyPageParam.Snapshot(leftTcpPort = 7007, rightServerPort = 9100, rightTcpReSend = true),
            )
            dao.setSingle(7, ProxyPageParam.Key.LEFT_TCP_PORT, "30000")
            val loaded = dao.load(7)
            loaded.leftTcpPort shouldBe 30000
            loaded.rightServerPort shouldBe 9100
            loaded.rightTcpReSend shouldBe true
        }
    }

    "load returns the persisted Snapshot for the requested paramId only" {
        Database.inMemory().use { db ->
            val dao = ProxyPageParamDao(PageParamDao(db), db)
            dao.save(1, ProxyPageParam.Snapshot(leftTcpPort = 7000, rightServerPort = 8000))
            dao.save(2, ProxyPageParam.Snapshot(leftTcpPort = 9000, rightServerPort = 9100, rightTcpReSend = true))
            dao.load(1).leftTcpPort shouldBe 7000
            dao.load(1).rightServerPort shouldBe 8000
            dao.load(1).rightTcpReSend shouldBe false
            dao.load(2).leftTcpPort shouldBe 9000
            dao.load(2).rightServerPort shouldBe 9100
            dao.load(2).rightTcpReSend shouldBe true
        }
    }

    "load missing CommType returns the Snapshot default (TCP=1)" {
        Database.inMemory().use { db ->
            val dao = ProxyPageParamDao(PageParamDao(db), db)
            dao.load(7).leftCommType shouldBe 1
            dao.load(7).rightCommType shouldBe 1
        }
    }

    "load malformed RightTcpReSend value falls back to default (false)" {
        // readBool treats anything other than "1" as false; missing keys
        // fall back to the default. This pins the boolean treatment so a
        // future drift toward bitmask semantics fails fast here.
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = ProxyPageParamDao(pageDao, db)
            pageDao.upsert(PageParam(ProxyPageParam.PAGE, 9, "RightTcpReSend", "2"))
            dao.load(9).rightTcpReSend shouldBe false
        }
    }
})
