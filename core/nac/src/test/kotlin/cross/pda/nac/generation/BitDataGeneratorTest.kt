package cross.pda.nac.generation

import cross.pda.iso8583.Iso8583Message
import cross.pda.storage.BitDataDao
import cross.pda.storage.BitDataRow
import cross.pda.storage.Database
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import java.util.Date
import java.util.TimeZone

/**
 * TDD coverage for [BitDataGenerator]. Every test seeds a real in-memory
 * SQLite database so that the generator and DAO integrate end-to-end — no
 * mocks around storage. Only the MAC provider is faked, to keep the
 * generator free of crypto dependencies.
 */
class BitDataGeneratorTest : StringSpec({

    // Mapping chosen to align with the codes actually used by BMI.dmp:
    //   FIXED=1, ECHO=2, TIME=4  (observed)
    //   MAC=7, INCREASE=9        (free slots, see BitDataType KDoc)
    val FIXED = BitDataType.FIXED.code
    val ECHO = BitDataType.ECHO.code
    val TIME = BitDataType.TIME.code
    val MAC = BitDataType.MAC.code
    val INCREASE = BitDataType.INCREASE.code

    val fakeMac = MacProvider { byteArrayOf(0x12, 0x34, 0x56, 0x78) }

    fun freshGenerator(
        rows: List<BitDataRow> = emptyList(),
        mac: MacProvider = fakeMac,
        clock: () -> Date = { Date() },
    ): Pair<BitDataGenerator, Database> {
        val db = Database.inMemory()
        val dao = BitDataDao(db)
        if (rows.isNotEmpty()) {
            val byDataset = rows.groupBy { it.paramId to it.dataId }
            byDataset.forEach { (key, list) -> dao.saveDataset(key.first, key.second, list) }
        }
        return BitDataGenerator(dao, mac, clock) to db
    }

    fun msg(mti: String, vararg entries: Pair<Int, ByteArray>) =
        Iso8583Message(mti, entries.toMap())

    "empty rule set defaults MTI to request + 0x10 and has no fields" {
        val (gen, db) = freshGenerator()
        try {
            val request = msg("0200", 3 to byteArrayOf(0x00, 0x00, 0x00))
            val response = gen.generate(request, paramId = 1, dataId = 99)
            response.mti shouldBe "0210"
            response.fields.keys shouldContainExactly emptySet()
        } finally { db.close() }
    }

    "request MTI 0100 with no rules produces 0110" {
        val (gen, db) = freshGenerator()
        try {
            gen.generate(msg("0100"), 1, 1).mti shouldBe "0110"
        } finally { db.close() }
    }

    "single FIXED row with hex data emits decoded bytes for that bit" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(paramId = 1, dataId = 1, bitNo = 2, genrule = FIXED, bitdata = "1234"))
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            resp.fields[2] shouldBe byteArrayOf(0x12, 0x34)
        } finally { db.close() }
    }

    "FIXED row with odd-length hex raises GenerateException" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 2, FIXED, "123"))
        )
        try {
            shouldThrow<GenerateException> { gen.generate(msg("0200"), 1, 1) }
        } finally { db.close() }
    }

    "FIXED row with non-hex characters raises GenerateException" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 2, FIXED, "ZZ"))
        )
        try {
            shouldThrow<GenerateException> { gen.generate(msg("0200"), 1, 1) }
        } finally { db.close() }
    }

    "ECHO row copies request bit value into the response" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 4, ECHO, ""))
        )
        try {
            val amount = byteArrayOf(0x00, 0x00, 0x00, 0x00, 0x01, 0x00)
            val resp = gen.generate(msg("0200", 4 to amount), 1, 1)
            resp.fields[4] shouldBe amount
        } finally { db.close() }
    }

    "ECHO row with bit missing from request raises GenerateException" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 4, ECHO, ""))
        )
        try {
            val ex = shouldThrow<GenerateException> { gen.generate(msg("0200"), 1, 1) }
            ex.message!!.shouldContain("4")
        } finally { db.close() }
    }

    "TIME row formats the injected clock with SimpleDateFormat in UTC" {
        // Fixed instant: 2024-05-06 07:08:09 UTC
        val fixed = Date(1_714_979_289_000L)
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 12, TIME, "HHmmss")),
            clock = { fixed },
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            // Expected via same SDF + UTC + ENGLISH
            val expected = java.text.SimpleDateFormat("HHmmss", java.util.Locale.ENGLISH)
                .apply { timeZone = TimeZone.getTimeZone("UTC") }
                .format(fixed)
                .toByteArray(Charsets.US_ASCII)
            resp.fields[12] shouldBe expected
        } finally { db.close() }
    }

    "INCREASE row seeds from data then increments on each call" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 11, INCREASE, "100"))
        )
        try {
            val r1 = gen.generate(msg("0200"), 1, 1)
            r1.fields[11] shouldBe "100".toByteArray(Charsets.US_ASCII)
            val r2 = gen.generate(msg("0200"), 1, 1)
            r2.fields[11] shouldBe "101".toByteArray(Charsets.US_ASCII)
            val r3 = gen.generate(msg("0200"), 1, 1)
            r3.fields[11] shouldBe "102".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    "INCREASE rows on different bits maintain independent counters" {
        val (gen, db) = freshGenerator(
            listOf(
                BitDataRow(1, 1, 11, INCREASE, "10"),
                BitDataRow(1, 1, 37, INCREASE, "500"),
            )
        )
        try {
            val r1 = gen.generate(msg("0200"), 1, 1)
            r1.fields[11] shouldBe "10".toByteArray(Charsets.US_ASCII)
            r1.fields[37] shouldBe "500".toByteArray(Charsets.US_ASCII)
            val r2 = gen.generate(msg("0200"), 1, 1)
            r2.fields[11] shouldBe "11".toByteArray(Charsets.US_ASCII)
            r2.fields[37] shouldBe "501".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    "MAC row asks the provider and places the result in that bit" {
        var captured: ByteArray? = null
        val mac = MacProvider { input ->
            captured = input
            byteArrayOf(0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte())
        }
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 64, MAC, "")),
            mac = mac,
        )
        try {
            val request = msg("0200", 3 to byteArrayOf(0x31, 0x00, 0x00), 11 to byteArrayOf(0x00, 0x00, 0x01))
            val resp = gen.generate(request, 1, 1)
            resp.fields[64] shouldBe byteArrayOf(0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte())
            // Provider should have been called with MTI bytes + sorted bit contents
            captured!!.size shouldBe ("0200".toByteArray().size + 3 + 3)
        } finally { db.close() }
    }

    "bitNo 0 row with ASCII MTI overrides the response MTI" {
        // For bit 0, the generator ignores the type column and parses
        // `data` as a 4-digit ASCII MTI.
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 0, FIXED, "0430"))
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            resp.mti shouldBe "0430"
        } finally { db.close() }
    }

    "bitNo 0 row with malformed MTI raises GenerateException" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 0, FIXED, "XY"))
        )
        try {
            shouldThrow<GenerateException> { gen.generate(msg("0200"), 1, 1) }
        } finally { db.close() }
    }

    "bitNo 1 row is ignored and does not appear in response fields" {
        val (gen, db) = freshGenerator(
            listOf(
                BitDataRow(1, 1, 1, FIXED, "FF"),
                BitDataRow(1, 1, 2, FIXED, "AA"),
            )
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            (1 in resp.fields) shouldBe false
            resp.fields[2] shouldBe byteArrayOf(0xAA.toByte())
        } finally { db.close() }
    }

    "unknown type code raises GenerateException whose message names the code" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 2, genrule = 9999, bitdata = ""))
        )
        try {
            val ex = shouldThrow<GenerateException> { gen.generate(msg("0200"), 1, 1) }
            ex.message!!.shouldContain("9999")
        } finally { db.close() }
    }

    "reserved but unsupported type code (3 = TRACK) raises GenerateException" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 35, genrule = 3, bitdata = ""))
        )
        try {
            shouldThrow<GenerateException> { gen.generate(msg("0200"), 1, 1) }
        } finally { db.close() }
    }

    "response does not contain request-only bits when no rule exists for them" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 39, FIXED, "3030"))
        )
        try {
            val req = msg("0200", 2 to byteArrayOf(0x31, 0x32), 3 to byteArrayOf(0x00, 0x01, 0x00))
            val resp = gen.generate(req, 1, 1)
            (2 in resp.fields) shouldBe false
            (3 in resp.fields) shouldBe false
            resp.fields[39] shouldBe byteArrayOf(0x30, 0x30)
        } finally { db.close() }
    }

    "multiple FIXED rows for different bits all appear in the response" {
        val (gen, db) = freshGenerator(
            listOf(
                BitDataRow(1, 1, 3, FIXED, "000000"),
                BitDataRow(1, 1, 11, FIXED, "000042"),
                BitDataRow(1, 1, 39, FIXED, "3030"),
            )
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            resp.fields[3] shouldBe byteArrayOf(0x00, 0x00, 0x00)
            resp.fields[11] shouldBe byteArrayOf(0x00, 0x00, 0x42)
            resp.fields[39] shouldBe byteArrayOf(0x30, 0x30)
        } finally { db.close() }
    }

    "BitDataType.fromCode maps observed BMI codes and throws on unknown" {
        BitDataType.fromCode(1) shouldBe BitDataType.FIXED
        BitDataType.fromCode(2) shouldBe BitDataType.ECHO
        BitDataType.fromCode(4) shouldBe BitDataType.TIME
        BitDataType.fromCode(7) shouldBe BitDataType.MAC
        BitDataType.fromCode(9) shouldBe BitDataType.INCREASE
        BitDataType.fromCode(3) shouldBe BitDataType.TRACK
        shouldThrow<GenerateException> { BitDataType.fromCode(9999) }
    }

    "default MTI increments only the third digit (0220 → 0230, not 0300)" {
        val (gen, db) = freshGenerator()
        try {
            gen.generate(msg("0220"), 1, 99).mti shouldBe "0230"
            gen.generate(msg("0420"), 1, 99).mti shouldBe "0430"
            gen.generate(msg("0800"), 1, 99).mti shouldBe "0810"
        } finally { db.close() }
    }

    "default MTI with third digit 9 throws rather than rolling into next class" {
        val (gen, db) = freshGenerator()
        try {
            shouldThrow<GenerateException> { gen.generate(msg("0290"), 1, 99) }
        } finally { db.close() }
    }

    "negative bitNo in a row targets its abs() counterpart" {
        // EXE convention: bitNo < 0 flags optional fields; abs(bitNo) is
        // the effective bit number. The generator must route to that
        // positive bit rather than silently writing to fields[-3].
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, -3, FIXED, "313233"))
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            resp.fields[3] shouldBe byteArrayOf(0x31, 0x32, 0x33)
            (resp.fields.keys.any { it < 0 }) shouldBe false
        } finally { db.close() }
    }

    "FIXED with empty hex data throws GenerateException rather than emitting empty bytes" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 39, FIXED, ""))
        )
        try {
            shouldThrow<GenerateException> { gen.generate(msg("0200"), 1, 1) }
        } finally { db.close() }
    }

    "ECHO error message names the specific missing bit" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 11, ECHO, ""))
        )
        try {
            val ex = shouldThrow<GenerateException> {
                gen.generate(msg("0200"), 1, 1) // bit 11 absent
            }
            ex.message!!.shouldContain("bit 11")
        } finally { db.close() }
    }
})
