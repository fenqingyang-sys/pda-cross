package cross.pda.emvtlv.interpreter

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

private fun h(s: String): ByteArray {
    val clean = s.replace(" ", "").replace("\n", "")
    return ByteArray(clean.length / 2) { i ->
        clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}

class CidInterpreterTest : StringSpec({

    "0x00 -> AAC, no advice, reason 0 No information given" {
        val cid = CidInterpreter.decode(h("00"))
        cid.cryptogramType shouldBe CryptogramType.AAC
        cid.adviceRequired shouldBe false
        cid.paymentSystemBit shouldBe false
        cid.reasonCode shouldBe 0
        cid.reasonDescription shouldBe "No information given"
    }

    "0x40 -> TC" {
        CidInterpreter.decode(h("40")).cryptogramType shouldBe CryptogramType.TC
    }

    "0x80 -> ARQC" {
        CidInterpreter.decode(h("80")).cryptogramType shouldBe CryptogramType.ARQC
    }

    "0xC0 -> RFU" {
        CidInterpreter.decode(h("C0")).cryptogramType shouldBe CryptogramType.RFU
    }

    "0x08 -> adviceRequired true, AAC" {
        val cid = CidInterpreter.decode(h("08"))
        cid.adviceRequired shouldBe true
        cid.cryptogramType shouldBe CryptogramType.AAC
    }

    "0x03 -> reason 3 Issuer authentication failed" {
        val cid = CidInterpreter.decode(h("03"))
        cid.reasonCode shouldBe 3
        cid.reasonDescription shouldBe "Issuer authentication failed"
    }

    "0x0F -> reason 15 proprietary" {
        val cid = CidInterpreter.decode(h("0F"))
        cid.reasonCode shouldBe 15
        cid.reasonDescription shouldContain "proprietary"
    }

    "wrong length throws WrongLength" {
        shouldThrow<InterpretException.WrongLength> {
            CidInterpreter.decode(ByteArray(0))
        }
        shouldThrow<InterpretException.WrongLength> {
            CidInterpreter.decode(ByteArray(2))
        }
    }

    "0x20 -> paymentSystemBit true" {
        CidInterpreter.decode(h("20")).paymentSystemBit shouldBe true
    }
})
