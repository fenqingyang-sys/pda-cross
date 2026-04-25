package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

private fun h(s: String): ByteArray {
    val clean = s.replace(" ", "").replace("\n", "")
    return ByteArray(clean.length / 2) { i ->
        clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}

class CidDirectHandlerTest : StringSpec({

    val lookups = InternalLookupDict.loadBundled()

    "0x00 -> AAC, no advice, reason 0 'No information given'" {
        val cid = CidDirectHandler.decode(h("00"), lookups)
        cid.cryptogramType shouldBe CryptogramType.AAC
        cid.adviceRequired shouldBe false
        cid.paymentSystemBit shouldBe false
        cid.reasonCode shouldBe 0
        cid.reasonDescription shouldBe "No information given"
    }

    "0x40 -> TC" {
        CidDirectHandler.decode(h("40"), lookups).cryptogramType shouldBe CryptogramType.TC
    }

    "0x80 -> ARQC" {
        CidDirectHandler.decode(h("80"), lookups).cryptogramType shouldBe CryptogramType.ARQC
    }

    "0xC0 -> RFU" {
        CidDirectHandler.decode(h("C0"), lookups).cryptogramType shouldBe CryptogramType.RFU
    }

    "0x08 -> adviceRequired true, AAC" {
        val cid = CidDirectHandler.decode(h("08"), lookups)
        cid.adviceRequired shouldBe true
        cid.cryptogramType shouldBe CryptogramType.AAC
    }

    "0x03 -> reason 3 'Issuer authentication failed'" {
        val cid = CidDirectHandler.decode(h("03"), lookups)
        cid.reasonCode shouldBe 3
        cid.reasonDescription shouldBe "Issuer authentication failed"
    }

    "0x0F -> reason 15 falls back to proprietary wording" {
        val cid = CidDirectHandler.decode(h("0F"), lookups)
        cid.reasonCode shouldBe 15
        cid.reasonDescription shouldContain "proprietary"
    }

    "0x20 -> paymentSystemBit true" {
        CidDirectHandler.decode(h("20"), lookups).paymentSystemBit shouldBe true
    }

    "interpret renders the structured CID summary" {
        val out = CidDirectHandler.interpret(h("40"), lookups)
        out shouldContain "CID"
        out shouldContain "TC"
        out shouldContain "Reason code: 0"
    }

    "interpret reports a Length error for wrong-length input" {
        CidDirectHandler.interpret(byteArrayOf(), lookups) shouldContain "Length error"
        CidDirectHandler.interpret(byteArrayOf(0, 0), lookups) shouldContain "Length error"
    }
})
