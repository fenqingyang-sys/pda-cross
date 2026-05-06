package cross.pda.app.ui.pages

import cross.pda.codec.Logic
import cross.pda.codec.Lrc

/**
 * Pure logic backing the Xor / Logic tab. Translates the V11 LogicPage
 * 6-op set (`→ 01_FUNCTIONAL_PLAN.md F14`,
 * `→ 01_app_so_dart_ui_reverse.md §3.6.4`) plus the legacy LRC helper
 * into a single `run(op, dataA, dataB)` entry point so the Compose
 * layer stays a thin shell.
 *
 * V10 stubs (sm2 / rsa / hash / b64) are intentionally absent
 * (`→ 02_DELETION_CHECKLIST.md §1.2`); their Page-level wiring lives in
 * the dedicated DesPage / EmvtlvPage / future HashPage layers, not in
 * the Logic tab.
 *
 * Hex parsing tolerates `space`, `tab`, and `_` separators - everything
 * else routes through [parseHexBytes] which returns null on bad input
 * so failures bubble up as [Result.failure] instead of throwing.
 */
object XorPageState {

    enum class Op(val id: String, val label: String, val desc: String, val needsB: InputB) {
        XOR("xor", "Xor", "D1 ⊕ D2 (bytewise)", InputB.HEX),
        AND("and", "And", "D1 ∧ D2 (bytewise)", InputB.HEX),
        OR("or", "Or", "D1 ∨ D2 (bytewise)", InputB.HEX),
        NOT("not", "Not", "bitwise complement of D1", InputB.NONE),
        LSHIFT("lshift", "LShift", "D1 << bits (D2 = bit count)", InputB.SHIFT),
        RSHIFT("rshift", "RShift", "D1 >> bits (D2 = bit count)", InputB.SHIFT),
        LRC("lrc", "LRC", "longitudinal redundancy of D1", InputB.NONE),
    }

    /** Tells the UI how the second operand box should be interpreted. */
    enum class InputB { HEX, SHIFT, NONE }

    fun lookupOp(id: String): Op? = Op.entries.firstOrNull { it.id == id }

    /**
     * Run [op] against [dataA] (and [dataB] when the op consumes it).
     * Returns the formatted hex result on success or wraps the parsing /
     * algorithm error on failure. Never throws.
     */
    fun run(op: Op, dataA: String, dataB: String): Result<String> = runCatching {
        val a = parseHexBytes(dataA)
            ?: throw IllegalArgumentException("invalid hex in operand A")
        when (op) {
            Op.XOR -> {
                val b = parseHexBytes(dataB)
                    ?: throw IllegalArgumentException("invalid hex in operand B")
                formatBytes(Logic.xor(a, b))
            }
            Op.AND -> {
                val b = parseHexBytes(dataB)
                    ?: throw IllegalArgumentException("invalid hex in operand B")
                formatBytes(Logic.and(a, b))
            }
            Op.OR -> {
                val b = parseHexBytes(dataB)
                    ?: throw IllegalArgumentException("invalid hex in operand B")
                formatBytes(Logic.or(a, b))
            }
            Op.NOT -> formatBytes(Logic.not(a))
            Op.LSHIFT -> formatBytes(Logic.lshift(a, parseShiftBits(dataB)))
            Op.RSHIFT -> formatBytes(Logic.rshift(a, parseShiftBits(dataB)))
            Op.LRC -> "%02X".format(Lrc.of(a).toInt() and 0xFF)
        }
    }

    /**
     * Parse a hex string into bytes, tolerating whitespace and `_`.
     * Returns null when the cleaned string has odd length or contains
     * non-hex characters.
     */
    fun parseHexBytes(s: String): ByteArray? {
        val clean = s.replace(Regex("[\\s_]+"), "")
        if (clean.isEmpty()) return ByteArray(0)
        if (clean.length % 2 != 0) return null
        return try {
            ByteArray(clean.length / 2) { i ->
                clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (e: NumberFormatException) {
            null
        }
    }

    fun formatBytes(bytes: ByteArray): String =
        bytes.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

    /**
     * Parse the second operand as a non-negative shift count expressed in
     * hex (e.g. "04" = 4 bits, "10" = 16 bits). Empty string → 0.
     * Throws [IllegalArgumentException] on malformed input.
     */
    private fun parseShiftBits(s: String): Int {
        val clean = s.replace(Regex("[\\s_]+"), "")
        if (clean.isEmpty()) return 0
        val parsed = clean.toIntOrNull(16)
            ?: throw IllegalArgumentException("invalid shift count (hex): '$s'")
        if (parsed < 0) {
            throw IllegalArgumentException("shift count must be non-negative, got $parsed")
        }
        return parsed
    }
}
