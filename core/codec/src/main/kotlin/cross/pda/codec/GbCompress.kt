package cross.pda.codec

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * GBK + Deflate + Base64 codec used by V11's Base64 page "GB compress" /
 * "GB decompress" buttons.
 *
 * Pipeline:
 *  * compress: `text → GBK bytes → Deflate (zlib) → Base64 (standard)`
 *  * decompress: `Base64 → Inflate → GBK decode → text`
 *
 * The Deflate variant matches `java.util.zip.Deflater` defaults (zlib
 * wrapper, default compression), which is what the legacy implementation
 * relies on (`zlib.dll` `compress2` with default level).
 *
 * Validation:
 *  * decompress fails fast with [IllegalArgumentException] when the
 *    Base64 is invalid OR the inflated stream is not valid Deflate data.
 *  * the empty string is a valid input on both sides.
 */
object GbCompress {

    private val GBK: Charset = Charset.forName("GBK")
    private const val INFLATE_BUFFER: Int = 1024

    fun compressGbkBase64(text: String): String {
        val raw = encodeGbk(text)
        val deflated = deflate(raw)
        return Base64Codec.encode(deflated)
    }

    fun decompressGbkBase64(b64: String): String {
        val deflated = Base64Codec.decode(b64)
        val raw = try {
            inflate(deflated)
        } catch (ex: DataFormatException) {
            // Surface invalid Deflate streams as the same exception family
            // we already use for invalid Base64, so callers handle them
            // uniformly at the page boundary.
            throw IllegalArgumentException("invalid Deflate stream: ${ex.message}", ex)
        }
        return decodeGbk(raw)
    }

    private fun encodeGbk(text: String): ByteArray = try {
        val encoded = GBK.newEncoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .encode(CharBuffer.wrap(text))
        ByteArray(encoded.remaining()).also { encoded.get(it) }
    } catch (e: CharacterCodingException) {
        throw IllegalArgumentException("text is not representable in GBK: ${e.message}", e)
    }

    private fun decodeGbk(bytes: ByteArray): String = try {
        GBK.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (e: CharacterCodingException) {
        throw IllegalArgumentException("invalid GBK byte sequence: ${e.message}", e)
    }

    private fun deflate(input: ByteArray): ByteArray {
        val deflater = Deflater()
        return try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream(input.size.coerceAtLeast(16))
            val buffer = ByteArray(INFLATE_BUFFER)
            while (!deflater.finished()) {
                val n = deflater.deflate(buffer)
                if (n == 0) break
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun inflate(input: ByteArray): ByteArray {
        val inflater = Inflater()
        return try {
            inflater.setInput(input)
            val out = ByteArrayOutputStream(input.size * 2)
            val buffer = ByteArray(INFLATE_BUFFER)
            while (true) {
                val n = inflater.inflate(buffer)
                if (n > 0) {
                    out.write(buffer, 0, n)
                    continue
                }
                // n == 0: either we've consumed the whole stream cleanly,
                // or the input is truncated / corrupt.
                if (inflater.finished()) break
                if (inflater.needsInput() || inflater.needsDictionary()) {
                    throw DataFormatException("truncated or dictionary-required Deflate stream")
                }
                break
            }
            out.toByteArray()
        } finally {
            inflater.end()
        }
    }
}
