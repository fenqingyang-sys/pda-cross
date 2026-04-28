package cross.pda.nac.generation

import cross.pda.iso8583.BitSpec
import cross.pda.iso8583.DataType
import cross.pda.iso8583.Iso8583Message
import cross.pda.iso8583.LengthType
import cross.pda.storage.BitDataDao
import cross.pda.storage.BitDataRow
import cross.pda.storage.Iso8583FieldProfile
import java.security.SecureRandom
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Random

/**
 * Translates a `t_bitdata` dataset into a concrete response
 * [Iso8583Message] given a request.
 *
 * Each row dispatches on [BitDataRow.genrule] (see [BitDataType]) to
 * one of eight handlers. The eight cases mirror PDA.exe's switch
 * table at `0x42ddcc` exactly — see `PDA_V10_outputs/reports/18` and
 * `reports/19` for the address chain and per-handler reverse evidence.
 *
 * Bit 0 is special: it carries the response MTI and accepts only
 * [FIXED][BitDataType.FIXED] (literal 4-digit MTI override) or
 * [INCREASE][BitDataType.INCREASE] (mutate one byte of the request
 * MTI, e.g. `2|1` turns `0200` into `0210`). Bit 1 is skipped; the
 * ISO 8583 packer recomputes the secondary bitmap. If no bit-0 row
 * exists, the response MTI defaults to ISO convention "third digit + 1".
 *
 * ## Field-aware handlers
 *
 * `FIXED`, `RANDOM`, and `MAC` need the field's [BitSpec.dataType] /
 * [BitSpec.maxLength] to match PDA's behaviour (e.g. FIXED hex-decodes
 * for B but ASCII-copies for A/AN/ANS, RANDOM falls back to maxLength
 * when bitdata len is missing). Pass the active profile via
 * [fieldProfile]; an empty profile makes the handlers default to
 * ASCII / maxLength=0 — fine for unit tests that don't exercise those
 * edges.
 *
 * ## Thread-safety
 *
 * Not thread-safe. A single generator should service one connection
 * at a time.
 */
class BitDataGenerator(
    private val bitDataDao: BitDataDao,
    private val macProvider: MacProvider,
    private val fieldProfile: Iso8583FieldProfile = Iso8583FieldProfile.EMPTY,
    private val clock: () -> Date = { Date() },
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val random: Random = SecureRandom(),
) {

    private val timeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMddHHmmss")

    /**
     * Build a response [Iso8583Message] for the given `(paramId, dataId)`.
     *
     * @throws GenerateException when a row is malformed for its rule
     *   (e.g. ECHO source bit absent from request, FIXED non-hex for a
     *   binary field, MTI INCREASE offset out of range).
     */
    fun generate(request: Iso8583Message, paramId: Int, dataId: Int): Iso8583Message {
        val rows = bitDataDao.listForDataset(paramId, dataId)
        var mti: String = defaultResponseMti(request.mti)
        val fields = mutableMapOf<Int, ByteArray>()

        for (row in rows) {
            // bitNo can be negative in the dictionary to flag optional fields
            // (mirrors `Iso8583FieldDao` `ORDER BY abs(bitno)`); the generator
            // treats both signs identically.
            val effectiveBit = kotlin.math.abs(row.bitNo)
            when (effectiveBit) {
                0 -> mti = generateMti(row, request.mti)
                1 -> Unit // secondary-bitmap flag; computed by the packer
                else -> {
                    val value = try {
                        generateField(row, effectiveBit, request)
                    } catch (_: MissingEchoSourceException) {
                        // PDA.exe @ 0x42d41c returns NULL when the ECHO
                        // source-bit lookup fails; the caller drops the row
                        // and the response simply omits that field. SBI.dmp
                        // dataset 22 (Logon) relies on this when the host
                        // omits bit 41 — see reports/16 §3.5. Other generator
                        // failures still abort because they signal a
                        // misconfigured rule rather than a normal omission.
                        null
                    }
                    if (value != null) fields[effectiveBit] = value
                }
            }
        }

        return Iso8583Message(mti = mti, fields = fields)
    }

    // ------------------------------------------------------------------
    // MTI handling
    // ------------------------------------------------------------------

    /**
     * ISO 8583 convention increments the third digit (the message-function
     * nibble) by 1, leaving the other three intact: `0200 → 0210`,
     * `0220 → 0230`, `0420 → 0430`. The arithmetic is character-level on
     * digit 3; bare numeric `+10` is wrong at the 9 → overflow boundary.
     */
    private fun defaultResponseMti(requestMti: String): String {
        val d = requestMti[2].digitToInt()
        if (d >= 9) {
            throw GenerateException(
                "Cannot derive response MTI for '$requestMti': third digit would overflow"
            )
        }
        return requestMti.substring(0, 2) + (d + 1).digitToChar() + requestMti[3]
    }

    /**
     * Bit 0 row → response MTI. Only [BitDataType.FIXED] (literal MTI
     * override) and [BitDataType.INCREASE] (per-byte mutation of the
     * request MTI) are meaningful here; the rest raise an error.
     */
    private fun generateMti(row: BitDataRow, requestMti: String): String =
        when (val type = BitDataType.fromCode(row.genrule)) {
            BitDataType.FIXED -> resolveResponseMti(row)
            BitDataType.INCREASE -> applyIncreaseToString(requestMti, row.bitdata)
            else -> throw GenerateException(
                "Bit 0 only supports FIXED or INCREASE rules, got $type"
            )
        }

    private fun resolveResponseMti(row: BitDataRow): String {
        val candidate = row.bitdata
        if (candidate.length != 4 || candidate.any { it !in '0'..'9' }) {
            throw GenerateException(
                "Bit 0 FIXED row must carry a 4-digit ASCII MTI, got '${row.bitdata}'"
            )
        }
        return candidate
    }

    // ------------------------------------------------------------------
    // Per-type dispatch
    // ------------------------------------------------------------------

    private fun generateField(row: BitDataRow, effectiveBit: Int, request: Iso8583Message): ByteArray =
        when (BitDataType.fromCode(row.genrule)) {
            BitDataType.FIXED -> generateFixed(row, effectiveBit)
            BitDataType.ECHO -> echoFrom(row, effectiveBit, request)
            BitDataType.RANDOM -> generateRandom(row, effectiveBit)
            BitDataType.TIME -> formatTime(row)
            BitDataType.PAN -> extractPan(row, request)
            BitDataType.EXPIRY -> extractExpiry(row, request)
            BitDataType.MAC -> computeMac(row, effectiveBit, request)
            BitDataType.INCREASE -> applyIncreaseToBit(row, effectiveBit, request)
        }

    // ── FIXED ──────────────────────────────────────────────────────────
    // Reverse evidence: PDA.exe @ 0x42d4ce. The handler reads the field's
    // datatype (saved at [ebp - 0x15fc4]) and branches:
    //   datatype == 2 (B/binary) → call ASCII-hex → byte decoder
    //   datatype == 3 (N) or 4 (Z) → numeric validate, then ASCII bytes
    //   else (1 = A/AN/ANS)        → ASCII bytes verbatim
    // The legacy "always hex-decode" behaviour is wrong: BMI's bit 39
    // FIXED rows like '00' / 'XY' / '1234567-' / 'CCUSD840…' are clearly
    // ASCII string literals, not hex. We mirror PDA's branch exactly.
    private fun generateFixed(row: BitDataRow, effectiveBit: Int): ByteArray {
        if (row.bitdata.isEmpty()) {
            throw GenerateException("FIXED row for bit $effectiveBit has empty data")
        }
        return when (val dt = dataTypeOf(effectiveBit)) {
            DataType.B -> {
                val decoded = try {
                    HexBytes.decode(row.bitdata)
                } catch (t: IllegalArgumentException) {
                    throw GenerateException(
                        "FIXED row for bit $effectiveBit (datatype=B) has malformed hex " +
                            "'${row.bitdata}': ${t.message}",
                        t,
                    )
                }
                // SBI.dmp dataset 22 (Logon) bit 48 ships a 20-byte template
                // for a `FIXED 42` field; PDA.exe @ 0x42d4ce zero-pads the
                // tail to maxLength on the way to the wire (visible in the
                // legacy PDA Send-pane hex dump). Mirror that so the packer's
                // strict length check stays meaningful for genuine config
                // bugs (decoded > maxLength still throws).
                padFixedB(effectiveBit, decoded)
            }
            DataType.N, DataType.Z -> {
                // Real-world dmps (Base24 EDC Template bit 64 N FIXED:
                // `'00 00 00 00 00 00 00 00'`) store numeric literals
                // with byte-separator whitespace. The legacy PDA strips
                // it before validation; mirror that. ASCII (A/AN/ANS)
                // never strips because spaces inside addresses / merchant
                // names are real data.
                val compact = row.bitdata.filterNot { it.isWhitespace() }
                if (compact.any { it !in '0'..'9' }) {
                    throw GenerateException(
                        "FIXED row for bit $effectiveBit (datatype=$dt) requires digits, " +
                            "got '${row.bitdata}'"
                    )
                }
                compact.toByteArray(Charsets.US_ASCII)
            }
            else -> row.bitdata.toByteArray(Charsets.US_ASCII)
        }
    }

    // ── ECHO ───────────────────────────────────────────────────────────
    // PDA.exe @ 0x42d41c. `bitdata` is the source-bit selector (PDA tooltip:
    // `Echo bit name(empty for current bit)`):
    //   - empty token  → use the row's own bit
    //   - integer < 0  → use the row's own bit (`-1` is the production
    //     sentinel; 1132 of 9426 ECHO rows use it interchangeably with `''`)
    //   - integer ≥ 0  → use that explicit source bit
    // bitdata is `'|'`-split first; only the leading token is parsed.
    private fun echoFrom(row: BitDataRow, effectiveBit: Int, request: Iso8583Message): ByteArray {
        val sourceBit = parseEchoSource(row.bitdata, effectiveBit)
        val value = request[sourceBit]
            ?: throw MissingEchoSourceException(sourceBit, effectiveBit)
        return value.copyOf()
    }

    private fun parseEchoSource(bitdata: String, currentBit: Int): Int {
        val token = bitdata.substringBefore('|').trim()
        if (token.isEmpty()) return currentBit
        val n = token.toIntOrNull() ?: return currentBit
        return if (n < 0) currentBit else n
    }

    // ── RANDOM ─────────────────────────────────────────────────────────
    // PDA.exe @ 0x42d5f2. bitdata = `len|prefix|suffix` (any segment
    // optional). The handler:
    //   - parses int len from segment 1; ≤0 falls back to field maxLength
    //   - emits prefix + random body + suffix, total = len
    //   - body length = max(0, len - prefix - suffix)
    //   - body alphabet depends on field datatype:
    //       N / Z → digits 0..9
    //       B     → raw random bytes
    //       else  → ASCII alphanumeric (matches PDA's char_random pool)
    // Production data: 1587 empty + 220 `||` + 26 `0||` + 5 `40||` —
    // most rows rely on the maxLength fallback.
    private fun generateRandom(row: BitDataRow, effectiveBit: Int): ByteArray {
        val parts = row.bitdata.split('|')
        val lenToken = parts.getOrNull(0).orEmpty().trim()
        val prefix = parts.getOrNull(1).orEmpty()
        val suffix = parts.getOrNull(2).orEmpty()

        val explicitLen = lenToken.toIntOrNull() ?: 0
        val target = if (explicitLen > 0) explicitLen else maxLengthOf(effectiveBit)
        if (target <= 0) {
            throw GenerateException(
                "RANDOM bit $effectiveBit has no length (bitdata='${row.bitdata}', " +
                    "field maxLength missing); cannot generate"
            )
        }
        val randomLen = (target - prefix.length - suffix.length).coerceAtLeast(0)
        val dt = dataTypeOf(effectiveBit)

        if (dt == DataType.B) {
            val body = ByteArray(randomLen).also { random.nextBytes(it) }
            return prefix.toByteArray(Charsets.US_ASCII) + body + suffix.toByteArray(Charsets.US_ASCII)
        }
        val charset: String = when (dt) {
            DataType.N, DataType.Z -> "0123456789"
            else -> "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"
        }
        val body = CharArray(randomLen) { charset[random.nextInt(charset.length)] }
        return (prefix + String(body) + suffix).toByteArray(Charsets.US_ASCII)
    }

    // ── TIME ───────────────────────────────────────────────────────────
    // PDA.exe @ 0x42d8e2. See KDoc table for the index → (offset,len)
    // slicing of the canonical local-time string `YYYYMMDDhhmmss`.
    //
    // | index | offset | length | substring        |
    // |------:|-------:|-------:|------------------|
    // | 1     |      4 |      4 | `MMDD`           |
    // | 2     |      8 |      6 | `HHmmss`         |
    // | 3     |      2 |      6 | `YYMMDD`         |
    // | 4     |      0 |      8 | `YYYYMMDD`       |
    // | 5     |      2 |     12 | `YYMMDDhhmmss`   |
    // | 6 / other | 0 |     14 | `YYYYMMDDhhmmss` |
    private fun formatTime(row: BitDataRow): ByteArray {
        val full = timeFormatter.withZone(zone).format(clock().toInstant())
        val index = row.bitdata.trim().toIntOrNull() ?: 6
        val (offset, length) = when (index) {
            1 -> 4 to 4
            2 -> 8 to 6
            3 -> 2 to 6
            4 -> 0 to 8
            5 -> 2 to 12
            else -> 0 to 14
        }
        return full.substring(offset, offset + length).toByteArray(Charsets.US_ASCII)
    }

    // ── PAN / EXPIRY ───────────────────────────────────────────────────
    // PDA.exe @ 0x42d9f9 (PAN and EXPIRY share the handler; the only fork
    // is `cmp [edi+8], 5` selecting the PAN-vs-EXPIRY branch at the end).
    //
    // PAN     bitdata = `srcBit|skip` → request[srcBit] read as ASCII
    //         (Track2-like), find separator, output substring(skip..sep).
    //         Skip resets to 0 if it is < 0 or > sep (PDA bound check).
    // EXPIRY  bitdata = `srcBit|`     → same source, output the 4 chars
    //         after the separator (format `%.4s`).
    //
    // Track 2 separator: ISO 7813 binary magstripe uses nibble 0xD,
    // which surfaces as the letter 'D' once the BCD bytes are decoded
    // as hex-ASCII. The JIS-II / ASCII Track 2 variant uses '='. Real
    // POS terminals (Base24 EDC, etc.) routinely send the 'D' form, so
    // accept whichever appears first. PAN is digits-only so neither
    // character can appear inside the PAN itself.
    private fun extractPan(row: BitDataRow, request: Iso8583Message): ByteArray {
        val (srcBit, skipToken) = parsePanLikeBitdata(row.bitdata, "PAN")
        val src = sourceTrack(request, srcBit, role = "PAN")
        val sepIdx = findTrack2Separator(src)
        if (sepIdx < 0) {
            throw GenerateException(
                "PAN extraction needs '=' or 'D' separator in source bit $srcBit, got '${src.take(40)}…'"
            )
        }
        val rawSkip = skipToken.trim().toIntOrNull() ?: 0
        val skip = if (rawSkip < 0 || rawSkip > sepIdx) 0 else rawSkip
        return src.substring(skip, sepIdx).toByteArray(Charsets.US_ASCII)
    }

    private fun extractExpiry(row: BitDataRow, request: Iso8583Message): ByteArray {
        val (srcBit, _) = parsePanLikeBitdata(row.bitdata, "Expiry")
        val src = sourceTrack(request, srcBit, role = "Expiry")
        val sepIdx = findTrack2Separator(src)
        if (sepIdx < 0) {
            throw GenerateException(
                "Expiry extraction needs '=' or 'D' separator in source bit $srcBit, got '${src.take(40)}…'"
            )
        }
        if (sepIdx + 5 > src.length) {
            throw GenerateException(
                "Expiry extraction needs ≥4 chars after separator in source bit $srcBit (have ${src.length - sepIdx - 1})"
            )
        }
        return src.substring(sepIdx + 1, sepIdx + 5).toByteArray(Charsets.US_ASCII)
    }

    private fun findTrack2Separator(src: String): Int {
        val eq = src.indexOf('=')
        val d = src.indexOf('D')
        return when {
            eq < 0 -> d
            d < 0 -> eq
            else -> minOf(eq, d)
        }
    }

    private fun parsePanLikeBitdata(bitdata: String, role: String): Pair<Int, String> {
        val parts = bitdata.split('|', limit = 3)
        val srcBit = parts.firstOrNull()?.trim()?.toIntOrNull()
            ?: throw GenerateException(
                "$role bitdata must start with source bit number, got '$bitdata'"
            )
        return srcBit to (parts.getOrNull(1) ?: "")
    }

    private fun sourceTrack(request: Iso8583Message, srcBit: Int, role: String): String {
        val raw = request[srcBit]
            ?: throw GenerateException("$role extraction needs request bit $srcBit, missing")
        return String(raw, Charsets.US_ASCII)
    }

    // ── INCREASE ───────────────────────────────────────────────────────
    // PDA.exe @ 0x42dcb6. bitdata = `offset|delta`. The handler does
    // `response_buffer[offset] += atoi(delta)` as a single-byte ASCII-char
    // arithmetic (e.g. `'0' + 1 = '1'`), which is why the BMI-default
    // `'2|1'` on bit 0 turns `0200` into `0210`: byte index 2 is `'0'`,
    // +1 yields `'1'`.
    //
    // For non-MTI bits PDA echoes the request value into the response
    // buffer first, then mutates byte[offset]. We mirror that: read the
    // same bit out of the request, apply the byte add, write back. This
    // matches BMI's lone non-bit-0 INCREASE row `(bit 11, '0|')` (no
    // delta, i.e. no-op echo).
    private fun applyIncreaseToBit(row: BitDataRow, effectiveBit: Int, request: Iso8583Message): ByteArray {
        val src = request[effectiveBit]
            ?: throw GenerateException(
                "INCREASE on bit $effectiveBit needs request bit $effectiveBit, missing"
            )
        val str = String(src, Charsets.US_ASCII)
        return applyIncreaseToString(str, row.bitdata).toByteArray(Charsets.US_ASCII)
    }

    private fun applyIncreaseToString(input: String, bitdata: String): String {
        val parts = bitdata.split('|', limit = 2)
        val offset = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 0
        val delta = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
        if (offset !in input.indices) {
            throw GenerateException(
                "INCREASE offset $offset out of range for value '$input' (length ${input.length})"
            )
        }
        val mutated = input.toCharArray()
        // Byte-wise add of delta's low 8 bits — mirrors PDA's
        // `add byte ptr [eax], cl` at 0x42dd28.
        val newByte = (mutated[offset].code + delta) and 0xFF
        mutated[offset] = newByte.toChar()
        return String(mutated)
    }

    // ── MAC ────────────────────────────────────────────────────────────
    // PDA.exe @ 0x42db57. bitdata = `keyId|mode|keyHex|bitList`. The
    // handler enforces:
    //   - field datatype must be B (binary); else error
    //   - keyHex non-empty, length 16/32/48 ASCII hex chars
    //     → 8/16/24-byte single / 2-key / 3-key 3DES key
    // The actual MAC math (DES CBC chain + final EDE per X9.19, optional
    // 24-byte 3DES per X9.52 — see reports/07) lives in `core/crypto`.
    // We parse, validate, gather the request payload over [bitList]
    // (empty = full request), and hand a [MacRequest] to [macProvider].
    private fun computeMac(row: BitDataRow, effectiveBit: Int, request: Iso8583Message): ByteArray {
        val dt = dataTypeOf(effectiveBit)
        if (dt != DataType.B) {
            throw GenerateException(
                "MAC bit $effectiveBit must be datatype=B (binary), got $dt"
            )
        }
        val parts = row.bitdata.split('|')
        val keyId = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 0
        val mode = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
        val keyHex = parts.getOrNull(2)?.trim().orEmpty()
        val bitListToken = parts.getOrNull(3).orEmpty()

        if (keyHex.isEmpty()) {
            throw GenerateException(
                "MAC bit $effectiveBit has empty key " +
                    "(PDA: 'Empty MAC key, MAC was NOT generated.')"
            )
        }
        val keyLen = keyHex.length
        if (keyLen != 16 && keyLen != 32 && keyLen != 48) {
            throw GenerateException(
                "MAC key length must be 16/32/48 hex chars (single/2-key/3-key 3DES), " +
                    "got $keyLen ('$keyHex')"
            )
        }
        val key = try {
            HexBytes.decode(keyHex)
        } catch (t: IllegalArgumentException) {
            throw GenerateException("MAC key has malformed hex: ${t.message}", t)
        }
        val bitList = parseMacBitList(bitListToken)
        val data = collectMacData(request, bitList)
        return macProvider.compute(MacRequest(keyId, mode, key, bitList, data))
    }

    private fun parseMacBitList(token: String): List<Int> {
        if (token.isBlank()) return emptyList()
        return token.split(',', ';').mapNotNull { it.trim().toIntOrNull() }
    }

    private fun collectMacData(request: Iso8583Message, bitList: List<Int>): ByteArray {
        val buf = ArrayList<Byte>()
        request.mti.toByteArray(Charsets.US_ASCII).forEach { buf.add(it) }
        val bits = if (bitList.isEmpty()) request.fields.keys.sorted() else bitList
        for (bit in bits) {
            request.fields[bit]?.forEach { buf.add(it) }
        }
        return buf.toByteArray()
    }

    // ── helpers ────────────────────────────────────────────────────────

    private fun fieldSpec(effectiveBit: Int): BitSpec? = fieldProfile.fields[effectiveBit]

    private fun dataTypeOf(effectiveBit: Int): DataType =
        fieldSpec(effectiveBit)?.dataType ?: DataType.ANS

    private fun maxLengthOf(effectiveBit: Int): Int =
        fieldSpec(effectiveBit)?.maxLength ?: 0

    /**
     * Right-pad a FIXED B-type value with zero bytes when the dataset's
     * literal hex template is shorter than the field's declared maxLength.
     * Variable-length specs (LLVAR/LLLVAR/…) stay untouched — those carry
     * their length on the wire and PDA never pads them.
     */
    private fun padFixedB(effectiveBit: Int, decoded: ByteArray): ByteArray {
        val spec = fieldSpec(effectiveBit) ?: return decoded
        if (spec.lengthType != LengthType.FIXED) return decoded
        if (decoded.size >= spec.maxLength) return decoded
        return decoded.copyOf(spec.maxLength)
    }
}

/**
 * Trivial hex-string utility kept [internal] because it is only used
 * by the generator. Promote to a shared module if another component
 * needs the same encoding.
 */
internal object HexBytes {
    fun decode(hex: String): ByteArray {
        // dmp files written by the legacy Windows PDA store binary-field
        // FIXED literals with whitespace separators (e.g. bit 55 EMV
        // templates: `'72 0B 86 09 84 18 ...'`). The legacy hex parser
        // tolerated that; we mirror it. Stripping whitespace first lets
        // the length / nibble checks below stay strict.
        val compact = hex.filterNot { it.isWhitespace() }
        if (compact.length % 2 != 0) {
            throw IllegalArgumentException("odd-length hex string: '$hex'")
        }
        val out = ByteArray(compact.length / 2)
        for (i in out.indices) {
            val hi = nibble(compact[i * 2])
            val lo = nibble(compact[i * 2 + 1])
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun nibble(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> 10 + (c - 'a')
        in 'A'..'F' -> 10 + (c - 'A')
        else -> throw IllegalArgumentException("non-hex character '$c'")
    }
}
