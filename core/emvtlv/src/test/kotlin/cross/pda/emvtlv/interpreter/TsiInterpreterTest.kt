package cross.pda.emvtlv.interpreter

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe

private fun h(s: String): ByteArray {
    val clean = s.replace(" ", "").replace("\n", "")
    return ByteArray(clean.length / 2) { i ->
        clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}

class TsiInterpreterTest : StringSpec({

    "E0 00 sets ODA, cardholder verification, card risk management" {
        val tsi = TsiInterpreter.decode(h("E0 00"))
        val setFlags = tsi.flags.filter { it.set }
        setFlags shouldHaveSize 3
        setFlags.map { it.name } shouldBe listOf(
            "Offline data authentication was performed",
            "Cardholder verification was performed",
            "Card risk management was performed",
        )
    }

    "all-zero TSI -> no flags set" {
        val tsi = TsiInterpreter.decode(h("00 00"))
        tsi.flags.filter { it.set }.shouldBeEmpty()
        // Byte 1 has 6 defined bits, byte 2 has 0.
        tsi.flags shouldHaveSize 6
    }

    "wrong length throws WrongLength" {
        shouldThrow<InterpretException.WrongLength> {
            TsiInterpreter.decode(ByteArray(1))
        }
        shouldThrow<InterpretException.WrongLength> {
            TsiInterpreter.decode(ByteArray(3))
        }
    }

    "byte 2 RFU bits are not emitted" {
        // 0xFF in byte 2 is all RFU; byte 1 = 0x04 sets only bit 3 = script
        // processing. (Original test used 0x20 which is bit 6 = card risk
        // management, not bit 3 — fixed to match the byte's actual mask.)
        val tsi = TsiInterpreter.decode(h("04 FF"))
        val setFlags = tsi.flags.filter { it.set }
        setFlags shouldHaveSize 1
        setFlags[0].byteIndex shouldBe 1
        setFlags[0].bitNumber shouldBe 3
        setFlags[0].name shouldBe "Script processing was performed"
    }
})
