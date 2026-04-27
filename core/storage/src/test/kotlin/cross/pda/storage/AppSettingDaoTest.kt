package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class AppSettingDaoTest : StringSpec({

    "active profile id is absent on a fresh database" {
        Database.inMemory().use { db ->
            AppSettingDao(db).activeProfileId() shouldBe null
        }
    }

    "active profile id round-trips through app settings" {
        Database.inMemory().use { db ->
            val dao = AppSettingDao(db)

            dao.setActiveProfileId(3)

            dao.activeProfileId() shouldBe 3
        }
    }

    "clearing active profile id removes the setting" {
        Database.inMemory().use { db ->
            val dao = AppSettingDao(db)

            dao.setActiveProfileId(3)
            dao.clearActiveProfileId()

            dao.activeProfileId() shouldBe null
        }
    }
})
