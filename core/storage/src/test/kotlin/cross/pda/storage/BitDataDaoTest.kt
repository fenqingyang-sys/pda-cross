package cross.pda.storage

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class BitDataDaoTest : StringSpec({

    "listForDataset is empty on a fresh DB" {
        Database.inMemory().use { db ->
            BitDataDao(db).listForDataset(paramId = 1, dataId = 1) shouldBe emptyList()
        }
    }

    "saveDataset inserts all provided rows" {
        Database.inMemory().use { db ->
            val dao = BitDataDao(db)
            val rows = listOf(
                BitDataRow(paramId = 1, dataId = 1, bitNo = 3, genrule = 0, bitdata = "000000"),
                BitDataRow(paramId = 1, dataId = 1, bitNo = 41, genrule = 1, bitdata = "\$41"),
            )
            dao.saveDataset(paramId = 1, dataId = 1, rows = rows)
            dao.listForDataset(1, 1).size shouldBe 2
        }
    }

    "listForDataset orders rows by abs(bitNo) ascending" {
        Database.inMemory().use { db ->
            val dao = BitDataDao(db)
            dao.saveDataset(
                1, 1,
                listOf(
                    BitDataRow(1, 1, bitNo = 41, genrule = 0, bitdata = "x"),
                    BitDataRow(1, 1, bitNo = 3, genrule = 0, bitdata = "x"),
                    BitDataRow(1, 1, bitNo = -11, genrule = 0, bitdata = "x"),
                    BitDataRow(1, 1, bitNo = 22, genrule = 0, bitdata = "x"),
                ),
            )
            dao.listForDataset(1, 1).map { it.bitNo } shouldBe listOf(3, -11, 22, 41)
        }
    }

    "find returns the matching row or null" {
        Database.inMemory().use { db ->
            val dao = BitDataDao(db)
            dao.saveDataset(
                1, 1,
                listOf(BitDataRow(1, 1, bitNo = 3, genrule = 1, bitdata = "\$3")),
            )
            dao.find(1, 1, 3) shouldBe BitDataRow(1, 1, 3, 1, "\$3")
            dao.find(1, 1, 4) shouldBe null
        }
    }

    "saveDataset replaces the existing rows for that (paramId, dataId)" {
        Database.inMemory().use { db ->
            val dao = BitDataDao(db)
            dao.saveDataset(
                1, 1,
                listOf(BitDataRow(1, 1, 3, 0, "a"), BitDataRow(1, 1, 4, 0, "b")),
            )
            dao.saveDataset(
                1, 1,
                listOf(BitDataRow(1, 1, 5, 0, "c")),
            )
            dao.listForDataset(1, 1).map { it.bitNo } shouldBe listOf(5)
        }
    }

    "saveDataset leaves other datasets alone" {
        Database.inMemory().use { db ->
            val dao = BitDataDao(db)
            dao.saveDataset(1, 1, listOf(BitDataRow(1, 1, 3, 0, "a")))
            dao.saveDataset(1, 2, listOf(BitDataRow(1, 2, 3, 0, "b")))
            dao.saveDataset(2, 1, listOf(BitDataRow(2, 1, 3, 0, "c")))
            // Overwrite only (1,1)
            dao.saveDataset(1, 1, listOf(BitDataRow(1, 1, 9, 0, "z")))
            dao.listForDataset(1, 1).map { it.bitNo } shouldBe listOf(9)
            dao.listForDataset(1, 2).map { it.bitNo } shouldBe listOf(3)
            dao.listForDataset(2, 1).map { it.bitNo } shouldBe listOf(3)
        }
    }

    "saveDataset rejects rows whose paramId does not match" {
        Database.inMemory().use { db ->
            val dao = BitDataDao(db)
            shouldThrow<IllegalArgumentException> {
                dao.saveDataset(
                    1, 1,
                    listOf(BitDataRow(paramId = 2, dataId = 1, bitNo = 3, genrule = 0, bitdata = "x")),
                )
            }
        }
    }

    "saveDataset rejects rows whose dataId does not match" {
        Database.inMemory().use { db ->
            val dao = BitDataDao(db)
            shouldThrow<IllegalArgumentException> {
                dao.saveDataset(
                    1, 1,
                    listOf(BitDataRow(paramId = 1, dataId = 2, bitNo = 3, genrule = 0, bitdata = "x")),
                )
            }
        }
    }

    "saveDataset with empty list clears the dataset" {
        Database.inMemory().use { db ->
            val dao = BitDataDao(db)
            dao.saveDataset(1, 1, listOf(BitDataRow(1, 1, 3, 0, "a")))
            dao.saveDataset(1, 1, emptyList())
            dao.listForDataset(1, 1) shouldBe emptyList()
        }
    }

    "deleteDataset returns the number of rows removed" {
        Database.inMemory().use { db ->
            val dao = BitDataDao(db)
            dao.saveDataset(
                1, 1,
                listOf(BitDataRow(1, 1, 3, 0, "a"), BitDataRow(1, 1, 4, 0, "b")),
            )
            dao.deleteDataset(1, 1) shouldBe 2
            dao.listForDataset(1, 1) shouldBe emptyList()
        }
    }

    "deleteAllForParam removes rows across datasets under the paramId only" {
        Database.inMemory().use { db ->
            val dao = BitDataDao(db)
            dao.saveDataset(1, 1, listOf(BitDataRow(1, 1, 3, 0, "a")))
            dao.saveDataset(1, 2, listOf(BitDataRow(1, 2, 3, 0, "b")))
            dao.saveDataset(2, 1, listOf(BitDataRow(2, 1, 3, 0, "c")))
            dao.deleteAllForParam(1) shouldBe 2
            dao.listForDataset(1, 1) shouldBe emptyList()
            dao.listForDataset(1, 2) shouldBe emptyList()
            dao.listForDataset(2, 1).size shouldBe 1
        }
    }

    "copyDataset clones all source rows to the target dataId" {
        Database.inMemory().use { db ->
            val dao = BitDataDao(db)
            dao.saveDataset(
                1, 38,
                listOf(
                    BitDataRow(1, 38, bitNo = 0, genrule = 8, bitdata = "2|1"),
                    BitDataRow(1, 38, bitNo = 63, genrule = 1, bitdata = "TTDCC"),
                ),
            )

            dao.copyDataset(paramId = 1, sourceDataId = 38, targetDataId = 42) shouldBe 2

            dao.listForDataset(1, 42) shouldBe listOf(
                BitDataRow(1, 42, bitNo = 0, genrule = 8, bitdata = "2|1"),
                BitDataRow(1, 42, bitNo = 63, genrule = 1, bitdata = "TTDCC"),
            )
            dao.listForDataset(1, 38) shouldBe listOf(
                BitDataRow(1, 38, bitNo = 0, genrule = 8, bitdata = "2|1"),
                BitDataRow(1, 38, bitNo = 63, genrule = 1, bitdata = "TTDCC"),
            )
        }
    }

    "copyDataset replaces only the target dataset within the same paramId" {
        Database.inMemory().use { db ->
            val dao = BitDataDao(db)
            dao.saveDataset(1, 38, listOf(BitDataRow(1, 38, 63, 1, "source")))
            dao.saveDataset(1, 42, listOf(BitDataRow(1, 42, 2, 1, "old-target")))
            dao.saveDataset(2, 42, listOf(BitDataRow(2, 42, 3, 1, "other-param")))

            dao.copyDataset(paramId = 1, sourceDataId = 38, targetDataId = 42) shouldBe 1

            dao.listForDataset(1, 42) shouldBe listOf(BitDataRow(1, 42, 63, 1, "source"))
            dao.listForDataset(2, 42) shouldBe listOf(BitDataRow(2, 42, 3, 1, "other-param"))
        }
    }

    "copyDataset can participate in a caller-managed transaction" {
        Database.inMemory().use { db ->
            val dao = BitDataDao(db)
            dao.saveDataset(1, 38, listOf(BitDataRow(1, 38, 63, 1, "source")))

            db.withTransaction {
                dao.copyDataset(paramId = 1, sourceDataId = 38, targetDataId = 42) shouldBe 1
            }

            dao.listForDataset(1, 42) shouldBe listOf(BitDataRow(1, 42, 63, 1, "source"))
        }
    }
})
