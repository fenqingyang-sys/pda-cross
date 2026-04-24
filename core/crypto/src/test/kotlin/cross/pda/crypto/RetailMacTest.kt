package cross.pda.crypto

import cross.pda.codec.Hex
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.bouncycastle.crypto.engines.DESEngine
import org.bouncycastle.crypto.macs.ISO9797Alg3Mac
import org.bouncycastle.crypto.paddings.BlockCipherPadding
import org.bouncycastle.crypto.paddings.ISO7816d4Padding
import org.bouncycastle.crypto.params.KeyParameter

/**
 * Tests for ANSI X9.19 Retail MAC (ISO/IEC 9797-1 Algorithm 3 with DES),
 * covering all three keying options the original PDA exposes (single
 * DES, 2-key 3DES and the X9.52 3-key 3DES variant), plus the ICC MAC
 * padding tweak.
 *
 * Primary cross-check uses BouncyCastle's `ISO9797Alg3Mac`, which is a
 * bit-identical reference implementation of the same standard. For the
 * single-DES variant (which BC's Alg3Mac does not accept) we cross-check
 * against the classical CBC-MAC identity instead.
 */
class RetailMacTest : StringSpec({

    val key8 = Hex.decode("0123456789abcdef")
    val key16 = Hex.decode("0123456789abcdef" + "fedcba9876543210")
    val key24 = Hex.decode(
        "0123456789abcdef" + "fedcba9876543210" + "a1b2c3d4e5f60718",
    )

    // ---- BouncyCastle cross-check: 2-key (16-byte) X9.19 -------------------

    "2-key X9.19 single-block matches BouncyCastle ISO9797Alg3Mac" {
        val data = Hex.decode("4e6f772069732074")
        RetailMac.compute(key16, data, MacPadding.NONE) shouldBe
            bcAlg3Mac(key16, data, padding = null)
    }

    "2-key X9.19 three-block matches BouncyCastle ISO9797Alg3Mac" {
        val data = Hex.decode("4e6f77206973207468652074696d6520666f7220616c6c20")
        RetailMac.compute(key16, data, MacPadding.NONE) shouldBe
            bcAlg3Mac(key16, data, padding = null)
    }

    "2-key X9.19 with Method 2 padding matches BouncyCastle with ISO7816-4 padding" {
        val data = Hex.decode("4e6f77206973207468652074696d65")
        RetailMac.compute(key16, data, MacPadding.ISO9797_METHOD_2) shouldBe
            bcAlg3Mac(key16, data, padding = ISO7816d4Padding())
    }

    // ---- BouncyCastle cross-check: 3-key (24-byte) X9.52 -------------------

    "3-key X9.52 single-block matches BouncyCastle ISO9797Alg3Mac" {
        val data = Hex.decode("4e6f772069732074")
        RetailMac.compute(key24, data, MacPadding.NONE) shouldBe
            bcAlg3Mac(key24, data, padding = null)
    }

    "3-key X9.52 multi-block matches BouncyCastle ISO9797Alg3Mac" {
        val data = Hex.decode("4e6f77206973207468652074696d6520666f7220616c6c20")
        RetailMac.compute(key24, data, MacPadding.NONE) shouldBe
            bcAlg3Mac(key24, data, padding = null)
    }

    // ---- Single-DES X9.19 (8-byte key) reduces to CBC-MAC ------------------

    "single-DES X9.19 (8-byte key) equals CBC-MAC under DES" {
        val data = Hex.decode("4e6f77206973207468652074696d6520666f7220616c6c20")
        val expected = CbcMac.compute(MacCipher.DES, key8, data, MacPadding.NONE)
        RetailMac.compute(key8, data, MacPadding.NONE) shouldBe expected
    }

    "single-DES X9.19 with unaligned input and Method 1 padding" {
        val data = Hex.decode("0102030405")
        val expected = CbcMac.compute(MacCipher.DES, key8, data, MacPadding.ISO9797_METHOD_1)
        RetailMac.compute(key8, data, MacPadding.ISO9797_METHOD_1) shouldBe expected
    }

    // ---- ICC MAC padding ----------------------------------------------------

    "iccMacPadding appends 0x80 to the input before padding" {
        // Check equivalence:  iccMacPadding=true, padding=Method1, data=X
        //                    ≡ iccMacPadding=false, padding=None, data=X||0x80||0x00…
        val data = Hex.decode("0102030405060708090a0b0c") // 12 bytes
        val withFlag = RetailMac.compute(
            key16, data, MacPadding.ISO9797_METHOD_1, iccMacPadding = true,
        )
        val manuallyExtended = RetailMac.compute(
            key16,
            data + Hex.decode("80000000"), // append 0x80 then 3 zero bytes to reach 16
            MacPadding.NONE,
            iccMacPadding = false,
        )
        withFlag shouldBe manuallyExtended
    }

    "iccMacPadding on an already-aligned input appends a whole extra block only when needed" {
        val data = Hex.decode("0102030405060708") // 8 bytes aligned
        // After appending 0x80 the data is 9 bytes → Method 1 zero-pads to 16.
        val withFlag = RetailMac.compute(
            key16, data, MacPadding.ISO9797_METHOD_1, iccMacPadding = true,
        )
        val expectedExtended = RetailMac.compute(
            key16,
            data + Hex.decode("8000000000000000"),
            MacPadding.NONE,
            iccMacPadding = false,
        )
        withFlag shouldBe expectedExtended
    }

    // ---- IV override -------------------------------------------------------

    "non-zero IV changes the MAC output" {
        val data = Hex.decode("0102030405060708")
        val zeroIv = RetailMac.compute(key16, data, MacPadding.NONE)
        val nonZeroIv = RetailMac.compute(
            key16, data, MacPadding.NONE,
            iv = Hex.decode("1122334455667788"),
        )
        (zeroIv.contentEquals(nonZeroIv)) shouldBe false
    }

    // ---- Padding equivalences ---------------------------------------------

    "Method 1 pads with zeros when the input is not block-aligned" {
        val data = Hex.decode("0102030405")
        val padded = Hex.decode("0102030405000000")
        RetailMac.compute(key16, data, MacPadding.ISO9797_METHOD_1) shouldBe
            RetailMac.compute(key16, padded, MacPadding.NONE)
    }

    "Method 2 always appends 0x80 then zeros" {
        val data = Hex.decode("0102030405060708")
        val padded = Hex.decode("01020304050607088000000000000000")
        RetailMac.compute(key16, data, MacPadding.ISO9797_METHOD_2) shouldBe
            RetailMac.compute(key16, padded, MacPadding.NONE)
    }

    // ---- Validation --------------------------------------------------------

    "accepts 8, 16 and 24-byte keys; rejects others" {
        val data = Hex.decode("0102030405060708")
        RetailMac.compute(ByteArray(8), data, MacPadding.NONE) // no throw
        RetailMac.compute(ByteArray(16), data, MacPadding.NONE) // no throw
        RetailMac.compute(ByteArray(24), data, MacPadding.NONE) // no throw

        shouldThrow<IllegalArgumentException> {
            RetailMac.compute(ByteArray(7), data, MacPadding.NONE)
        }
        shouldThrow<IllegalArgumentException> {
            RetailMac.compute(ByteArray(15), data, MacPadding.NONE)
        }
        shouldThrow<IllegalArgumentException> {
            RetailMac.compute(ByteArray(17), data, MacPadding.NONE)
        }
        shouldThrow<IllegalArgumentException> {
            RetailMac.compute(ByteArray(25), data, MacPadding.NONE)
        }
    }

    "rejects an IV whose size is not 8 bytes" {
        val data = Hex.decode("0102030405060708")
        shouldThrow<IllegalArgumentException> {
            RetailMac.compute(key16, data, MacPadding.NONE, iv = ByteArray(16))
        }
    }

    "rejects empty input" {
        shouldThrow<IllegalArgumentException> {
            RetailMac.compute(key16, byteArrayOf(), MacPadding.NONE)
        }
    }

    "rejects NONE padding on unaligned input" {
        shouldThrow<IllegalArgumentException> {
            RetailMac.compute(key16, Hex.decode("0102030405"), MacPadding.NONE)
        }
    }
})

private fun bcAlg3Mac(
    key: ByteArray,
    data: ByteArray,
    padding: BlockCipherPadding?,
): ByteArray {
    val mac = if (padding != null) {
        ISO9797Alg3Mac(DESEngine(), padding)
    } else {
        ISO9797Alg3Mac(DESEngine())
    }
    mac.init(KeyParameter(key))
    mac.update(data, 0, data.size)
    val out = ByteArray(mac.macSize)
    mac.doFinal(out, 0)
    return out
}
