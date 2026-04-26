package cross.pda.app.ui.pages

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Pins [criteriaLabelToCode] / [criteriaCodeToLabel] against the PDA
 * BMI.dmp criteria encoding (reports/16 §3.3): -1=Normal, 0=ExtraBit,
 * 1=Bitmap. Empty / unknown labels fall back to Normal so blank UI
 * cells round-trip predictably.
 */
class RspRuleMapperTest : StringSpec({

    "criteriaLabelToCode 'Normal' returns -1" {
        criteriaLabelToCode("Normal") shouldBe -1
    }

    "criteriaLabelToCode 'ExtraBit' returns 0" {
        criteriaLabelToCode("ExtraBit") shouldBe 0
    }

    "criteriaLabelToCode 'Bitmap' returns 1" {
        criteriaLabelToCode("Bitmap") shouldBe 1
    }

    "criteriaLabelToCode '' returns -1 (Normal default)" {
        criteriaLabelToCode("") shouldBe -1
    }

    "criteriaCodeToLabel(-1) returns 'Normal'" {
        criteriaCodeToLabel(-1) shouldBe "Normal"
    }

    "criteriaCodeToLabel(0) returns 'ExtraBit'" {
        criteriaCodeToLabel(0) shouldBe "ExtraBit"
    }

    "criteriaCodeToLabel(1) returns 'Bitmap'" {
        criteriaCodeToLabel(1) shouldBe "Bitmap"
    }

    "criteriaCodeToLabel(99) returns 'Normal' (fallback)" {
        criteriaCodeToLabel(99) shouldBe "Normal"
    }

    "round-trip Normal label" {
        criteriaCodeToLabel(criteriaLabelToCode("Normal")) shouldBe "Normal"
    }

    "round-trip ExtraBit label" {
        criteriaCodeToLabel(criteriaLabelToCode("ExtraBit")) shouldBe "ExtraBit"
    }

    "round-trip Bitmap label" {
        criteriaCodeToLabel(criteriaLabelToCode("Bitmap")) shouldBe "Bitmap"
    }
})
