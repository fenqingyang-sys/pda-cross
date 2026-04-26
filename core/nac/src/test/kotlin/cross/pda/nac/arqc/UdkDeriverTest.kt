package cross.pda.nac.arqc

import cross.pda.codec.Hex
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

class UdkDeriverTest : StringSpec({

    "MDK + PAN + PSN derives stable UDK (Visa CVN10, self-pinned)" {
        val udk = UdkDeriver.derive(
            mdkHex = "0123456789ABCDEFFEDCBA9876543210",
            pan = "4761739001010119",
            psn = "01",
        )
        // Pinned after first GREEN run. TODO: replace with EMV Book 2 Annex
        // A2 published vector once we have access to it.
        Hex.encode(udk, uppercase = true) shouldBe "80A89A585BBF65C2F12814BE578EAAE1"
    }

    "MDK length must be 16 bytes" {
        runCatching {
            UdkDeriver.derive("00", pan = "4", psn = "0")
        }.exceptionOrNull()!!.message!! shouldContain "16 bytes"
    }
})
