package cross.pda.nac.arqc

import cross.pda.codec.Hex
import cross.pda.crypto.Sm3
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf

/**
 * Tests for [SkAcDeriver] — the Common Session Key (SK_AC) derivation
 * that feeds ARPC generation.
 *
 * Two paths are exercised:
 *
 *  - [SkAcMode.Des]: classic EMV CCD 4.4 §A1.3 Common Session Key. The
 *    pre-image is `(ATC || 0x00*6) XOR FF...FF` style for the right half;
 *    each half is `3DES_ECB(IMK_AC, ...)` of an 8-byte derivation block.
 *    We don't pin a public KAT (EMV CCD test vectors are paywalled), so
 *    the assertions here are deterministic round-trips: same inputs →
 *    same SK_AC bytes, different ATCs → different SK_ACs.
 *
 *  - [SkAcMode.Sm3]: V11 GM path (CSU = 4). SK_AC is the first 16 bytes
 *    of `SM3(IMK_AC || PAN_BCD || PSN || ATC || extra)` per the V11
 *    `pda_algorithm.dll` reverse (`reports/05 §2.5` Step 3,
 *    `r12b == 4` branch). We pin the SK_AC against a hand-computed SM3
 *    digest of the exact same byte concatenation.
 */
class SkAcDeriverTest : StringSpec({

    val imkAc = Hex.decode("0123456789ABCDEFFEDCBA9876543210")
    val pan = "4761739001010119"
    val psn = 1
    val atc = 0x001A

    // -------------------- DES path --------------------

    "DES path: derive returns 16 bytes" {
        SkAcDeriver.derive(SkAcMode.Des, imkAc, pan, psn, atc).size shouldBe 16
    }

    "DES path: deterministic for the same inputs" {
        val a = SkAcDeriver.derive(SkAcMode.Des, imkAc, pan, psn, atc)
        val b = SkAcDeriver.derive(SkAcMode.Des, imkAc, pan, psn, atc)
        a shouldBe b
    }

    "DES path: distinct ATCs yield distinct SK_ACs" {
        val a = SkAcDeriver.derive(SkAcMode.Des, imkAc, pan, psn, atc)
        val b = SkAcDeriver.derive(SkAcMode.Des, imkAc, pan, psn, atc + 1)
        (a.contentEquals(b)) shouldBe false
    }

    "DES path: distinct UDKs yield distinct SK_ACs" {
        val otherImk = Hex.decode("00112233445566778899AABBCCDDEEFF")
        val a = SkAcDeriver.derive(SkAcMode.Des, imkAc, pan, psn, atc)
        val b = SkAcDeriver.derive(SkAcMode.Des, otherImk, pan, psn, atc)
        (a.contentEquals(b)) shouldBe false
    }

    "DES path: rejects IMK_AC that is not 16 bytes" {
        shouldThrow<IllegalArgumentException> {
            SkAcDeriver.derive(SkAcMode.Des, ByteArray(15), pan, psn, atc)
        }
    }

    // -------------------- SM3 path (V11 CSU = 4) --------------------

    "SM3 path: SK_AC equals the first 16 bytes of SM3(IMK || PAN_BCD || PSN || ATC || extra)" {
        val extra = Hex.decode("DEADBEEF")
        val skAc = SkAcDeriver.derive(SkAcMode.Sm3, imkAc, pan, psn, atc, extra)

        // Hand-compute the same pre-image: PAN as BCD (left-padded to even
        // length with '0'); PSN as 1 byte; ATC as 2 bytes big-endian.
        val panDigits = if (pan.length % 2 == 0) pan else "0$pan"
        val panBcd = ByteArray(panDigits.length / 2) { i ->
            val hi = panDigits[2 * i].digitToInt()
            val lo = panDigits[2 * i + 1].digitToInt()
            ((hi shl 4) or lo).toByte()
        }
        val psnByte = byteArrayOf(psn.toByte())
        val atcBytes = byteArrayOf(((atc ushr 8) and 0xFF).toByte(), (atc and 0xFF).toByte())
        val expected = Sm3.hash(imkAc + panBcd + psnByte + atcBytes + extra).copyOf(16)

        skAc shouldBe expected
        skAc.size shouldBe 16
    }

    "SM3 path: deterministic for the same inputs (no extra)" {
        val a = SkAcDeriver.derive(SkAcMode.Sm3, imkAc, pan, psn, atc)
        val b = SkAcDeriver.derive(SkAcMode.Sm3, imkAc, pan, psn, atc)
        a shouldBe b
    }

    "SM3 path: distinct ATCs yield distinct SK_ACs" {
        val a = SkAcDeriver.derive(SkAcMode.Sm3, imkAc, pan, psn, atc)
        val b = SkAcDeriver.derive(SkAcMode.Sm3, imkAc, pan, psn, atc + 1)
        (a.contentEquals(b)) shouldBe false
    }

    "SM3 path: extra TLV bytes change the resulting SK_AC" {
        val a = SkAcDeriver.derive(SkAcMode.Sm3, imkAc, pan, psn, atc, ByteArray(0))
        val b = SkAcDeriver.derive(SkAcMode.Sm3, imkAc, pan, psn, atc, byteArrayOf(0x01))
        (a.contentEquals(b)) shouldBe false
    }

    "SM3 path: rejects IMK_AC that is not 16 bytes" {
        shouldThrow<IllegalArgumentException> {
            SkAcDeriver.derive(SkAcMode.Sm3, ByteArray(15), pan, psn, atc)
        }
    }

    "SM3 path: rejects non-decimal PAN" {
        shouldThrow<IllegalArgumentException> {
            SkAcDeriver.derive(SkAcMode.Sm3, imkAc, "4111ABC", psn, atc)
        }
    }

    // -------------------- Mode dispatch sanity --------------------

    "Des and Sm3 modes are both subtypes of SkAcMode" {
        val des: SkAcMode = SkAcMode.Des
        val sm3: SkAcMode = SkAcMode.Sm3
        des.shouldBeInstanceOf<SkAcMode>()
        sm3.shouldBeInstanceOf<SkAcMode>()
        (des::class == sm3::class) shouldBe false
    }
})
