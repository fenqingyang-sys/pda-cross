package cross.pda.nac.arqc

import cross.pda.codec.Hex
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

class ArqcEngineImplTest : StringSpec({

    fun freshDao(): AcKeyDao = AcKeyDao(Database.inMemory())

    val factors = mapOf(
        "PAN"          to ArqcFactor(34, "PAN", "2", 0),
        "PAN Seq No"   to ArqcFactor(34, "PAN Seq No", "23", 0),
        "ICC Data"     to ArqcFactor(34, "ICC Data", "55", 0),
        "ARC"          to ArqcFactor(34, "ARC", "39", 0),
        "Failure ARC"  to ArqcFactor(34, "Failure ARC", "59", 1),
    )

    val pan = "4761739001010119"
    val psn = "01"
    val mdk = "0123456789ABCDEFFEDCBA9876543210"
    val udk = UdkDeriver.derive(mdk, pan, psn)

    // Same CDOL1 fixture as ArqcVerifierTest so the pinned ARQC matches.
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

    fun emptyResponse(): Iso8583Message = Iso8583Message(
        mti = "0110",
        fields = linkedMapOf(
            39 to "00".toByteArray(Charsets.US_ASCII),
            59 to "59".toByteArray(Charsets.US_ASCII),
            55 to byteArrayOf(),
        ),
    )

    "Verified path mutates response Bit55 with Tag 91 + 8A using rsp ARC" {
        val dao = freshDao().also { it.upsert(AcKey(pan, AcKeyType.EXACT, Hex.encode(udk), "")) }
        val expectedArqc = ArqcVerifier.compute(
            udk,
            TlvParser.parse(Hex.decode(cdolBit55Hex)),
        )
        val request = Iso8583Message(
            mti = "0100",
            fields = linkedMapOf(
                2 to pan.toByteArray(Charsets.US_ASCII),
                23 to psn.toByteArray(Charsets.US_ASCII),
                55 to bit55With9F26(expectedArqc),
            ),
        )
        val outcome = ArqcEngineImpl(dao).process(request, emptyResponse(), factors)
        outcome.verifyResult.shouldBeInstanceOf<ArqcResult.Verified>()
        val nodes = TlvParser.parse(outcome.mutatedResponse.fields[55]!!)
        nodes.any { it.tag == "91" } shouldBe true
        nodes.first { it.tag == "8A" }.value shouldBe "00".toByteArray(Charsets.US_ASCII)
    }

    "NoKey when t_ackey has no row matching the PAN" {
        val dao = freshDao()
        val request = Iso8583Message(
            mti = "0100",
            fields = linkedMapOf(
                2 to pan.toByteArray(Charsets.US_ASCII),
                23 to psn.toByteArray(Charsets.US_ASCII),
                55 to bit55With9F26(ByteArray(8)),
            ),
        )
        val outcome = ArqcEngineImpl(dao).process(request, emptyResponse(), factors)
        outcome.verifyResult shouldBe ArqcResult.NoKey
    }

    "Failed path uses Failure ARC when 9F26 mismatches" {
        val dao = freshDao().also { it.upsert(AcKey(pan, AcKeyType.EXACT, Hex.encode(udk), "")) }
        val incoming = ByteArray(8)
        val request = Iso8583Message(
            mti = "0100",
            fields = linkedMapOf(
                2 to pan.toByteArray(Charsets.US_ASCII),
                23 to psn.toByteArray(Charsets.US_ASCII),
                55 to bit55With9F26(incoming),       // wrong 9F26
            ),
        )
        val outcome = ArqcEngineImpl(dao).process(request, emptyResponse(), factors)
        val failed = outcome.verifyResult.shouldBeInstanceOf<ArqcResult.Failed>()
        val expectedArpc = ArpcGenerator.generate(udk, incoming, "59".toByteArray(Charsets.US_ASCII))
        failed.arpc.contentEquals(expectedArpc) shouldBe true
        val nodes = TlvParser.parse(outcome.mutatedResponse.fields[55]!!)
        nodes.first { it.tag == "91" }.value.contentEquals(expectedArpc) shouldBe true
        nodes.first { it.tag == "8A" }.value shouldBe "59".toByteArray(Charsets.US_ASCII)
    }

    "Skipped when request Bit55 is malformed" {
        val dao = freshDao().also { it.upsert(AcKey(pan, AcKeyType.EXACT, Hex.encode(udk), "")) }
        val response = emptyResponse()
        val request = Iso8583Message(
            mti = "0100",
            fields = linkedMapOf(
                2 to pan.toByteArray(Charsets.US_ASCII),
                23 to psn.toByteArray(Charsets.US_ASCII),
                55 to byteArrayOf(0x9F.toByte()),
            ),
        )

        val outcome = ArqcEngineImpl(dao).process(request, response, factors)

        outcome.verifyResult.shouldBeInstanceOf<ArqcResult.Skipped>()
        outcome.mutatedResponse shouldBe response
    }

    "Skipped when request 9F26 is not 8 bytes" {
        val dao = freshDao().also { it.upsert(AcKey(pan, AcKeyType.EXACT, Hex.encode(udk), "")) }
        val response = emptyResponse()
        val request = Iso8583Message(
            mti = "0100",
            fields = linkedMapOf(
                2 to pan.toByteArray(Charsets.US_ASCII),
                23 to psn.toByteArray(Charsets.US_ASCII),
                55 to Hex.decode(cdolBit55Hex + "9F2602A1B2"),
            ),
        )

        val outcome = ArqcEngineImpl(dao).process(request, response, factors)

        outcome.verifyResult.shouldBeInstanceOf<ArqcResult.Skipped>()
        outcome.mutatedResponse shouldBe response
    }

    "NoArqcInBit55 when request Bit55 has CDOL but no 9F26" {
        val dao = freshDao().also { it.upsert(AcKey(pan, AcKeyType.EXACT, Hex.encode(udk), "")) }
        val request = Iso8583Message(
            mti = "0100",
            fields = linkedMapOf(
                2 to pan.toByteArray(Charsets.US_ASCII),
                23 to psn.toByteArray(Charsets.US_ASCII),
                55 to Hex.decode(cdolBit55Hex),
            ),
        )
        val outcome = ArqcEngineImpl(dao).process(request, emptyResponse(), factors)
        outcome.verifyResult shouldBe ArqcResult.NoArqcInBit55
    }

    "Skipped when PAN factor is missing from the factor map" {
        val outcome = ArqcEngineImpl(freshDao())
            .process(Iso8583Message("0100", emptyMap()), emptyResponse(), emptyMap())
        outcome.verifyResult.shouldBeInstanceOf<ArqcResult.Skipped>()
    }
})
