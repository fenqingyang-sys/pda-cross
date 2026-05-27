package cross.pda.storage

import cross.pda.iso8583.Alignment
import cross.pda.iso8583.BitSpec
import cross.pda.iso8583.DataType
import cross.pda.iso8583.Encoding
import cross.pda.iso8583.LengthType
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class Iso8583FieldDaoTest : StringSpec({

    "loadProfile on an empty DB returns EMPTY" {
        Database.inMemory().use { db ->
            Iso8583FieldDao(db).loadProfile(paramId = 1) shouldBe Iso8583FieldProfile.EMPTY
        }
    }

    "loadProfile waits for the shared database lock" {
        Database.inMemory().use { db ->
            val dao = Iso8583FieldDao(db)
            val lockHeld = CountDownLatch(1)
            val releaseLock = CountDownLatch(1)
            val loadFinished = AtomicBoolean(false)

            val holder = Thread {
                db.withLock {
                    lockHeld.countDown()
                    releaseLock.await(2, TimeUnit.SECONDS)
                }
            }
            holder.start()
            lockHeld.await(1, TimeUnit.SECONDS) shouldBe true

            val loader = Thread {
                dao.loadProfile(paramId = 1)
                loadFinished.set(true)
            }
            loader.start()
            loader.join(200)
            loadFinished.get() shouldBe false

            releaseLock.countDown()
            loader.join(1_000)
            holder.join(1_000)
            loadFinished.get() shouldBe true
        }
    }

    "saveProfile + loadProfile roundtrip for BMI-shaped fields" {
        Database.inMemory().use { db ->
            val dao = Iso8583FieldDao(db)
            val mti = BitSpec(
                dataType = DataType.N,
                lengthType = LengthType.FIXED,
                maxLength = 4,
                dataEncoding = Encoding.BCD,
                lengthEncoding = Encoding.BCD,
                name = "MsgCode",
            )
            val fields = mapOf(
                3 to BitSpec(
                    dataType = DataType.N,
                    lengthType = LengthType.FIXED,
                    maxLength = 6,
                    dataEncoding = Encoding.BCD,
                    name = "ProcCode",
                ),
                41 to BitSpec(
                    dataType = DataType.ANS,
                    lengthType = LengthType.FIXED,
                    maxLength = 8,
                    dataEncoding = Encoding.ASCII,
                    lengthEncoding = Encoding.BCD,
                    name = "TermID",
                ),
                55 to BitSpec(
                    dataType = DataType.B,
                    lengthType = LengthType.LLLVAR,
                    maxLength = 255,
                    dataEncoding = Encoding.BINARY,
                    lengthEncoding = Encoding.BCD,
                    name = "IccData",
                    alignment = Alignment.RIGHT,
                    padding = "0",
                ),
            )
            val saved = Iso8583FieldProfile(mtiSpec = mti, fields = fields)
            dao.saveProfile(paramId = 1, profile = saved)
            dao.loadProfile(paramId = 1) shouldBe saved
        }
    }

    "saveProfile replaces rows for the same paramid" {
        Database.inMemory().use { db ->
            val dao = Iso8583FieldDao(db)
            val v1 = Iso8583FieldProfile(
                mtiSpec = null,
                fields = mapOf(3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD)),
            )
            val v2 = Iso8583FieldProfile(
                mtiSpec = null,
                fields = mapOf(12 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD)),
            )
            dao.saveProfile(1, v1)
            dao.saveProfile(1, v2)
            dao.loadProfile(1).fields.keys shouldBe setOf(12)
        }
    }

    "saveProfile on one paramid leaves other paramids alone" {
        Database.inMemory().use { db ->
            val dao = Iso8583FieldDao(db)
            val p1 = Iso8583FieldProfile(
                mtiSpec = null,
                fields = mapOf(3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD)),
            )
            val p2 = Iso8583FieldProfile(
                mtiSpec = null,
                fields = mapOf(12 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD)),
            )
            dao.saveProfile(1, p1)
            dao.saveProfile(2, p2)
            dao.loadProfile(1).fields.keys shouldBe setOf(3)
            dao.loadProfile(2).fields.keys shouldBe setOf(12)
        }
    }

    "deleteProfile removes all rows for the paramid" {
        Database.inMemory().use { db ->
            val dao = Iso8583FieldDao(db)
            dao.saveProfile(
                1,
                Iso8583FieldProfile(
                    mtiSpec = null,
                    fields = mapOf(3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD)),
                ),
            )
            dao.saveProfile(
                2,
                Iso8583FieldProfile(
                    mtiSpec = null,
                    fields = mapOf(3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD)),
                ),
            )
            dao.deleteProfile(1)
            dao.loadProfile(1) shouldBe Iso8583FieldProfile.EMPTY
            dao.loadProfile(2).fields.keys shouldBe setOf(3)
        }
    }

    "loadProfile separates bit 0 into mtiSpec" {
        Database.inMemory().use { db ->
            db.connection.createStatement().use { stmt ->
                stmt.executeUpdate(
                    "INSERT INTO t_iso8583 (paramid, bitno, datatype, lenattr, maxlen, name, align, padding) " +
                        "VALUES (1, 0, 3, 3, 4, 'MsgCode', 0, '')"
                )
            }
            val profile = Iso8583FieldDao(db).loadProfile(1)
            profile.mtiSpec shouldNotBe null
            profile.mtiSpec!!.name shouldBe "MsgCode"
            profile.fields shouldBe emptyMap()
        }
    }

    "loadProfile ignores a stray bit 1 row (reserved for secondary-bitmap flag)" {
        Database.inMemory().use { db ->
            db.connection.createStatement().use { stmt ->
                stmt.executeUpdate(
                    "INSERT INTO t_iso8583 (paramid, bitno, datatype, lenattr, maxlen, name, align, padding) " +
                        "VALUES (1, 1, 3, 3, 4, 'Bogus', 0, '')"
                )
                stmt.executeUpdate(
                    "INSERT INTO t_iso8583 (paramid, bitno, datatype, lenattr, maxlen, name, align, padding) " +
                        "VALUES (1, 3, 3, 3, 6, 'ProcCode', 0, '')"
                )
            }
            val profile = Iso8583FieldDao(db).loadProfile(1)
            profile.fields.keys shouldBe setOf(3)
            profile.mtiSpec shouldBe null
        }
    }

    "DataType A / AN collapse to ANS on roundtrip (documented lossy projection)" {
        Database.inMemory().use { db ->
            val dao = Iso8583FieldDao(db)
            val saved = Iso8583FieldProfile(
                mtiSpec = null,
                fields = mapOf(
                    41 to BitSpec(DataType.A, LengthType.FIXED, 8, Encoding.ASCII),
                ),
            )
            dao.saveProfile(1, saved)
            dao.loadProfile(1).fields[41]!!.dataType shouldBe DataType.ANS
        }
    }

    "non-default dataEncoding is replaced by the datatype default on load (lossy contract)" {
        // Save an N field with ASCII (non-default) dataEncoding; load returns BCD
        // because t_iso8583 doesn't store the wire encoding — the DAO re-derives it.
        Database.inMemory().use { db ->
            val dao = Iso8583FieldDao(db)
            val saved = Iso8583FieldProfile(
                mtiSpec = null,
                fields = mapOf(
                    3 to BitSpec(
                        dataType = DataType.N,
                        lengthType = LengthType.FIXED,
                        maxLength = 6,
                        dataEncoding = Encoding.ASCII, // non-default for N; default is BCD
                        lengthEncoding = Encoding.ASCII, // non-default for N; default is BCD
                        name = "ProcCode",
                    ),
                ),
            )
            dao.saveProfile(1, saved)
            val loaded = dao.loadProfile(1).fields[3]!!
            loaded.dataEncoding shouldBe Encoding.BCD
            loaded.lengthEncoding shouldBe Encoding.BCD
            loaded.dataType shouldBe DataType.N
            loaded.name shouldBe "ProcCode"
        }
    }

    "Iso8583FieldProfile rejects bit 0 in fields (bit 0 must go in mtiSpec)" {
        val badFields = mapOf(0 to BitSpec(DataType.N, LengthType.FIXED, 4, Encoding.BCD))
        val thrown = runCatching { Iso8583FieldProfile(mtiSpec = null, fields = badFields) }
        thrown.isFailure shouldBe true
    }

    "Iso8583FieldProfile rejects bit 1 in fields (reserved)" {
        val badFields = mapOf(1 to BitSpec(DataType.N, LengthType.FIXED, 4, Encoding.BCD))
        runCatching { Iso8583FieldProfile(mtiSpec = null, fields = badFields) }
            .isFailure shouldBe true
    }
})
