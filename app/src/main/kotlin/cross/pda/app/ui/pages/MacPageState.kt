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
    ): Result<String> = runCatching {
        val key = if (macMode == Mode.XOR) null else parseHex(keyHex, "key")
        val data = parseHex(dataHex, "data")
        val iv = if (ivHex.isBlank()) null else parseHex(ivHex, "IV")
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
}
