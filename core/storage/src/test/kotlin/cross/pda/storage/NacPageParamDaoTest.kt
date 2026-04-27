package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Round-trip coverage for [NacPageParamDao] — the page=4 wrapper around
 * `t_paramitem` that stores Nac UI state (chips + textfields) per profile.
 *
 * The DAO normalises mixed-type chip/field values into String columns:
 *  - Booleans map to "0" / "1"
 *  - Ints map to base-10 strings
 *  - Strings store as-is
 *  - The 4-mode Recv chip stores the enum name ("BCD" | "ASCII" | "HEX" | "NONE").
 */
class NacPageParamDaoTest : StringSpec({

    "load returns Snapshot defaults when t_paramitem has no rows for the profile" {
        Database.inMemory().use { db ->
            val dao = NacPageParamDao(PageParamDao(db), db)
            dao.load(paramId = 1) shouldBe NacPageParam.Snapshot()
        }
    }

    "save then load round-trips every field" {
        Database.inMemory().use { db ->
            val dao = NacPageParamDao(PageParamDao(db), db)
            val snap = NacPageParam.Snapshot(
                recvLengthMode = "HEX",
                infoHeader = "60010001",
                delaySeconds = 5,
                idleSeconds = 240,
                saveLog = true,
                usePlugin = true,
                enableArqc = true,
            )
            dao.save(paramId = 7, snap = snap)
            dao.load(paramId = 7) shouldBe snap
        }
    }

    "setSingle SaveLog leaves the other keys untouched" {
        Database.inMemory().use { db ->
            val dao = NacPageParamDao(PageParamDao(db), db)
            val initial = NacPageParam.Snapshot(
                recvLengthMode = "ASCII",
                infoHeader = "TPDU",
                delaySeconds = 3,
                idleSeconds = 90,
                saveLog = false,
                usePlugin = false,
                enableArqc = false,
            )
            dao.save(paramId = 11, snap = initial)
            dao.setSingle(paramId = 11, name = "SaveLog", value = "1")
            val loaded = dao.load(paramId = 11)
            loaded.saveLog shouldBe true
            // Everything else preserved.
            loaded.recvLengthMode shouldBe "ASCII"
            loaded.infoHeader shouldBe "TPDU"
            loaded.delaySeconds shouldBe 3
            loaded.idleSeconds shouldBe 90
            loaded.usePlugin shouldBe false
            loaded.enableArqc shouldBe false
        }
    }

    "load returns the persisted Snapshot for the requested paramId only" {
        // Different profiles must not bleed into each other.
        Database.inMemory().use { db ->
            val dao = NacPageParamDao(PageParamDao(db), db)
            dao.save(1, NacPageParam.Snapshot(recvLengthMode = "BCD", infoHeader = "A"))
            dao.save(2, NacPageParam.Snapshot(recvLengthMode = "HEX", infoHeader = "B"))
            dao.load(1).recvLengthMode shouldBe "BCD"
            dao.load(1).infoHeader shouldBe "A"
            dao.load(2).recvLengthMode shouldBe "HEX"
            dao.load(2).infoHeader shouldBe "B"
        }
    }

    // ─── Recv length mode is stored as 4 BMI-native boolean keys ──────
    // The 4-mode chip collapses for the UI, but on-disk we mirror PDA's
    // BMI.dmp shape exactly (BcdLength / AsciiLength / HexLLVarBits /
    // NoLength) so an exported profile imports byte-for-byte into the
    // original tool.

    "save BCD mode writes BcdLength=1 and the other three Length keys=0" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            dao.save(7, NacPageParam.Snapshot(recvLengthMode = "BCD"))
            pageDao.findValue(NacPageParam.PAGE, 7, "BcdLength") shouldBe "1"
            pageDao.findValue(NacPageParam.PAGE, 7, "AsciiLength") shouldBe "0"
            pageDao.findValue(NacPageParam.PAGE, 7, "HexLLVarBits") shouldBe "0"
            pageDao.findValue(NacPageParam.PAGE, 7, "NoLength") shouldBe "0"
        }
    }

    "save ASCII mode writes AsciiLength=1 and the other three Length keys=0" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            dao.save(7, NacPageParam.Snapshot(recvLengthMode = "ASCII"))
            pageDao.findValue(NacPageParam.PAGE, 7, "AsciiLength") shouldBe "1"
            pageDao.findValue(NacPageParam.PAGE, 7, "BcdLength") shouldBe "0"
            pageDao.findValue(NacPageParam.PAGE, 7, "HexLLVarBits") shouldBe "0"
            pageDao.findValue(NacPageParam.PAGE, 7, "NoLength") shouldBe "0"
        }
    }

    "save HEX mode writes HexLLVarBits=1 and the other three Length keys=0" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            dao.save(7, NacPageParam.Snapshot(recvLengthMode = "HEX"))
            pageDao.findValue(NacPageParam.PAGE, 7, "HexLLVarBits") shouldBe "1"
            pageDao.findValue(NacPageParam.PAGE, 7, "BcdLength") shouldBe "0"
            pageDao.findValue(NacPageParam.PAGE, 7, "AsciiLength") shouldBe "0"
            pageDao.findValue(NacPageParam.PAGE, 7, "NoLength") shouldBe "0"
        }
    }

    "save NONE mode writes NoLength=1 and the other three Length keys=0" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            dao.save(7, NacPageParam.Snapshot(recvLengthMode = "NONE"))
            pageDao.findValue(NacPageParam.PAGE, 7, "NoLength") shouldBe "1"
            pageDao.findValue(NacPageParam.PAGE, 7, "BcdLength") shouldBe "0"
            pageDao.findValue(NacPageParam.PAGE, 7, "AsciiLength") shouldBe "0"
            pageDao.findValue(NacPageParam.PAGE, 7, "HexLLVarBits") shouldBe "0"
        }
    }

    "load BcdLength=1 returns recvLengthMode=BCD" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            pageDao.upsert(PageParam(NacPageParam.PAGE, 9, "BcdLength", "1"))
            dao.load(9).recvLengthMode shouldBe "BCD"
        }
    }

    "load HexLLVarBits=1 returns recvLengthMode=HEX" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            pageDao.upsert(PageParam(NacPageParam.PAGE, 9, "HexLLVarBits", "1"))
            dao.load(9).recvLengthMode shouldBe "HEX"
        }
    }

    "load all-zero Length booleans defaults to BCD (matches PDA 'unset' state)" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            pageDao.upsert(PageParam(NacPageParam.PAGE, 9, "BcdLength", "0"))
            pageDao.upsert(PageParam(NacPageParam.PAGE, 9, "AsciiLength", "0"))
            pageDao.upsert(PageParam(NacPageParam.PAGE, 9, "HexLLVarBits", "0"))
            pageDao.upsert(PageParam(NacPageParam.PAGE, 9, "NoLength", "0"))
            dao.load(9).recvLengthMode shouldBe "BCD"
        }
    }

    "load with multiple Length=1 falls back to ascending priority Ascii<Bcd<HexLLVarBits<NoLength" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            // Ascii and Bcd both set: Ascii wins by priority.
            pageDao.upsert(PageParam(NacPageParam.PAGE, 9, "AsciiLength", "1"))
            pageDao.upsert(PageParam(NacPageParam.PAGE, 9, "BcdLength", "1"))
            dao.load(9).recvLengthMode shouldBe "ASCII"
        }
    }

    "setRecvLengthMode writes the four booleans atomically" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            dao.setRecvLengthMode(7, "HEX")
            pageDao.findValue(NacPageParam.PAGE, 7, "BcdLength") shouldBe "0"
            pageDao.findValue(NacPageParam.PAGE, 7, "AsciiLength") shouldBe "0"
            pageDao.findValue(NacPageParam.PAGE, 7, "HexLLVarBits") shouldBe "1"
            pageDao.findValue(NacPageParam.PAGE, 7, "NoLength") shouldBe "0"
        }
    }

    "setRecvLengthMode does not touch other Nac UI keys" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            dao.save(7, NacPageParam.Snapshot(saveLog = true, idleSeconds = 90, infoHeader = "TPDU"))
            dao.setRecvLengthMode(7, "HEX")
            val loaded = dao.load(7)
            loaded.recvLengthMode shouldBe "HEX"
            loaded.saveLog shouldBe true
            loaded.idleSeconds shouldBe 90
            loaded.infoHeader shouldBe "TPDU"
        }
    }

    // ─── HexLLVarBits is a 0/1 boolean, not a sub-field mask ─────────
    // Verified against the shipped BMI.dmp (page=4): only "0" and "1"
    // appear in 32 rows. The test below pins the boolean treatment so a
    // future drift toward "treat HexLLVarBits as a bitmask" fails fast
    // here instead of silently flipping the Recv chip.

    "load HexLLVarBits=2 reads as not-set (boolean treatment, not bitmask)" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            // A non-canonical "2" never appears in real BMI but is the
            // sentinel for "if anyone ever switches to bitmask semantics
            // without updating the DAO, this test breaks first".
            pageDao.upsert(PageParam(NacPageParam.PAGE, 9, "HexLLVarBits", "2"))
            // "2" != "1" → readBool returns false → all-zero fallback → BCD.
            dao.load(9).recvLengthMode shouldBe "BCD"
        }
    }
})
