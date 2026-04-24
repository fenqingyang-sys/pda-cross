package cross.pda.codec

import java.util.Base64

/**
 * Base64 codec with optional URL-safe alphabet.
 *
 * Encode: standard alphabet with `=` padding by default. When [encode]
 * is called with `urlSafe = true`, uses `-_` and drops padding.
 *
 * Decode accepts both alphabets, ignores whitespace, and auto-repairs
 * missing `=` padding. Unknown characters raise [IllegalArgumentException]
 * (via JDK's strict [Base64.getDecoder]) — a key difference from the
 * lenient MIME decoder which silently skips unknown bytes.
 */
object Base64Codec {

    fun encode(bytes: ByteArray, urlSafe: Boolean = false): String {
        val encoder = if (urlSafe) {
            Base64.getUrlEncoder().withoutPadding()
        } else {
            Base64.getEncoder()
        }
        return encoder.encodeToString(bytes)
    }

    fun decode(text: String): ByteArray {
        val normalized = buildString(text.length) {
            for (c in text) {
                if (c.isWhitespace()) continue
                append(
                    when (c) {
                        '-' -> '+'
                        '_' -> '/'
                        else -> c
                    },
                )
            }
        }
        val padded = when (normalized.length % 4) {
            0 -> normalized
            2 -> "$normalized=="
            3 -> "$normalized="
            else -> throw IllegalArgumentException(
                "invalid Base64 length ${normalized.length} after stripping whitespace",
            )
        }
        return Base64.getDecoder().decode(padded)
    }
}
