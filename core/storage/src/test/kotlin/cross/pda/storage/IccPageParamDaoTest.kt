package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Round-trip coverage for [IccPageParamDao] — the page=8 wrapper around
 * `t_paramitem` that stores Icc UI state per profile.
 *
 * The DAO normalises mixed-type values into String columns:
 *  - Booleans map to "0" / "1"
 *  - Ints map to base-10 strings
 *  - The commPort string stores verbatim (PDA convention "-1" = unset).
 */
class IccPageParamDaoTest : StringSpec({

    "load returns Snapshot defaults when t_paramitem has no rows for the profile" {
        Database.inMemory().use { db ->
            val dao = IccPageParamDao(PageParamDao(db), db)
            dao.load(paramId = 1) shouldBe IccPageParam.Snapshot()
        }
    }

    "Snapshot defaults match the BMI.dmp baseline (port -1, slot 0, PBOC+AutoGet on)" {
        val s = IccPageParam.Snapshot()
        s.commPort shouldBe "-1"
        s.slot shouldBe 0
        s.enablePboc shouldBe true
        s.autoGetResponse shouldBe true
    }

    "save then load round-trips every field" {
        Database.inMemory().use { db ->
            val dao = IccPageParamDao(PageParamDao(db), db)
            val snap = IccPageParam.Snapshot(
                commPort = "COM3",
                slot = 0xFF,
                enablePboc = false,
                autoGetResponse = false,
            )
            dao.save(paramId = 7, snap = snap)
            dao.load(paramId = 7) shouldBe snap
        }
    }

    "save writes the four BMI.dmp key names verbatim" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = IccPageParamDao(pageDao, db)
            dao.save(7, IccPageParam.Snapshot(commPort = "USB", slot = 1, enablePboc = false, autoGetResponse = true))
            pageDao.findValue(IccPageParam.PAGE, 7, "IccCommPort") shouldBe "USB"
            pageDao.findValue(IccPageParam.PAGE, 7, "IccSlot") shouldBe "1"
            pageDao.findValue(IccPageParam.PAGE, 7, "IccEnablePBOC") shouldBe "0"
            pageDao.findValue(IccPageParam.PAGE, 7, "IccAutoGetResponse") shouldBe "1"
        }
    }

    "setSingle IccCommPort leaves the other keys untouched" {
        Database.inMemory().use { db ->
            val dao = IccPageParamDao(PageParamDao(db), db)
            val initial = IccPageParam.Snapshot(
                commPort = "-1",
                slot = 0xFF,
                enablePboc = false,
                autoGetResponse = false,
            )
            dao.save(paramId = 11, snap = initial)
            dao.setSingle(paramId = 11, name = "IccCommPort", value = "COM2")
            val loaded = dao.load(paramId = 11)
            loaded.commPort shouldBe "COM2"
            // Everything else preserved.
            loaded.slot shouldBe 0xFF
            loaded.enablePboc shouldBe false
            loaded.autoGetResponse shouldBe false
        }
    }

    "load returns the persisted Snapshot for the requested paramId only" {
        // Different profiles must not bleed into each other.
        Database.inMemory().use { db ->
            val dao = IccPageParamDao(PageParamDao(db), db)
            dao.save(1, IccPageParam.Snapshot(commPort = "COM1", slot = 1))
            dao.save(2, IccPageParam.Snapshot(commPort = "COM2", slot = 0xFF, enablePboc = false))
            dao.load(1).commPort shouldBe "COM1"
            dao.load(1).slot shouldBe 1
            dao.load(1).enablePboc shouldBe true
            dao.load(2).commPort shouldBe "COM2"
            dao.load(2).slot shouldBe 0xFF
            dao.load(2).enablePboc shouldBe false
        }
    }

    "load reads a partial row set (only some keys present) with defaults for the rest" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = IccPageParamDao(pageDao, db)
            // Simulate an imported BMI.dmp that only ships IccCommPort.
            pageDao.upsert(PageParam(IccPageParam.PAGE, 9, "IccCommPort", "COM4"))
            val loaded = dao.load(9)
            loaded.commPort shouldBe "COM4"
            loaded.slot shouldBe 0
            loaded.enablePboc shouldBe true
            loaded.autoGetResponse shouldBe true
        }
    }

    "save preserves commPort=-1 sentinel (PDA convention for 'unset')" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = IccPageParamDao(pageDao, db)
            dao.save(7, IccPageParam.Snapshot(commPort = "-1"))
            pageDao.findValue(IccPageParam.PAGE, 7, "IccCommPort") shouldBe "-1"
            dao.load(7).commPort shouldBe "-1"
        }
    }
})
