package cross.pda.app.ui.pages

import cross.pda.iso8583.BitSpec
import cross.pda.iso8583.DataType
import cross.pda.iso8583.Encoding
import cross.pda.iso8583.LengthType

/**
 * A tiny default BitSpec dictionary for the offline Nac tab.
 *
 * Covers the fields shown in the reverse-engineered Dialog 134 NAC
 * screenshots, including the longer online-response sample with TPDU,
 * response code, EMV data, custom private field 57 and MAC.
 *
 * Field mapping follows ISO 8583:1987 conventions as used by UnionPay /
 * PBOC hosts for the bits present:
 *   3  Processing code          (N 6, BCD)
 *   12 Local transaction time   (N 6, BCD, hhmmss)
 *   13 Local transaction date   (N 4, BCD, MMDD)
 *   24 Function code / NII      (N 3, BCD)
 *   41 Card acceptor terminal   (AN 8, ASCII)
 *   54 Additional amounts       (legacy fixed private payload in sample)
 *   55 ICC/EMV data             (B ..999, BCD length)
 *   57 Private data             (ANS ..999, BCD length)
 *   64 MAC                      (B 8)
 */
object DefaultIso8583Specs {

    val specs: Map<Int, BitSpec> = linkedMapOf(
        3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
        4 to BitSpec(DataType.N, LengthType.FIXED, 12, Encoding.BCD),
        11 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
        12 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
        13 to BitSpec(DataType.N, LengthType.FIXED, 4, Encoding.BCD),
        24 to BitSpec(DataType.N, LengthType.FIXED, 3, Encoding.BCD),
        37 to BitSpec(DataType.AN, LengthType.FIXED, 12, Encoding.ASCII),
        38 to BitSpec(DataType.AN, LengthType.FIXED, 6, Encoding.ASCII),
        39 to BitSpec(DataType.AN, LengthType.FIXED, 2, Encoding.ASCII),
        41 to BitSpec(DataType.AN, LengthType.FIXED, 8, Encoding.ASCII),
        54 to BitSpec(DataType.B, LengthType.FIXED, 23, Encoding.BINARY),
        55 to BitSpec(DataType.B, LengthType.LLLVAR, 999, Encoding.BINARY, Encoding.BCD),
        57 to BitSpec(DataType.B, LengthType.FIXED, 86, Encoding.BINARY),
        64 to BitSpec(DataType.B, LengthType.FIXED, 8, Encoding.BINARY),
    )

    /** The exact screenshot wire bytes, used as the Recv sample value. */
    const val SAMPLE_RECV_HEX: String =
        "0810" +
            "2018010000800000" +
            "010000" +
            "075903" +
            "0424" +
            "111F" +
            "3730303134303930"
}
