package cross.pda.app.ui.pages

import cross.pda.app.ui.dialogs.ResponseRule
import cross.pda.storage.RspRule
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

    // ── Legacy PDA bit-no sentinel display ─────────────────────────────────
    //
    // OLD PDA stores `bitno = -1` as the "no specific bit" sentinel and
    // shows a blank `Bit` cell for those rows (image #20 of SBI dump).
    // pda-cross must mirror that so SBI.dmp / BMI.dmp display identically.

    "RspRule.toUi: bitNo = -1 shows blank Bit cell (legacy sentinel)" {
        val r = RspRule(
            paramId = 1, msgCode = "0200", procCode = "000000",
            bitNo = -1, criteria = -1, length = 0, offset = 0,
            value = "", dataId = 2,
        )
        r.toUi().bit shouldBe ""
    }

    "RspRule.toUi: bitNo = 4 shows 'Bit4'" {
        val r = RspRule(
            paramId = 1, msgCode = "0200", procCode = "000000",
            bitNo = 4, criteria = -1, length = 0, offset = 0,
            value = "000000030000", dataId = 42,
        )
        r.toUi().bit shouldBe "Bit4"
    }

    "RspRule.toUi: length = 0 with non-zero offset still hides offset (matches OLD PDA UI)" {
        val r = RspRule(
            paramId = 1, msgCode = "0200", procCode = "000000",
            bitNo = 63, criteria = 0, length = 0, offset = 0,
            value = "TTDCC", dataId = 33,
        )
        r.toUi().off shouldBe ""
        r.toUi().len shouldBe ""
    }

    "parseBitNo of blank yields legacy sentinel -1" {
        // New rules added from the UI must round-trip into storage as
        // bitNo=-1 so they behave like OLD PDA "no bit" rules in the
        // matcher (msg/msg+proc fallback level).
        parseBitNo("") shouldBe -1
        parseBitNo("  ") shouldBe -1
    }

    "parseBitNo of 'Bit4' yields 4" {
        parseBitNo("Bit4") shouldBe 4
    }

    "round-trip blank Bit cell preserves bitNo = -1" {
        val ui = ResponseRule(
            msg = "0200", proc = "000000",
            bit = "", off = "", len = "",
            crit = "Normal", value = "", rsp = "2",
        )
        val storage = ui.toStorage(paramId = 1)
        storage.bitNo shouldBe -1
        storage.criteria shouldBe -1
        storage.length shouldBe 0
        storage.offset shouldBe 0
        storage.value shouldBe ""
        storage.dataId shouldBe 2
    }

    "pickRuleDataForResponseRule replaces the selected rule rsp id" {
        val rules = listOf(
            ResponseRule(msg = "0200", proc = "000000", value = "000000001065", rsp = "21"),
            ResponseRule(msg = "0200", proc = "000000", value = "000000012800", rsp = "13"),
        )

        val updated = pickRuleDataForResponseRule(
            rules = rules,
            ruleIndex = 0,
            dataId = 47,
        )

        updated shouldBe rules[0].copy(rsp = "47")
    }

    "pickRuleDataForResponseRule returns null for a stale rule index" {
        val rules = listOf(ResponseRule(msg = "0200", proc = "000000", rsp = "21"))

        pickRuleDataForResponseRule(
            rules = rules,
            ruleIndex = 2,
            dataId = 47,
        ) shouldBe null
    }
})
