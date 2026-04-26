package cross.pda.app.ui.pages

import cross.pda.app.ui.dialogs.BitDataRow as UiBitDataRow
import cross.pda.app.ui.dialogs.RuleData as UiRuleData
import cross.pda.storage.BitDataRow as StorageBitDataRow
import cross.pda.storage.RuleData as StorageRuleData
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Round-trip + label/code lookup tests for [BitDataMapper].
 *
 * Locks in the dropdown labels against PDA's `Bit Data Setting` combo
 * (Fixed / Echo / Increase / Random / Get Time / Get Pan / Get Expiry
 * / Gen Mac) and the canonical 1..8 slot mapping confirmed by the
 * dispatch table reverse (see `PDA_V10_outputs/reports/18`).
 */
class BitDataMapperTest : StringSpec({

    "RuleData round-trips paramId injection" {
        val ui = UiRuleData(id = 7, name = "DCC Sale OK")
        val storage: StorageRuleData = ui.toStorage(paramId = 1)
        storage shouldBe StorageRuleData(paramId = 1, id = 7, name = "DCC Sale OK")
        storage.toUi() shouldBe ui
    }

    "BitDataRow translates bit 0 with code 8 (BMI Increase) to 'Message' / 'Increase'" {
        val storage = StorageBitDataRow(
            paramId = 1, dataId = 31, bitNo = 0, genrule = 8, bitdata = "2|1",
        )
        storage.toUi() shouldBe UiBitDataRow(bit = "Message", rule = "Increase", a = "2|1")
    }

    "BitDataRow translates bit 39 to 'Bit39' and back" {
        val storage = StorageBitDataRow(
            paramId = 1, dataId = 31, bitNo = 39, genrule = 1, bitdata = "00",
        )
        val ui = storage.toUi()
        ui shouldBe UiBitDataRow(bit = "Bit39", rule = "Fixed", a = "00")
        ui.toStorage(paramId = 1, dataId = 31) shouldBe storage
    }

    "parseBitToken accepts 'Message', 'Bit39', 'bit42', '7' and empty" {
        parseBitToken("Message") shouldBe 0
        parseBitToken("message") shouldBe 0
        parseBitToken("Bit39") shouldBe 39
        parseBitToken("bit42") shouldBe 42
        parseBitToken("7") shouldBe 7
        parseBitToken("") shouldBe 0
        parseBitToken("garbage") shouldBe 0
    }

    "bitDataLabelOf maps every PDA code 1..8" {
        bitDataLabelOf(1) shouldBe "Fixed"
        bitDataLabelOf(2) shouldBe "Echo"
        bitDataLabelOf(3) shouldBe "Random"
        bitDataLabelOf(4) shouldBe "Get Time"
        bitDataLabelOf(5) shouldBe "Get Pan"
        bitDataLabelOf(6) shouldBe "Get Expiry"
        bitDataLabelOf(7) shouldBe "Gen Mac"
        bitDataLabelOf(8) shouldBe "Increase"
        bitDataLabelOf(99) shouldBe "Fixed" // unknown code defaults to Fixed
    }

    "bitDataCodeOf is the inverse of bitDataLabelOf for codes 1..8" {
        for (code in 1..8) {
            bitDataCodeOf(bitDataLabelOf(code)) shouldBe code
        }
    }

    "bitDataCodeOf maps empty / unknown labels to FIXED (1)" {
        bitDataCodeOf("") shouldBe 1
        bitDataCodeOf("Fixed") shouldBe 1
        bitDataCodeOf("nonsense") shouldBe 1
    }

    "Storage round-trip preserves all 8 PDA codes verbatim" {
        for (code in 1..8) {
            val storage = StorageBitDataRow(
                paramId = 2, dataId = 5, bitNo = 41, genrule = code, bitdata = "x",
            )
            val ui = storage.toUi()
            ui.toStorage(paramId = 2, dataId = 5) shouldBe storage
        }
    }

    "BIT_DATA_RULE_LABELS exposes the 8 PDA dropdown options in order" {
        BIT_DATA_RULE_LABELS shouldBe listOf(
            "Fixed",
            "Echo",
            "Increase",
            "Random",
            "Get Time",
            "Get Pan",
            "Get Expiry",
            "Gen Mac",
        )
    }

    "Every dropdown label resolves to a known integer code" {
        // Locking this contract prevents future label tweaks from silently
        // falling through to the FIXED default in bitDataCodeOf.
        for (label in BIT_DATA_RULE_LABELS) {
            bitDataCodeOf(label) shouldBe when (label) {
                "Fixed" -> 1
                "Echo" -> 2
                "Random" -> 3
                "Get Time" -> 4
                "Get Pan" -> 5
                "Get Expiry" -> 6
                "Gen Mac" -> 7
                "Increase" -> 8
                else -> error("Unhandled label in test: $label")
            }
        }
    }
})
