package cross.pda.app.ui.pages

import cross.pda.iso8583.BitSpec
import cross.pda.iso8583.DataType
import cross.pda.iso8583.Encoding
import cross.pda.iso8583.LengthType

/**
 * A tiny default BitSpec dictionary for the offline Nac tab.
 *
 * Covers exactly the fields shown in the reverse-engineered Dialog 134
 * screenshot (MTI 0810 + bits 3, 12, 13, 24, 41), so that pasting the
 * demo hex into the Recv area decodes to the layout in the screenshot
 * without any user configuration. Phase 4d will replace this with the
 * Field Definition Editor; Phase 6 adds SQLite persistence behind it.
 *
 * Field mapping follows ISO 8583:1987 conventions as used by UnionPay /
 * PBOC hosts for the bits present:
 *   3  Processing code          (N 6, BCD)
 *   12 Local transaction time   (N 6, BCD, hhmmss)
 *   13 Local transaction date   (N 4, BCD, MMDD)
 *   24 Function code / NII      (N 3, BCD)
 *   41 Card acceptor terminal   (AN 8, ASCII)
 */
object DefaultIso8583Specs {

    val specs: Map<Int, BitSpec> = linkedMapOf(
        3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
        12 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
        13 to BitSpec(DataType.N, LengthType.FIXED, 4, Encoding.BCD),
        24 to BitSpec(DataType.N, LengthType.FIXED, 3, Encoding.BCD),
        41 to BitSpec(DataType.AN, LengthType.FIXED, 8, Encoding.ASCII),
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
