package cross.pda.storage

import cross.pda.iso8583.Alignment
import cross.pda.iso8583.DataType
import cross.pda.iso8583.Encoding
import cross.pda.iso8583.LengthType

/**
 * Integer ↔ enum conversions for the `t_iso8583` numeric columns.
 *
 * Codes come from reports/08 in PDA_V10_outputs (`datatype`, `lenattr`,
 * `align`). One lossy conversion: `DataType.A`, `AN`, and `ANS` all map
 * to `datatype = 1`; round-tripping always collapses them back to
 * [DataType.ANS], which is the closest superset.
 *
 * [defaultDataEncoding] / [defaultLengthEncoding] supply the implicit
 * wire-encoding conventions the original PDA uses per `datatype`,
 * because `t_iso8583` does not store the encoding explicitly.
 */
internal object EnumMappers {

    // ---- datatype (1 = a/an/ans, 2 = b, 3 = n, 4 = z) ----------------------

    fun dataTypeToCode(t: DataType): Int = when (t) {
        DataType.A, DataType.AN, DataType.ANS -> 1
        DataType.B -> 2
        DataType.N -> 3
        DataType.Z -> 4
    }

    fun codeToDataType(code: Int): DataType = when (code) {
        1 -> DataType.ANS
        2 -> DataType.B
        3 -> DataType.N
        4 -> DataType.Z
        else -> throw IllegalArgumentException("unknown t_iso8583.datatype code: $code")
    }

    // ---- lenattr (1 = LL, 2 = LLL, 3 = Fixed, 4 = LLLL, 5 = LLLLL) ----------

    fun lengthTypeToCode(t: LengthType): Int = when (t) {
        LengthType.LLVAR -> 1
        LengthType.LLLVAR -> 2
        LengthType.FIXED -> 3
        LengthType.LLLLVAR -> 4
        LengthType.LLLLLVAR -> 5
    }

    fun codeToLengthType(code: Int): LengthType = when (code) {
        1 -> LengthType.LLVAR
        2 -> LengthType.LLLVAR
        3 -> LengthType.FIXED
        4 -> LengthType.LLLLVAR
        5 -> LengthType.LLLLLVAR
        else -> throw IllegalArgumentException("unknown t_iso8583.lenattr code: $code")
    }

    // ---- align (0 = Auto, 1 = Left, 2 = Right) ------------------------------

    fun alignmentToCode(a: Alignment): Int = when (a) {
        Alignment.AUTO -> 0
        Alignment.LEFT -> 1
        Alignment.RIGHT -> 2
    }

    fun codeToAlignment(code: Int): Alignment = when (code) {
        0 -> Alignment.AUTO
        1 -> Alignment.LEFT
        2 -> Alignment.RIGHT
        else -> throw IllegalArgumentException("unknown t_iso8583.align code: $code")
    }

    // ---- implicit wire encoding inferred from datatype ---------------------

    /** Data payload encoding per datatype code: ASCII for a/an/ans, BINARY for b, BCD for n/z. */
    fun defaultDataEncoding(code: Int): Encoding = when (code) {
        1 -> Encoding.ASCII
        2 -> Encoding.BINARY
        3, 4 -> Encoding.BCD
        else -> throw IllegalArgumentException("unknown datatype code: $code")
    }

    /**
     * Length-prefix encoding for legacy PDA `t_iso8583` profiles.
     *
     * The table stores only field datatype and lenattr; it has no per-field
     * length-prefix encoding column. The old PDA's ISO8583 hex/binary mode
     * packs LL/LLL length prefixes as BCD even when the payload datatype is
     * a/an/ans (payload remains ASCII). Keep that implicit rule here so
     * imported PDA profiles parse the same wire bytes as the original tool.
     */
    fun defaultLengthEncoding(code: Int): Encoding = when (code) {
        1, 2, 3, 4 -> Encoding.BCD
        else -> throw IllegalArgumentException("unknown datatype code: $code")
    }
}
