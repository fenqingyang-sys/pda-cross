package cross.pda.nac.generation

import cross.pda.iso8583.Iso8583Message
import cross.pda.storage.BitDataDao
import cross.pda.storage.BitDataRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Translates a `t_bitdata` dataset into a concrete response
 * [Iso8583Message] given a request.
 *
 * For every row returned by [BitDataDao.listForDataset], the generator
 * dispatches on [BitDataRow.genrule] (interpreted via [BitDataType]) and
 * produces the field bytes for the row's `bitNo`. Bit 0 is treated
 * specially: its `bitdata` column is an ASCII 4-digit MTI that overrides
 * the response MTI. Bit 1 is skipped because the ISO 8583 packer
 * re-computes the secondary bitmap. If no bit 0 row exists, the
 * response MTI defaults to the request's MTI + `0x10` (the usual
 * request-to-response convention — e.g. `0200` → `0210`).
 *
 * ## Thread-safety
 *
 * Not thread-safe. The [INCREASE][BitDataType.INCREASE] counters live
 * in a plain [MutableMap] on this instance; a single generator should
 * service one connection at a time. Persistence across process
 * restarts is deliberately out of scope for Wave 2.
 */
class BitDataGenerator(
    private val bitDataDao: BitDataDao,
    private val macProvider: MacProvider,
    private val clock: () -> Date = { Date() },
) {

    /**
     * Per-bit monotonically-increasing counters for
     * [BitDataType.INCREASE] rules. Keyed by the row's `bitNo`.
     * The first emission uses the row's seed verbatim; subsequent
     * emissions use seed + n.
     */
    private val increaseCounters: MutableMap<Int, Long> = mutableMapOf()

    /**
     * Build a response [Iso8583Message] for the given `(paramId, dataId)`.
     *
     * @throws GenerateException when a row requires a bit absent from
     *   [request] (ECHO), when its `bitdata` column is malformed (e.g.
     *   bad hex for FIXED), or when its `genrule` column is unrecognised.
     */
    fun generate(request: Iso8583Message, paramId: Int, dataId: Int): Iso8583Message {
        val rows = bitDataDao.listForDataset(paramId, dataId)

        var mti: String = defaultResponseMti(request.mti)
        val fields = mutableMapOf<Int, ByteArray>()

        for (row in rows) {
            // `bitNo` can be negative in the dictionary to flag optional
            // fields (reports/12 §7; matches Iso8583FieldDao `ORDER BY
            // abs(bitno)`). The generator treats both signs identically.
            val effectiveBit = kotlin.math.abs(row.bitNo)
            when (effectiveBit) {
                0 -> mti = resolveResponseMti(row)
                1 -> Unit // secondary-bitmap flag; computed by the packer
                else -> {
                    val value = generateField(row, effectiveBit, request)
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
     * Default response MTI: ISO 8583 convention increments the third digit
     * (the message-function nibble) by 1, leaving the other three digits
     * intact. `0200 → 0210`, `0220 → 0230`, `0420 → 0430`. Bare numeric
     * `+10` is WRONG for the 9 → overflow boundary (e.g. `0290` would
     * roll into `0300`, a different message class). The arithmetic here
     * is character-level on digit 3.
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
     * Interpret a bit-0 row's `data` as an ASCII 4-digit MTI.
     * Any other shape raises [GenerateException] — silent fall-back
     * would mask misconfigured datasets.
     */
    private fun resolveResponseMti(row: BitDataRow): String {
        val candidate = row.bitdata
        if (candidate.length != 4 || candidate.any { it !in '0'..'9' }) {
            throw GenerateException(
                "Bit 0 row must carry a 4-digit ASCII MTI, got '${row.bitdata}'"
            )
        }
        return candidate
    }

    // ------------------------------------------------------------------
    // Per-type dispatch
    // ------------------------------------------------------------------

    private fun generateField(row: BitDataRow, effectiveBit: Int, request: Iso8583Message): ByteArray? {
        val type = BitDataType.fromCode(row.genrule)
        if (!type.supported) {
            throw GenerateException(
                "BitData type $type (code=${row.genrule}) is not supported in Wave 2 " +
                    "(bit=$effectiveBit)"
            )
        }
        return when (type) {
            BitDataType.FIXED -> decodeFixed(row, effectiveBit)
            BitDataType.ECHO -> echoFrom(effectiveBit, request)
            BitDataType.TIME -> formatTime(row, effectiveBit)
            BitDataType.INCREASE -> bumpCounter(row, effectiveBit)
            BitDataType.MAC -> computeMac(request)
            // All non-supported branches throw above.
            else -> throw GenerateException(
                "Internal: reached unreachable branch for $type"
            )
        }
    }

    private fun decodeFixed(row: BitDataRow, effectiveBit: Int): ByteArray {
        if (row.bitdata.isEmpty()) {
            throw GenerateException(
                "FIXED row for bit $effectiveBit has empty hex data"
            )
        }
        return try {
            HexBytes.decode(row.bitdata)
        } catch (t: IllegalArgumentException) {
            throw GenerateException(
                "FIXED row for bit $effectiveBit has malformed hex '${row.bitdata}': ${t.message}",
                t,
            )
        }
    }

    private fun echoFrom(effectiveBit: Int, request: Iso8583Message): ByteArray {
        val value = request[effectiveBit]
            ?: throw GenerateException(
                "Echo requested for missing bit $effectiveBit"
            )
        // Copy so downstream mutation can't leak back into the request.
        return value.copyOf()
    }

    private fun formatTime(row: BitDataRow, effectiveBit: Int): ByteArray {
        val pattern = row.bitdata
        if (pattern.isBlank()) {
            throw GenerateException(
                "TIME row for bit $effectiveBit has blank format pattern"
            )
        }
        val formatter = SimpleDateFormat(pattern, Locale.ENGLISH).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return formatter.format(clock()).toByteArray(Charsets.US_ASCII)
    }

    private fun bumpCounter(row: BitDataRow, effectiveBit: Int): ByteArray {
        val current = increaseCounters[effectiveBit]
        val next = if (current == null) {
            val seed = row.bitdata.trim().toLongOrNull()
                ?: throw GenerateException(
                    "INCREASE row for bit $effectiveBit has non-numeric seed '${row.bitdata}'"
                )
            seed
        } else {
            current + 1
        }
        increaseCounters[effectiveBit] = next
        return next.toString().toByteArray(Charsets.US_ASCII)
    }

    private fun computeMac(request: Iso8583Message): ByteArray {
        // Wave 2 stand-in: hand the MAC provider a canonical buffer of
        // `MTI bytes || every request bit's value, ascending bit order`.
        // Reports/12 §5.8 / §7 describe a selection mechanism configured
        // elsewhere; Wave 4 will replace this with the real selection.
        val buf = ArrayList<Byte>()
        request.mti.toByteArray(Charsets.US_ASCII).forEach { buf.add(it) }
        for (bit in request.fields.keys.sorted()) {
            request.fields.getValue(bit).forEach { buf.add(it) }
        }
        return macProvider.compute(buf.toByteArray())
    }
}

/**
 * Small hex-string utility kept [internal] because it's a trivial
 * helper scoped to the generator. If another component needs the same
 * encoding later, promote it to a shared module rather than
 * duplicating.
 */
internal object HexBytes {
    fun decode(hex: String): ByteArray {
        if (hex.length % 2 != 0) {
            throw IllegalArgumentException("odd-length hex string: '$hex'")
        }
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val hi = nibble(hex[i * 2])
            val lo = nibble(hex[i * 2 + 1])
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
