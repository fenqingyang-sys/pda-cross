package cross.pda.app.ui.pages

import cross.pda.crypto.MacCipher
import cross.pda.crypto.MacPadding
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.should
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.contain
import io.kotest.matchers.types.beInstanceOf

/**
 * Pure-logic tests for the Mac tab's state object. Each MAC mode is
 * pinned to a Phase 3b vector to prove the dispatch is correct.
 */
class MacPageStateTest : StringSpec({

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

    // ---- XOR-MAC ------------------------------------------------------------

    "XOR-MAC with AES matches the Phase 3b single-block AES KAT" {
        val result = MacPageState.compute(
            macMode = MacPageState.Mode.XOR,
            cipher = MacCipher.AES,
            keyHex = "2b7e151628aed2a6abf7158809cf4f3c",
            ivHex = "",
            dataHex = "6bc1bee22e409f96e93d7e117393172a",
            padding = MacPadding.NONE,
        )
        result.getOrThrow() shouldBe "3AD77BB40D7A3660A89ECAF32466EF97"
    }

    "XOR-MAC ignores the IV field" {
        // IV is meaningless for XOR-MAC and must be silently dropped even if
        // the user leaves a stale value in the IV input.
        val result = MacPageState.compute(
            macMode = MacPageState.Mode.XOR,
            cipher = MacCipher.AES,
            keyHex = "2b7e151628aed2a6abf7158809cf4f3c",
            ivHex = "deadbeefdeadbeefdeadbeefdeadbeef",
            dataHex = "6bc1bee22e409f96e93d7e117393172a",
            padding = MacPadding.NONE,
        )
        result.getOrThrow() shouldBe "3AD77BB40D7A3660A89ECAF32466EF97"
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

    "X9.19 Retail MAC rejects a key whose length is not 16 bytes" {
        val result = MacPageState.compute(
            macMode = MacPageState.Mode.X9_19_RETAIL,
            cipher = MacCipher.DES,
            keyHex = "0123456789abcdef", // 8 bytes
            ivHex = "",
            dataHex = "4e6f772069732074",
            padding = MacPadding.NONE,
        )
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!! should contain("16 bytes")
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
