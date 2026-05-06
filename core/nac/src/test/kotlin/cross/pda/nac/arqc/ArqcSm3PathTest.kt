package cross.pda.nac.arqc

import cross.pda.codec.Hex
import cross.pda.crypto.CipherMode
import cross.pda.crypto.Padding
import cross.pda.crypto.Sm4
import cross.pda.emvtlv.TlvParser
import cross.pda.iso8583.Iso8583Message
import cross.pda.storage.AcKey
import cross.pda.storage.AcKeyDao
import cross.pda.storage.AcKeyType
import cross.pda.storage.ArqcFactor
import cross.pda.storage.Database
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf

/**
 * Coverage for the V11.1 GM (国密) ARQC/ARPC branch:
 * **CSU first nibble == 4** routes through SM3-derived SK_AC and
 * SM4-ECB encryption (`reports/05_pda_algorithm_dll_reverse.md §2.5`,
 * `r12b == 4` branch of `PdaAlgorithm_GenerateARPC`).
 *
 * The DES path is already exercised by `ArqcEngineImplTest`; here we
 * pin only the SM3-path-specific behaviour.
 */
class ArqcSm3PathTest : StringSpec({

    fun freshDao(): AcKeyDao = AcKeyDao(Database.inMemory())

    val pan = "4761739001010119"
    val psn = "01"
    val atc = 0x001A
    val imkAc = Hex.decode("0123456789ABCDEFFEDCBA9876543210")

    // Same CDOL1 fixture as ArqcEngineImplTest so ATC (9F36 = 001A) stays
    // consistent.
    val cdolBit55Hex =
        "9F0206000000001000" +
            "9F0306000000000000" +
            "9F1A020156" +
            "95050000000000" +
            "5F2A020156" +
            "9A03260426" +
            "9C0100" +
            "9F3704A1B2C3D4" +
            "8202F800" +
            "9F3602001A"

    fun bit55With9F26(arqc: ByteArray): ByteArray =
        Hex.decode(cdolBit55Hex + "9F2608" + Hex.encode(arqc))

    /** Factor map that includes a CSU factor pointing at request Bit 60. */
    val factorsWithCsu = mapOf(
        "PAN"          to ArqcFactor(34, "PAN", "2", 0),
        "PAN Seq No"   to ArqcFactor(34, "PAN Seq No", "23", 0),
        "ICC Data"     to ArqcFactor(34, "ICC Data", "55", 0),
        "ARC"          to ArqcFactor(34, "ARC", "39", 0),
        "Failure ARC"  to ArqcFactor(34, "Failure ARC", "59", 1),
        "CSU"          to ArqcFactor(34, "CSU", "60", 0),
    )

    fun emptyResponse(): Iso8583Message = Iso8583Message(
        mti = "0110",
        fields = linkedMapOf(
            39 to "00".toByteArray(Charsets.US_ASCII),
            59 to "59".toByteArray(Charsets.US_ASCII),
            55 to byteArrayOf(),
        ),
    )

    fun requestWithCsu(csuFirstByte: Byte, arqc: ByteArray): Iso8583Message = Iso8583Message(
        mti = "0100",
        fields = linkedMapOf(
            2 to pan.toByteArray(Charsets.US_ASCII),
            23 to psn.toByteArray(Charsets.US_ASCII),
            55 to bit55With9F26(arqc),
            60 to byteArrayOf(csuFirstByte, 0x00),
        ),
    )

    "CSU first nibble = 4 routes to SM3 SK_AC + SM4-CBC-MAC verifier + SM4-ECB ARPC" {
        val dao = freshDao().also { it.upsert(AcKey(pan, AcKeyType.EXACT, Hex.encode(imkAc), "")) }

        // Compute the expected ARQC the same way the engine should so the
        // verifier matches → Verified. SK_AC = SM3(IMK || PAN || PSN || ATC),
        // then SM4-CBC-MAC(SK_AC, CDOL1, ISO 7816-4 padding)[0..7].
        val skAc = SkAcDeriver.derive(SkAcMode.Sm3, imkAc, pan, psn.toInt(), atc)
        val cdol1Nodes = TlvParser.parse(Hex.decode(cdolBit55Hex))
        val expectedArqc = ArqcVerifier.computeSm4(skAc, cdol1Nodes)

        val request = requestWithCsu(0x40.toByte(), expectedArqc) // first nibble = 4
        val response = emptyResponse()

        val outcome = ArqcEngineImpl(dao).process(request, response, factorsWithCsu)

        outcome.verifyResult.shouldBeInstanceOf<ArqcResult.Verified>()
        val verified = outcome.verifyResult as ArqcResult.Verified

        // ARPC: block = (ARQC XOR pad8(ARC)) right-padded with zeros to 16
        //       ARPC  = SM4_ECB(SK_AC, block)[0..7]
        val arc = "00".toByteArray(Charsets.US_ASCII)
        val arc8 = ByteArray(8).also { arc.copyInto(it, 0) }
        val xored = ByteArray(16).also {
            for (i in 0 until 8) it[i] = (expectedArqc[i].toInt() xor arc8[i].toInt()).toByte()
        }
        val arpcBlock = Sm4.encrypt(skAc, xored, CipherMode.ECB, Padding.NO_PADDING)
        val expectedArpc = arpcBlock.copyOf(8)

        verified.arpc shouldBe expectedArpc
        verified.arc shouldBe arc

        // Bit 55 in the response carries the new 91 (ARPC) + 8A (ARC).
        val nodes = TlvParser.parse(outcome.mutatedResponse.fields[55]!!)
        nodes.first { it.tag == "91" }.value shouldBe expectedArpc
        nodes.first { it.tag == "8A" }.value shouldBe arc
    }

    "Tampered card ARQC on SM3 path surfaces Failed (uses failure ARC)" {
        val dao = freshDao().also { it.upsert(AcKey(pan, AcKeyType.EXACT, Hex.encode(imkAc), "")) }

        // Build a deliberately-wrong ARQC by flipping a single byte.
        val skAc = SkAcDeriver.derive(SkAcMode.Sm3, imkAc, pan, psn.toInt(), atc)
        val cdol1Nodes = TlvParser.parse(Hex.decode(cdolBit55Hex))
        val correct = ArqcVerifier.computeSm4(skAc, cdol1Nodes)
        val tampered = correct.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() }

        val request = requestWithCsu(0x40.toByte(), tampered)
        val outcome = ArqcEngineImpl(dao).process(request, emptyResponse(), factorsWithCsu)

        outcome.verifyResult.shouldBeInstanceOf<ArqcResult.Failed>()
        val failed = outcome.verifyResult as ArqcResult.Failed
        // Failure ARC factor points at Bit 59 ("59" ASCII).
        failed.arc shouldBe "59".toByteArray(Charsets.US_ASCII)

        // Bit 55 still carries 91 (ARPC) + 8A (failure ARC) so the POS
        // sees a well-formed issuer-auth payload even on rejection.
        val nodes = TlvParser.parse(outcome.mutatedResponse.fields[55]!!)
        nodes.first { it.tag == "8A" }.value shouldBe failed.arc
    }

    "CSU first nibble != 4 stays on the existing DES (3DES) path" {
        val dao = freshDao().also { it.upsert(AcKey(pan, AcKeyType.EXACT, Hex.encode(imkAc), "")) }
        // Pre-compute the DES-path expected ARQC and seed it into Bit 55
        // so the DES verifier matches → Verified.
        val expectedDesArqc = ArqcVerifier.compute(
            imkAc,
            TlvParser.parse(Hex.decode(cdolBit55Hex)),
        )
        val request = requestWithCsu(0x80.toByte(), expectedDesArqc) // first nibble = 8
        val outcome = ArqcEngineImpl(dao).process(request, emptyResponse(), factorsWithCsu)

        outcome.verifyResult.shouldBeInstanceOf<ArqcResult.Verified>()
        val verified = outcome.verifyResult as ArqcResult.Verified

        // DES-path ARPC = 3DES(UDK, ARQC XOR pad8(ARC))
        val expectedDesArpc = ArpcGenerator.generate(
            imkAc,
            expectedDesArqc,
            "00".toByteArray(Charsets.US_ASCII),
        )
        verified.arpc shouldBe expectedDesArpc
    }

    "Missing CSU factor falls back to the DES path (backwards compatible)" {
        val dao = freshDao().also { it.upsert(AcKey(pan, AcKeyType.EXACT, Hex.encode(imkAc), "")) }
        val expectedDesArqc = ArqcVerifier.compute(
            imkAc,
            TlvParser.parse(Hex.decode(cdolBit55Hex)),
        )
        // Same factor map as the legacy ArqcEngineImplTest — no CSU entry.
        val factorsNoCsu = factorsWithCsu - "CSU"
        val request = Iso8583Message(
            mti = "0100",
            fields = linkedMapOf(
                2 to pan.toByteArray(Charsets.US_ASCII),
                23 to psn.toByteArray(Charsets.US_ASCII),
                55 to bit55With9F26(expectedDesArqc),
            ),
        )
        val outcome = ArqcEngineImpl(dao).process(request, emptyResponse(), factorsNoCsu)
        outcome.verifyResult.shouldBeInstanceOf<ArqcResult.Verified>()
    }

    "CSU bit absent in the request falls back to DES" {
        val dao = freshDao().also { it.upsert(AcKey(pan, AcKeyType.EXACT, Hex.encode(imkAc), "")) }
        val expectedDesArqc = ArqcVerifier.compute(
            imkAc,
            TlvParser.parse(Hex.decode(cdolBit55Hex)),
        )
        // Factor map references Bit 60 but the request omits Bit 60.
        val request = Iso8583Message(
            mti = "0100",
            fields = linkedMapOf(
                2 to pan.toByteArray(Charsets.US_ASCII),
                23 to psn.toByteArray(Charsets.US_ASCII),
                55 to bit55With9F26(expectedDesArqc),
            ),
        )
        val outcome = ArqcEngineImpl(dao).process(request, emptyResponse(), factorsWithCsu)
        outcome.verifyResult.shouldBeInstanceOf<ArqcResult.Verified>()
    }
})
