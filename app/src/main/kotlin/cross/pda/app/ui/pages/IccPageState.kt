package cross.pda.app.ui.pages

/**
 * Pure logic backing the Icc tab.
 *
 * Mirrors the trimmed V11 `Dialog 151`:
 *  * `t_iccinfo` command catalogue (42 rows, two `type`s)
 *  * APDU frame builder for the PdaHelper RS232/USB protocol (FUNC=01 ICC /
 *    0x0A PICC, SUB=04 ICCISOCOMMAND), with STX header, big-endian length and
 *    payload-XOR LRC trailer.
 *
 * The legacy V10 simulators (`simulateExecute` / `simulateReset` /
 * `simulateClose` / `simulateLoadReader`) were removed in D3 to align with
 * V11, which surfaces only the `commPort` selector and the
 * `Setup → IccLogInfoDialog` trigger on this tab. The frame builder and
 * catalogue stay because they are still consumed by future real-device
 * wiring and by the dropdown.
 *
 * Reference: `tmp/PDA_V10_outputs/reports/22_icc_tab_function_reverse.md`.
 *
 * No Compose / Android dependencies — unit-testable.
 */
object IccPageState {

    /** Persisted parameter set selected by [type]. PBOC unchecked = 1, checked = 2. */
    enum class CatalogueType(val raw: Int) { Emv(1), Pboc(2) }

    /** Single row of `t_iccinfo`. */
    data class IccCommand(
        val type: CatalogueType,
        val command: String,
        val alias: String,
        val name: String,
    ) {
        /** Display label used by the dropdown — name + (optional SM alias) + hex. */
        val label: String =
            buildString {
                append(name)
                if (alias.isNotEmpty()) append("  (SM: ").append(alias).append(')')
                append("  ·  ").append(command)
            }
    }

    /** PdaHelper sub-function codes (from `PdaHelper.c`). */
    object SubFunc {
        const val ICC_INIT: Byte = 0x01
        const val ICC_CLOSE: Byte = 0x02
        const val ICC_AUTORESP: Byte = 0x03
        const val ICC_ISO_COMMAND: Byte = 0x04
        const val ICC_DETECT: Byte = 0x05
    }

    /** PdaHelper top-level function codes. */
    object Func {
        const val ICC: Byte = 0x01
        const val PICC: Byte = 0x0A
        const val FILE: Byte = 0x0B
    }

    /** Slot byte == 0xFF means PICC (contactless). */
    const val PICC_SLOT: Int = 0xFF

    /** IccIsoCommand caps Le at 0x7D0 (=2000). */
    const val MAX_LE: Int = 0x7D0

    /** STX / ETX / ENQ / ACK as defined in `PdaHelper.c`. */
    const val STX: Byte = 0x02
    const val ETX: Byte = 0x03
    const val ENQ: Byte = 0x05
    const val ACK_R: Byte = 0x52

    /** Result of [buildPdaHelperFrame]. */
    data class Frame(
        val wire: ByteArray,
        val payload: ByteArray,
        val lc: Int,
        val isPicc: Boolean,
    )

    // ─── Catalogue (decoded from t_iccinfo, 42 rows) ────────────────────────

    val COMMANDS: List<IccCommand> = listOf(
        // type=1 — PBOC unchecked (generic EMV / PBOC contact)
        IccCommand(CatalogueType.Emv, "841E0000", "8C1E", "Application Block"),
        IccCommand(CatalogueType.Emv, "84180000", "8C18", "Application Unblock"),
        IccCommand(CatalogueType.Emv, "84160000", "8C16", "Card Block"),
        IccCommand(CatalogueType.Emv, "00820000", "",     "External Authenticate"),
        IccCommand(CatalogueType.Emv, "80AE",     "",     "Gen Application Cryptogram"),
        IccCommand(CatalogueType.Emv, "00840000", "",     "Get Challenge"),
        IccCommand(CatalogueType.Emv, "80CA",     "",     "Get Data"),
        IccCommand(CatalogueType.Emv, "80A80000", "",     "Get Process Options"),
        IccCommand(CatalogueType.Emv, "00C00000", "",     "Get Response"),
        IccCommand(CatalogueType.Emv, "00880000", "",     "Internal Authenticate"),
        IccCommand(CatalogueType.Emv, "84240000", "8C24", "PIN Change/Unblock"),
        IccCommand(CatalogueType.Emv, "00B2",     "",     "Read Record"),
        IccCommand(CatalogueType.Emv, "00A4",     "",     "Select PSE/DF/EF"),
        IccCommand(CatalogueType.Emv, "002000",   "",     "Verify PIN"),
        // type=2 — PBOC checked (full PBOC incl. e-cash / e-purse)
        IccCommand(CatalogueType.Pboc, "841E00",   "",     "Application Block"),
        IccCommand(CatalogueType.Pboc, "84180000", "",     "Application Unblock"),
        IccCommand(CatalogueType.Pboc, "84160000", "",     "Card Block"),
        IccCommand(CatalogueType.Pboc, "805E0100", "",     "Change PIN"),
        IccCommand(CatalogueType.Pboc, "80520000", "",     "Credit For Load"),
        IccCommand(CatalogueType.Pboc, "8054",     "",     "Debit For XX"),
        IccCommand(CatalogueType.Pboc, "00820000", "",     "External Authenticate"),
        IccCommand(CatalogueType.Pboc, "00840000", "",     "Get Challenge"),
        IccCommand(CatalogueType.Pboc, "00C00000", "",     "Get Response"),
        IccCommand(CatalogueType.Pboc, "80CA9F79", "",     "Get EC Balance"),
        IccCommand(CatalogueType.Pboc, "805C00",   "",     "Get ED/EP Balance"),
        IccCommand(CatalogueType.Pboc, "805A00",   "",     "Get Transaction Prove"),
        IccCommand(CatalogueType.Pboc, "8050",     "",     "Initialize For XX"),
        IccCommand(CatalogueType.Pboc, "00880000", "",     "Internal Authenticate"),
        IccCommand(CatalogueType.Pboc, "84240000", "",     "PIN Unblock"),
        IccCommand(CatalogueType.Pboc, "04DA",     "",     "Put Data"),
        IccCommand(CatalogueType.Pboc, "00B0",     "04B0", "Read Binary"),
        IccCommand(CatalogueType.Pboc, "00B2",     "04B2", "Read Record"),
        IccCommand(CatalogueType.Pboc, "805E0000", "",     "Reload PIN"),
        IccCommand(CatalogueType.Pboc, "00A4",     "",     "Select PSE/DF/EF"),
        IccCommand(CatalogueType.Pboc, "00D6",     "04D6", "Update Binary"),
        IccCommand(CatalogueType.Pboc, "80580000", "",     "Update Overdraw Limit"),
        IccCommand(CatalogueType.Pboc, "00DC",     "04DC", "Update Record"),
        IccCommand(CatalogueType.Pboc, "00200000", "",     "Verify PIN"),
        IccCommand(CatalogueType.Pboc, "04E200",   "",     "Append Record"),
        IccCommand(CatalogueType.Pboc, "84DE00",   "",     "Update CAPP Data Cache"),
        IccCommand(CatalogueType.Pboc, "80B400",   "",     "Read CAPP Data"),
    )

    fun commandsFor(type: CatalogueType): List<IccCommand> = COMMANDS.filter { it.type == type }

    /**
     * Reverse-lookup a [type]-filtered catalogue entry by its hex command. Returns
     * the matching [IccCommand] (so the dropdown can show its name) or `null` if
     * the user typed a custom command that does not match any template — in which
     * case the dropdown should fall back to the placeholder label.
     */
    fun lookupCommand(commandHex: String, type: CatalogueType): IccCommand? {
        val key = cleanHex(commandHex)
        if (key.isEmpty()) return null
        return commandsFor(type).firstOrNull { it.command.equals(key, ignoreCase = true) }
    }

    // ─── Hex helpers ────────────────────────────────────────────────────────

    fun cleanHex(s: String): String = buildString(s.length) {
        for (ch in s) if (ch.isHexDigit()) append(ch.uppercaseChar())
    }

    fun hexBytes(s: String): ByteArray? {
        val c = cleanHex(s)
        if (c.length % 2 != 0) return null
        val out = ByteArray(c.length / 2)
        for (i in out.indices) {
            val hi = Character.digit(c[i * 2], 16)
            val lo = Character.digit(c[i * 2 + 1], 16)
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    fun bytesToHex(bytes: ByteArray, separator: String = ""): String {
        if (bytes.isEmpty()) return ""
        val sb = StringBuilder(bytes.size * (2 + separator.length))
        for ((i, b) in bytes.withIndex()) {
            if (i > 0 && separator.isNotEmpty()) sb.append(separator)
            sb.append(HEX[(b.toInt() ushr 4) and 0xF])
            sb.append(HEX[b.toInt() and 0xF])
        }
        return sb.toString()
    }

    private val HEX = "0123456789ABCDEF".toCharArray()
    private fun Char.isHexDigit(): Boolean =
        this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    // ─── Frame construction (mirrors PDA.exe @ 0x0043c550) ──────────────────

    /**
     * Build the wire bytes that the legacy `IccIsoCommand` would put on the
     * serial port for one APDU.
     *
     * Wire layout: `STX | LenHi | LenLo | SUB(04) | FUNC(01/0A) | slot |
     * CLA INS P1 P2 | LcHi LcLo | DataIn[Lc] | LeHi LeLo | LRC`.
     *
     * `LRC = XOR over LenHi..lastPayloadByte` (seed 0).
     */
    fun buildPdaHelperFrame(slot: Int, cmd4: ByteArray, dataIn: ByteArray, le: Int): Frame {
        require(cmd4.size == 4) { "cmd4 must be 4 bytes" }
        require(slot in 0..0xFF) { "slot must fit in a byte" }
        require(le in 0..0x10000) { "le out of range" }

        val isPicc = slot == PICC_SLOT
        val funcType = if (isPicc) Func.PICC else Func.ICC
        val lc = dataIn.size

        val payload = ByteArray(2 + 1 + 4 + 2 + lc + 2)
        var p = 0
        payload[p++] = SubFunc.ICC_ISO_COMMAND
        payload[p++] = funcType
        payload[p++] = slot.toByte()
        cmd4.copyInto(payload, p); p += 4
        payload[p++] = ((lc ushr 8) and 0xFF).toByte()
        payload[p++] = (lc and 0xFF).toByte()
        dataIn.copyInto(payload, p); p += lc
        payload[p++] = ((le ushr 8) and 0xFF).toByte()
        payload[p] = (le and 0xFF).toByte()

        val len = payload.size
        val wire = ByteArray(1 + 2 + len + 1)
        wire[0] = STX
        wire[1] = ((len ushr 8) and 0xFF).toByte()
        wire[2] = (len and 0xFF).toByte()
        payload.copyInto(wire, 3)
        // LRC seed=0, over LenHi/Lo + payload (i.e. wire[1..wire.lastIndex-1])
        var lrc = 0
        for (i in 1..wire.size - 2) lrc = lrc xor wire[i].toInt()
        wire[wire.size - 1] = (lrc and 0xFF).toByte()

        return Frame(wire = wire, payload = payload, lc = lc, isPicc = isPicc)
    }
}
