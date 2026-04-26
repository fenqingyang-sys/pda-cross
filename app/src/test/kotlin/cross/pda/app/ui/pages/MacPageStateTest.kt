package cross.pda.app.ui.pages

import cross.pda.codec.Hex
import cross.pda.crypto.CupMac
import cross.pda.crypto.MacCipher
import cross.pda.crypto.MacPadding
import cross.pda.crypto.XorMac
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.should
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.contain
import io.kotest.matchers.types.beInstanceOf

/**
 * Pure-logic tests for the Mac tab's state object. Each MAC mode is
 * pinned either to a NIST KAT (Phase 3b) or to a chain-of-trust call
 * through the `:core:crypto` primitives.
 */
class MacPageStateTest : StringSpec({

    // ---- Legacy PDA UI defaults -------------------------------------------

    "legacy PDA UI path zero-pads partial blocks by default" {
        val result = MacPageState.computeLegacyPda(
            macMode = MacPageState.Mode.XOR,
            cipher = MacCipher.DES,
            keyHex = "",
            ivHex = "",
            dataHex = "01020304050607",
        )
        result.getOrThrow() shouldBe "0102030405060700"
    }

    "legacy PDA UI path rejects 24-byte 3DES keys when X9.52 is off" {
        val result = MacPageState.computeLegacyPda(
            macMode = MacPageState.Mode.CBC,
            cipher = MacCipher.TDES,
            keyHex = "0123456789ABCDEFFEDCBA98765432100011223344556677",
            ivHex = "",
            dataHex = "0102030405060708",
            x952 = false,
        )
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!! should contain("X9.52")
    }

    "legacy PDA UI path requires a 24-byte 3DES key when X9.52 is on" {
        val result = MacPageState.computeLegacyPda(
            macMode = MacPageState.Mode.CBC,
            cipher = MacCipher.TDES,
            keyHex = "0123456789ABCDEFFEDCBA9876543210",
            ivHex = "",
            dataHex = "0102030405060708",
            x952 = true,
        )
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!! should contain("24-byte")
    }

    "legacy PDA UI path accepts a 24-byte 3DES key when X9.52 is on" {
        val result = MacPageState.computeLegacyPda(
            macMode = MacPageState.Mode.CBC,
            cipher = MacCipher.TDES,
            keyHex = "0123456789ABCDEFFEDCBA98765432100011223344556677",
            ivHex = "",
            dataHex = "0102030405060708",
            x952 = true,
        )
        result.isSuccess shouldBe true
        result.getOrThrow().length shouldBe 16
    }

    "MAC option tooltips explain the legacy checkboxes" {
        MacPageState.ICC_MAC_TOOLTIP should contain("0x80")
        MacPageState.ICC_MAC_TOOLTIP should contain("X9.19")
        MacPageState.X952_TOOLTIP should contain("24-byte")
        MacPageState.BCD2ASC_TOOLTIP should contain("CUP")
        MacPageState.BCD2ASC_TOOLTIP should contain("ASCII")
    }

    // ---- CBC-MAC ------------------------------------------------------------

    "CBC-MAC with AES matches the Phase 3b single-block AES KAT" {
        val result = MacPageState.compute(
            macMode = MacPageState.Mode.CBC,
            cipher = MacCipher.AES,
            keyHex = "2b7e151628aed2a6abf7158809cf4f3c",
            ivHex = "",
            dataHex = "6bc1bee22e409f96e93d7e117393172a",
            padding = MacPadding.NONE,
        )
        result.getOrThrow() shouldBe "3AD77BB40D7A3660A89ECAF32466EF97"
    }

    "CBC-MAC with DES matches the Phase 3b single-block DES KAT" {
        val result = MacPageState.compute(
            macMode = MacPageState.Mode.CBC,
            cipher = MacCipher.DES,
            keyHex = "0123456789abcdef",
            ivHex = "",
            dataHex = "4e6f772069732074",
            padding = MacPadding.NONE,
        )
        result.getOrThrow() shouldBe "3FA40E8A984D4815"
    }

    "CBC-MAC with blank IV defaults to a zero IV" {
        val blankIv = MacPageState.compute(
            macMode = MacPageState.Mode.CBC,
            cipher = MacCipher.AES,
            keyHex = "2b7e151628aed2a6abf7158809cf4f3c",
            ivHex = "",
            dataHex = "6bc1bee22e409f96e93d7e117393172a",
            padding = MacPadding.NONE,
        ).getOrThrow()
        val explicitZeroIv = MacPageState.compute(
            macMode = MacPageState.Mode.CBC,
            cipher = MacCipher.AES,
            keyHex = "2b7e151628aed2a6abf7158809cf4f3c",
            ivHex = "00000000000000000000000000000000",
            dataHex = "6bc1bee22e409f96e93d7e117393172a",
            padding = MacPadding.NONE,
        ).getOrThrow()
        blankIv shouldBe explicitZeroIv
    }

    "CBC-MAC accepts a user-supplied IV" {
        val blankIvResult = MacPageState.compute(
            macMode = MacPageState.Mode.CBC,
            cipher = MacCipher.AES,
            keyHex = "2b7e151628aed2a6abf7158809cf4f3c",
            ivHex = "",
            dataHex = "6bc1bee22e409f96e93d7e117393172a",
            padding = MacPadding.NONE,
        ).getOrThrow()
        val nonZeroIvResult = MacPageState.compute(
            macMode = MacPageState.Mode.CBC,
            cipher = MacCipher.AES,
            keyHex = "2b7e151628aed2a6abf7158809cf4f3c",
            ivHex = "000102030405060708090a0b0c0d0e0f",
            dataHex = "6bc1bee22e409f96e93d7e117393172a",
            padding = MacPadding.NONE,
        ).getOrThrow()
        (blankIvResult == nonZeroIvResult) shouldBe false
    }

    // ---- Fast MAC -----------------------------------------------------------

    "Fast MAC with AES matches the Phase 3b single-block AES KAT" {
        val result = MacPageState.compute(
            macMode = MacPageState.Mode.FAST,
            cipher = MacCipher.AES,
            keyHex = "2b7e151628aed2a6abf7158809cf4f3c",
            ivHex = "",
            dataHex = "6bc1bee22e409f96e93d7e117393172a",
            padding = MacPadding.NONE,
        )
        result.getOrThrow() shouldBe "3AD77BB40D7A3660A89ECAF32466EF97"
    }

    "Fast MAC ignores the IV field" {
        // IV is meaningless for Fast MAC and must be silently dropped even if
        // the user leaves a stale value in the IV input.
        val result = MacPageState.compute(
            macMode = MacPageState.Mode.FAST,
            cipher = MacCipher.AES,
            keyHex = "2b7e151628aed2a6abf7158809cf4f3c",
            ivHex = "deadbeefdeadbeefdeadbeefdeadbeef",
            dataHex = "6bc1bee22e409f96e93d7e117393172a",
            padding = MacPadding.NONE,
        )
        result.getOrThrow() shouldBe "3AD77BB40D7A3660A89ECAF32466EF97"
    }

    // ---- Pure XOR MAC -------------------------------------------------------

    "XOR mode matches the direct XorMac primitive for a single block" {
        val dataHex = "0102030405060708"
        val expected = Hex.encode(
            XorMac.compute(
                data = Hex.decode(dataHex),
                blockSize = MacCipher.DES.blockSize,
                padding = MacPadding.NONE,
                iv = null,
            ),
            uppercase = true,
        )
        val result = MacPageState.compute(
            macMode = MacPageState.Mode.XOR,
            cipher = MacCipher.DES,
            keyHex = "deadbeefdeadbeef", // garbage that must be ignored
            ivHex = "",
            dataHex = dataHex,
            padding = MacPadding.NONE,
        )
        result.getOrThrow() shouldBe expected
    }

    "XOR mode with an empty key hex succeeds (key field is never parsed)" {
        val result = MacPageState.compute(
            macMode = MacPageState.Mode.XOR,
            cipher = MacCipher.DES,
            keyHex = "",
            ivHex = "",
            dataHex = "0102030405060708",
            padding = MacPadding.NONE,
        )
        result.isSuccess shouldBe true
        result.getOrThrow() shouldBe "0102030405060708"
    }

    "XOR mode with garbage key hex also succeeds (non-hex chars in key are ignored)" {
        // Stronger than the empty-hex case — proves we don't call parseHex
        // on the key field at all for XOR mode.
        val result = MacPageState.compute(
            macMode = MacPageState.Mode.XOR,
            cipher = MacCipher.DES,
            keyHex = "zzzz-not-hex-at-all",
            ivHex = "",
            dataHex = "0102030405060708",
            padding = MacPadding.NONE,
        )
        result.isSuccess shouldBe true
    }

    "XOR mode with a non-zero IV differs from the zero-IV case" {
        val zeroIvResult = MacPageState.compute(
            macMode = MacPageState.Mode.XOR,
            cipher = MacCipher.DES,
            keyHex = "",
            ivHex = "",
            dataHex = "0102030405060708",
            padding = MacPadding.NONE,
        ).getOrThrow()
        val ivResult = MacPageState.compute(
            macMode = MacPageState.Mode.XOR,
            cipher = MacCipher.DES,
            keyHex = "",
            ivHex = "ff00ff00ff00ff00",
            dataHex = "0102030405060708",
            padding = MacPadding.NONE,
        ).getOrThrow()
        (zeroIvResult == ivResult) shouldBe false
    }

    // ---- CUP MAC ------------------------------------------------------------

    "CUP mode single-block matches the direct CupMac primitive" {
        val keyHex = "0123456789abcdef"
        val dataHex = "4e6f772069732074"
        val expected = Hex.encode(
            CupMac.compute(
                cipher = MacCipher.DES,
                key = Hex.decode(keyHex),
                data = Hex.decode(dataHex),
                padding = MacPadding.NONE,
                iv = null,
                bcd2Asc = false,
            ),
            uppercase = true,
        )
        val result = MacPageState.compute(
            macMode = MacPageState.Mode.CUP,
            cipher = MacCipher.DES,
            keyHex = keyHex,
            ivHex = "",
            dataHex = dataHex,
            padding = MacPadding.NONE,
        )
        result.getOrThrow() shouldBe expected
    }

    "CUP mode with bcd2Asc returns ASCII hex of the first half of the raw MAC" {
        val keyHex = "0123456789abcdef"
        val dataHex = "4e6f772069732074"
        val block = MacCipher.DES.blockSize
        val rawHex = MacPageState.compute(
            macMode = MacPageState.Mode.CUP,
            cipher = MacCipher.DES,
            keyHex = keyHex,
            ivHex = "",
            dataHex = dataHex,
            padding = MacPadding.NONE,
            bcd2Asc = false,
        ).getOrThrow()
        val bcdHex = MacPageState.compute(
            macMode = MacPageState.Mode.CUP,
            cipher = MacCipher.DES,
            keyHex = keyHex,
            ivHex = "",
            dataHex = dataHex,
            padding = MacPadding.NONE,
            bcd2Asc = true,
        ).getOrThrow()

        // bcd2Asc output is `block` bytes of ASCII → `block * 2` hex chars.
        bcdHex.length shouldBe block * 2

        // Expected: ASCII-uppercase-hex of the first block/2 bytes of the
        // raw MAC, then re-encoded as hex of those ASCII bytes.
        val raw = Hex.decode(rawHex)
        val asciiHalf = Hex.encode(raw.copyOfRange(0, block / 2), uppercase = true)
            .toByteArray(Charsets.US_ASCII)
        bcdHex shouldBe Hex.encode(asciiHalf, uppercase = true)
    }

    "CUP mode with bcd2Asc under SM4 returns 16 ASCII bytes" {
        // Sanity check that the bcd2Asc output-length rule scales with the
        // cipher block size: SM4 has block=16, so the output is 16 ASCII
        // bytes → 32 hex chars.
        val keyHex = "0123456789abcdef" + "fedcba9876543210"
        val dataHex = "00112233445566778899aabbccddeeff"
        val result = MacPageState.compute(
            macMode = MacPageState.Mode.CUP,
            cipher = MacCipher.SM4,
            keyHex = keyHex,
            ivHex = "",
            dataHex = dataHex,
            padding = MacPadding.NONE,
            bcd2Asc = true,
        )
        result.getOrThrow().length shouldBe MacCipher.SM4.blockSize * 2
    }

    // ---- X9.19 Retail MAC ---------------------------------------------------

    "X9.19 Retail MAC happy path returns an 8-byte hex string" {
        val result = MacPageState.compute(
            macMode = MacPageState.Mode.X9_19_RETAIL,
            cipher = MacCipher.DES, // ignored by X9.19, but UI still sends it
            keyHex = "0123456789abcdef" + "fedcba9876543210",
            ivHex = "",
            dataHex = "4e6f77206973207468652074696d6520666f7220616c6c20",
            padding = MacPadding.NONE,
        )
        // MAC is always 8 bytes → 16 hex chars.
        result.getOrThrow().length shouldBe 16
    }

    "X9.19 Retail MAC rejects a key whose length is not 8 or 16 or 24 bytes" {
        val result = MacPageState.compute(
            macMode = MacPageState.Mode.X9_19_RETAIL,
            cipher = MacCipher.DES,
            keyHex = "00112233445566", // 7 bytes
            ivHex = "",
            dataHex = "4e6f772069732074",
            padding = MacPadding.NONE,
        )
        result.isFailure shouldBe true
        // RetailMac error message mentions the accepted sizes.
        result.exceptionOrNull()!!.message!! should contain("8")
    }

    "X9.19 with iccMacPadding=true equals feeding data||0x80 with NONE padding when aligned" {
        // 7-byte input → data||0x80 is exactly one 8-byte DES block, so
        // MacPadding.NONE is valid for the "manual" form.
        val keyHex = "0123456789abcdef" + "fedcba9876543210"
        val dataHex = "00112233445566" // 7 bytes
        val extendedDataHex = dataHex + "80" // 8 bytes

        val viaIccFlag = MacPageState.compute(
            macMode = MacPageState.Mode.X9_19_RETAIL,
            cipher = MacCipher.DES,
            keyHex = keyHex,
            ivHex = "",
            dataHex = dataHex,
            padding = MacPadding.NONE,
            iccMacPadding = true,
        ).getOrThrow()
        val viaManualExtend = MacPageState.compute(
            macMode = MacPageState.Mode.X9_19_RETAIL,
            cipher = MacCipher.DES,
            keyHex = keyHex,
            ivHex = "",
            dataHex = extendedDataHex,
            padding = MacPadding.NONE,
            iccMacPadding = false,
        ).getOrThrow()
        viaIccFlag shouldBe viaManualExtend
    }

    // ---- Error surfaces -----------------------------------------------------

    "invalid hex in the key field surfaces a message mentioning 'key'" {
        val result = MacPageState.compute(
            macMode = MacPageState.Mode.CBC,
            cipher = MacCipher.AES,
            keyHex = "zz",
            ivHex = "",
            dataHex = "6bc1bee22e409f96e93d7e117393172a",
            padding = MacPadding.NONE,
        )
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!! should contain("key")
    }

    "invalid hex in the data field surfaces a message mentioning 'data'" {
        val result = MacPageState.compute(
            macMode = MacPageState.Mode.CBC,
            cipher = MacCipher.AES,
            keyHex = "2b7e151628aed2a6abf7158809cf4f3c",
            ivHex = "",
            dataHex = "zz",
            padding = MacPadding.NONE,
        )
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!!.lowercase() should contain("data")
    }

    "invalid hex in the IV field surfaces a message mentioning 'iv'" {
        val result = MacPageState.compute(
            macMode = MacPageState.Mode.CBC,
            cipher = MacCipher.AES,
            keyHex = "2b7e151628aed2a6abf7158809cf4f3c",
            ivHex = "zz",
            dataHex = "6bc1bee22e409f96e93d7e117393172a",
            padding = MacPadding.NONE,
        )
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!!.lowercase() should contain("iv")
    }

    "propagates a wrong-key-size error from the underlying cipher" {
        val result = MacPageState.compute(
            macMode = MacPageState.Mode.CBC,
            cipher = MacCipher.AES,
            keyHex = "0011223344", // 5 bytes
            ivHex = "",
            dataHex = "6bc1bee22e409f96e93d7e117393172a",
            padding = MacPadding.NONE,
        )
        result.isFailure shouldBe true
        result.exceptionOrNull() should beInstanceOf<IllegalArgumentException>()
    }
})
