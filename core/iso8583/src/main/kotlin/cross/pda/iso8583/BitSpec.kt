package cross.pda.iso8583

/**
 * Data type of an ISO 8583 field per the standard "format" column.
 *
 * `N`   = numeric digits (0..9)
 * `A`   = alphabetic (A..Z, a..z)
 * `AN`  = alphanumeric
 * `ANS` = alphanumeric + special / any printable ASCII
 * `B`   = raw binary
 * `Z`   = track data (digits plus field separators)
 */
enum class DataType { N, A, AN, ANS, B, Z }

/**
 * How the length of a field is represented on the wire.
 *
 * `FIXED`    — the field is always [BitSpec.maxLength] long; no length prefix.
 * `LLVAR`    — 2-digit length prefix  (0..99).
 * `LLLVAR`   — 3-digit length prefix  (0..999).
 * `LLLLVAR`  — 4-digit length prefix  (0..9999).
 * `LLLLLVAR` — 5-digit length prefix  (0..99999).
 *
 * `LLLLVAR` / `LLLLLVAR` match PDA's `t_iso8583.lenattr = 4` / `5`
 * (see reports/08); the first three cover the ISO 8583:1987/1993 standard
 * variable-length fields.
 */
enum class LengthType {
    FIXED,
    LLVAR,
    LLLVAR,
    LLLLVAR,
    LLLLLVAR,
}

/**
 * How a fixed-length field's content is aligned within its maxLength
 * when the caller supplies fewer units than [BitSpec.maxLength].
 *
 * `AUTO`  — let the packer use the data-type default; for now this is
 *           the only supported behaviour and callers must supply
 *           exact-length values (the packer enforces it). `LEFT` and
 *           `RIGHT` are currently metadata only — Phase 4c+ adds
 *           alignment-driven padding in the packer.
 * `LEFT`  — content at the low-index end; padding fills the tail.
 * `RIGHT` — content at the high-index end; padding fills the head.
 *
 * Maps 1:1 to `t_iso8583.align` (0=Auto, 1=Left, 2=Right).
 */
enum class Alignment { AUTO, LEFT, RIGHT }

/**
 * How bytes on the wire encode the payload (for data) or the length
 * prefix (for LLVAR/LLLVAR).
 *
 * `BCD` packs two decimal digits per byte; `ASCII` is one character
 * per byte; `BINARY` is raw bytes; `ASCII_HEX` renders a value as
 * uppercase ASCII hex characters, one nibble per character.
 *
 * `ASCII_HEX` is only valid as a `lengthEncoding` (it mirrors PDA's
 * `NacFmt mode 1` length-prefix layout — e.g. LLVAR=2 chars, LLLVAR=3
 * chars, LLLLVAR=4 chars, LLLLLVAR=5 chars). Using it as a
 * `dataEncoding` is rejected by [BitSpec].
 */
enum class Encoding { ASCII, BCD, BINARY, ASCII_HEX }

/**
 * Per-bit encoding spec.
 *
 * [maxLength] is expressed in the natural unit of [dataType]:
 *  - `N` / `Z`: digit count
 *  - `A` / `AN` / `ANS`: character count (= byte count under ASCII)
 *  - `B`: byte count
 *
 * [dataEncoding] controls how the payload goes on the wire.
 * [lengthEncoding] controls how the LLVAR / LLLVAR prefix goes on
 * the wire; it is ignored when [lengthType] is [LengthType.FIXED].
 */
data class BitSpec(
    val dataType: DataType,
    val lengthType: LengthType,
    val maxLength: Int,
    val dataEncoding: Encoding,
    val lengthEncoding: Encoding = Encoding.BCD,
    /** Display name for the field (e.g. "Pan", "ProcCode"). UI / logs only; ignored by the wire codec. */
    val name: String = "",
    /** Alignment mode; currently metadata only — see [Alignment] for semantics. */
    val alignment: Alignment = Alignment.AUTO,
    /**
     * Padding character(s), stored as a short ASCII/hex string. Mirrors
     * `t_iso8583.padding` (TEXT, max ~2 chars). Metadata only for now;
     * Phase 4c+ interprets it when `alignment != AUTO`.
     */
    val padding: String = "",
) {
    init {
        require(maxLength > 0) { "maxLength must be positive, got $maxLength" }
        // BINARY only makes sense for data type B.
        if (dataEncoding == Encoding.BINARY) {
            require(dataType == DataType.B) {
                "BINARY encoding only valid for DataType.B, got $dataType"
            }
        }
        // ASCII_HEX is a length-prefix-only encoding (PDA NacFmt mode 1);
        // it is never a payload encoding because the natural payload form
        // for every DataType already has a defined wire encoding.
        require(dataEncoding != Encoding.ASCII_HEX) {
            "ASCII_HEX is only valid as a lengthEncoding, not a dataEncoding"
        }
        // BINARY length encoding widths (big-endian raw bytes):
        //   LLVAR    -> 1 byte  (0..255)
        //   LLLVAR   -> 2 bytes (0..65535)
        //   LLLLVAR  -> 2 bytes (0..65535) — wider than the 9999 max, no overflow risk
        //   LLLLLVAR -> 3 bytes (0..16777215) — covers the 99999 max with margin
        // PDA itself never emits BINARY length for the wider prefixes, but the
        // codec accepts them so a third-party host that does (or a future
        // PDA build that adopts it) round-trips correctly.
    }
}
