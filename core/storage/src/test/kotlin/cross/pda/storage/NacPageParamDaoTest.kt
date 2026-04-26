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
})
