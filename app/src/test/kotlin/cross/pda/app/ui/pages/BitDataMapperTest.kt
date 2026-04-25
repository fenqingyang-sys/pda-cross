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
 * Locks in the integer-code contract so it stays in sync with
 * `cross.pda.nac.generation.BitDataType` (1=FIXED..9=INCREASE), and
 * exercises the non-trivial `bitNo` ↔ `bit` translation:
 *  - 0 ↔ "Message"
 *  - 39 ↔ "Bit39"
 *  - empty / unknown rule labels → FIXED (code 1).
 */
class BitDataMapperTest : StringSpec({

    "RuleData round-trips paramId injection" {
        val ui = UiRuleData(id = 7, name = "DCC Sale OK")
        val storage: StorageRuleData = ui.toStorage(paramId = 1)
        storage shouldBe StorageRuleData(paramId = 1, id = 7, name = "DCC Sale OK")
        storage.toUi() shouldBe ui
    }

    "BitDataRow translates bit 0 to 'Message'" {
        val storage = StorageBitDataRow(
            paramId = 1, dataId = 31, bitNo = 0, genrule = 8, bitdata = "2|1",
        )
        storage.toUi() shouldBe UiBitDataRow(bit = "Message", rule = "MTI", a = "2|1")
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

    "bitDataLabelOf maps every supported code" {
        bitDataLabelOf(1) shouldBe "Fixed"
        bitDataLabelOf(2) shouldBe "Echo"
        bitDataLabelOf(3) shouldBe "Track"
        bitDataLabelOf(4) shouldBe "Get Time"
        bitDataLabelOf(5) shouldBe "Get PAN"
        bitDataLabelOf(6) shouldBe "Get Expiry"
        bitDataLabelOf(7) shouldBe "Gen MAC"
        bitDataLabelOf(8) shouldBe "MTI"
        bitDataLabelOf(9) shouldBe "Increase"
        bitDataLabelOf(99) shouldBe "Fixed" // unknown code defaults to Fixed
    }

    "bitDataCodeOf is the inverse of bitDataLabelOf for known labels" {
        for (code in 1..9) {
            bitDataCodeOf(bitDataLabelOf(code)) shouldBe code
        }
    }

    "bitDataCodeOf maps empty / unknown labels to FIXED (1)" {
        bitDataCodeOf("") shouldBe 1
        bitDataCodeOf("Fixed") shouldBe 1
        bitDataCodeOf("nonsense") shouldBe 1
    }

    "Round-trip preserves all 9 supported codes" {
        for (code in 1..9) {
            val storage = StorageBitDataRow(
                paramId = 2, dataId = 5, bitNo = 41, genrule = code, bitdata = "x",
            )
            val ui = storage.toUi()
            ui.toStorage(paramId = 2, dataId = 5) shouldBe storage
        }
    }
})
