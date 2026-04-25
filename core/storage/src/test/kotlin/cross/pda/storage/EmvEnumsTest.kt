package cross.pda.storage

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Round-trip coverage for the three EMV dictionary enums
 * ([EmvSpec], [EmvSource], [EmvDataClass]): verifies `code`,
 * `fromCode`, `fromDisplay`, and rejection of unknown inputs.
 */
class EmvEnumsTest : StringSpec({

    // ---------- EmvSpec (bitmask) ---------------------------------------

    "EmvSpec code values match the PDA bitmask" {
        EmvSpec.GENERAL.code shouldBe 1
        EmvSpec.PBOC_UP.code shouldBe 2
        EmvSpec.MASTERCARD.code shouldBe 4
        EmvSpec.VISA.code shouldBe 8
        EmvSpec.AMEX.code shouldBe 16
        EmvSpec.DISCOVER.code shouldBe 32
        EmvSpec.FLASH.code shouldBe 64
        EmvSpec.JCB.code shouldBe 128
    }

    "EmvSpec.fromCode is the inverse of .code for every entry" {
        EmvSpec.entries.forEach { spec ->
            EmvSpec.fromCode(spec.code) shouldBe spec
        }
    }

    "EmvSpec.fromDisplay maps every PDA label (including PBOC/UP spelling)" {
        EmvSpec.fromDisplay("General") shouldBe EmvSpec.GENERAL
        EmvSpec.fromDisplay("PBOC/UP") shouldBe EmvSpec.PBOC_UP
        EmvSpec.fromDisplay("MasterCard") shouldBe EmvSpec.MASTERCARD
        EmvSpec.fromDisplay("VISA") shouldBe EmvSpec.VISA
        EmvSpec.fromDisplay("AMEX") shouldBe EmvSpec.AMEX
        EmvSpec.fromDisplay("Discover") shouldBe EmvSpec.DISCOVER
        EmvSpec.fromDisplay("Flash") shouldBe EmvSpec.FLASH
        EmvSpec.fromDisplay("JCB") shouldBe EmvSpec.JCB
    }

    "EmvSpec.fromCode rejects an unknown code" {
        shouldThrow<IllegalArgumentException> { EmvSpec.fromCode(3) }
        shouldThrow<IllegalArgumentException> { EmvSpec.fromCode(0) }
    }

    "EmvSpec.fromDisplay rejects an unknown label" {
        shouldThrow<IllegalArgumentException> { EmvSpec.fromDisplay("mastercard") }
        shouldThrow<IllegalArgumentException> { EmvSpec.fromDisplay("") }
    }

    // ---------- EmvSource ------------------------------------------------

    "EmvSource codes are sequential 1..7" {
        EmvSource.TERMINAL.code shouldBe 1
        EmvSource.ISSUER.code shouldBe 2
        EmvSource.ICC.code shouldBe 3
        EmvSource.ICC_TERMINAL.code shouldBe 4
        EmvSource.ICC_ISSUER.code shouldBe 5
        EmvSource.TERM_ISSUER.code shouldBe 6
        EmvSource.ICC_TERML_ISSUER.code shouldBe 7
    }

    "EmvSource.fromCode round-trips every entry" {
        EmvSource.entries.forEach { src ->
            EmvSource.fromCode(src.code) shouldBe src
        }
    }

    "EmvSource.fromDisplay maps every PDA label (preserves 'Terml' typo)" {
        EmvSource.fromDisplay("Terminal") shouldBe EmvSource.TERMINAL
        EmvSource.fromDisplay("Issuer") shouldBe EmvSource.ISSUER
        EmvSource.fromDisplay("ICC") shouldBe EmvSource.ICC
        EmvSource.fromDisplay("ICC/Terminal") shouldBe EmvSource.ICC_TERMINAL
        EmvSource.fromDisplay("ICC/Issuer") shouldBe EmvSource.ICC_ISSUER
        EmvSource.fromDisplay("Term/Issuer") shouldBe EmvSource.TERM_ISSUER
        EmvSource.fromDisplay("ICC/Terml/Issuer") shouldBe EmvSource.ICC_TERML_ISSUER
    }

    "EmvSource rejects unknown inputs" {
        shouldThrow<IllegalArgumentException> { EmvSource.fromCode(0) }
        shouldThrow<IllegalArgumentException> { EmvSource.fromCode(8) }
        shouldThrow<IllegalArgumentException> { EmvSource.fromDisplay("icc") }
    }

    // ---------- EmvDataClass --------------------------------------------

    "EmvDataClass codes are sequential 1..6" {
        EmvDataClass.NUMERIC.code shouldBe 1
        EmvDataClass.BCD_NUMBER.code shouldBe 2
        EmvDataClass.BINARY.code shouldBe 3
        EmvDataClass.AN_ANS.code shouldBe 4
        EmvDataClass.TRACK_2_3.code shouldBe 5
        EmvDataClass.VARIOUS.code shouldBe 6
    }

    "EmvDataClass.fromCode round-trips every entry" {
        EmvDataClass.entries.forEach { dc ->
            EmvDataClass.fromCode(dc.code) shouldBe dc
        }
    }

    "EmvDataClass.fromDisplay maps every PDA label" {
        EmvDataClass.fromDisplay("Numeric") shouldBe EmvDataClass.NUMERIC
        EmvDataClass.fromDisplay("Bcd Number") shouldBe EmvDataClass.BCD_NUMBER
        EmvDataClass.fromDisplay("Binary") shouldBe EmvDataClass.BINARY
        EmvDataClass.fromDisplay("An/Ans") shouldBe EmvDataClass.AN_ANS
        EmvDataClass.fromDisplay("Track 2/3") shouldBe EmvDataClass.TRACK_2_3
        EmvDataClass.fromDisplay("Various") shouldBe EmvDataClass.VARIOUS
    }

    "EmvDataClass rejects unknown inputs" {
        shouldThrow<IllegalArgumentException> { EmvDataClass.fromCode(0) }
        shouldThrow<IllegalArgumentException> { EmvDataClass.fromCode(7) }
        shouldThrow<IllegalArgumentException> { EmvDataClass.fromDisplay("binary") }
    }
})
