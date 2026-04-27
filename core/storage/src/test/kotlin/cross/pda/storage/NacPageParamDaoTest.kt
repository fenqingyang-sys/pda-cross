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
 *  - The outer-frame Recv length stores the enum name
 *    ("BINARY" | "BCD" | "ASCII" | "NONE"), with `HexLLVarBits`
 *    persisted separately as a boolean.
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
                recvLengthMode = "BINARY",
                hexLlVarBits = true,
                infoHeader = "60010001",
                delaySeconds = 5,
                idleSeconds = 240,
                saveLog = true,
                usePlugin = true,
                enableArqc = true,
                bitName = true,
                clientAuth = true,
                closeAfterSend = true,
                commType = "RS232",
                enableSsl = true,
                pluginId = "AllInPayPlugin",
                tcpPort = 7788,
                rs232Attr = 6,
                rs232Port = 21,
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
                hexLlVarBits = true,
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
            loaded.hexLlVarBits shouldBe true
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
            dao.save(2, NacPageParam.Snapshot(recvLengthMode = "BINARY", hexLlVarBits = true, infoHeader = "B"))
            dao.load(1).recvLengthMode shouldBe "BCD"
            dao.load(1).infoHeader shouldBe "A"
            dao.load(2).recvLengthMode shouldBe "BINARY"
            dao.load(2).hexLlVarBits shouldBe true
            dao.load(2).infoHeader shouldBe "B"
        }
    }

    // ─── Recv framing is stored as 3 outer-length booleans + Hex toggle ───
    // On-disk we mirror PDA's BMI.dmp shape exactly (BcdLength /
    // AsciiLength / NoLength / HexLLVarBits) so an exported profile
    // imports byte-for-byte into the original tool.

    "save BCD mode writes BcdLength=1, Ascii/NoLength=0, Hex default=0" {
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

    "save ASCII mode writes AsciiLength=1, Bcd/NoLength=0, Hex default=0" {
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

    "save hexLlVarBits=true writes HexLLVarBits=1 without changing outer length defaults" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            dao.save(7, NacPageParam.Snapshot(recvLengthMode = "BINARY", hexLlVarBits = true))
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

    "load HexLLVarBits=1 returns hexLlVarBits=true while outer mode stays BINARY" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            pageDao.upsert(PageParam(NacPageParam.PAGE, 9, "HexLLVarBits", "1"))
            dao.load(9).recvLengthMode shouldBe "BINARY"
            dao.load(9).hexLlVarBits shouldBe true
        }
    }

    "load all-zero outer-length booleans defaults to BINARY (matches PDA 'unset' state)" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            pageDao.upsert(PageParam(NacPageParam.PAGE, 9, "BcdLength", "0"))
            pageDao.upsert(PageParam(NacPageParam.PAGE, 9, "AsciiLength", "0"))
            pageDao.upsert(PageParam(NacPageParam.PAGE, 9, "HexLLVarBits", "0"))
            pageDao.upsert(PageParam(NacPageParam.PAGE, 9, "NoLength", "0"))
            dao.load(9).recvLengthMode shouldBe "BINARY"
        }
    }

    "load with multiple outer length flags=1 follows PDA priority NoLength>Bcd>Ascii" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            // Ascii and Bcd both set: Bcd wins by PDA priority.
            pageDao.upsert(PageParam(NacPageParam.PAGE, 9, "AsciiLength", "1"))
            pageDao.upsert(PageParam(NacPageParam.PAGE, 9, "BcdLength", "1"))
            dao.load(9).recvLengthMode shouldBe "BCD"
        }
    }

    "setRecvLengthMode writes the three outer-length booleans atomically" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            dao.setRecvLengthMode(7, "BINARY")
            pageDao.findValue(NacPageParam.PAGE, 7, "BcdLength") shouldBe "0"
            pageDao.findValue(NacPageParam.PAGE, 7, "AsciiLength") shouldBe "0"
            pageDao.findValue(NacPageParam.PAGE, 7, "NoLength") shouldBe "0"
        }
    }

    "setRecvLengthMode does not touch HexLLVarBits or other Nac UI keys" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            dao.save(
                7,
                NacPageParam.Snapshot(
                    recvLengthMode = "ASCII",
                    hexLlVarBits = true,
                    saveLog = true,
                    idleSeconds = 90,
                    infoHeader = "TPDU",
                ),
            )
            dao.setRecvLengthMode(7, "BINARY")
            val loaded = dao.load(7)
            loaded.recvLengthMode shouldBe "BINARY"
            loaded.hexLlVarBits shouldBe true
            loaded.saveLog shouldBe true
            loaded.idleSeconds shouldBe 90
            loaded.infoHeader shouldBe "TPDU"
        }
    }

    // ─── 9 BMI-native keys added by handoff §2 θ.2 ────────────────────
    // The DAO must persist all 19 distinct names that ship in BMI.dmp on
    // page=4 so an exported profile imports back into PDA byte-for-byte.

    "Snapshot defaults match the BMI.dmp baseline (TCP, port 0, RS232 unset)" {
        val s = NacPageParam.Snapshot()
        s.bitName shouldBe false
        s.clientAuth shouldBe false
        s.closeAfterSend shouldBe false
        s.commType shouldBe "TCP"
        s.enableSsl shouldBe false
        s.pluginId shouldBe ""
        s.tcpPort shouldBe 0
        s.rs232Attr shouldBe 0
        s.rs232Port shouldBe -1
    }

    "save writes CommType=1 for TCP and 0 for RS232" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            dao.save(7, NacPageParam.Snapshot(commType = "TCP"))
            pageDao.findValue(NacPageParam.PAGE, 7, "CommType") shouldBe "1"
            dao.save(8, NacPageParam.Snapshot(commType = "RS232"))
            pageDao.findValue(NacPageParam.PAGE, 8, "CommType") shouldBe "0"
        }
    }

    "load CommType=0 returns RS232; CommType=1 returns TCP" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            pageDao.upsert(PageParam(NacPageParam.PAGE, 7, "CommType", "0"))
            dao.load(7).commType shouldBe "RS232"
            pageDao.upsert(PageParam(NacPageParam.PAGE, 8, "CommType", "1"))
            dao.load(8).commType shouldBe "TCP"
        }
    }

    "load missing CommType returns the Snapshot default (TCP)" {
        Database.inMemory().use { db ->
            val dao = NacPageParamDao(PageParamDao(db), db)
            dao.load(7).commType shouldBe "TCP"
        }
    }

    "load unknown CommType integer falls back to the Snapshot default (TCP)" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            pageDao.upsert(PageParam(NacPageParam.PAGE, 7, "CommType", "9"))
            dao.load(7).commType shouldBe "TCP"
        }
    }

    "setSingle TcpPort updates only that key" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            dao.save(7, NacPageParam.Snapshot(idleSeconds = 60, infoHeader = "X"))
            dao.setSingle(7, NacPageParam.Key.TCP_PORT, "30000")
            val loaded = dao.load(7)
            loaded.tcpPort shouldBe 30000
            loaded.idleSeconds shouldBe 60
            loaded.infoHeader shouldBe "X"
        }
    }

    "save preserves rs232Port=-1 sentinel (PDA convention for 'unset')" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            dao.save(7, NacPageParam.Snapshot(rs232Port = -1))
            pageDao.findValue(NacPageParam.PAGE, 7, "RS232Port") shouldBe "-1"
            dao.load(7).rs232Port shouldBe -1
        }
    }

    "save persists empty pluginId as empty string (PDA's 'no plugin' state)" {
        Database.inMemory().use { db ->
            val pageDao = PageParamDao(db)
            val dao = NacPageParamDao(pageDao, db)
            dao.save(7, NacPageParam.Snapshot(pluginId = ""))
            pageDao.findValue(NacPageParam.PAGE, 7, "PluginID") shouldBe ""
            dao.load(7).pluginId shouldBe ""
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
            // "2" != "1" → readBool returns false → all-zero fallback → BINARY.
            dao.load(9).recvLengthMode shouldBe "BINARY"
            dao.load(9).hexLlVarBits shouldBe false
        }
    }
})
