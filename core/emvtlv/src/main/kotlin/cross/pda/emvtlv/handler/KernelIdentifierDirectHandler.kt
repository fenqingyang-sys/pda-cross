package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag 9F2A (Kernel Identifier), spec=1.
 * Mirrors `0x4183b0`:
 * - length must be 1 OR 3..8 bytes (length 2 is not allowed by EMVCo).
 * - byte1 bits 8-7: kernel ID type (slug `kernel_id_type`)
 * - byte1 bits 6-1: Short Kernel ID
 * - bytes 2-3: Extended Kernel ID (only when length >= 3)
 * - bytes 4..N: RFU rendered as hex
 */
object KernelIdentifierDirectHandler : DirectHandler {

    private const val KERNEL_ID_TYPE_SLUG = "kernel_id_type"

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size != 1 && value.size !in 3..8) {
            return "Length error: Kernel Identifier expects 1 or 3..8 bytes, got ${value.size}"
        }
        val b1 = value[0].toInt() and 0xFF
        val kernelType = (b1 ushr 6) and 0x03
        val shortId = b1 and 0x3F
        val typeText = lookups.lookup(KERNEL_ID_TYPE_SLUG, kernelType)
            ?: "<lookup '$KERNEL_ID_TYPE_SLUG' missing>"
        return buildString {
            append("Kernel Identifier\n")
            append("  Kernel ID Type: ").append(kernelType).append(" (").append(typeText).append(")\n")
            append("  Short Kernel ID: ").append(shortId)
            if (value.size >= 3) {
                append('\n').append("  Extended Kernel ID: ")
                    .append("%02X".format(value[1].toInt() and 0xFF))
                    .append("%02X".format(value[2].toInt() and 0xFF))
            }
            if (value.size > 3) {
                append('\n').append("  RFU: ").append(hex(value, 3, value.size - 3))
            }
        }
    }

    private fun hex(bytes: ByteArray, offset: Int, length: Int): String =
        buildString(length * 2) {
            for (i in 0 until length) append("%02X".format(bytes[offset + i].toInt() and 0xFF))
        }
}
