package cross.pda.app.ui.pages

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Pure-logic tests for the Xor tab's state object after the V11 LogicPage
 * 6-op extension (`→ 01_FUNCTIONAL_PLAN.md F14`,
 * `→ 02_DELETION_CHECKLIST.md §1.2`).
 *
 * The 4 V10-only stub ops (sm2 / rsa / hash / b64) are removed - the enum
 * size guard pins the new shape so they cannot drift back in.
 */
class XorPageStateTest : StringSpec({

    "op enum exposes the V11 6-op set (XOR/AND/OR/NOT/LSHIFT/RSHIFT) plus LRC" {
        // 4 logical ops (xor/and/or/not), 2 shifts (lshift/rshift), 1 LRC retained.
        XorPageState.Op.entries.size shouldBe 7
        XorPageState.Op.entries.map { it.id }.toSet() shouldBe
            setOf("xor", "and", "or", "not", "lshift", "rshift", "lrc")
    }

    "stub V10 ops (sm2/rsa/hash/b64) are gone from the enum" {
        val ids = XorPageState.Op.entries.map { it.id }
        ids shouldBe ids.filter { it !in setOf("sm2", "rsa", "hash", "b64") }
    }

    "AND op runs Logic.and on two hex inputs" {
        XorPageState.run(XorPageState.Op.AND, "F0", "0F") shouldBe Result.success("00")
        XorPageState.run(XorPageState.Op.AND, "FF AA", "AA FF") shouldBe Result.success("AA AA")
    }

    "OR op runs Logic.or on two hex inputs" {
        XorPageState.run(XorPageState.Op.OR, "F0", "0F") shouldBe Result.success("FF")
        XorPageState.run(XorPageState.Op.OR, "00", "AA") shouldBe Result.success("AA")
    }

    "XOR op runs Logic.xor on two hex inputs" {
        XorPageState.run(XorPageState.Op.XOR, "F0", "0F") shouldBe Result.success("FF")
    }

    "NOT op complements the first input and ignores the second" {
        XorPageState.run(XorPageState.Op.NOT, "AA", "") shouldBe Result.success("55")
        XorPageState.run(XorPageState.Op.NOT, "00 FF", "ignored") shouldBe
            Result.success("FF 00")
    }

    "LRC op XORs all bytes of the first input into a single byte" {
        XorPageState.run(XorPageState.Op.LRC, "01 02 03", "") shouldBe Result.success("00")
        // 0x12 XOR 0x34 = 0x26
        XorPageState.run(XorPageState.Op.LRC, "12 34", "") shouldBe Result.success("26")
    }

    "LSHIFT op shifts the first input by the byte count of the second input" {
        // Second hex is parsed as the bit count (big-endian unsigned int).
        XorPageState.run(XorPageState.Op.LSHIFT, "01", "01") shouldBe Result.success("02")
        XorPageState.run(XorPageState.Op.LSHIFT, "FF", "04") shouldBe Result.success("F0")
        XorPageState.run(XorPageState.Op.LSHIFT, "01 80", "01") shouldBe Result.success("03 00")
    }

    "RSHIFT op shifts the first input by the byte count of the second input" {
        XorPageState.run(XorPageState.Op.RSHIFT, "F0", "04") shouldBe Result.success("0F")
        XorPageState.run(XorPageState.Op.RSHIFT, "01 80", "01") shouldBe Result.success("00 C0")
    }

    "AND with mismatched lengths surfaces a helpful error" {
        val r = XorPageState.run(XorPageState.Op.AND, "FF FF", "AA")
        r.isFailure shouldBe true
        r.exceptionOrNull()!!.message!!.contains("equal lengths") shouldBe true
    }

    "invalid hex input returns a failure (not throws)" {
        XorPageState.run(XorPageState.Op.XOR, "GG", "00").isFailure shouldBe true
        XorPageState.run(XorPageState.Op.AND, "0", "00").isFailure shouldBe true
    }

    "shift with empty count input defaults to zero shift" {
        XorPageState.run(XorPageState.Op.LSHIFT, "AB", "") shouldBe Result.success("AB")
        XorPageState.run(XorPageState.Op.RSHIFT, "CD", "") shouldBe Result.success("CD")
    }

    "lookupOp resolves canonical id and is null for retired stubs" {
        XorPageState.lookupOp("xor") shouldBe XorPageState.Op.XOR
        XorPageState.lookupOp("and") shouldBe XorPageState.Op.AND
        XorPageState.lookupOp("lshift") shouldBe XorPageState.Op.LSHIFT
        XorPageState.lookupOp("sm2") shouldBe null
        XorPageState.lookupOp("rsa") shouldBe null
        XorPageState.lookupOp("hash") shouldBe null
        XorPageState.lookupOp("b64") shouldBe null
    }
})
