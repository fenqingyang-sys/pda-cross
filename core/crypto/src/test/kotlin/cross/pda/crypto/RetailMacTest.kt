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
 * Tests for ANSI X9.19 Retail MAC (ISO/IEC 9797-1 Algorithm 3 with DES).
 *
 * The primary cross-check uses BouncyCastle's `ISO9797Alg3Mac`, a
 * bit-identical reference implementation of the same standard. A secondary
 * chain-of-trust test expresses the expected output in terms of our own
 * (Phase 3a NIST-verified) Des primitive — catching the case where both
 * our code and BC happen to agree on an incorrect value.
 */
class RetailMacTest : StringSpec({

    val key16 = Hex.decode("0123456789abcdef" + "fedcba9876543210")

    // ---- Primary cross-check against BouncyCastle ISO9797Alg3Mac -----------

    "Retail MAC of a single-block message matches BouncyCastle ISO9797Alg3Mac" {
        val data = Hex.decode("4e6f772069732074") // "Now is t"
        RetailMac.compute(key16, data, MacPadding.NONE) shouldBe bcAlg3Mac(key16, data, padding = null)
    }

    "Retail MAC of a three-block message matches BouncyCastle ISO9797Alg3Mac" {
        val data = Hex.decode("4e6f77206973207468652074696d6520666f7220616c6c20") // 24 bytes
        RetailMac.compute(key16, data, MacPadding.NONE) shouldBe bcAlg3Mac(key16, data, padding = null)
    }

    "Retail MAC with Method 2 padding matches BouncyCastle with ISO7816-4 padding" {
        val data = Hex.decode("4e6f77206973207468652074696d65") // 15 bytes, unaligned
        RetailMac.compute(key16, data, MacPadding.ISO9797_METHOD_2) shouldBe
            bcAlg3Mac(key16, data, padding = ISO7816d4Padding())
    }

    // ---- Chain-of-trust against Phase 3a Des primitive --------------------
    //
    // This test is partially circular: it reconstructs the expected value
    // using the same `Des` primitive that `RetailMac.compute` invokes
    // internally, so a bug shared by both paths would be missed here. The
    // BouncyCastle cross-checks above are the load-bearing assertions; this
    // test documents the construction for readers and catches mistakes in
    // the key-split / IV handling that BC would not reveal.
    @Suppress("DEPRECATION") // direct Des.encrypt for chain-of-trust test
    "Retail MAC decomposes as DES-CBC-MAC with K1 followed by E_K1(D_K2(Yn))" {
        val data = Hex.decode("4e6f77206973207468652074696d65202020202020202020") // 24 bytes
        val k1 = key16.copyOfRange(0, 8)
        val k2 = key16.copyOfRange(8, 16)
        val cbcOut = Des.encrypt(k1, data, CipherMode.CBC, Padding.NO_PADDING, ByteArray(8))
        val yn = cbcOut.copyOfRange(cbcOut.size - 8, cbcOut.size)
        val decrypted = Des.decrypt(k2, yn, CipherMode.ECB, Padding.NO_PADDING)
        val expected = Des.encrypt(k1, decrypted, CipherMode.ECB, Padding.NO_PADDING)
        RetailMac.compute(key16, data, MacPadding.NONE) shouldBe expected
    }

    // ---- Padding -----------------------------------------------------------

    "Method 1 pads with zeros when the input is not block-aligned" {
        val data = Hex.decode("0102030405") // 5 bytes
        val padded = Hex.decode("0102030405000000") // 8 bytes
        RetailMac.compute(key16, data, MacPadding.ISO9797_METHOD_1) shouldBe
            RetailMac.compute(key16, padded, MacPadding.NONE)
    }

    "Method 2 always appends 0x80 then zeros" {
        val data = Hex.decode("0102030405060708") // aligned
        val padded = Hex.decode("01020304050607088000000000000000") // 16 bytes
        RetailMac.compute(key16, data, MacPadding.ISO9797_METHOD_2) shouldBe
            RetailMac.compute(key16, padded, MacPadding.NONE)
    }

    // ---- Validation --------------------------------------------------------

    "rejects a key whose length is not exactly 16 bytes" {
        val data = Hex.decode("0102030405060708")
        shouldThrow<IllegalArgumentException> {
            RetailMac.compute(ByteArray(8), data, MacPadding.NONE)
        }
        shouldThrow<IllegalArgumentException> {
            RetailMac.compute(ByteArray(15), data, MacPadding.NONE)
        }
        shouldThrow<IllegalArgumentException> {
            RetailMac.compute(ByteArray(17), data, MacPadding.NONE)
        }
        shouldThrow<IllegalArgumentException> {
            RetailMac.compute(ByteArray(24), data, MacPadding.NONE)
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
