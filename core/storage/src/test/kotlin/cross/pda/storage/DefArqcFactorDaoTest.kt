package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe

class DefArqcFactorDaoTest : StringSpec({

    "upsert + listAll round-trips" {
        Database.inMemory().use { db ->
            val dao = DefArqcFactorDao(db)
            dao.upsert(DefArqcFactor("ARC", "39", 0))
            dao.upsert(DefArqcFactor("Failure ARC", "59", 1))
            dao.listAll() shouldBe listOf(
                DefArqcFactor("ARC", "39", 0),
                DefArqcFactor("Failure ARC", "59", 1),
            )
        }
    }

    "copyToParam seeds an empty paramid" {
        Database.inMemory().use { db ->
            val def = DefArqcFactorDao(db).also {
                it.upsert(DefArqcFactor("ARC", "39", 0))
                it.upsert(DefArqcFactor("ICC Data", "55", 0))
            }
            val target = ArqcFactorDao(db)
            def.copyToParam(34, target)
            target.listForParam(34) shouldHaveSize 2
        }
    }

    "copyToParam is idempotent on a non-empty paramid" {
        Database.inMemory().use { db ->
            val def = DefArqcFactorDao(db).also {
                it.upsert(DefArqcFactor("ARC", "39", 0))
            }
            val target = ArqcFactorDao(db)
            target.upsert(ArqcFactor(34, "PAN", "2", 0))
            def.copyToParam(34, target)   // 不应再插入 ARC
            target.listForParam(34) shouldHaveSize 1
        }
    }
})
