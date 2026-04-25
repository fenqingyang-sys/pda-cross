package cross.pda.emvtlv.interpreter

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe

private fun h(s: String): ByteArray {
    val clean = s.replace(" ", "").replace("\n", "")
    return ByteArray(clean.length / 2) { i ->
        clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}

class TvrAndIacInterpreterTest : StringSpec({

    "TvrInterpreter delegates to ActionCode layout" {
        val tvr = TvrInterpreter.decode(h("80 00 00 00 00"))
        val setFlags = tvr.flags.filter { it.set }
        setFlags shouldHaveSize 1
        setFlags[0].name shouldBe "Offline data authentication was not performed"
    }

    "IacInterpreter DENIAL produces same bit layout as TVR" {
        val iac = IacInterpreter.decode(h("80 00 00 00 00"), IacKind.DENIAL)
        iac.kind shouldBe IacKind.DENIAL
        iac.flags.filter { it.set } shouldHaveSize 1
    }

    "IacInterpreter ONLINE kind label preserved" {
        val iac = IacInterpreter.decode(h("00 40 00 00 00"), IacKind.ONLINE)
        iac.kind shouldBe IacKind.ONLINE
    }

    "IacInterpreter DEFAULT kind label preserved" {
        val iac = IacInterpreter.decode(h("00 00 00 00 00"), IacKind.DEFAULT)
        iac.kind shouldBe IacKind.DEFAULT
    }
})
