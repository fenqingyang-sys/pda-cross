package cross.pda.app.ui.pages

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

/**
 * Pure-logic tests for the Icc tab's state object. No Compose runtime is
 * involved — the Composable simply forwards UI input to [IccPageState] and
 * renders the resulting structures.
 *
 * The frame-builder vectors below are pinned against the wire bytes the legacy
 * `IccIsoCommand @ PDA.exe 0x0043c550` would produce, as documented in
 * `tmp/PDA_V10_outputs/reports/22_icc_tab_function_reverse.md`.
 */
class IccPageStateTest : StringSpec({

    // ─── Catalogue: t_iccinfo decoded rows ───────────────────────────────────

    "catalogue exposes 14 EMV rows when PBOC is unchecked" {
        val rows = IccPageState.commandsFor(IccPageState.CatalogueType.Emv)
        rows.shouldHaveSize(14)
        rows.first().name shouldBe "Application Block"
        rows.first().command shouldBe "841E0000"
        rows.first().alias shouldBe "8C1E"
    }

    "catalogue exposes 27 PBOC rows when PBOC is checked" {
        val rows = IccPageState.commandsFor(IccPageState.CatalogueType.Pboc)
        rows.shouldHaveSize(27)
    }

    "Verify PIN appears in both catalogues with PBOC having the standard 00200000" {
        val emvVerify = IccPageState.commandsFor(IccPageState.CatalogueType.Emv)
            .first { it.name == "Verify PIN" }
        emvVerify.command shouldBe "002000"

        val pbocVerify = IccPageState.commandsFor(IccPageState.CatalogueType.Pboc)
            .first { it.name == "Verify PIN" }
        pbocVerify.command shouldBe "00200000"
    }

    // ─── Reverse lookup (drives the dropdown's selected label) ──────────────

    "lookupCommand finds the matching template within the active type" {
        val cmd = IccPageState.lookupCommand("00880000", IccPageState.CatalogueType.Pboc)
        cmd shouldBe IccPageState.commandsFor(IccPageState.CatalogueType.Pboc)
            .first { it.command == "00880000" }
        cmd!!.name shouldBe "Internal Authenticate"
    }

    "lookupCommand is case-insensitive and tolerates whitespace" {
        val cmd = IccPageState.lookupCommand("00 88 00 00", IccPageState.CatalogueType.Pboc)
        cmd shouldBe IccPageState.commandsFor(IccPageState.CatalogueType.Pboc)
            .first { it.command == "00880000" }
    }

    "lookupCommand returns null for a custom command not in the catalogue" {
        IccPageState.lookupCommand("DEADBEEF", IccPageState.CatalogueType.Pboc) shouldBe null
    }

    "lookupCommand respects the active type — EMV's Verify PIN does not leak into PBOC" {
        // EMV Verify PIN is "002000" (3 bytes). Looking it up under PBOC must
        // miss, even though PBOC has its own "00200000" Verify PIN row.
        IccPageState.lookupCommand("002000", IccPageState.CatalogueType.Pboc) shouldBe null
        IccPageState.lookupCommand("002000", IccPageState.CatalogueType.Emv)!!.name shouldBe "Verify PIN"
    }

    "lookupCommand returns null when the input is blank" {
        IccPageState.lookupCommand("", IccPageState.CatalogueType.Pboc) shouldBe null
        IccPageState.lookupCommand("   ", IccPageState.CatalogueType.Pboc) shouldBe null
    }

    // ─── SW1 SW2 lookup ──────────────────────────────────────────────────────

    "9000 maps to success" {
        IccPageState.statusComment("9000") shouldContain "success"
    }

    "61xx wildcard expands to byte count" {
        IccPageState.statusComment("611A") shouldContain "26 bytes still available"
    }

    "6Cxx wildcard tells exact length" {
        IccPageState.statusComment("6C20") shouldContain "exact length=20"
    }

    "63Cx wildcard surfaces auth counter" {
        IccPageState.statusComment("63C2") shouldContain "counter=2"
    }

    "blank SW returns empty comment" {
        IccPageState.statusComment("") shouldBe ""
    }

    // ─── Hex helpers ─────────────────────────────────────────────────────────

    "cleanHex strips spaces and uppercases" {
        IccPageState.cleanHex("00 a4 04 00") shouldBe "00A40400"
    }

    "hexBytes accepts even-length hex" {
        val out = IccPageState.hexBytes("00A40400")!!
        out.size shouldBe 4
        out[0] shouldBe 0x00.toByte()
        out[1] shouldBe 0xA4.toByte()
    }

    "hexBytes rejects odd-length hex" {
        IccPageState.hexBytes("0A4") shouldBe null
    }

    // ─── PdaHelper frame builder (the core of this tab) ─────────────────────

    "ICC frame for Verify PIN with empty data and Le=0x100 matches reverse-engineered wire" {
        val cmd = IccPageState.hexBytes("00200000")!!
        val frame = IccPageState.buildPdaHelperFrame(slot = 0, cmd4 = cmd, dataIn = ByteArray(0), le = 0x100)
        // Payload = SUB(04) FUNC(01) SLOT(00) CLA(00) INS(20) P1(00) P2(00) LcHi(00) LcLo(00) LeHi(01) LeLo(00) = 11 bytes
        frame.payload.size shouldBe 11
        frame.lc shouldBe 0
        frame.isPicc shouldBe false
        // Wire = STX(02) LenHi(00) LenLo(0B) <11-byte payload> LRC
        // LRC = XOR over Len + payload, seed 0
        // = 0x00 ^ 0x0B ^ 0x04 ^ 0x01 ^ 0x00 ^ 0x00 ^ 0x20 ^ 0x00 ^ 0x00 ^ 0x00 ^ 0x00 ^ 0x01 ^ 0x00 = 0x2F
        IccPageState.bytesToHex(frame.wire, " ") shouldBe
            "02 00 0B 04 01 00 00 20 00 00 00 00 01 00 2F"
    }

    "PICC slot=0xFF flips FUNC byte to 0x0A" {
        val cmd = IccPageState.hexBytes("00A40400")!!
        val data = IccPageState.hexBytes("325041592E5359532E444446303141")!!  // 2PAY.SYS.DDF01 + filler
        val frame = IccPageState.buildPdaHelperFrame(slot = 0xFF, cmd4 = cmd, dataIn = data, le = 0)
        frame.isPicc shouldBe true
        // Bytes 0..2 of payload: SUB(04) FUNC(0A) SLOT(FF)
        frame.payload[0] shouldBe 0x04.toByte()
        frame.payload[1] shouldBe 0x0A.toByte()
        frame.payload[2] shouldBe 0xFF.toByte()
        frame.lc shouldBe data.size
    }

    "Lc field is encoded big-endian across 2 bytes" {
        val cmd = IccPageState.hexBytes("00B20000")!!
        val data = ByteArray(0x123) { (it and 0xFF).toByte() }
        val frame = IccPageState.buildPdaHelperFrame(slot = 0, cmd4 = cmd, dataIn = data, le = 0)
        // Payload offset 7 (after SUB FUNC SLOT CLA INS P1 P2) = LcHi
        frame.payload[7] shouldBe 0x01.toByte()
        frame.payload[8] shouldBe 0x23.toByte()
    }

    "LRC seed is 0 and computed over LenHi LenLo + payload" {
        val cmd = IccPageState.hexBytes("00840000")!!
        val frame = IccPageState.buildPdaHelperFrame(slot = 0, cmd4 = cmd, dataIn = ByteArray(0), le = 8)
        var expect = 0
        for (i in 1..frame.wire.size - 2) expect = expect xor frame.wire[i].toInt()
        (expect and 0xFF) shouldBe (frame.wire.last().toInt() and 0xFF)
    }

    // ─── Execute simulator ──────────────────────────────────────────────────

    "simulateExecute rejects 6-char command" {
        val r = IccPageState.simulateExecute(
            commandHex = "002000", // 6 chars — 3 bytes, not 4
            leHex = "00",
            inDataHex = "",
            readerHex = "00",
            autoGet = true,
        )
        r.ok shouldBe false
        r.log shouldContain "Invalid command"
    }

    "simulateExecute rejects odd in-data" {
        val r = IccPageState.simulateExecute(
            commandHex = "00200000",
            leHex = "00",
            inDataHex = "ABC",
            readerHex = "00",
            autoGet = true,
        )
        r.ok shouldBe false
        r.log shouldContain "Invalid in data"
    }

    "simulateExecute treats Le=00 as 0x100" {
        val r = IccPageState.simulateExecute(
            commandHex = "00200000",
            leHex = "00",
            inDataHex = "",
            readerHex = "00",
            autoGet = true,
        )
        r.ok shouldBe true
        r.log shouldContain "Le=00"
    }

    "simulateExecute rejects Le >0x7D0" {
        val r = IccPageState.simulateExecute(
            commandHex = "00200000",
            leHex = "FFFF",
            inDataHex = "",
            readerHex = "00",
            autoGet = true,
        )
        r.ok shouldBe false
        r.log shouldContain "Le too large"
    }

    "simulateExecute Verify PIN returns 63C2 (counter=2)" {
        val r = IccPageState.simulateExecute(
            commandHex = "00200000",
            leHex = "00",
            inDataHex = "",
            readerHex = "00",
            autoGet = true,
        )
        r.ok shouldBe true
        r.sw shouldBe "63C2"
        r.outLen shouldBe 0
    }

    "simulateExecute SELECT returns 9000 with FCI bytes" {
        val r = IccPageState.simulateExecute(
            commandHex = "00A40400",
            leHex = "00",
            inDataHex = "325041592E5359532E444446303141",
            readerHex = "00",
            autoGet = true,
        )
        r.ok shouldBe true
        r.sw shouldBe "9000"
        r.outLen shouldBe 24
    }

    // ─── Reset / Close / Load Reader simulators ──────────────────────────────

    "simulateReset fails when port is -1 with the legacy error string" {
        val r = IccPageState.simulateReset(readerHex = "00", port = "-1", autoGet = true)
        r.ok shouldBe false
        r.log shouldContain "RS232 Port Was NOT Set"
    }

    "simulateReset for ICC slot returns ATR and ICCAUTORESP if autoGet on" {
        val r = IccPageState.simulateReset(readerHex = "00", port = "COM1", autoGet = true)
        r.ok shouldBe true
        r.atrHex shouldContain "3B 6E 00 00"
        r.log shouldContain "ICCAUTORESP"
    }

    "simulateReset for PICC slot uses FUNC=0A and reports UID" {
        val r = IccPageState.simulateReset(readerHex = "FF", port = "USB", autoGet = false)
        r.ok shouldBe true
        r.atrHex shouldContain "04 11 22 33"
        r.log shouldContain "FUNC=0A"
    }

    "simulateClose for PICC reports PICC module closed" {
        val r = IccPageState.simulateClose(readerHex = "FF")
        r.ok shouldBe true
        r.log shouldContain "PICC module closed!"
    }

    "simulateClose for ICC slot reports the slot number" {
        val r = IccPageState.simulateClose(readerHex = "01")
        r.log shouldContain "ICC in slot #01 closed!"
    }

    "simulateLoadReader lists the four PdaHelper artefacts" {
        val r = IccPageState.simulateLoadReader()
        r.ok shouldBe true
        r.log shouldContain "PdaHelperPxx.bin"
        r.log shouldContain "PdaHelperSxx.bin"
        r.log shouldContain "PdaHelperSxx_sig.bin"
        r.log shouldContain "PdaHelper.c"
    }
})
