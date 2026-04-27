package cross.pda.nac

/**
 * Encoding of the outer length prefix on a NAC frame.
 *
 * Mirrors the receive/send options in reports/12 §4 ("BCD Len / Ascii /
 * Hex / No Len"). The NAC tab's "外层 length" is always one of these
 * four shapes.
 *
 *  - [NONE]   no length prefix; payload starts at byte 0 after header (if any).
 *  - [BCD]    2 bytes, 4 packed decimal digits, big-endian. Max length = 9999.
 *  - [ASCII]  4 bytes, ASCII decimal digits (e.g. `"0123"`). Max length = 9999.
 *  - [BINARY] 2 bytes, raw big-endian unsigned integer. Max length = 65535.
 *             Maps to PDA's implicit all-unchecked outer-length default.
 */
enum class LengthFormat { NONE, BCD, ASCII, BINARY }
