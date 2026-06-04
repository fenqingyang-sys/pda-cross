package cross.pda.app.ui.pages

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class NacSendHistoryTitleTest : StringSpec({

    fun timestampAt(time: LocalTime): Long =
        LocalDate.of(2026, 6, 4)
            .atTime(time)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

    "auto send history title appends matched response data name after MTI" {
        val entry = SendEntry(
            seq = 2,
            hex = "AA".repeat(119),
            structured = "Message = 0230\nBit 39 = 00",
            source = SendSource.AUTO,
            timestamp = timestampAt(LocalTime.of(14, 45, 55)),
            ruleDataName = "DCC PreAuth OK",
        )

        sendHistoryCardTitle(entry) shouldBe
            "SEND #2 · auto · 14:45:55 · MTI 0230 DCC PreAuth OK · 119B"
    }

    "manual send history title does not display response data name" {
        val entry = SendEntry(
            seq = 3,
            hex = "AA".repeat(4),
            structured = "Message = 0230",
            source = SendSource.MANUAL,
            timestamp = timestampAt(LocalTime.of(14, 46, 0)),
            ruleDataName = "DCC PreAuth OK",
        )

        sendHistoryCardTitle(entry) shouldBe
            "SEND #3 · manual · 14:46:00 · MTI 0230 · 4B"
    }
})
