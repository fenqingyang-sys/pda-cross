package cross.pda.emvtlv.dict

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

class TagEnumDictTest : StringSpec({

    val dict = TagEnumDict.loadBundled()

    "bundled dict loads the expected row count" {
        // 9 tags x N values each = 59 rows in the source dump.
        dict.entries.size shouldBe 59
    }

    "9C (Transaction Type) value 0x00 = Goods/Service" {
        dict.lookup("9C", 1, 0) shouldBe "Goods/Service"
    }

    "9C value 0x09 = Cashback" {
        dict.lookup("9C", 1, 9) shouldBe "Cashback"
    }

    "lookup returns null for an unknown value" {
        dict.lookup("9C", 1, 0xFF) shouldBe null
    }

    "lookup returns null for an unregistered tag" {
        dict.lookup("9F02", 1, 0) shouldBe null
    }

    "DF06 (CAPK Hash Algorithm) lives at spec=2 (PBOC)" {
        dict.hasEntry("DF06", 2) shouldBe true
        dict.hasEntry("DF06", 1) shouldBe false
        dict.lookup("DF06", 2, 1) shouldNotBe null
    }
})
