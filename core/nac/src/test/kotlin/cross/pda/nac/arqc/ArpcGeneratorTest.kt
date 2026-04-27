package cross.pda.nac.arqc

import cross.pda.codec.Hex
import cross.pda.nac.arqc.oracle.ArqcReferenceImpl
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class ArpcGeneratorTest : StringSpec({

    val udk = UdkDeriver.derive(
        mdkHex = "0123456789ABCDEFFEDCBA9876543210",
        pan = "4761739001010119",
        psn = "01",
    )

    "generate is stable (cross-checked against ArqcReferenceImpl)" {
        val arqc = Hex.decode("0123456789ABCDEF")
        val arc = "00".toByteArray(Charsets.US_ASCII)
        val arpc = ArpcGenerator.generate(udk, arqc, arc)

        // Cross-check: independent reference implementation produces the same bytes.
        val oracle = ArqcReferenceImpl.generateArpcMethod1(udk, arqc, arc)
        arpc.contentEquals(oracle) shouldBe true

        // Tripwire hex pin: catches drift if both implementations change in lockstep.
        Hex.encode(arpc, uppercase = true) shouldBe "6E465CFBE1819A72"
    }

    "different ARC produces different ARPC" {
        val arqc = Hex.decode("0123456789ABCDEF")
        val arpc1 = ArpcGenerator.generate(udk, arqc, "00".toByteArray(Charsets.US_ASCII))
        val arpc2 = ArpcGenerator.generate(udk, arqc, "59".toByteArray(Charsets.US_ASCII))
        (arpc1.contentEquals(arpc2)) shouldBe false
    }

    "ARQC must be 8 bytes" {
        val ex = runCatching {
            ArpcGenerator.generate(udk, ByteArray(7), "00".toByteArray())
        }.exceptionOrNull()!!
        ex.message!! shouldBe "ARQC must be 8 bytes"
    }
})
