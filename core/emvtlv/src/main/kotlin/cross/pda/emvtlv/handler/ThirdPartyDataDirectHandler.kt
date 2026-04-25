package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag 9F6E (Third Party Data), spec=1.
 * Mirrors `0x4179b0`:
 * - bytes 1-2: Country Code (binary -> 4-digit decimal, ISO 3166)
 * - bytes 3-4: Unique Identifier (assigned by MasterCard)
 * - bytes 5-6: Device Type
 * - bytes 7+ : Proprietary Data (variable, hex-rendered)
 */
object ThirdPartyDataDirectHandler : DirectHandler {

    private const val MIN_LENGTH = 6

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size < MIN_LENGTH) {
            return "Length error: Third Party Data expects at least 6 bytes, got ${value.size}"
        }
        val country = ((value[0].toInt() and 0xFF) shl 8) or (value[1].toInt() and 0xFF)
        val uniqueId = hex(value, 2, 2)
        val deviceType = hex(value, 4, 2)
        return buildString {
            append("Third Party Data\n")
            append("  Country Code: ").append("%04d".format(country)).append('\n')
            append("  Unique Identifier: ").append(uniqueId).append('\n')
            append("  Device Type: ").append(deviceType)
            if (value.size > MIN_LENGTH) {
                append('\n').append("  Proprietary: ")
                    .append(hex(value, MIN_LENGTH, value.size - MIN_LENGTH))
            }
        }
    }

    private fun hex(bytes: ByteArray, offset: Int, length: Int): String =
        buildString(length * 2) {
            for (i in 0 until length) append("%02X".format(bytes[offset + i].toInt() and 0xFF))
        }
}
