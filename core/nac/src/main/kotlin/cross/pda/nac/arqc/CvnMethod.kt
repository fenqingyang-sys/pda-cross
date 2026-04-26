package cross.pda.nac.arqc

/**
 * Cryptogram Version Number — drives both UDK derivation and ARQC
 * computation. Only Visa CVN10 ("Method A") is supported in this slice;
 * MC CVN16 / Amex / etc. are stubs awaiting follow-up work.
 */
enum class CvnMethod {
    /**
     * Visa CVN 10, a.k.a. Method A:
     *   UDK_left  = Tdes_ECB(MDK, X)
     *   UDK_right = Tdes_ECB(MDK, X XOR FF...FF)
     * where X = BCD(last 16 digits of (PAN || PSN), left-padded with '0').
     * ARQC = X9.19 RetailMAC(UDK, CDOL1_data, ISO9797 method 2 padding).
     */
    VISA_CVN10
}
