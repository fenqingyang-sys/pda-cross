package cross.pda.app.ui.pages

/**
 * Pure logic backing the Icc tab.
 *
 * Mirrors the legacy PDA `Dialog 151` (Pos Development Assistant ▸ Icc tab):
 *  * `t_iccinfo` command catalogue (42 rows, two `type`s)
 *  * APDU frame builder for the PdaHelper RS232/USB protocol (FUNC=01 ICC /
 *    0x0A PICC, SUB=04 ICCISOCOMMAND), with STX header, big-endian length and
 *    payload-XOR LRC trailer.
 *  * SW1 SW2 lookup against `t_iccstatus` (subset, with wildcard fallbacks for
 *    `61xx` / `6Cxx` / `63Cx`).
 *  * Reset / Close / Execute / Load Reader simulators that produce the exact
 *    log lines the legacy app would print (`IccIsoCommand(slot)<- ...`,
 *    `Shakehands with the reader failed!`, etc.) so the screen renders the
 *    same artefact even without a real POS terminal attached.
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

    /** Parsed user input ready for [buildPdaHelperFrame] / log. */
    data class ExecuteInput(
        val cmd: ByteArray,   // 4 bytes
        val data: ByteArray,
        val le: Int,           // 1..0x10000
        val slot: Int,
    )

    /** Output of [simulateExecute]. */
    data class ExecuteResult(
        val ok: Boolean,
        val sw: String = "",
        val outLen: Int = 0,
        val outDataHex: String = "",
        val log: String,
    )

    /** Output of [simulateReset]. */
    data class ResetResult(
        val ok: Boolean,
        val atrHex: String = "",
        val log: String,
    )

    /** Output of [simulateClose]. */
    data class CloseResult(val ok: Boolean, val log: String)

    /** Output of [simulateLoadReader]. */
    data class LoadReaderResult(val ok: Boolean, val log: String)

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

    // ─── SW1 SW2 dictionary (subset of t_iccstatus) ─────────────────────────

    private val SW_LOOKUP: Map<String, String> = linkedMapOf(
        "9000" to "Process completed (success)",
        "6700" to "Wrong length",
        "6982" to "Security status not satisfied",
        "6983" to "Authentication method blocked",
        "6985" to "Conditions of use not satisfied",
        "6A82" to "File not found",
        "6A83" to "Record not found",
        "6A86" to "Incorrect parameters P1-P2",
        "6D00" to "Class not supported",
        "6E00" to "Instruction code not supported",
    )

    fun statusComment(sw: String): String {
        if (sw.isBlank()) return ""
        val u = sw.uppercase()
        SW_LOOKUP[u]?.let { return it }
        if (u.startsWith("61") && u.length == 4) {
            val more = u.substring(2).toIntOrNull(16) ?: return ""
            return "$more bytes still available — auto GET RESPONSE will fire"
        }
        if (u.startsWith("6C") && u.length == 4) {
            return "Wrong Le, exact length=${u.substring(2)}"
        }
        if (u.startsWith("63C") && u.length == 4) {
            val n = u[3].digitToIntOrNull(16) ?: return ""
            return "Authentication failed; counter=$n"
        }
        return ""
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

    // ─── Simulated transactions (UI-facing) ─────────────────────────────────

    /**
     * Validate user input and produce the wire bytes + a canned response. The
     * canned RX is based on the high-level command so the UI shows something
     * realistic; a real implementation will replace this with the actual POS
     * round-trip.
     */
    fun simulateExecute(
        commandHex: String,
        leHex: String,
        inDataHex: String,
        readerHex: String,
        autoGet: Boolean,
    ): ExecuteResult {
        val cmd = hexBytes(commandHex)
        if (cmd == null || cmd.size != 4) {
            return ExecuteResult(
                ok = false,
                log = "! Invalid command: expected 8 hex chars (CLA INS P1 P2), got \"$commandHex\".",
            )
        }
        val data = hexBytes(inDataHex)
            ?: return ExecuteResult(
                ok = false,
                log = "! Invalid in data: hex string must have even length.",
            )

        var le = leHex.uppercase().trim().ifEmpty { "0" }.toIntOrNull(16) ?: 0
        if (le == 0) le = 0x100
        if (le > MAX_LE) {
            return ExecuteResult(
                ok = false,
                log = "! Le too large (>0x7D0=2000), IccIsoCommand would return -1.",
            )
        }

        val slot = (readerHex.ifBlank { "0" }.toIntOrNull(16) ?: 0) and 0xFF
        val frame = buildPdaHelperFrame(slot, cmd, data, le)

        // Canned response per high-level command
        val (respBytes, sw) = cannedResponse(cmd)

        val swLine = if (autoGet && sw.startsWith("61", ignoreCase = true)) {
            val more = sw.substring(2).toInt(16)
            "\n; Auto GET RESPONSE (SW=$sw) -> 00 C0 00 00 ${"%02X".format(more)}" +
                "\n; <- ($more bytes) 9000"
        } else {
            ""
        }

        val outLen = respBytes.size
        val log = buildString {
            append("IccIsoCommand(${"%02x".format(slot)})<- ")
                .append(bytesToHex(cmd, " "))
            if (data.isNotEmpty()) append(' ').append(bytesToHex(data, " "))
            append(" Le=").append("%02X".format(le and 0xFF))
            append("\n— PdaHelper frame (")
                .append(if (frame.isPicc) "PICC FUNC=0A" else "ICC FUNC=01")
                .append(" SUB=04 ICCISOCOMMAND) —")
            append("\n  STX 02 | Len ")
                .append("%02X".format((frame.payload.size ushr 8) and 0xFF)).append(' ')
                .append("%02X".format(frame.payload.size and 0xFF))
                .append(" | LRC=")
                .append("%02X".format(frame.wire.last().toInt() and 0xFF))
            append("\n  Wire: ").append(bytesToHex(frame.wire, " "))
            append("\nIccIsoCommand(${"%02x".format(slot)})-> Lc=").append(frame.lc)
                .append(" Le=").append("%02X".format(le and 0xFF))
                .append(" ret=00")
            append("\n  RX: ")
                .append("%02X".format((outLen ushr 8) and 0xFF)).append(' ')
                .append("%02X".format(outLen and 0xFF))
            if (respBytes.isNotEmpty()) append(' ').append(bytesToHex(respBytes, " "))
            append(' ').append(sw.substring(0, 2)).append(' ').append(sw.substring(2))
            append(swLine)
        }

        return ExecuteResult(
            ok = true,
            sw = sw,
            outLen = outLen,
            outDataHex = bytesToHex(respBytes, " "),
            log = log,
        )
    }

    private fun cannedResponse(cmd: ByteArray): Pair<ByteArray, String> {
        val cla = cmd[0].toInt() and 0xFF
        val ins = cmd[1].toInt() and 0xFF
        return when {
            cla == 0x00 && ins == 0xA4 ->
                hexBytes("6F1E840E325041592E5359532E444446303141A50CBF0C09")!! to "9000"
            cla == 0x80 && ins == 0xA8 ->
                hexBytes("770E820219809408080104001002020019")!! to "9000"
            cla == 0x00 && ins == 0xB2 ->
                hexBytes("7081BD5A084111223344556677885F2403281231")!! to "6CC8"
            cla == 0x00 && ins == 0xC0 ->
                hexBytes("9F2608A1B2C3D4E5F6A7B8")!! to "9000"
            cla == 0x00 && ins == 0x20 ->
                ByteArray(0) to "63C2"
            cla == 0x80 && ins == 0xAE ->
                hexBytes("771E9F27018009F36020010A9F2608A1B2C3D4E5F6A7B8")!! to "9000"
            else -> ByteArray(0) to "9000"
        }
    }

    fun simulateReset(readerHex: String, port: String, autoGet: Boolean): ResetResult {
        if (port.isBlank() || port == "-1") {
            return ResetResult(ok = false, log = "! RS232 Port Was NOT Set in Icc Page.")
        }
        val slot = (readerHex.ifBlank { "0" }.toIntOrNull(16) ?: 0) and 0xFF
        val handshake = buildString {
            append("Open ").append(port).append(" @ 115200,8,n,1")
            append("\n-> 03 05")
            append("\n<- 52")
            append("\n; Shakehand OK (PdaHelper running)")
        }
        return if (slot == PICC_SLOT) {
            ResetResult(
                ok = true,
                atrHex = "04 11 22 33 44 55 66",
                log = handshake +
                    "\n; FUNC=0A SUB=05 ICCDETECT (PiccOpen) -> ret=00" +
                    "\n; FUNC=0A SUB=01 ICCINIT (PiccDetect) -> SN=04 11 22 33 44 55 66 (7 bytes UID)",
            )
        } else {
            val atr = "3B 6E 00 00 80 31 80 65 B0 84 12 02 7E 83 01 90 00 D7"
            ResetResult(
                ok = true,
                atrHex = atr,
                log = handshake +
                    "\n; FUNC=01 SUB=01 ICCINIT slot=${"%02X".format(slot)} -> ret=00" +
                    "\n; ATR(${atr.split(' ').size} bytes) = $atr" +
                    if (autoGet) "\n; FUNC=01 SUB=03 ICCAUTORESP slot=${"%02X".format(slot)} mode=01 (auto GET RESPONSE on 61xx)" else "",
            )
        }
    }

    fun simulateClose(readerHex: String): CloseResult {
        val slot = (readerHex.ifBlank { "0" }.toIntOrNull(16) ?: 0) and 0xFF
        val isPicc = slot == PICC_SLOT
        val func = if (isPicc) "0A" else "01"
        val tail = if (isPicc) "PICC module closed!" else "ICC in slot #${"%02X".format(slot)} closed!"
        return CloseResult(
            ok = true,
            log = "; FUNC=$func SUB=02 ICCCLOSE slot=${"%02X".format(slot)} -> ret=00" +
                "\n; ClosePort" +
                "\n$tail",
        )
    }

    fun simulateLoadReader(): LoadReaderResult = LoadReaderResult(
        ok = true,
        log = "; Resource extract -> ./" +
            "\n  + PdaHelperPxx.bin     (Pos 端二进制 — A8/A920 等机型)" +
            "\n  + PdaHelperSxx.bin     (Pos 端二进制 — S 系列)" +
            "\n  + PdaHelperSxx_sig.bin (签名)" +
            "\n  + PdaHelper.c          (源码 — 编进 manager/main app)" +
            "\n; Binary file and source file was saved, please view the working directory!",
    )
}
