package cross.pda.app

import cross.pda.storage.AppSettingDao
import cross.pda.storage.Database
import cross.pda.storage.SysParamDao
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class AppServicesTest : StringSpec({

    "activeProfileId restores the persisted profile when it still exists" {
        Database.inMemory().use { db ->
            val sys = SysParamDao(db)
            sys.upsert(1, "BMI")
            sys.upsert(3, "SBI")
            AppSettingDao(db).setActiveProfileId(3)

            AppServices(db).activeProfileId() shouldBe 3
        }
    }

    "activeProfileId falls back to first profile when persisted profile was deleted" {
        Database.inMemory().use { db ->
            val sys = SysParamDao(db)
            sys.upsert(1, "BMI")
            AppSettingDao(db).setActiveProfileId(3)

            AppServices(db).activeProfileId() shouldBe 1
        }
    }
})
