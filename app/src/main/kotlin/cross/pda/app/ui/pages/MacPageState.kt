package cross.pda.app.ui.pages

import cross.pda.codec.Hex
import cross.pda.crypto.CbcMac
import cross.pda.crypto.CupMac
import cross.pda.crypto.FastMac
import cross.pda.crypto.MacCipher
import cross.pda.crypto.MacPadding
import cross.pda.crypto.RetailMac
import cross.pda.crypto.XorMac

/**
 * Pure logic backing the Mac tab. Parses hex strings from the UI, dispatches
 * to the chosen MAC implementation, and returns either an uppercase
 * hex-encoded MAC or a failure wrapping the underlying
 * [IllegalArgumentException].
 *
 * Error messages for parse failures are prefixed with the field label
 * ("key", "IV", "data") so the UI layer can highlight the offending input.
 */
object MacPageState {

    enum class Mode { CBC, FAST, XOR, X9_19_RETAIL, CUP }

    /**
     * Original PDA MAC calculator behaviour: partial final blocks are padded
     * with zero bytes. `ICC Mac` is the explicit switch that appends `0x80`
     * before this zero-fill step for X9.19.
     */
    val LEGACY_PDA_PADDING: MacPadding = MacPadding.ISO9797_METHOD_1

    const val ICC_MAC_TOOLTIP: String =
        "ICC Mac: X9.19 前先在数据末尾追加 0x80，再按老 PDA 的 zero padding 补齐；常用于 ICC/EMV MAC 兼容。"

    const val X952_TOOLTIP: String =
        "X9.52: 3DES 使用 24-byte (3-key) 密钥；不选时使用 16-byte (2-key) 3DES。只影响 3DES。"

    const val BCD2ASC_TOOLTIP: String =
        "Bcd2Asc: CUP MAC 输出时取结果前半块并转成大写 ASCII HEX，便于需要明文十六进制 MAC 的报文。"

    fun computeLegacyPda(
        macMode: Mode,
        cipher: MacCipher,
        keyHex: String,
        ivHex: String,
        dataHex: String,
        iccMacPadding: Boolean = false,
        bcd2Asc: Boolean = false,
        x952: Boolean = false,
    ): Result<String> = compute(
        macMode = macMode,
        cipher = cipher,
        keyHex = keyHex,
        ivHex = ivHex,
        dataHex = dataHex,
        padding = LEGACY_PDA_PADDING,
        iccMacPadding = iccMacPadding,
        bcd2Asc = bcd2Asc,
        x952 = x952,
    )

    /**
     * Parses and dispatches. Inputs are parsed in the order `key → data → IV`
     * so that when multiple fields are invalid the error message names the
     * one a user most likely wants to fix first — matching Phase 3b
     * behaviour that debug scripts already depend on.
     *
     * For [Mode.FAST] the IV field is accepted but silently dropped (FastMac
     * has no IV notion); the UI hides that field when `FAST` is selected
     * but the API-level contract is "parse IV if non-blank, then ignore".
     */
    fun compute(
        macMode: Mode,
        cipher: MacCipher,
        keyHex: String,
        ivHex: String,
        dataHex: String,
        padding: MacPadding,
        iccMacPadding: Boolean = false,
        bcd2Asc: Boolean = false,
        x952: Boolean = false,
    ): Result<String> = runCatching {
        val key = if (macMode == Mode.XOR) null else parseHex(keyHex, "key")
        val data = parseHex(dataHex, "data")
        val iv = if (ivHex.isBlank()) null else parseHex(ivHex, "IV")
        if (key != null) validateX952(cipher, key, x952)
        val mac = when (macMode) {
            Mode.CBC -> CbcMac.compute(cipher, key!!, data, padding, iv)
            Mode.FAST -> FastMac.compute(cipher, key!!, data, padding)
            Mode.XOR -> XorMac.compute(data, cipher.blockSize, padding, iv)
            Mode.X9_19_RETAIL -> RetailMac.compute(key!!, data, padding, iv, iccMacPadding)
            Mode.CUP -> CupMac.compute(cipher, key!!, data, padding, iv, bcd2Asc)
        }
        Hex.encode(mac, uppercase = true)
    }

    private fun parseHex(raw: String, field: String): ByteArray = try {
        Hex.decode(raw)
    } catch (e: IllegalArgumentException) {
        throw IllegalArgumentException("$field: ${e.message}", e)
    }

    private fun validateX952(cipher: MacCipher, key: ByteArray, x952: Boolean) {
        if (cipher != MacCipher.TDES) return
        if (x952) {
            require(key.size == 24) {
                "X9.52 requires a 24-byte (3-key) 3DES key, got ${key.size}"
            }
        } else {
            require(key.size == 16) {
                "3DES without X9.52 requires a 16-byte (2-key) key; tick X9.52 for 24-byte keys, got ${key.size}"
            }
        }
    }
}
