package cross.pda.crypto

import cross.pda.codec.Hex
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * V11 byte-level KAT pinning for the X9.19 / X9.52 / CUP MAC family.
 *
 * Vectors come from `PDA_V11_outputs/reports/05_pda_algorithm_dll_reverse.md`
 * §2.4 — produced by emulating the real `pda_algorithm.dll` (Win64) via
 * unicorn, and therefore byte-identical to what the upstream PDA tool
 * outputs in its Mac Calculator dialog. These act as a regression net
 * around the three MAC implementations on this side of the rewrite.
 *
 * Inputs (shared by all four vectors):
 *   key  = 0123456789ABCDEF 23456789ABCDEF01                (16 bytes, 2-key 3DES)
 *   msg  = AABBCCDDEEFF1122 3344556677889900                (16 bytes = 2 DES blocks)
 *   IV   = 00 00 00 00 00 00 00 00                          (8 zero bytes — module default)
 *
 * Expected outputs:
 *   X9.19          = 8D 81 5C CE 7D E2 04 5C
 *   X9.52          = 72 D6 14 80 69 1A 68 9A
 *   CUP            = 87 E6 1A B0 D0 2A D4 99
 *   CUP + bcd2Asc  = "87E61AB0" (ASCII; first 4 raw MAC bytes uppercased to hex)
 *
 * The `bcd2Asc` form is what the original PDA UI displays in its Mac
 * Calculator dialog when the "Bcd2Asc" checkbox is ticked.
 */
class V11MacKatTest : StringSpec({

    val key = Hex.decode("0123456789ABCDEF23456789ABCDEF01")
    val msg = Hex.decode("AABBCCDDEEFF11223344556677889900")
    // IV defaults to all zeros in every MAC API in this module.

    "V11 KAT — X9.19 RetailMAC (2-key 3DES, mode=0)" {
        val mac = RetailMac.compute(key, msg, MacPadding.NONE)
        Hex.encode(mac, uppercase = true) shouldBe "8D815CCE7DE2045C"
    }

    "V11 KAT — X9.52 full-3DES CBC-MAC (mode=1)" {
        // X9.52 in V11 is "every block uses full 3DES with no final
        // E∘D∘E transform" — i.e. plain CBC-MAC under 2-key 3DES.
        val mac = CbcMac.compute(MacCipher.TDES, key, msg, MacPadding.NONE)
        Hex.encode(mac, uppercase = true) shouldBe "72D61480691A689A"
    }

    "V11 KAT — CUP MAC (mode=2, raw 8-byte tag)" {
        val mac = CupMac.compute(MacCipher.TDES, key, msg, MacPadding.NONE)
        Hex.encode(mac, uppercase = true) shouldBe "87E61AB0D02AD499"
    }

    "V11 KAT — CUP MAC with Bcd2Asc post-processing" {
        // Bcd2Asc returns the first blockSize/2 = 4 bytes as ASCII upper-hex,
        // matching the V11 PDA UI's compact display form for CUP MACs.
        val out = CupMac.compute(MacCipher.TDES, key, msg, MacPadding.NONE, bcd2Asc = true)
        String(out, Charsets.US_ASCII) shouldBe "87E61AB0"
    }
})
