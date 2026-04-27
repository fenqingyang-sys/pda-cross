package cross.pda.nac.arqc.oracle

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain

/**
 * Self-consistency tripwire for [ArqcReferenceImpl].
 *
 * The oracle is already cross-checked against the production impl in
 * [cross.pda.nac.arqc.UdkDeriverTest], [cross.pda.nac.arqc.ArqcEngineImplTest]
 * and [cross.pda.nac.arqc.ArpcGeneratorTest]; if either the oracle or the
 * production code drifts, those tests break first.
 *
 * These tests exist to:
 *   1. Lock in the oracle's *own* outputs against accidental refactor.
 *      A change to padding, block size, or key expansion in the oracle
 *      breaks these tests *and* the cross-checks at the same time —
 *      revealing that the oracle was the side that drifted (otherwise
 *      both sides could "agree on a wrong answer" if both were edited
 *      together).
 *   2. Document the oracle's expected behaviour with concrete vectors
 *      that a maintainer can paste into a third-party TDES calculator
 *      to spot-check.
 *
 * The pinned hex values were captured the first time these tests ran.
 * If any of them changes, treat it as a deliberate semantic change —
 * audit the diff and update the pin together with the oracle.
 */
class ArqcReferenceImplTest : StringSpec({

    // Stable test inputs — chosen so a maintainer can recompute by hand
    // against EMV Book 2 §8.1.1 + ISO/IEC 9797-1 method 2 padding.
    val mdk = ByteArray(16) { 0x11.toByte() }
    val pan = "4111111111111111" // 16-digit PAN
    val psn = "01"
    val udkPin = "BE20EFB53179CBE1DF21BCFF4D55FA4C"
    // ^ Visa CVN10 / Method A UDK derived from the inputs above
    //   (UDK_L || UDK_R, 16 bytes). Captured by running this oracle
    //   against the inputs once and pinning the output verbatim.

    "deriveUdk produces 16 bytes" {
        ArqcReferenceImpl.deriveUdk(mdk, pan, psn).size shouldBe 16
    }

    "deriveUdk is deterministic for the same inputs" {
        val a = ArqcReferenceImpl.deriveUdk(mdk, pan, psn)
        val b = ArqcReferenceImpl.deriveUdk(mdk, pan, psn)
        a.toHex() shouldBe b.toHex()
    }

    "deriveUdk pinned vector for MDK=0x11*16, PAN=4111…1111, PSN=01" {
        ArqcReferenceImpl.deriveUdk(mdk, pan, psn).toHex() shouldBe udkPin
    }

    "deriveUdk rejects an MDK that is not 16 bytes" {
        val ex = shouldThrow<IllegalArgumentException> {
            ArqcReferenceImpl.deriveUdk(ByteArray(8), pan, psn)
        }
        ex.message shouldContain "MDK must be 16 bytes"
    }

    "deriveUdk rejects non-decimal PAN" {
        shouldThrow<IllegalArgumentException> {
            ArqcReferenceImpl.deriveUdk(mdk, "ABCDEF1234567890", psn)
        }
    }

    "computeArqc produces 8 bytes" {
        val udk = ArqcReferenceImpl.deriveUdk(mdk, pan, psn)
        val cdol1 = ByteArray(16) { it.toByte() } // 0x00..0x0F
        ArqcReferenceImpl.computeArqc(udk, cdol1).size shouldBe 8
    }

    "computeArqc pinned vector for UDK=pin, CDOL1=0x00..0x0F" {
        val udk = ArqcReferenceImpl.deriveUdk(mdk, pan, psn)
        val cdol1 = ByteArray(16) { it.toByte() }
        ArqcReferenceImpl.computeArqc(udk, cdol1).toHex() shouldBe "69F6A98B09EF2441"
    }

    "computeArqc rejects a UDK that is not 16 bytes" {
        shouldThrow<IllegalArgumentException> {
            ArqcReferenceImpl.computeArqc(ByteArray(8), ByteArray(16))
        }
    }

    "computeArqc applies ISO 9797-1 method 2 padding (single 0x80 + zero fill)" {
        // Different inputs that would collide without the 0x80 marker.
        val udk = ArqcReferenceImpl.deriveUdk(mdk, pan, psn)
        val a = ArqcReferenceImpl.computeArqc(udk, ByteArray(7) { 0x00 })
        val b = ArqcReferenceImpl.computeArqc(udk, ByteArray(8) { 0x00 })
        a.toHex() shouldNotBe b.toHex() // padding distinguishes the two
    }

    "generateArpcMethod1 produces 8 bytes" {
        val udk = ArqcReferenceImpl.deriveUdk(mdk, pan, psn)
        val arqc = ArqcReferenceImpl.computeArqc(udk, ByteArray(16) { it.toByte() })
        ArqcReferenceImpl.generateArpcMethod1(udk, arqc, byteArrayOf(0x00, 0x00)).size shouldBe 8
    }

    "generateArpcMethod1 pinned vector for ARC=0x0000" {
        val udk = ArqcReferenceImpl.deriveUdk(mdk, pan, psn)
        val arqc = ArqcReferenceImpl.computeArqc(udk, ByteArray(16) { it.toByte() })
        val arpc = ArqcReferenceImpl.generateArpcMethod1(udk, arqc, byteArrayOf(0x00, 0x00))
        arpc.toHex() shouldBe "45BC1D5BBF24A408"
    }

    "generateArpcMethod1 rejects ARQC that is not 8 bytes" {
        val udk = ArqcReferenceImpl.deriveUdk(mdk, pan, psn)
        shouldThrow<IllegalArgumentException> {
            ArqcReferenceImpl.generateArpcMethod1(udk, ByteArray(7), byteArrayOf(0x00))
        }
    }

    "generateArpcMethod1 rejects ARC outside 1..8 bytes" {
        val udk = ArqcReferenceImpl.deriveUdk(mdk, pan, psn)
        val arqc = ByteArray(8)
        shouldThrow<IllegalArgumentException> {
            ArqcReferenceImpl.generateArpcMethod1(udk, arqc, ByteArray(0))
        }
        shouldThrow<IllegalArgumentException> {
            ArqcReferenceImpl.generateArpcMethod1(udk, arqc, ByteArray(9))
        }
    }
})

private fun ByteArray.toHex(): String =
    joinToString("") { "%02X".format(it.toInt() and 0xFF) }
