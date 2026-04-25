package cross.pda.emvtlv.dict

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveAtLeastSize
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe

class BitFieldDictTest : StringSpec({

    val dict = BitFieldDict.loadBundled()

    "bundled dict loads the expected total row count" {
        // 816 rows generated from emvtlv_builtin_bitfield_tables.json (38 entries).
        dict.entries shouldHaveAtLeastSize 816
        dict.entries.size shouldBe 816
    }

    "bundled dict loads the 3 free-form specials" {
        dict.specials shouldHaveAtLeastSize 3
        dict.specials.size shouldBe 3
    }

    "lookup TVR (95, spec=1) returns 40 rows (5 bytes x 8 bits)" {
        val rows = dict.lookup("95", 1)
        rows.size shouldBe 40
        // Spot-check: byte 1 bit 8 = "Offline data authentication was not performed".
        val target = rows.first { it.byte == 1 && it.bit == 8 }
        target.text shouldBe "Offline data authentication was not performed"
    }

    "tag matching is case-insensitive" {
        dict.lookup("9f0d", 1).shouldNotBeEmpty()
        dict.lookup("9F0D", 1).shouldNotBeEmpty()
    }

    "MasterCard-spec entries are accessible at spec=4" {
        // DF8120 only exists at spec=4 (MasterCard) in the source dump.
        dict.lookup("DF8120", 4).shouldNotBeEmpty()
        // And NOT at spec=1.
        dict.lookup("DF8120", 1).shouldBe(emptyList())
    }

    "AIP (82, spec=1) carries the MasterCard-magstripe special" {
        val specials = dict.specialsFor("82", 1)
        specials.shouldNotBeEmpty()
        specials[0] shouldBe
            "特殊：当 spec=MasterCard 且 Byte2 Bit8 未置位时，额外输出 `Magstripe Mode has been selected`。"
    }
})
