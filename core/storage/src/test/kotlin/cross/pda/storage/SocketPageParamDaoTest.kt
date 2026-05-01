package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Round-trip coverage for [SocketPageParamDao] — the page=6 wrapper
 * around `t_paramitem` that stores Socket UI state per profile.
 *
 * The DAO normalises mixed-type values into String columns:
 *  - Ints map to base-10 strings
 *  - Strings store verbatim (matches the legacy PDA shape for
 *    `ServerIP` and the pda-cross extension keys)
 */
class SocketPageParamDaoTest : StringSpec({

    "load returns Snapshot defaults when t_paramitem has no rows for the profile" {
        Database.inMemory().use { db ->
            val dao = SocketPageParamDao(PageParamDao(db), db)
            dao.load(paramId = 1) shouldBe SocketPageParam.Snapshot()
        }
    }

    "Snapshot defaults match the Compose Socket baseline (port 0, blank IP, tcp/2b/off)" {
        val s = SocketPageParam.Snapshot()
        s.serverPort shouldBe 0
        s.serverIp shouldBe ""
        s.protocol shouldBe "tcp"
        s.lengthPrefix shouldBe "2b"
        s.autoReply shouldBe "off"
    }

    "save then load round-trips every field" {
        Database.inMemory().use { db ->
            val dao = SocketPageParamDao(PageParamDao(db), db)
            val snap = SocketPageParam.Snapshot(
                serverPort = 60180,
                serverIp = "203.86.28.61",
                protocol = "tls",
                lengthPrefix = "asc",
                autoReply = "echo",
            )
            dao.save(paramId = 7, snap = snap)
            dao.load(paramId = 7) shouldBe snap
        }
    }

    "save writes the five Socket key names verbatim" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = SocketPageParamDao(pageDao, db)
            dao.save(
                7,
                SocketPageParam.Snapshot(
                    serverPort = 60180,
                    serverIp = "203.86.28.61",
                    protocol = "udp",
                    lengthPrefix = "4b",
                    autoReply = "script",
                ),
            )
            pageDao.findValue(SocketPageParam.PAGE, 7, "ServerPort") shouldBe "60180"
            pageDao.findValue(SocketPageParam.PAGE, 7, "ServerIP") shouldBe "203.86.28.61"
            pageDao.findValue(SocketPageParam.PAGE, 7, "Protocol") shouldBe "udp"
            pageDao.findValue(SocketPageParam.PAGE, 7, "LengthPrefix") shouldBe "4b"
            pageDao.findValue(SocketPageParam.PAGE, 7, "AutoReply") shouldBe "script"
        }
    }

    "setSingle ServerPort leaves the other keys untouched" {
        Database.inMemory().use { db ->
            val dao = SocketPageParamDao(PageParamDao(db), db)
            val initial = SocketPageParam.Snapshot(
                serverPort = 12345,
                serverIp = "10.0.0.1",
                protocol = "tcp",
                lengthPrefix = "asc",
                autoReply = "echo",
            )
            dao.save(paramId = 11, snap = initial)
            dao.setSingle(paramId = 11, name = "ServerPort", value = "9000")
            val loaded = dao.load(paramId = 11)
            loaded.serverPort shouldBe 9000
            // Everything else preserved.
            loaded.serverIp shouldBe "10.0.0.1"
            loaded.protocol shouldBe "tcp"
            loaded.lengthPrefix shouldBe "asc"
            loaded.autoReply shouldBe "echo"
        }
    }

    "load returns the persisted Snapshot for the requested paramId only" {
        // Different profiles must not bleed into each other.
        Database.inMemory().use { db ->
            val dao = SocketPageParamDao(PageParamDao(db), db)
            dao.save(1, SocketPageParam.Snapshot(serverPort = 8080, serverIp = "host-a"))
            dao.save(
                2,
                SocketPageParam.Snapshot(serverPort = 9090, serverIp = "host-b", protocol = "udp"),
            )
            dao.load(1).serverPort shouldBe 8080
            dao.load(1).serverIp shouldBe "host-a"
            dao.load(1).protocol shouldBe "tcp"
            dao.load(2).serverPort shouldBe 9090
            dao.load(2).serverIp shouldBe "host-b"
            dao.load(2).protocol shouldBe "udp"
        }
    }

    "load reads a partial row set (only ServerPort present, legacy BMI shape) with defaults for the rest" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = SocketPageParamDao(pageDao, db)
            // Simulate an imported BMI.dmp that only ships the legacy ServerPort.
            pageDao.upsert(PageParam(SocketPageParam.PAGE, 9, "ServerPort", "60180"))
            val loaded = dao.load(9)
            loaded.serverPort shouldBe 60180
            loaded.serverIp shouldBe ""
            loaded.protocol shouldBe "tcp"
            loaded.lengthPrefix shouldBe "2b"
            loaded.autoReply shouldBe "off"
        }
    }

    "load unparseable ServerPort falls back to the Snapshot default (0)" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = SocketPageParamDao(pageDao, db)
            pageDao.upsert(PageParam(SocketPageParam.PAGE, 9, "ServerPort", "not-a-number"))
            dao.load(9).serverPort shouldBe 0
        }
    }
})
