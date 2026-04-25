package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag DF8131 (MasterCard Phone Message Table). Registered
 * at spec=4 (MasterCard). Mirrors PDA's `0x417db0` / `0x417e0e`.
 *
 * Format: a sequence of fixed 8-byte entries; the total length must be a
 * multiple of 8. Each entry:
 * - Bytes 1-3: PCII Mask.
 * - Bytes 4-6: PCII Value.
 * - Byte 7: Message Identifier (`message_identifier`).
 * - Byte 8: Status (`ui_status`).
 */
object PhoneMessageTable9F8131DirectHandler : DirectHandler {

    private const val ENTRY_LENGTH = 8
    private const val MESSAGE_ID_SLUG = "message_identifier"
    private const val STATUS_SLUG = "ui_status"

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size % ENTRY_LENGTH != 0) {
            return "Length error: DF8131 expects a multiple of $ENTRY_LENGTH bytes, got ${value.size}"
        }
        val entryCount = value.size / ENTRY_LENGTH
        val sb = StringBuilder()
        sb.append("Phone Message Table:")
        if (entryCount == 0) {
            sb.append('\n').append("  (no entries)")
            return sb.toString()
        }
        for (i in 0 until entryCount) {
            val offset = i * ENTRY_LENGTH
            val pciiMask = value.copyOfRange(offset, offset + 3)
            val pciiValue = value.copyOfRange(offset + 3, offset + 6)
            val messageId = value[offset + 6].toInt() and 0xFF
            val status = value[offset + 7].toInt() and 0xFF

            sb.append('\n').append("  Entry ").append(i + 1).append(':')
            sb.append('\n').append("    PCII Mask = ").append(toHex(pciiMask))
            sb.append('\n').append("    PCII Value = ").append(toHex(pciiValue))
            sb.append('\n').append("    Message Identifier = ")
                .append(lookupOrMissing(lookups, MESSAGE_ID_SLUG, messageId))
                .append(" (0x").append("%02X".format(messageId)).append(")")
            sb.append('\n').append("    Status = ")
                .append(lookupOrMissing(lookups, STATUS_SLUG, status))
                .append(" (0x").append("%02X".format(status)).append(")")
        }
        return sb.toString()
    }

    private fun lookupOrMissing(lookups: InternalLookupDict, slug: String, value: Int): String =
        lookups.lookup(slug, value) ?: "<lookup '$slug' missing>"

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02X".format(it.toInt() and 0xFF) }
}
