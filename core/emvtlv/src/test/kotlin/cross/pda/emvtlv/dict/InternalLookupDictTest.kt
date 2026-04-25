package cross.pda.emvtlv.dict

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class InternalLookupDictTest : StringSpec({

    val dict = InternalLookupDict.loadBundled()

    "bundled dict loads 34 lookup blocks" {
        dict.lookups.size shouldBe 34
    }

    "bundled dict loads 10 bitmask blocks" {
        dict.bitmasks.size shouldBe 10
    }

    "bundled dict loads 4 ARC entries" {
        dict.arc8a.size shouldBe 4
    }

    "lookup cryptogram_type_ac_type by value" {
        dict.lookup("cryptogram_type_ac_type", 0) shouldBe "AAC"
        dict.lookup("cryptogram_type_ac_type", 1) shouldBe "TC"
        dict.lookup("cryptogram_type_ac_type", 2) shouldBe "ARQC"
    }

    "lookup cid_reason_advice_code 0 maps to 'No information given'" {
        dict.lookup("cid_reason_advice_code", 0) shouldBe "No information given"
    }

    "unknown slug returns null" {
        dict.lookup("nope_no_such_thing", 0) shouldBe null
    }

    "bitmask iad_cvr_byte5_high_nibble_flags has bit 8 entry" {
        val rows = dict.bitmask("iad_cvr_byte5_high_nibble_flags")!!
        rows.first { it.bit == 8 }.text shouldBe
            "Issuer Authentication Performed and Failed"
    }

    "ARC code Y1 = Offline approved" {
        dict.arc("Y1") shouldBe "Offline approved"
    }

    "ARC code Z3 = Unable to go online, offline declined" {
        dict.arc("Z3") shouldBe "Unable to go online, offline declined"
    }

    "ARC unknown returns null" {
        dict.arc("ZZ") shouldBe null
    }
})
