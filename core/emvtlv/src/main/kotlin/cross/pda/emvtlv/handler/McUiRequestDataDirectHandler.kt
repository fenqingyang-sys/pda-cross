package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag DF8116 (MC UI Request Data), spec=4. Mirrors
 * `0x4180a0`. Layout (22 bytes total):
 * - byte 1     : Message Identifier (`message_identifier`)
 * - byte 2     : Status (`ui_status`)
 * - bytes 3-5  : Hold Time (BCD, hh mm ss)
 * - bytes 6-13 : Language Preference (ASCII; trailing 0x00 padding stripped)
 * - byte 14    : Value Qualifier (`ui_value_qualifier`)
 * - bytes 15-20: Value (numeric, 6 bytes BCD/binary; rendered hex)
 * - bytes 21-22: Currency Code (numeric ISO 4217)
 */
object McUiRequestDataDirectHandler : DirectHandler {

    private const val EXPECTED_LENGTH = 22
    private const val MSG_SLUG = "message_identifier"
    private const val STATUS_SLUG = "ui_status"
    private const val VQ_SLUG = "ui_value_qualifier"

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size != EXPECTED_LENGTH) {
            return "Length error: MC UI Request Data expects 22 bytes, got ${value.size}"
        }
        val msgId = value[0].toInt() and 0xFF
        val status = value[1].toInt() and 0xFF
        val holdTime = "%02X:%02X:%02X".format(
            value[2].toInt() and 0xFF,
            value[3].toInt() and 0xFF,
            value[4].toInt() and 0xFF,
        )
        val language = run {
            val raw = value.copyOfRange(5, 13)
            val end = raw.indexOfFirst { it == 0.toByte() }.let { if (it < 0) raw.size else it }
            String(raw, 0, end, Charsets.US_ASCII)
        }
        val valueQualifier = value[13].toInt() and 0xFF
        val valueField = hex(value, 14, 6)
        val currencyCode = "%02X%02X".format(
            value[20].toInt() and 0xFF,
            value[21].toInt() and 0xFF,
        )
        return buildString {
            append("MC UI Request Data\n")
            append("  Message Identifier: ").append(msgId)
                .append(" (").append(lookups.lookup(MSG_SLUG, msgId) ?: "<lookup '$MSG_SLUG' missing>").append(")\n")
            append("  Status: ").append(status)
                .append(" (").append(lookups.lookup(STATUS_SLUG, status) ?: "<lookup '$STATUS_SLUG' missing>").append(")\n")
            append("  Hold Time: ").append(holdTime).append('\n')
            append("  Language Preference: \"").append(language).append("\"\n")
            append("  Value Qualifier: ").append(valueQualifier)
                .append(" (").append(lookups.lookup(VQ_SLUG, valueQualifier) ?: "<lookup '$VQ_SLUG' missing>").append(")\n")
            append("  Value: ").append(valueField).append('\n')
            append("  Currency Code: ").append(currencyCode)
        }
    }

    private fun hex(bytes: ByteArray, offset: Int, length: Int): String =
        buildString(length * 2) {
            for (i in 0 until length) append("%02X".format(bytes[offset + i].toInt() and 0xFF))
        }
}
