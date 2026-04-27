package cross.pda.nac.arqc

import cross.pda.codec.Hex
import cross.pda.nac.arqc.oracle.ArqcReferenceImpl
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

class UdkDeriverTest : StringSpec({

    "MDK + PAN + PSN derives stable UDK (cross-checked against ArqcReferenceImpl)" {
        val mdkHex = "0123456789ABCDEFFEDCBA9876543210"
        val pan = "4761739001010119"
        val psn = "01"

        val udk = UdkDeriver.derive(mdkHex = mdkHex, pan = pan, psn = psn)

        // Cross-check: independent reference implementation produces the same bytes.
        val oracle = ArqcReferenceImpl.deriveUdk(Hex.decode(mdkHex), pan, psn)
        udk.contentEquals(oracle) shouldBe true

        // Tripwire hex pin: catches drift if both implementations change in lockstep.
        Hex.encode(udk, uppercase = true) shouldBe "80A89A585BBF65C2F12814BE578EAAE1"
    }

    "MDK length must be 16 bytes" {
        runCatching {
            UdkDeriver.derive("00", pan = "4", psn = "0")
        }.exceptionOrNull()!!.message!! shouldContain "16 bytes"
    }
})
