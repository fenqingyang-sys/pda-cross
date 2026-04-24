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
 * `FIXED`  — the field is always [BitSpec.maxLength] long; no length prefix.
 * `LLVAR`  — 2-digit length prefix precedes the payload.
 * `LLLVAR` — 3-digit length prefix precedes the payload.
 */
enum class LengthType {
    FIXED,
    LLVAR,
    LLLVAR,
}

/**
 * How bytes on the wire encode the payload (for data) or the length
 * prefix (for LLVAR/LLLVAR).
 *
 * `BCD` packs two decimal digits per byte; `ASCII` is one character
 * per byte; `BINARY` is raw bytes.
 */
enum class Encoding { ASCII, BCD, BINARY }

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
) {
    init {
        require(maxLength > 0) { "maxLength must be positive, got $maxLength" }
        // BINARY only makes sense for data type B.
        if (dataEncoding == Encoding.BINARY) {
            require(dataType == DataType.B) {
                "BINARY encoding only valid for DataType.B, got $dataType"
            }
        }
        // The length prefix of a variable-length field itself uses a
        // decimal encoding (BCD or ASCII digits). BINARY for the prefix
        // would be non-standard; reject it.
        if (lengthType != LengthType.FIXED) {
            require(lengthEncoding != Encoding.BINARY) {
                "lengthEncoding=BINARY is not valid; use BCD or ASCII"
            }
        }
    }
}
