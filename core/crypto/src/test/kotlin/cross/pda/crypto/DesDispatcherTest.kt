package cross.pda.crypto

import cross.pda.codec.Hex
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Tests for [DesDispatcher] — the 6-mode dispatcher that mirrors V11's
 * `pda_algorithm.dll` `sub_1800023e0`:
 *
 *  - mode 1: 1-key (8B) DES encrypt
 *  - mode 2: 1-key (8B) DES decrypt
 *  - mode 3: 2-key (16B) 3DES encrypt (E-D-E)
 *  - mode 4: 2-key (16B) 3DES decrypt (D-E-D)
 *  - mode 5: 3-key (24B) 3DES encrypt
 *  - mode 6: 3-key (24B) 3DES decrypt
 *
 * Each mode operates on one 8-byte block (ECB / NO_PADDING) — the V11
 * helper is a pure block primitive; CBC / padding live one layer up.
 *
 * The KAT vectors below are derived from the existing [DesTest] /
 * [TdesTest] FIPS 81 / NIST SP 800-67 fixtures so a regression in
 * either underlying primitive is caught here too.
 */
@Suppress("DEPRECATION")
class DesDispatcherTest : StringSpec({

    val block = Hex.decode("4e6f772069732074") // 8 bytes — "Now is t"

    // ---- 1-key DES (modes 1 / 2) -------------------------------------------

    "mode 1 (1-key DES encrypt) round-trips with mode 2 (1-key DES decrypt)" {
        val key1 = Hex.decode("0123456789abcdef")
        val ct = DesDispatcher.process(DesDispatcher.Mode.DES_ENC_1KEY, key1, block)
        ct.size shouldBe 8
        // Cross-check: must equal the underlying DES.encrypt vector.
        ct shouldBe Des.encrypt(key1, block, CipherMode.ECB, Padding.NO_PADDING)
        // Round-trip via mode 2.
        DesDispatcher.process(DesDispatcher.Mode.DES_DEC_1KEY, key1, ct) shouldBe block
    }

    // ---- 2-key 3DES (modes 3 / 4) ------------------------------------------

    "mode 3 (2-key 3DES encrypt) round-trips with mode 4 (2-key 3DES decrypt)" {
        val key2 = Hex.decode("0123456789ABCDEFFEDCBA9876543210")
        val ct = DesDispatcher.process(DesDispatcher.Mode.TDES_EDE_2KEY, key2, block)
        ct.size shouldBe 8
        // 2-key 3DES must be byte-identical to Tdes (which auto-expands K1||K2 to K1||K2||K1).
        ct shouldBe Tdes.encrypt(key2, block, CipherMode.ECB, Padding.NO_PADDING)
        DesDispatcher.process(DesDispatcher.Mode.TDES_DED_2KEY, key2, ct) shouldBe block
    }

    // ---- 3-key 3DES (modes 5 / 6) ------------------------------------------

    "mode 5 (3-key 3DES encrypt) matches NIST SP 800-67 vector and round-trips with mode 6" {
        val key3 = Hex.decode(
            "0123456789ABCDEF" +
                "23456789ABCDEF01" +
                "456789ABCDEF0123",
        )
        val nistPlaintext = Hex.decode("5468652071756663") // "The quic"
        val nistCiphertext = Hex.decode("A826FD8CE53B855F")
        DesDispatcher.process(DesDispatcher.Mode.TDES_ENC_3KEY, key3, nistPlaintext) shouldBe nistCiphertext
        DesDispatcher.process(DesDispatcher.Mode.TDES_DEC_3KEY, key3, nistCiphertext) shouldBe nistPlaintext
    }

    // ---- Int-coded entry point ---------------------------------------------

    "process(Int) maps the legacy 1..6 codes to the right enum values" {
        val key1 = Hex.decode("0123456789abcdef")
        // mode 1 == enum DES_ENC_1KEY
        DesDispatcher.process(1, key1, block) shouldBe
            DesDispatcher.process(DesDispatcher.Mode.DES_ENC_1KEY, key1, block)
    }

    "process(Int) with an unknown mode code throws NoSuchElementException" {
        shouldThrow<NoSuchElementException> {
            DesDispatcher.process(99, ByteArray(8), ByteArray(8))
        }
    }

    // ---- Validation --------------------------------------------------------

    "rejects key whose length is invalid for the chosen primitive" {
        // mode 1 (DES) requires exactly 8 bytes — 16 must fail at the
        // underlying Des layer.
        shouldThrow<IllegalArgumentException> {
            DesDispatcher.process(DesDispatcher.Mode.DES_ENC_1KEY, ByteArray(16), block)
        }
        // 3DES modes accept either 16 or 24 bytes (Tdes auto-expands the
        // 16-byte 2-key form to K1||K2||K1). Anything else must fail.
        shouldThrow<IllegalArgumentException> {
            DesDispatcher.process(DesDispatcher.Mode.TDES_EDE_2KEY, ByteArray(8), block)
        }
        shouldThrow<IllegalArgumentException> {
            DesDispatcher.process(DesDispatcher.Mode.TDES_ENC_3KEY, ByteArray(7), block)
        }
    }

    "Mode.code values are stable 1..6 (V11 ABI alignment)" {
        DesDispatcher.Mode.DES_ENC_1KEY.code shouldBe 1
        DesDispatcher.Mode.DES_DEC_1KEY.code shouldBe 2
        DesDispatcher.Mode.TDES_EDE_2KEY.code shouldBe 3
        DesDispatcher.Mode.TDES_DED_2KEY.code shouldBe 4
        DesDispatcher.Mode.TDES_ENC_3KEY.code shouldBe 5
        DesDispatcher.Mode.TDES_DEC_3KEY.code shouldBe 6
    }
})
