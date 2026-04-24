package cross.pda.app.ui.pages

import cross.pda.codec.Hex
import cross.pda.crypto.CbcMac
import cross.pda.crypto.MacCipher
import cross.pda.crypto.MacPadding
import cross.pda.crypto.RetailMac
import cross.pda.crypto.XorMac

/**
 * Pure logic backing the Mac tab. Parses hex strings from the UI, dispatches
 * to the chosen MAC implementation, and returns either a hex-encoded MAC or
 * a failure wrapping the underlying [IllegalArgumentException].
 */
object MacPageState {

    enum class Mode { CBC, XOR, X9_19_RETAIL }

    fun compute(
        macMode: Mode,
        cipher: MacCipher,
        keyHex: String,
        ivHex: String,
        dataHex: String,
        padding: MacPadding,
    ): Result<String> = runCatching {
        val key = parseHex(keyHex, "key")
        val data = parseHex(dataHex, "data")
        val mac = when (macMode) {
            Mode.CBC -> {
                val iv = if (ivHex.isBlank()) null else parseHex(ivHex, "IV")
                CbcMac.compute(cipher, key, data, padding, iv)
            }
            Mode.XOR -> XorMac.compute(cipher, key, data, padding)
            Mode.X9_19_RETAIL -> RetailMac.compute(key, data, padding)
        }
        Hex.encode(mac, uppercase = true)
    }

    private fun parseHex(raw: String, field: String): ByteArray = try {
        Hex.decode(raw)
    } catch (e: IllegalArgumentException) {
        throw IllegalArgumentException("$field: ${e.message}", e)
    }
}
