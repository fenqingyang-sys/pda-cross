package cross.pda.codec

/**
 * Binary-Coded Decimal (BCD) packed codec.
 *
 * Each byte packs two decimal nibbles (e.g. `"12"` → `0x12`).
 *
 * **Encoding pad convention**: odd-length digit strings are padded with the
 * hex nibble `F`. Default is right-padding, matching ISO 8583 track-data
 * (e.g. Track 2 PAN of odd length uses trailing `F`). Left-padding is
 * available via `padOnRight = false`.
 *
 * **Decoding ambiguity warning**: [decode] without an explicit digit count
 * cannot tell a legitimate terminal `0` in a 2-digit field from a padded
 * odd-length field — both look the same at the byte level only if `F` is
 * the pad nibble. The byte-level ambiguity is different: two bytes `0x12
 * 0x3F` is the packed form of `"123"` with right-padding AND it is never
 * produced by encoding `"123F"` (because `F` is not a decimal digit). So the
 * ambiguity is only about pad *presence*, not pad *value*. When the field
 * width is known up-front (TLV length, ISO 8583 fixed field), prefer the
 * [decode] overload that takes an explicit `digits` count.
 */
object Bcd {

    fun encode(digits: String, padOnRight: Boolean = true): ByteArray {
        require(digits.all { it in '0'..'9' }) {
            "BCD input must contain only decimal digits: '$digits'"
        }
        val padded = when {
            digits.length % 2 == 0 -> digits
            padOnRight -> digits + "F"
            else -> "F" + digits
        }
        return Hex.decode(padded)
    }

    /**
     * PDA-compatible BCD encoder that accepts the full nibble character
     * set produced by `Iso8583Unpacker.decodeZTrack2Payload`:
     *
     *  - `'0'..'9'` → nibbles `0..9`
     *  - `'A'..'F'` (and lowercase) → nibbles `0xA..0xF`
     *  - `'='` → nibble `0xD` (Track 2 field separator, ISO 4909)
     *
     * Use only for N/Z + BCD packing where the value may have round-tripped
     * through a Track 2 decoding step. Numeric callers that want strict
     * digit-only validation should keep using [encode]. Lowercase a-f is
     * normalised to uppercase before hex decoding.
     */
    fun encodeLenient(digits: String, padOnRight: Boolean = true): ByteArray {
        val translated = buildString(digits.length) {
            for (c in digits) {
                val mapped = when (c) {
                    in '0'..'9', in 'A'..'F' -> c
                    in 'a'..'f' -> c.uppercaseChar()
                    '=' -> 'D'
                    else -> throw IllegalArgumentException(
                        "BCD lenient input must contain only 0-9, A-F, a-f, or '=': '$digits'"
                    )
                }
                append(mapped)
            }
        }
        val padded = when {
            translated.length % 2 == 0 -> translated
            padOnRight -> translated + "F"
            else -> "F" + translated
        }
        return Hex.decode(padded)
    }

    /**
     * Decode BCD bytes, stripping leading or trailing `F` nibbles.
     *
     * After stripping padding, every remaining nibble must be 0-9 — otherwise
     * the input was not valid BCD and this throws. Prefer the overload with
     * an explicit `digits` count when the field width is known.
     */
    fun decode(bytes: ByteArray, padOnRight: Boolean = true): String {
        val hex = Hex.encode(bytes)
        val trimmed = if (padOnRight) hex.trimEnd('F') else hex.trimStart('F')
        require(trimmed.all { it in '0'..'9' }) {
            "non-decimal nibble in BCD (after stripping 'F' padding): '$hex'"
        }
        return trimmed
    }

    /**
     * Decode a fixed-width BCD field. Takes the leading `digits` nibbles when
     * `padOnRight=true` (i.e. padding is at the tail) or the trailing `digits`
     * nibbles when `padOnRight=false`. All nibbles in the window must be 0-9.
     */
    fun decode(bytes: ByteArray, digits: Int, padOnRight: Boolean = true): String {
        require(digits >= 0) { "digits must be non-negative, was $digits" }
        val hex = Hex.encode(bytes)
        require(hex.length >= digits) {
            "byte array too short for $digits digits: got ${bytes.size} bytes (${hex.length} nibbles)"
        }
        val window = if (padOnRight) hex.take(digits) else hex.takeLast(digits)
        val discarded = if (padOnRight) hex.drop(digits) else hex.dropLast(digits)
        require(discarded.all { it == 'F' || it == '0' }) {
            "non-padding nibble in discarded BCD padding '$discarded' of full hex '$hex'"
        }
        require(window.all { it in '0'..'9' }) {
            "non-decimal nibble in BCD window '$window' of full hex '$hex'"
        }
        return window
    }

    /**
     * Pack [digits] into a fixed-width BCD field of [totalDigits] decimal digits,
     * zero-padded on the left. [totalDigits] must be positive and even.
     */
    fun encodeFixed(digits: String, totalDigits: Int): ByteArray {
        require(totalDigits > 0) { "totalDigits must be positive, was $totalDigits" }
        require(totalDigits % 2 == 0) { "totalDigits must be even, was $totalDigits" }
        require(digits.length <= totalDigits) {
            "digits '$digits' longer than totalDigits $totalDigits"
        }
        require(digits.all { it in '0'..'9' }) {
            "BCD input must contain only decimal digits: '$digits'"
        }
        val padded = digits.padStart(totalDigits, '0')
        return Hex.decode(padded)
    }
}
