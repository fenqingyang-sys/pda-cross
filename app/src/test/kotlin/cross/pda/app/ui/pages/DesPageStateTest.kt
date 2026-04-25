package cross.pda.app.ui.pages

import cross.pda.codec.Hex
import cross.pda.crypto.CipherMode
import cross.pda.crypto.Padding
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.should
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.contain
import io.kotest.matchers.string.startWith
import io.kotest.matchers.types.beInstanceOf
import io.kotest.core.spec.style.StringSpec

/**
 * Pure-logic tests for the Des tab's state object. No Compose runtime is
 * involved — the Composable simply forwards UI input strings to
 * [DesPageState] and renders the resulting [Result].
 */
class DesPageStateTest : StringSpec({

    // ---- Happy path: each algorithm pinned to its Phase 3a KAT -------------

    "AES-128 ECB encrypt matches NIST SP 800-38A F.1.1 block 1" {
        val result = DesPageState.encrypt(
            algorithm = DesPageState.Algorithm.AES,
            keyHex = "2b7e151628aed2a6abf7158809cf4f3c",
            ivHex = "",
            dataHex = "6bc1bee22e409f96e93d7e117393172a",
            mode = CipherMode.ECB,
            padding = Padding.NO_PADDING,
        )
        result.getOrThrow() shouldBe "3AD77BB40D7A3660A89ECAF32466EF97"
    }

    "DES ECB encrypt matches FIPS 81 Appendix A first block" {
        val result = DesPageState.encrypt(
            algorithm = DesPageState.Algorithm.DES,
            keyHex = "0123456789abcdef",
            ivHex = "",
            dataHex = "4e6f772069732074",
            mode = CipherMode.ECB,
            padding = Padding.NO_PADDING,
        )
        result.getOrThrow() shouldBe "3FA40E8A984D4815"
    }

    "3DES ECB encrypt matches NIST SP 800-67 Rev 2 single-block vector (X9.52 24-byte key)" {
        val result = DesPageState.encrypt(
            algorithm = DesPageState.Algorithm.TDES,
            keyHex = "0123456789ABCDEF23456789ABCDEF01456789ABCDEF0123",
            ivHex = "",
            dataHex = "5468652071756663",
            mode = CipherMode.ECB,
            padding = Padding.NO_PADDING,
            x952 = true,
        )
        result.getOrThrow() shouldBe "A826FD8CE53B855F"
    }

    "TDES without X9.52 requires a 16-byte key" {
        val result = DesPageState.encrypt(
            algorithm = DesPageState.Algorithm.TDES,
            keyHex = "0123456789ABCDEF23456789ABCDEF01456789ABCDEF0123", // 24 bytes
            ivHex = "",
            dataHex = "5468652071756663",
            mode = CipherMode.ECB,
            padding = Padding.NO_PADDING,
            x952 = false,
        )
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!! should contain("16-byte")
    }

    "TDES with X9.52 rejects a 16-byte key" {
        val result = DesPageState.encrypt(
            algorithm = DesPageState.Algorithm.TDES,
            keyHex = "0123456789ABCDEF23456789ABCDEF01", // 16 bytes
            ivHex = "",
            dataHex = "5468652071756663",
            mode = CipherMode.ECB,
            padding = Padding.NO_PADDING,
            x952 = true,
        )
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!! should contain("24-byte")
    }

    "SM4 ECB encrypt matches GB/T 32907-2016 Appendix A.1" {
        val result = DesPageState.encrypt(
            algorithm = DesPageState.Algorithm.SM4,
            keyHex = "0123456789abcdeffedcba9876543210",
            ivHex = "",
            dataHex = "0123456789abcdeffedcba9876543210",
            mode = CipherMode.ECB,
            padding = Padding.NO_PADDING,
        )
        result.getOrThrow() shouldBe "681EDF34D206965E86B3E94F536E4246"
    }

    // ---- CBC with IV + PKCS7 -----------------------------------------------

    "AES-128 CBC encrypt with IV and PKCS7 pads and encrypts a non-aligned input" {
        val result = DesPageState.encrypt(
            algorithm = DesPageState.Algorithm.AES,
            keyHex = "2b7e151628aed2a6abf7158809cf4f3c",
            ivHex = "000102030405060708090a0b0c0d0e0f",
            dataHex = Hex.encode("pda-cross!".toByteArray()),
            mode = CipherMode.CBC,
            padding = Padding.PKCS7,
        )
        // 10 bytes of input pad to 16 bytes of ciphertext.
        result.getOrThrow().length shouldBe 32
    }

    // ---- Roundtrip ---------------------------------------------------------

    "encrypt then decrypt recovers the original input (AES-CBC-PKCS7)" {
        val keyHex = "2b7e151628aed2a6abf7158809cf4f3c"
        val ivHex = "000102030405060708090a0b0c0d0e0f"
        val inputHex = "48656c6c6f2c20504441212121" // "Hello, PDA!!!" 13 bytes

        val encrypted = DesPageState.encrypt(
            DesPageState.Algorithm.AES, keyHex, ivHex, inputHex,
            CipherMode.CBC, Padding.PKCS7,
        ).getOrThrow()

        val decrypted = DesPageState.decrypt(
            DesPageState.Algorithm.AES, keyHex, ivHex, encrypted,
            CipherMode.CBC, Padding.PKCS7,
        ).getOrThrow()

        decrypted shouldBe inputHex.uppercase()
    }

    // ---- Whitespace tolerance ----------------------------------------------

    "tolerates spaces in hex inputs" {
        val result = DesPageState.encrypt(
            algorithm = DesPageState.Algorithm.AES,
            keyHex = "2b 7e 15 16 28 ae d2 a6 ab f7 15 88 09 cf 4f 3c",
            ivHex = "",
            dataHex = "6bc1bee2 2e409f96 e93d7e11 7393172a",
            mode = CipherMode.ECB,
            padding = Padding.NO_PADDING,
        )
        result.getOrThrow() shouldBe "3AD77BB40D7A3660A89ECAF32466EF97"
    }

    // ---- Output format -----------------------------------------------------

    "output hex is uppercase" {
        val result = DesPageState.encrypt(
            DesPageState.Algorithm.AES,
            "2b7e151628aed2a6abf7158809cf4f3c",
            "",
            "6bc1bee22e409f96e93d7e117393172a",
            CipherMode.ECB, Padding.NO_PADDING,
        )
        result.getOrThrow().all { it.isDigit() || it in 'A'..'F' } shouldBe true
    }

    // ---- Error surfaces ----------------------------------------------------

    "invalid hex in the key field surfaces a message mentioning 'key'" {
        val result = DesPageState.encrypt(
            DesPageState.Algorithm.AES, "zz", "", "6bc1bee22e409f96e93d7e117393172a",
            CipherMode.ECB, Padding.NO_PADDING,
        )
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!! should contain("key")
    }

    "invalid hex in the data field surfaces a message mentioning 'data' or 'input'" {
        val result = DesPageState.encrypt(
            DesPageState.Algorithm.AES, "2b7e151628aed2a6abf7158809cf4f3c", "", "zz",
            CipherMode.ECB, Padding.NO_PADDING,
        )
        result.isFailure shouldBe true
        val msg = result.exceptionOrNull()!!.message!!.lowercase()
        (msg.contains("data") || msg.contains("input")) shouldBe true
    }

    "invalid hex in the IV field surfaces a message mentioning 'iv'" {
        val result = DesPageState.encrypt(
            DesPageState.Algorithm.AES, "2b7e151628aed2a6abf7158809cf4f3c", "zz",
            "6bc1bee22e409f96e93d7e117393172a",
            CipherMode.CBC, Padding.NO_PADDING,
        )
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!!.lowercase() should contain("iv")
    }

    "ECB mode ignores a blank IV" {
        val result = DesPageState.encrypt(
            DesPageState.Algorithm.AES,
            "2b7e151628aed2a6abf7158809cf4f3c",
            "", // blank
            "6bc1bee22e409f96e93d7e117393172a",
            CipherMode.ECB, Padding.NO_PADDING,
        )
        result.isSuccess shouldBe true
    }

    "CBC mode with a blank IV fails with an IllegalArgumentException" {
        val result = DesPageState.encrypt(
            DesPageState.Algorithm.AES,
            "2b7e151628aed2a6abf7158809cf4f3c",
            "",
            "6bc1bee22e409f96e93d7e117393172a",
            CipherMode.CBC, Padding.NO_PADDING,
        )
        result.isFailure shouldBe true
        result.exceptionOrNull() should beInstanceOf<IllegalArgumentException>()
    }

    "propagates a wrong-key-size error from the underlying cipher" {
        val result = DesPageState.encrypt(
            DesPageState.Algorithm.AES,
            "0011223344", // 5 bytes, invalid AES key
            "",
            "6bc1bee22e409f96e93d7e117393172a",
            CipherMode.ECB, Padding.NO_PADDING,
        )
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!! should contain("AES key")
    }

    // ---- run() — UI label dispatch (mirrors the new design's labels) -------

    "run: Single + ECB + Encrypt matches FIPS 81 first block" {
        val result = DesPageState.run(
            algoLabel = "Single",
            modeLabel = "ECB",
            operLabel = "Encrypt",
            x952 = false,
            dataHex = "4e6f772069732074",
            keyHex = "0123456789abcdef",
        )
        result.getOrThrow() shouldBe "3FA40E8A984D4815"
    }

    "run: Triple without X9.52 expects a 16-byte key" {
        val result = DesPageState.run(
            algoLabel = "Triple",
            modeLabel = "ECB",
            operLabel = "Encrypt",
            x952 = false,
            dataHex = "0011223344556677",
            keyHex = "0123456789ABCDEF23456789ABCDEF01", // 16 bytes
        )
        // 2-key TDES expands K1||K2 to K1||K2||K1, so this must succeed.
        result.isSuccess shouldBe true
        result.getOrThrow().length shouldBe 16
    }

    "run: Triple without X9.52 rejects a 24-byte key" {
        val result = DesPageState.run(
            algoLabel = "Triple",
            modeLabel = "ECB",
            operLabel = "Encrypt",
            x952 = false,
            dataHex = "0011223344556677",
            keyHex = "0123456789ABCDEF23456789ABCDEF01456789ABCDEF0123",
        )
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!! should contain("16-byte")
    }

    "run: Triple with X9.52 matches the 24-byte 3-key vector" {
        val result = DesPageState.run(
            algoLabel = "Triple",
            modeLabel = "ECB",
            operLabel = "Encrypt",
            x952 = true,
            dataHex = "5468652071756663",
            keyHex = "0123456789ABCDEF23456789ABCDEF01456789ABCDEF0123",
        )
        result.getOrThrow() shouldBe "A826FD8CE53B855F"
    }

    "run: Triple with X9.52 rejects a 16-byte key" {
        val result = DesPageState.run(
            algoLabel = "Triple",
            modeLabel = "ECB",
            operLabel = "Encrypt",
            x952 = true,
            dataHex = "5468652071756663",
            keyHex = "0123456789ABCDEF23456789ABCDEF01",
        )
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!! should contain("24-byte")
    }

    "run: SM4 + ECB matches GB/T 32907-2016 vector" {
        val result = DesPageState.run(
            algoLabel = "SM4",
            modeLabel = "ECB",
            operLabel = "Encrypt",
            x952 = false,
            dataHex = "0123456789abcdeffedcba9876543210",
            keyHex = "0123456789abcdeffedcba9876543210",
        )
        result.getOrThrow() shouldBe "681EDF34D206965E86B3E94F536E4246"
    }

    "run: AES + ECB matches NIST SP 800-38A F.1.1 block 1" {
        val result = DesPageState.run(
            algoLabel = "AES",
            modeLabel = "ECB",
            operLabel = "Encrypt",
            x952 = false,
            dataHex = "6bc1bee22e409f96e93d7e117393172a",
            keyHex = "2b7e151628aed2a6abf7158809cf4f3c",
        )
        result.getOrThrow() shouldBe "3AD77BB40D7A3660A89ECAF32466EF97"
    }

    "run: 'None' mode is byte-identical to ECB-no-padding for aligned inputs" {
        // Pending golden-vector verification against the legacy binary,
        // we treat the legacy `None` cipher-mode as a synonym for raw ECB.
        val none = DesPageState.run(
            algoLabel = "Single",
            modeLabel = "None",
            operLabel = "Encrypt",
            x952 = false,
            dataHex = "4e6f772069732074",
            keyHex = "0123456789abcdef",
        ).getOrThrow()
        val ecb = DesPageState.run(
            algoLabel = "Single",
            modeLabel = "ECB",
            operLabel = "Encrypt",
            x952 = false,
            dataHex = "4e6f772069732074",
            keyHex = "0123456789abcdef",
        ).getOrThrow()
        none shouldBe ecb
    }

    "run: CBC mode uses an all-zero IV of the algorithm's block size" {
        val viaRun = DesPageState.run(
            algoLabel = "Single",
            modeLabel = "CBC",
            operLabel = "Encrypt",
            x952 = false,
            dataHex = "0011223344556677",
            keyHex = "0123456789abcdef",
        ).getOrThrow()
        val viaEncrypt = DesPageState.encrypt(
            algorithm = DesPageState.Algorithm.DES,
            keyHex = "0123456789abcdef",
            ivHex = "0000000000000000", // 8-byte zero IV
            dataHex = "0011223344556677",
            mode = CipherMode.CBC,
            padding = Padding.NO_PADDING,
        ).getOrThrow()
        viaRun shouldBe viaEncrypt
    }

    "run: Decrypt undoes Encrypt for the same labels" {
        val ct = DesPageState.run(
            algoLabel = "Triple",
            modeLabel = "CBC",
            operLabel = "Encrypt",
            x952 = false,
            dataHex = "0011223344556677",
            keyHex = "0123456789ABCDEF23456789ABCDEF01",
        ).getOrThrow()

        val pt = DesPageState.run(
            algoLabel = "Triple",
            modeLabel = "CBC",
            operLabel = "Decrypt",
            x952 = false,
            dataHex = ct,
            keyHex = "0123456789ABCDEF23456789ABCDEF01",
        ).getOrThrow()

        pt shouldBe "0011223344556677"
    }

    "run: rejects an unknown algorithm label" {
        val result = DesPageState.run(
            algoLabel = "RC4",
            modeLabel = "ECB",
            operLabel = "Encrypt",
            x952 = false,
            dataHex = "00",
            keyHex = "00",
        )
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!! should contain("RC4")
    }
})
