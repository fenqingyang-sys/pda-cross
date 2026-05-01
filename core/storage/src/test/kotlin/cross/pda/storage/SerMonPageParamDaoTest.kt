package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Round-trip coverage for [SerMonPageParamDao] — the page=13 wrapper
 * around `t_paramitem` that stores SerMon UI state per profile.
 *
 * On-disk row shape mirrors PDA `BMI.dmp` byte-for-byte:
 *  - `AsciiMode`      boolean ("0"/"1")
 *  - `RS232Port`      int (base-10; `-1` = unset)
 *  - `SermonOptions`  opaque string (PDA ships "127")
 */
class SerMonPageParamDaoTest : StringSpec({

    "load returns Snapshot defaults when t_paramitem has no rows for the profile" {
        Database.inMemory().use { db ->
            val dao = SerMonPageParamDao(PageParamDao(db), db)
            dao.load(paramId = 1) shouldBe SerMonPageParam.Snapshot()
        }
    }

    "Snapshot defaults match the BMI.dmp baseline (asciiMode=false, RS232 unset, options empty)" {
        val s = SerMonPageParam.Snapshot()
        s.asciiMode shouldBe false
        s.rs232Port shouldBe -1
        s.sermonOptions shouldBe ""
    }

    "save then load round-trips every field" {
        Database.inMemory().use { db ->
            val dao = SerMonPageParamDao(PageParamDao(db), db)
            val snap = SerMonPageParam.Snapshot(
                asciiMode = true,
                rs232Port = 21,
                sermonOptions = "127",
            )
            dao.save(paramId = 7, snap = snap)
            dao.load(paramId = 7) shouldBe snap
        }
    }

    "save writes AsciiMode as '0' / '1' and RS232Port as base-10" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = SerMonPageParamDao(pageDao, db)
            dao.save(7, SerMonPageParam.Snapshot(asciiMode = true, rs232Port = 21, sermonOptions = "127"))
            pageDao.findValue(SerMonPageParam.PAGE, 7, "AsciiMode") shouldBe "1"
            pageDao.findValue(SerMonPageParam.PAGE, 7, "RS232Port") shouldBe "21"
            pageDao.findValue(SerMonPageParam.PAGE, 7, "SermonOptions") shouldBe "127"
        }
    }

    "save preserves rs232Port=-1 sentinel (PDA convention for 'unset')" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = SerMonPageParamDao(pageDao, db)
            dao.save(7, SerMonPageParam.Snapshot(rs232Port = -1))
            pageDao.findValue(SerMonPageParam.PAGE, 7, "RS232Port") shouldBe "-1"
            dao.load(7).rs232Port shouldBe -1
        }
    }

    "save persists empty sermonOptions as empty string" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = SerMonPageParamDao(pageDao, db)
            dao.save(7, SerMonPageParam.Snapshot(sermonOptions = ""))
            pageDao.findValue(SerMonPageParam.PAGE, 7, "SermonOptions") shouldBe ""
            dao.load(7).sermonOptions shouldBe ""
        }
    }

    "load with only AsciiMode set falls back to defaults for the missing keys" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = SerMonPageParamDao(pageDao, db)
            pageDao.upsert(PageParam(SerMonPageParam.PAGE, 9, "AsciiMode", "1"))
            val loaded = dao.load(9)
            loaded.asciiMode shouldBe true
            loaded.rs232Port shouldBe -1
            loaded.sermonOptions shouldBe ""
        }
    }

    "setSingle SermonOptions leaves the other keys untouched" {
        Database.inMemory().use { db ->
            val dao = SerMonPageParamDao(PageParamDao(db), db)
            val initial = SerMonPageParam.Snapshot(
                asciiMode = true,
                rs232Port = 4,
                sermonOptions = "1",
            )
            dao.save(paramId = 11, snap = initial)
            dao.setSingle(paramId = 11, name = "SermonOptions", value = "127")
            val loaded = dao.load(paramId = 11)
            loaded.sermonOptions shouldBe "127"
            loaded.asciiMode shouldBe true
            loaded.rs232Port shouldBe 4
        }
    }

    "load returns the persisted Snapshot for the requested paramId only" {
        // Different profiles must not bleed into each other.
        Database.inMemory().use { db ->
            val dao = SerMonPageParamDao(PageParamDao(db), db)
            dao.save(1, SerMonPageParam.Snapshot(asciiMode = true, rs232Port = 1, sermonOptions = "A"))
            dao.save(2, SerMonPageParam.Snapshot(asciiMode = false, rs232Port = 2, sermonOptions = "B"))
            dao.load(1).asciiMode shouldBe true
            dao.load(1).rs232Port shouldBe 1
            dao.load(1).sermonOptions shouldBe "A"
            dao.load(2).asciiMode shouldBe false
            dao.load(2).rs232Port shouldBe 2
            dao.load(2).sermonOptions shouldBe "B"
        }
    }
})
