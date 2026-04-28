package cross.pda.nac.generation

import cross.pda.iso8583.BitSpec
import cross.pda.iso8583.DataType
import cross.pda.iso8583.Encoding
import cross.pda.iso8583.Iso8583Message
import cross.pda.iso8583.LengthType
import cross.pda.storage.BitDataDao
import cross.pda.storage.BitDataRow
import cross.pda.storage.Database
import cross.pda.storage.Iso8583FieldProfile
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import java.time.ZoneId
import java.util.Date
import java.util.Random

/**
 * TDD coverage for [BitDataGenerator]. Every test seeds a real in-memory
 * SQLite database so the generator and DAO integrate end-to-end — no
 * mocks around storage. Only the MAC provider is faked, to keep the
 * generator free of crypto dependencies.
 *
 * Type-code mapping (PDA dispatch table @ 0x42ddcc):
 *   1=FIXED 2=ECHO 3=RANDOM 4=TIME 5=PAN 6=EXPIRY 7=MAC 8=INCREASE
 */
class BitDataGeneratorTest : StringSpec({

    val FIXED = BitDataType.FIXED.code
    val ECHO = BitDataType.ECHO.code
    val RANDOM = BitDataType.RANDOM.code
    val TIME = BitDataType.TIME.code
    val PAN = BitDataType.PAN.code
    val EXPIRY = BitDataType.EXPIRY.code
    val MAC = BitDataType.MAC.code
    val INCREASE = BitDataType.INCREASE.code

    val fakeMac = MacProvider { byteArrayOf(0x12, 0x34, 0x56, 0x78) }

    // Pin tests to UTC so TIME slices are deterministic across CI hosts.
    val TEST_ZONE: ZoneId = ZoneId.of("UTC")

    fun spec(
        dataType: DataType = DataType.ANS,
        maxLength: Int = 16,
        lengthType: LengthType = LengthType.LLVAR,
    ): BitSpec = BitSpec(
        dataType = dataType,
        lengthType = lengthType,
        maxLength = maxLength,
        dataEncoding = if (dataType == DataType.B) Encoding.BINARY else Encoding.ASCII,
    )

    fun profile(vararg entries: Pair<Int, BitSpec>): Iso8583FieldProfile =
        Iso8583FieldProfile(mtiSpec = null, fields = entries.toMap())

    fun freshGenerator(
        rows: List<BitDataRow> = emptyList(),
        mac: MacProvider = fakeMac,
        clock: () -> Date = { Date() },
        zone: ZoneId = TEST_ZONE,
        profile: Iso8583FieldProfile = Iso8583FieldProfile.EMPTY,
        random: Random = Random(0xCA11AB1EL),
    ): Pair<BitDataGenerator, Database> {
        val db = Database.inMemory()
        val dao = BitDataDao(db)
        if (rows.isNotEmpty()) {
            val byDataset = rows.groupBy { it.paramId to it.dataId }
            byDataset.forEach { (key, list) -> dao.saveDataset(key.first, key.second, list) }
        }
        return BitDataGenerator(dao, mac, profile, clock, zone, random) to db
    }

    fun msg(mti: String, vararg entries: Pair<Int, ByteArray>) =
        Iso8583Message(mti, entries.toMap())

    // ─────────────────────────────────────────────────────────────────────
    // Default MTI / empty rule set
    // ─────────────────────────────────────────────────────────────────────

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

    // ─────────────────────────────────────────────────────────────────────
    // Bit 0 (Message / MTI override)
    // ─────────────────────────────────────────────────────────────────────

    "bit 0 FIXED row with ASCII MTI overrides the response MTI" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 0, FIXED, "0430"))
        )
        try {
            gen.generate(msg("0200"), 1, 1).mti shouldBe "0430"
        } finally { db.close() }
    }

    "bit 0 FIXED row with malformed MTI raises GenerateException" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 0, FIXED, "XY"))
        )
        try {
            shouldThrow<GenerateException> { gen.generate(msg("0200"), 1, 1) }
        } finally { db.close() }
    }

    "bit 0 INCREASE '2|1' bumps third MTI character (0200 → 0210)" {
        // BMI's canonical MTI rule: byte_at(2) += 1 → '0' → '1'.
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 0, INCREASE, "2|1"))
        )
        try {
            gen.generate(msg("0200"), 1, 1).mti shouldBe "0210"
        } finally { db.close() }
    }

    "bit 0 INCREASE '2|2' bumps third MTI character by 2 (0200 → 0220)" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 0, INCREASE, "2|2"))
        )
        try {
            gen.generate(msg("0200"), 1, 1).mti shouldBe "0220"
        } finally { db.close() }
    }

    "bit 0 ECHO is rejected (only FIXED / INCREASE allowed for MTI)" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 0, ECHO, ""))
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
            ),
            profile = profile(2 to spec(DataType.B)),
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            (1 in resp.fields) shouldBe false
            resp.fields[2] shouldBe byteArrayOf(0xAA.toByte())
        } finally { db.close() }
    }

    // ─────────────────────────────────────────────────────────────────────
    // FIXED (genrule=1) — branches on field datatype
    // Reverse evidence: PDA.exe @ 0x42d4ce
    // ─────────────────────────────────────────────────────────────────────

    "FIXED for datatype A/AN/ANS emits ASCII bytes verbatim" {
        // Bit 39 (Response Code) in BMI is ANS '00' / 'XY' — must NOT be hex-decoded.
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 39, FIXED, "00")),
            profile = profile(39 to spec(DataType.ANS, maxLength = 2)),
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            resp.fields[39] shouldBe byteArrayOf(0x30, 0x30)
        } finally { db.close() }
    }

    "FIXED for datatype B (binary) hex-decodes the bitdata into bytes" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 52, FIXED, "1234")),
            profile = profile(52 to spec(DataType.B, maxLength = 2)),
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            resp.fields[52] shouldBe byteArrayOf(0x12, 0x34)
        } finally { db.close() }
    }

    "FIXED for datatype B with odd-length hex raises GenerateException" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 52, FIXED, "123")),
            profile = profile(52 to spec(DataType.B, maxLength = 2)),
        )
        try {
            shouldThrow<GenerateException> { gen.generate(msg("0200"), 1, 1) }
        } finally { db.close() }
    }

    "FIXED for datatype B with non-hex characters raises GenerateException" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 52, FIXED, "ZZ")),
            profile = profile(52 to spec(DataType.B, maxLength = 2)),
        )
        try {
            shouldThrow<GenerateException> { gen.generate(msg("0200"), 1, 1) }
        } finally { db.close() }
    }

    // Real-world Base24 EDC Template.dmp stores bit-55 EMV templates as
    // space-separated hex literals (`'72 0B 86 09 84 18 00 00 04 B2 5D 4D 6E'`).
    // The legacy Windows PDA tolerated whitespace; new pDA used to throw
    // GenerateException, NacTcpServer dropped the connection, no reply
    // went out. Strip whitespace before decoding.
    "FIXED for datatype B tolerates whitespace in hex literal" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 55, FIXED, "72 0B 86 09 84 18 00 00 04 B2 5D 4D 6E")),
            profile = profile(55 to spec(DataType.B, maxLength = 13, lengthType = LengthType.LLLVAR)),
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            resp.fields[55] shouldBe byteArrayOf(
                0x72, 0x0B, 0x86.toByte(), 0x09, 0x84.toByte(), 0x18,
                0x00, 0x00, 0x04, 0xB2.toByte(), 0x5D, 0x4D, 0x6E,
            )
        } finally { db.close() }
    }

    // Real-world Base24 EDC Template.dmp stores bit 64 (datatype=N,
    // maxlen=999) FIXED bitdata as `'00 00 00 00 00 00 00 00'` with
    // space separators between bytes — the legacy PDA strips the
    // whitespace and treats it as a 16-digit numeric. The strict N/Z
    // validator used to reject the space and tear down the connection.
    "FIXED for datatype N tolerates whitespace separators" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 64, FIXED, "00 00 00 00 00 00 00 00")),
            profile = profile(64 to spec(DataType.N, lengthType = LengthType.LLLVAR, maxLength = 999)),
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            resp.fields[64] shouldBe "0000000000000000".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    "FIXED for datatype Z tolerates whitespace separators" {
        // Z accepts the same 0-9 digit set as N for FIXED literals; the
        // Track-2 separator nibbles surface only on the unpack side.
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 35, FIXED, "12 34 56 78")),
            profile = profile(35 to spec(DataType.Z, lengthType = LengthType.LLVAR, maxLength = 16)),
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            resp.fields[35] shouldBe "12345678".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    "FIXED for datatype N rejects non-digit characters" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 4, FIXED, "12X")),
            profile = profile(4 to spec(DataType.N, maxLength = 12)),
        )
        try {
            val ex = shouldThrow<GenerateException> { gen.generate(msg("0200"), 1, 1) }
            ex.message!!.shouldContain("4")
        } finally { db.close() }
    }

    "FIXED for datatype N accepts and emits ASCII digits" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 4, FIXED, "000000010000")),
            profile = profile(4 to spec(DataType.N, maxLength = 12)),
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            resp.fields[4] shouldBe "000000010000".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    "FIXED with empty data throws GenerateException" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 39, FIXED, "")),
            profile = profile(39 to spec(DataType.ANS)),
        )
        try {
            shouldThrow<GenerateException> { gen.generate(msg("0200"), 1, 1) }
        } finally { db.close() }
    }

    "FIXED falls back to ASCII for fields missing a profile entry" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 99, FIXED, "Hi"))
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            // No fieldProfile → defaults to ANS → ASCII
            resp.fields[99] shouldBe byteArrayOf(0x48, 0x69)
        } finally { db.close() }
    }

    // ─────────────────────────────────────────────────────────────────────
    // ECHO (genrule=2) — Reverse evidence: PDA.exe @ 0x42d41c
    // ─────────────────────────────────────────────────────────────────────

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

    "ECHO row with bit missing from request silently skips that response bit" {
        // PDA.exe @ 0x42d41c returns NULL when the source bit lookup fails
        // and the caller drops the row, so the response simply omits that
        // bit rather than aborting the entire transaction. SBI.dmp's
        // dataset 22 (Logon) relies on this when the host omits bit 41 —
        // see reports/16 §3.5.
        val (gen, db) = freshGenerator(
            listOf(
                BitDataRow(1, 1, 3, FIXED, "990000"),
                BitDataRow(1, 1, 4, ECHO, ""),
            )
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            (4 in resp.fields) shouldBe false
            // Sibling rows still execute — the skip is row-local, not
            // dataset-level.
            String(resp.fields[3]!!, Charsets.US_ASCII) shouldBe "990000"
        } finally { db.close() }
    }

    "ECHO with bitdata = '-1' is equivalent to '' — copies from current bit" {
        // Production data has 1132 of 9426 ECHO rows using literal '-1'
        // alongside 8294 using '' on the same bits — they must be equivalent.
        val amount = byteArrayOf(0x00, 0x00, 0x00, 0x00, 0x01, 0x00)
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 4, ECHO, "-1"))
        )
        try {
            val resp = gen.generate(msg("0200", 4 to amount), 1, 1)
            resp.fields[4] shouldBe amount
        } finally { db.close() }
    }

    "ECHO with positive bitdata copies from that source bit into the current bit" {
        val pan = byteArrayOf(0x12, 0x34, 0x56, 0x78)
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 7, ECHO, "35"))
        )
        try {
            val resp = gen.generate(msg("0200", 35 to pan), 1, 1)
            resp.fields[7] shouldBe pan
            (35 in resp.fields) shouldBe false
        } finally { db.close() }
    }

    "ECHO with positive bitdata silently skips when the named source bit is absent" {
        // Same lenient semantics as the self-echo case: missing source ⇒
        // the response simply omits this bit. See reports/16 §3.5.
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 7, ECHO, "35"))
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            (7 in resp.fields) shouldBe false
        } finally { db.close() }
    }

    "ECHO ignores everything after the first '|' in bitdata" {
        val v = byteArrayOf(0x55.toByte())
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 39, ECHO, "-1|whatever"))
        )
        try {
            val resp = gen.generate(msg("0200", 39 to v), 1, 1)
            resp.fields[39] shouldBe v
        } finally { db.close() }
    }

    // ─────────────────────────────────────────────────────────────────────
    // RANDOM (genrule=3) — Reverse evidence: PDA.exe @ 0x42d5f2
    // ─────────────────────────────────────────────────────────────────────

    "RANDOM with empty bitdata uses field maxLength and digit alphabet for N" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 37, RANDOM, "")),
            profile = profile(37 to spec(DataType.N, maxLength = 12)),
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            val bytes = resp.fields[37]!!
            bytes.size shouldBe 12
            for (b in bytes) {
                val c = (b.toInt() and 0xFF).toChar()
                (c in '0'..'9') shouldBe true
            }
        } finally { db.close() }
    }

    "RANDOM with explicit length overrides the field maxLength" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 37, RANDOM, "8||")),
            profile = profile(37 to spec(DataType.N, maxLength = 12)),
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            resp.fields[37]!!.size shouldBe 8
        } finally { db.close() }
    }

    "RANDOM emits prefix + body + suffix in the right order" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 37, RANDOM, "10|AB|YZ")),
            profile = profile(37 to spec(DataType.N, maxLength = 12)),
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            val bytes = resp.fields[37]!!
            bytes.size shouldBe 10
            String(bytes, Charsets.US_ASCII).startsWith("AB") shouldBe true
            String(bytes, Charsets.US_ASCII).endsWith("YZ") shouldBe true
        } finally { db.close() }
    }

    "RANDOM falls back to ASCII alphanumeric for ANS fields" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 41, RANDOM, "")),
            profile = profile(41 to spec(DataType.ANS, maxLength = 8)),
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            resp.fields[41]!!.size shouldBe 8
        } finally { db.close() }
    }

    "RANDOM with no length and no maxLength fails fast" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 37, RANDOM, ""))
        )
        try {
            shouldThrow<GenerateException> { gen.generate(msg("0200"), 1, 1) }
        } finally { db.close() }
    }

    // ─────────────────────────────────────────────────────────────────────
    // TIME (genrule=4) — Reverse evidence: PDA.exe @ 0x42d8e2
    // ─────────────────────────────────────────────────────────────────────

    val FIXED_TIME = Date(1_714_979_289_000L) // 2024-05-06 07:08:09 UTC

    "TIME index 1 emits MMDD slice (offset 4, len 4)" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 13, TIME, "1")),
            clock = { FIXED_TIME },
        )
        try {
            gen.generate(msg("0200"), 1, 1).fields[13] shouldBe "0506".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    "TIME index 2 emits HHmmss slice (offset 8, len 6)" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 12, TIME, "2")),
            clock = { FIXED_TIME },
        )
        try {
            gen.generate(msg("0200"), 1, 1).fields[12] shouldBe "070809".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    "TIME index 3 emits YYMMDD slice" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 13, TIME, "3")),
            clock = { FIXED_TIME },
        )
        try {
            gen.generate(msg("0200"), 1, 1).fields[13] shouldBe "240506".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    "TIME index 4 emits YYYYMMDD slice" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 13, TIME, "4")),
            clock = { FIXED_TIME },
        )
        try {
            gen.generate(msg("0200"), 1, 1).fields[13] shouldBe "20240506".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    "TIME index 5 emits YYMMDDhhmmss slice" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 7, TIME, "5")),
            clock = { FIXED_TIME },
        )
        try {
            gen.generate(msg("0200"), 1, 1).fields[7] shouldBe "240506070809".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    "TIME index 6 emits full YYYYMMDDhhmmss" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 7, TIME, "6")),
            clock = { FIXED_TIME },
        )
        try {
            gen.generate(msg("0200"), 1, 1).fields[7] shouldBe "20240506070809".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    "TIME falls back to full string for unknown / blank / non-numeric bitdata" {
        listOf("", " ", "0", "abc", "9").forEach { raw ->
            val (gen, db) = freshGenerator(
                rows = listOf(BitDataRow(1, 1, 7, TIME, raw)),
                clock = { FIXED_TIME },
            )
            try {
                gen.generate(msg("0200"), 1, 1).fields[7] shouldBe
                    "20240506070809".toByteArray(Charsets.US_ASCII)
            } finally { db.close() }
        }
    }

    "TIME respects the injected ZoneId (Asia/Shanghai is UTC+8 in May)" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 12, TIME, "2")),
            clock = { FIXED_TIME },
            zone = ZoneId.of("Asia/Shanghai"),
        )
        try {
            // 07:08:09 UTC → 15:08:09 in CST (UTC+8)
            gen.generate(msg("0200"), 1, 1).fields[12] shouldBe "150809".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    // ─────────────────────────────────────────────────────────────────────
    // PAN (genrule=5) — Reverse evidence: PDA.exe @ 0x42d9f9
    // ─────────────────────────────────────────────────────────────────────

    "PAN extracts the digits before '=' from the source bit" {
        val track2 = "1234567890123456=2512101F".toByteArray(Charsets.US_ASCII)
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 2, PAN, "35|0"))
        )
        try {
            val resp = gen.generate(msg("0200", 35 to track2), 1, 1)
            resp.fields[2] shouldBe "1234567890123456".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    "PAN with skip > 0 trims the leading characters" {
        val track2 = "1234567890123456=2512101F".toByteArray(Charsets.US_ASCII)
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 2, PAN, "35|9"))
        )
        try {
            val resp = gen.generate(msg("0200", 35 to track2), 1, 1)
            // Skip 9 chars → keep "0123456" before '=' (last 7 of the 16-digit PAN)
            resp.fields[2] shouldBe "0123456".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    "PAN with skip out of range resets to 0 (PDA bound check)" {
        val track2 = "1234567890123456=2512101F".toByteArray(Charsets.US_ASCII)
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 2, PAN, "35|99"))
        )
        try {
            val resp = gen.generate(msg("0200", 35 to track2), 1, 1)
            resp.fields[2] shouldBe "1234567890123456".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    "PAN raises GenerateException when source bit lacks any separator" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 2, PAN, "35|0"))
        )
        try {
            shouldThrow<GenerateException> {
                gen.generate(msg("0200", 35 to "1234567890".toByteArray()), 1, 1)
            }
        } finally { db.close() }
    }

    // ISO 7813 standard magstripe Track 2 uses nibble 0xD as the field
    // separator. When bit 35 surfaces as BCD-as-hex-ASCII (the typical
    // path for binary 8583 wires from POS terminals like Base24 EDC),
    // the separator shows up as the letter 'D' rather than '='. The
    // generator must accept both — a request with 'D' was making
    // BitDataGenerator throw GenerateException, and NacTcpServer was
    // dropping the connection without replying.
    "PAN accepts 'D' separator (ISO 7813 binary Track 2)" {
        val track2 = "5215291234567894D28101211407207200000".toByteArray(Charsets.US_ASCII)
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 2, PAN, "35|0"))
        )
        try {
            val resp = gen.generate(msg("0200", 35 to track2), 1, 1)
            resp.fields[2] shouldBe "5215291234567894".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    "PAN picks the earlier separator when both '=' and 'D' appear" {
        // Defensive guard: if a wire carries both characters (unusual
        // but possible if discretionary data contains 'D'), the first
        // one wins. PAN itself is digits-only so neither character
        // can appear inside the PAN.
        val track2 = "1234567890123456=25D2101F".toByteArray(Charsets.US_ASCII)
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 2, PAN, "35|0"))
        )
        try {
            val resp = gen.generate(msg("0200", 35 to track2), 1, 1)
            resp.fields[2] shouldBe "1234567890123456".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    "PAN raises GenerateException when source bit is missing" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 2, PAN, "35|0"))
        )
        try {
            val ex = shouldThrow<GenerateException> { gen.generate(msg("0200"), 1, 1) }
            ex.message!!.shouldContain("35")
        } finally { db.close() }
    }

    // ─────────────────────────────────────────────────────────────────────
    // EXPIRY (genrule=6) — Reverse evidence: PDA.exe @ 0x42d9f9 (shared)
    // ─────────────────────────────────────────────────────────────────────

    "EXPIRY extracts 4 chars after '=' from the source bit" {
        val track2 = "1234567890123456=2512101F".toByteArray(Charsets.US_ASCII)
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 14, EXPIRY, "35|"))
        )
        try {
            val resp = gen.generate(msg("0200", 35 to track2), 1, 1)
            resp.fields[14] shouldBe "2512".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    "EXPIRY raises GenerateException when source has fewer than 4 chars after '='" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 14, EXPIRY, "35|"))
        )
        try {
            shouldThrow<GenerateException> {
                gen.generate(msg("0200", 35 to "1234567890=251".toByteArray()), 1, 1)
            }
        } finally { db.close() }
    }

    "EXPIRY raises GenerateException when source bit lacks any separator" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 14, EXPIRY, "35|"))
        )
        try {
            shouldThrow<GenerateException> {
                gen.generate(msg("0200", 35 to "1234567890".toByteArray()), 1, 1)
            }
        } finally { db.close() }
    }

    "EXPIRY accepts 'D' separator (ISO 7813 binary Track 2)" {
        val track2 = "5215291234567894D28101211407207200000".toByteArray(Charsets.US_ASCII)
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 14, EXPIRY, "35|"))
        )
        try {
            val resp = gen.generate(msg("0200", 35 to track2), 1, 1)
            // D is at index 16, so the 4 chars after it are "2810".
            resp.fields[14] shouldBe "2810".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    // ─────────────────────────────────────────────────────────────────────
    // MAC (genrule=7) — Reverse evidence: PDA.exe @ 0x42db57
    // ─────────────────────────────────────────────────────────────────────

    "MAC parses keyId|mode|keyHex|bitList and hands a MacRequest to the provider" {
        var captured: MacRequest? = null
        val mac = MacProvider { req ->
            captured = req
            byteArrayOf(0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte())
        }
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 64, MAC, "1|1|3333333333333333|3,4")),
            mac = mac,
            profile = profile(64 to spec(DataType.B, maxLength = 8, lengthType = LengthType.FIXED)),
        )
        try {
            val request = msg(
                "0200",
                3 to "300000".toByteArray(Charsets.US_ASCII),
                4 to "000000010000".toByteArray(Charsets.US_ASCII),
                11 to "000123".toByteArray(Charsets.US_ASCII),
            )
            val resp = gen.generate(request, 1, 1)
            resp.fields[64] shouldBe byteArrayOf(0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte())

            captured!!.keyId shouldBe 1
            captured!!.mode shouldBe 1
            captured!!.key shouldBe byteArrayOf(0x33, 0x33, 0x33, 0x33, 0x33, 0x33, 0x33, 0x33)
            captured!!.bitList shouldBe listOf(3, 4)
            // MTI (4 bytes) + bit3 (6) + bit4 (12) = 22 bytes (bit 11 not selected)
            captured!!.data.size shouldBe 22
        } finally { db.close() }
    }

    "MAC with empty bitList collects MTI + every request bit in ascending order" {
        var captured: MacRequest? = null
        val mac = MacProvider { req -> captured = req; byteArrayOf(0xAA.toByte()) }
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 64, MAC, "1|1|3333333333333333|")),
            mac = mac,
            profile = profile(64 to spec(DataType.B, maxLength = 8, lengthType = LengthType.FIXED)),
        )
        try {
            val request = msg(
                "0200",
                11 to byteArrayOf(0x00, 0x00, 0x01),
                3 to byteArrayOf(0x31, 0x00, 0x00),
            )
            gen.generate(request, 1, 1)
            captured!!.bitList shouldBe emptyList<Int>()
            captured!!.data.size shouldBe ("0200".length + 3 + 3)
        } finally { db.close() }
    }

    "MAC rejects key length other than 16 / 32 / 48 hex chars" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 64, MAC, "1|1|33333333|")),
            profile = profile(64 to spec(DataType.B, maxLength = 8, lengthType = LengthType.FIXED)),
        )
        try {
            shouldThrow<GenerateException> { gen.generate(msg("0200"), 1, 1) }
        } finally { db.close() }
    }

    "MAC rejects empty key" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 64, MAC, "1|1||")),
            profile = profile(64 to spec(DataType.B, maxLength = 8, lengthType = LengthType.FIXED)),
        )
        try {
            shouldThrow<GenerateException> { gen.generate(msg("0200"), 1, 1) }
        } finally { db.close() }
    }

    "MAC rejects non-binary field datatype" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, 64, MAC, "1|1|3333333333333333|")),
            profile = profile(64 to spec(DataType.ANS, maxLength = 8)),
        )
        try {
            shouldThrow<GenerateException> { gen.generate(msg("0200"), 1, 1) }
        } finally { db.close() }
    }

    // ─────────────────────────────────────────────────────────────────────
    // INCREASE on a normal bit (BMI's lone non-bit-0 INCREASE row is on bit 11)
    // Reverse evidence: PDA.exe @ 0x42dcb6
    // ─────────────────────────────────────────────────────────────────────

    "INCREASE on a non-MTI bit echoes request value then mutates byte[offset]" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 11, INCREASE, "0|1"))
        )
        try {
            val req = msg("0200", 11 to "000123".toByteArray(Charsets.US_ASCII))
            val resp = gen.generate(req, 1, 1)
            // byte[0] '0' + 1 = '1' → "100123"
            resp.fields[11] shouldBe "100123".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    "INCREASE with empty delta is effectively a no-op echo" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 11, INCREASE, "0|"))
        )
        try {
            val req = msg("0200", 11 to "000123".toByteArray(Charsets.US_ASCII))
            val resp = gen.generate(req, 1, 1)
            resp.fields[11] shouldBe "000123".toByteArray(Charsets.US_ASCII)
        } finally { db.close() }
    }

    "INCREASE on non-MTI bit fails when offset is out of range" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 11, INCREASE, "99|1"))
        )
        try {
            val req = msg("0200", 11 to "000123".toByteArray(Charsets.US_ASCII))
            shouldThrow<GenerateException> { gen.generate(req, 1, 1) }
        } finally { db.close() }
    }

    "INCREASE on non-MTI bit fails when source bit missing from request" {
        val (gen, db) = freshGenerator(
            listOf(BitDataRow(1, 1, 11, INCREASE, "0|1"))
        )
        try {
            shouldThrow<GenerateException> { gen.generate(msg("0200"), 1, 1) }
        } finally { db.close() }
    }

    // ─────────────────────────────────────────────────────────────────────
    // Negative bit, multi-row, dispatch table
    // ─────────────────────────────────────────────────────────────────────

    "negative bitNo in a row targets its abs() counterpart" {
        val (gen, db) = freshGenerator(
            rows = listOf(BitDataRow(1, 1, -3, FIXED, "313233")),
            profile = profile(3 to spec(DataType.B, maxLength = 3)),
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            resp.fields[3] shouldBe byteArrayOf(0x31, 0x32, 0x33)
            (resp.fields.keys.any { it < 0 }) shouldBe false
        } finally { db.close() }
    }

    "multiple FIXED rows for different bits all appear in the response" {
        val (gen, db) = freshGenerator(
            rows = listOf(
                BitDataRow(1, 1, 3, FIXED, "000000"),
                BitDataRow(1, 1, 11, FIXED, "000042"),
                BitDataRow(1, 1, 39, FIXED, "00"),
            ),
            profile = profile(
                3 to spec(DataType.N, maxLength = 6),
                11 to spec(DataType.N, maxLength = 6),
                39 to spec(DataType.ANS, maxLength = 2),
            ),
        )
        try {
            val resp = gen.generate(msg("0200"), 1, 1)
            resp.fields[3] shouldBe "000000".toByteArray(Charsets.US_ASCII)
            resp.fields[11] shouldBe "000042".toByteArray(Charsets.US_ASCII)
            resp.fields[39] shouldBe byteArrayOf(0x30, 0x30)
        } finally { db.close() }
    }

    "BitDataType.fromCode covers PDA's 8 codes and rejects others" {
        BitDataType.fromCode(1) shouldBe BitDataType.FIXED
        BitDataType.fromCode(2) shouldBe BitDataType.ECHO
        BitDataType.fromCode(3) shouldBe BitDataType.RANDOM
        BitDataType.fromCode(4) shouldBe BitDataType.TIME
        BitDataType.fromCode(5) shouldBe BitDataType.PAN
        BitDataType.fromCode(6) shouldBe BitDataType.EXPIRY
        BitDataType.fromCode(7) shouldBe BitDataType.MAC
        BitDataType.fromCode(8) shouldBe BitDataType.INCREASE
        shouldThrow<GenerateException> { BitDataType.fromCode(9) }
        shouldThrow<GenerateException> { BitDataType.fromCode(0) }
        shouldThrow<GenerateException> { BitDataType.fromCode(9999) }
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
})
