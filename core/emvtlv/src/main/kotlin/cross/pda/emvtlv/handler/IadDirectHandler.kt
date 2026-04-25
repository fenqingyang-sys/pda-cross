package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag 9F10 (Issuer Application Data). Registered at spec=1.
 *
 * IAD is the only built-in interpreter that emits **two views**: PDA's
 * `0x41c3f0` calls `0x41beb0` (VSDC / Visa Discretionary Data) and then
 * `0x416e20` (PBOC 3.0 Book 5/12) back-to-back so the operator can read
 * either interpretation. Both views share the same prefix decode (length /
 * DKI / CVN / CVR length / cryptogram-type bits) and the byte5/byte7
 * high-nibble CVR flag tables; only the byte6 mask and the optional VSDC
 * IDD tail differ.
 *
 * Layout (matches the brief):
 * - IAD byte 1: length of CVN+CVR header that follows.
 * - IAD byte 2: Derivation Key Index (DKI).
 * - IAD byte 3: Cryptogram Version Number (CVN).
 * - IAD byte 4: CVR length (the next N bytes are the CVR).
 * - IAD byte 5..(4+CVR length): CVR.
 * - IAD bytes after the CVR (VSDC view only): Algorithm Identifier and
 *   optional IDD section.
 *
 * Within the CVR:
 * - CVR byte 2 bits 8-7 = Second Cryptogram Type (`cryptogram_type_ac_type`).
 * - CVR byte 2 bits 6-5 = First Cryptogram Type (same lookup).
 * - CVR byte 5 high nibble = `iad_cvr_byte5_high_nibble_flags` (shared).
 * - CVR byte 6 = `visa_cvr_byte6_flags` (VSDC) or `pboc_cvr_byte6_flags` (PBOC).
 * - CVR byte 7 high nibble = `iad_cvr_byte7_high_nibble_flags` (shared).
 */
object IadDirectHandler : DirectHandler {

    private const val MIN_LENGTH = 4
    private const val CVR_BYTE6_VSDC_SLUG = "visa_cvr_byte6_flags"
    private const val CVR_BYTE6_PBOC_SLUG = "pboc_cvr_byte6_flags"
    private const val CVR_BYTE5_HIGH_SLUG = "iad_cvr_byte5_high_nibble_flags"
    private const val CVR_BYTE7_HIGH_SLUG = "iad_cvr_byte7_high_nibble_flags"
    private const val CRYPTOGRAM_TYPE_SLUG = "cryptogram_type_ac_type"
    private const val ALGORITHM_INDICATOR_SLUG = "algorithm_indicator"

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size < MIN_LENGTH) {
            return "Length error: 9F10 expects at least $MIN_LENGTH header bytes, got ${value.size}"
        }
        val cvrLength = value[3].toInt() and 0xFF
        val cvrEnd = MIN_LENGTH + cvrLength
        if (cvrEnd > value.size) {
            return "Length error: 9F10 CVR length $cvrLength exceeds remaining bytes ${value.size - MIN_LENGTH}"
        }
        val vsdc = decodeView(value, cvrLength, isVsdc = true, lookups = lookups)
        val pboc = decodeView(value, cvrLength, isVsdc = false, lookups = lookups)
        return "VSDC View:\n" + vsdc + "\nPBOC View:\n" + pboc
    }

    private fun decodeView(
        value: ByteArray,
        cvrLength: Int,
        isVsdc: Boolean,
        lookups: InternalLookupDict,
    ): String {
        val sb = StringBuilder()
        val headerLength = value[0].toInt() and 0xFF
        val dki = value[1].toInt() and 0xFF
        val cvn = value[2].toInt() and 0xFF
        sb.append("  Length = ").append(headerLength).append('\n')
        sb.append("  DKI = ").append("%02X".format(dki)).append('\n')
        sb.append("  CVN = ").append("%02X".format(cvn)).append('\n')
        sb.append("  CVR Length = ").append(cvrLength)

        if (cvrLength == 0) {
            sb.append('\n').append("  (no CVR bytes)")
            return sb.toString()
        }

        // CVR is value[4 .. 4+cvrLength)
        val cvrOffset = MIN_LENGTH

        // CVR Byte 2 cryptogram-type bits (CVR byte index 2 -> IAD index cvrOffset+1).
        if (cvrLength >= 2) {
            val cvrByte2 = value[cvrOffset + 1].toInt() and 0xFF
            val secondAc = (cvrByte2 ushr 6) and 0x03
            val firstAc = (cvrByte2 ushr 4) and 0x03
            sb.append('\n').append("  CVR Byte2 Bit8-7 (Second Cryptogram Type): ")
                .append(lookupOrMissing(lookups, CRYPTOGRAM_TYPE_SLUG, secondAc))
            sb.append('\n').append("  CVR Byte2 Bit6-5 (First Cryptogram Type): ")
                .append(lookupOrMissing(lookups, CRYPTOGRAM_TYPE_SLUG, firstAc))
        }

        // CVR Byte 5 high-nibble flags (shared).
        if (cvrLength >= 5) {
            renderBitmask(
                sb = sb,
                heading = "CVR Byte5 high-nibble flags",
                slug = CVR_BYTE5_HIGH_SLUG,
                byteValue = value[cvrOffset + 4].toInt() and 0xFF,
                lookups = lookups,
            )
        }

        // CVR Byte 6 flags (per-view).
        if (cvrLength >= 6) {
            val slug = if (isVsdc) CVR_BYTE6_VSDC_SLUG else CVR_BYTE6_PBOC_SLUG
            renderBitmask(
                sb = sb,
                heading = if (isVsdc) "CVR Byte6 flags (VSDC)" else "CVR Byte6 flags (PBOC)",
                slug = slug,
                byteValue = value[cvrOffset + 5].toInt() and 0xFF,
                lookups = lookups,
            )
        }

        // CVR Byte 7 high-nibble flags (shared).
        if (cvrLength >= 7) {
            renderBitmask(
                sb = sb,
                heading = "CVR Byte7 high-nibble flags",
                slug = CVR_BYTE7_HIGH_SLUG,
                byteValue = value[cvrOffset + 6].toInt() and 0xFF,
                lookups = lookups,
            )
        }

        // VSDC tail: Algorithm Identifier + optional IDD.
        if (isVsdc) {
            val tailStart = cvrOffset + cvrLength
            if (tailStart >= value.size) {
                sb.append('\n').append("  (no Algorithm Identifier present)")
            } else {
                val algId = value[tailStart].toInt() and 0xFF
                sb.append('\n').append("  Algorithm Identifier = ")
                    .append(lookupOrMissing(lookups, ALGORITHM_INDICATOR_SLUG, algId))
                renderIdd(sb, value, tailStart + 1)
            }
        }

        return sb.toString()
    }

    private fun renderBitmask(
        sb: StringBuilder,
        heading: String,
        slug: String,
        byteValue: Int,
        lookups: InternalLookupDict,
    ) {
        val rows = lookups.bitmask(slug)
        if (rows == null) {
            sb.append('\n').append("  ").append(heading).append(": <lookup '").append(slug).append("' missing>")
            return
        }
        sb.append('\n').append("  ").append(heading).append(":")
        var any = false
        for (row in rows) {
            if (row.text.trim().equals("RFU", ignoreCase = true)) continue
            if ((byteValue and (1 shl (row.bit - 1))) == 0) continue
            sb.append('\n').append("    Bit ").append(row.bit).append(": ").append(row.text)
            any = true
        }
        if (!any) {
            sb.append(' ').append("(no defined bits set)")
        }
    }

    /** IDD = Issuer Discretionary Data tail. Layout: [length][ID..][EC Balance 6 bytes BCD][MAC 4 bytes]. */
    private fun renderIdd(sb: StringBuilder, value: ByteArray, offset: Int) {
        if (offset >= value.size) {
            sb.append('\n').append("  (no IDD present)")
            return
        }
        sb.append('\n').append("  IDD:")
        val iddLen = value[offset].toInt() and 0xFF
        sb.append('\n').append("    IDD Length = ").append(iddLen)
        if (iddLen == 0 || offset + 1 + iddLen > value.size) {
            sb.append('\n').append("    (IDD truncated or empty)")
            return
        }
        val iddBytes = value.copyOfRange(offset + 1, offset + 1 + iddLen)
        // Per the brief: IDD = ID + EC Balance (6 BCD) + MAC (hex). EC Balance and MAC are
        // the trailing fixed-width sections; the leading bytes are the ID.
        val ecBalanceLen = 6
        val macLen = 4
        if (iddBytes.size < ecBalanceLen + macLen) {
            sb.append('\n').append("    ID = ").append(toHex(iddBytes))
            return
        }
        val idEnd = iddBytes.size - ecBalanceLen - macLen
        if (idEnd > 0) {
            sb.append('\n').append("    ID = ").append(toHex(iddBytes.copyOfRange(0, idEnd)))
        }
        sb.append('\n').append("    EC Balance = ")
            .append(toHex(iddBytes.copyOfRange(idEnd, idEnd + ecBalanceLen)))
        sb.append('\n').append("    MAC = ")
            .append(toHex(iddBytes.copyOfRange(idEnd + ecBalanceLen, idEnd + ecBalanceLen + macLen)))
    }

    private fun lookupOrMissing(lookups: InternalLookupDict, slug: String, value: Int): String =
        lookups.lookup(slug, value) ?: "<lookup '$slug' missing>"

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02X".format(it.toInt() and 0xFF) }
}
