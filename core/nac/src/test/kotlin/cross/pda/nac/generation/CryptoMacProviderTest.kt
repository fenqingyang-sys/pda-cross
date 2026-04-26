package cross.pda.nac.generation

import cross.pda.crypto.CbcMac
import cross.pda.crypto.CupMac
import cross.pda.crypto.FastMac
import cross.pda.crypto.MacCipher
import cross.pda.crypto.MacPadding
import cross.pda.crypto.RetailMac
import cross.pda.crypto.XorMac
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Bridge tests for [CryptoMacProvider]. Each mode is cross-checked
 * against the corresponding `core/crypto` primitive — if PDA's mode
 * decoder is wired correctly, the provider's output must match the
 * primitive's output byte-for-byte.
 *
 * KAT inputs are intentionally simple (8-byte aligned data) so the
 * test does not depend on the choice of default padding mode.
 */
class CryptoMacProviderTest : StringSpec({

    val key8 = ByteArray(8) { 0x33.toByte() } // mirrors BMI's "3333333333333333"
    val key16 = ByteArray(16) { (0x40 + it).toByte() }
    val key24 = ByteArray(24) { (0x10 + it).toByte() }
    val data = "0200" + "300000" // 4 + 6 bytes — pre-padded test vector
    val dataBytes = data.toByteArray(Charsets.US_ASCII).copyOf(16) // 16 bytes (zero-padded)

    fun req(
        mode: Int,
        key: ByteArray = key8,
        payload: ByteArray = dataBytes,
        iv: ByteArray? = null,
        iccMacPadding: Boolean = false,
        bcd2Asc: Boolean = false,
    ) = MacRequest(
        keyId = 1,
        mode = mode,
        key = key,
        bitList = emptyList(),
        data = payload,
        iv = iv,
        iccMacPadding = iccMacPadding,
        bcd2Asc = bcd2Asc,
    )

    val provider = CryptoMacProvider(defaultPadding = MacPadding.ISO9797_METHOD_1)

    // ── mode = 1 → RetailMac (X9.19), single DES (BMI default) ─────────

    "mode=1 with 8-byte key matches RetailMac single-DES X9.19" {
        provider.compute(req(mode = 1, key = key8)) shouldBe
            RetailMac.compute(key8, dataBytes, MacPadding.ISO9797_METHOD_1)
    }

    "mode=1 with 16-byte key activates 2-key 3DES X9.19" {
        provider.compute(req(mode = 1, key = key16)) shouldBe
            RetailMac.compute(key16, dataBytes, MacPadding.ISO9797_METHOD_1)
    }

    "mode=1 with 24-byte key activates 3-key 3DES X9.52" {
        provider.compute(req(mode = 1, key = key24)) shouldBe
            RetailMac.compute(key24, dataBytes, MacPadding.ISO9797_METHOD_1)
    }

    "mode=1 propagates iccMacPadding flag to RetailMac" {
        provider.compute(req(mode = 1, key = key16, iccMacPadding = true)) shouldBe
            RetailMac.compute(
                key16, dataBytes, MacPadding.ISO9797_METHOD_1,
                iccMacPadding = true,
            )
    }

    // ── mode = 2 → XorMac (no encryption) ──────────────────────────────

    "mode=2 routes to pure XorMac (no key required for the math)" {
        provider.compute(req(mode = 2, key = key8)) shouldBe
            XorMac.compute(dataBytes, blockSize = 8, padding = MacPadding.ISO9797_METHOD_1)
    }

    // ── mode = 3 → CupMac ─────────────────────────────────────────────

    "mode=3 routes to CupMac with single DES under 8-byte key" {
        provider.compute(req(mode = 3, key = key8)) shouldBe
            CupMac.compute(MacCipher.DES, key8, dataBytes, MacPadding.ISO9797_METHOD_1)
    }

    "mode=3 routes to CupMac with 3DES under 16-byte key" {
        provider.compute(req(mode = 3, key = key16)) shouldBe
            CupMac.compute(MacCipher.TDES, key16, dataBytes, MacPadding.ISO9797_METHOD_1)
    }

    "mode=3 propagates bcd2Asc flag to CupMac" {
        provider.compute(req(mode = 3, key = key8, bcd2Asc = true)) shouldBe
            CupMac.compute(
                MacCipher.DES, key8, dataBytes, MacPadding.ISO9797_METHOD_1,
                bcd2Asc = true,
            )
    }

    // ── mode = 4 → CbcMac ─────────────────────────────────────────────

    "mode=4 routes to CbcMac with single DES under 8-byte key" {
        provider.compute(req(mode = 4, key = key8)) shouldBe
            CbcMac.compute(MacCipher.DES, key8, dataBytes, MacPadding.ISO9797_METHOD_1)
    }

    "mode=4 routes to CbcMac with 3DES under 24-byte key" {
        provider.compute(req(mode = 4, key = key24)) shouldBe
            CbcMac.compute(MacCipher.TDES, key24, dataBytes, MacPadding.ISO9797_METHOD_1)
    }

    // ── default branch (any other mode) → FastMac ─────────────────────

    "mode=0 (None / Fast) routes to FastMac" {
        provider.compute(req(mode = 0, key = key16)) shouldBe
            FastMac.compute(MacCipher.TDES, key16, dataBytes, MacPadding.ISO9797_METHOD_1)
    }

    "mode=99 (unknown) falls back to FastMac (matches PDA's default branch)" {
        provider.compute(req(mode = 99, key = key8)) shouldBe
            FastMac.compute(MacCipher.DES, key8, dataBytes, MacPadding.ISO9797_METHOD_1)
    }

    // ── error paths ──────────────────────────────────────────────────

    "key length 12 (not 8/16/24) raises GenerateException for keyed modes" {
        val badKey = ByteArray(12)
        shouldThrow<GenerateException> { provider.compute(req(mode = 1, key = badKey)) }
        shouldThrow<GenerateException> { provider.compute(req(mode = 3, key = badKey)) }
        shouldThrow<GenerateException> { provider.compute(req(mode = 4, key = badKey)) }
        shouldThrow<GenerateException> { provider.compute(req(mode = 0, key = badKey)) }
    }

    "empty input raises GenerateException with mode/keyId in the message" {
        val ex = shouldThrow<GenerateException> {
            provider.compute(req(mode = 1, payload = ByteArray(0)))
        }
        ex.message!!.contains("1") shouldBe true
    }

    "mode=1 propagates non-zero IV to RetailMac" {
        val iv = ByteArray(8) { 0x11.toByte() }
        provider.compute(req(mode = 1, key = key8, iv = iv)) shouldBe
            RetailMac.compute(key8, dataBytes, MacPadding.ISO9797_METHOD_1, iv = iv)
    }

    // ── End-to-end through BitDataGenerator ─────────────────────────────────
    // Smoke check that BitDataGenerator parses BMI's `1|1|3333333333333333|`
    // bitdata, builds the canonical MTI||fields buffer, and forwards it
    // unchanged to CryptoMacProvider, whose output ends up on bit 64.

    "BitDataGenerator + CryptoMacProvider produces RetailMac for BMI default config" {
        val db = cross.pda.storage.Database.inMemory()
        try {
            val dao = cross.pda.storage.BitDataDao(db)
            dao.saveDataset(
                paramId = 1, dataId = 1,
                rows = listOf(
                    cross.pda.storage.BitDataRow(
                        paramId = 1, dataId = 1, bitNo = 64, genrule = 7,
                        bitdata = "1|1|3333333333333333|",
                    ),
                ),
            )
            val profile = cross.pda.storage.Iso8583FieldProfile(
                mtiSpec = null,
                fields = mapOf(
                    64 to cross.pda.iso8583.BitSpec(
                        dataType = cross.pda.iso8583.DataType.B,
                        lengthType = cross.pda.iso8583.LengthType.FIXED,
                        maxLength = 8,
                        dataEncoding = cross.pda.iso8583.Encoding.BINARY,
                    ),
                ),
            )
            val gen = BitDataGenerator(
                bitDataDao = dao,
                macProvider = CryptoMacProvider(),
                fieldProfile = profile,
            )
            val request = cross.pda.iso8583.Iso8583Message(
                mti = "0200",
                fields = mapOf(3 to "300000".toByteArray(Charsets.US_ASCII)),
            )
            val response = gen.generate(request, paramId = 1, dataId = 1)

            // What we expect on bit 64: RetailMac single-DES over the canonical
            // payload BitDataGenerator builds (MTI ASCII || ascending bit data).
            val expectedPayload = "0200300000".toByteArray(Charsets.US_ASCII)
            val expectedMac = RetailMac.compute(
                key8, expectedPayload, MacPadding.ISO9797_METHOD_1,
            )
            response.fields[64] shouldBe expectedMac
        } finally {
            db.close()
        }
    }
})
