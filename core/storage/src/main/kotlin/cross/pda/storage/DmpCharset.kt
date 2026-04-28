package cross.pda.storage

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Decodes raw `.dmp` file bytes to a String.
 *
 * The new pDA's [DmpExporter] writes UTF-8, but the legacy Windows MFC
 * pDA wrote files using the Simplified-Chinese ANSI codepage (GBK / cp936).
 * Reading a legacy dump as UTF-8 garbles non-ASCII rule names like
 * `'无应答'` and `'收发包不一致'`.
 *
 * Strategy: try strict UTF-8 first; on a malformed/unmappable byte
 * sequence, fall back to GBK. Pure-ASCII payloads decode identically
 * under both, so the fallback only kicks in for genuine multi-byte
 * legacy content.
 */
object DmpCharset {

    private val GBK: Charset = Charset.forName("GBK")

    fun decode(bytes: ByteArray): String {
        val payload = if (hasUtf8Bom(bytes)) bytes.copyOfRange(3, bytes.size) else bytes
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(payload)).toString()
        } catch (_: CharacterCodingException) {
            String(payload, GBK)
        }
    }

    private fun hasUtf8Bom(bytes: ByteArray): Boolean =
        bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
}
