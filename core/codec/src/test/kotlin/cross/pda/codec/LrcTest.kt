package cross.pda.codec

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.byte
import io.kotest.property.arbitrary.byteArray
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll

class LrcTest : StringSpec({

    "lrc of empty is zero" {
        Lrc.of(byteArrayOf()) shouldBe 0x00.toByte()
    }

    "lrc of single byte is that byte" {
        Lrc.of(byteArrayOf(0xAB.toByte())) shouldBe 0xAB.toByte()
    }

    "lrc is xor of all bytes" {
        Lrc.of(byteArrayOf(0x01, 0x02, 0x04, 0x08)) shouldBe 0x0F.toByte()
    }

    "lrc of known ISO 1155 vector" {
        // STX "00" ETX frame: 02 30 30 03 (0x30 == ASCII '0'); 02 XOR 30 XOR 30 XOR 03 = 01
        Lrc.of(byteArrayOf(0x02, 0x30, 0x30, 0x03)) shouldBe 0x01.toByte()
    }

    "lrc over high bytes preserves sign when returned as Byte" {
        // 0xFF XOR 0x01 == 0xFE; stored as signed Byte (-2).
        Lrc.of(byteArrayOf(0xFF.toByte(), 0x01)) shouldBe 0xFE.toByte()
    }

    "appending lrc makes total xor zero (parity)" {
        checkAll(Arb.byteArray(Arb.int(0..64), Arb.byte())) { data ->
            val check = Lrc.of(data)
            Lrc.of(data + check) shouldBe 0x00.toByte()
        }
    }
})
