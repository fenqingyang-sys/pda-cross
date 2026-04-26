package cross.pda.nac.arqc

import cross.pda.crypto.CipherMode
import cross.pda.crypto.Padding
import cross.pda.crypto.Tdes

/**
 * EMV Issuer Authentication ARPC Method 1:
 *
 *   ARPC = Tdes_ECB(UDK, ARQC XOR pad8(ARC))
 *
 * Where pad8(ARC) right-pads the (raw) ARC bytes to 8 with 0x00.
 * Output is exactly 8 bytes; this is the value carried in EMV Tag 91
 * (Issuer Authentication Data).
 *
 * Method 2 (ARPC Response Code) is rarely used in the wild and is
 * deferred to a follow-up slice — see spec §10.
 */
object ArpcGenerator {

    fun generate(udk: ByteArray, arqc: ByteArray, arcBytes: ByteArray): ByteArray {
        require(udk.size == 16) { "UDK must be 16 bytes (2-key 3DES)" }
        require(arqc.size == 8) { "ARQC must be 8 bytes" }
        require(arcBytes.size in 1..8) { "ARC must be 1..8 bytes, got ${arcBytes.size}" }

        val padded = ByteArray(8)
        arcBytes.copyInto(padded, 0)
        val xored = ByteArray(8) { i -> (arqc[i].toInt() xor padded[i].toInt()).toByte() }
        return Tdes.encrypt(udk, xored, CipherMode.ECB, Padding.NO_PADDING)
    }
}
