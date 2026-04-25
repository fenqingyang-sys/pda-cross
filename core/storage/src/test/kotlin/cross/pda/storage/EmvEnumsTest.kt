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
        EmvSpec.JCB.code shouldBe 16
        EmvSpec.AMEX.code shouldBe 32
        EmvSpec.DISCOVER.code shouldBe 64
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
        EmvSpec.fromDisplay("JCB") shouldBe EmvSpec.JCB
        EmvSpec.fromDisplay("AMEX") shouldBe EmvSpec.AMEX
        EmvSpec.fromDisplay("Discover") shouldBe EmvSpec.DISCOVER
    }

    "EmvSpec.fromCode rejects an unknown code" {
        shouldThrow<IllegalArgumentException> { EmvSpec.fromCode(3) }
        shouldThrow<IllegalArgumentException> { EmvSpec.fromCode(0) }
        shouldThrow<IllegalArgumentException> { EmvSpec.fromCode(128) }
    }

    "EmvSpec.fromDisplay rejects an unknown label" {
        shouldThrow<IllegalArgumentException> { EmvSpec.fromDisplay("mastercard") }
        shouldThrow<IllegalArgumentException> { EmvSpec.fromDisplay("Flash") }
        shouldThrow<IllegalArgumentException> { EmvSpec.fromDisplay("") }
    }

    // ---------- EmvSource (bitmask 1..7) ---------------------------------

    "EmvSource flag bits are 1, 2, 4" {
        EmvSourceFlag.ICC.bit shouldBe 1
        EmvSourceFlag.TERMINAL.bit shouldBe 2
        EmvSourceFlag.ISSUER.bit shouldBe 4
    }

    "EmvSource singletons map to their PDA mask values" {
        EmvSource.ICC.mask shouldBe 1
        EmvSource.TERMINAL.mask shouldBe 2
        EmvSource.ICC_TERMINAL.mask shouldBe 3
        EmvSource.ISSUER.mask shouldBe 4
        EmvSource.ICC_ISSUER.mask shouldBe 5
        EmvSource.TERM_ISSUER.mask shouldBe 6
        EmvSource.ICC_TERML_ISSUER.mask shouldBe 7
    }

    "EmvSource.has reports membership for each flag" {
        val ti = EmvSource.TERM_ISSUER
        ti.has(EmvSourceFlag.ICC) shouldBe false
        ti.has(EmvSourceFlag.TERMINAL) shouldBe true
        ti.has(EmvSourceFlag.ISSUER) shouldBe true

        val all = EmvSource.ICC_TERML_ISSUER
        all.has(EmvSourceFlag.ICC) shouldBe true
        all.has(EmvSourceFlag.TERMINAL) shouldBe true
        all.has(EmvSourceFlag.ISSUER) shouldBe true
    }

    "EmvSource.flags exposes the active set of flags" {
        EmvSource.ICC_TERMINAL.flags shouldBe setOf(EmvSourceFlag.ICC, EmvSourceFlag.TERMINAL)
        EmvSource.ISSUER.flags shouldBe setOf(EmvSourceFlag.ISSUER)
    }

    "EmvSource.fromCode round-trips every legal mask 1..7" {
        for (code in 1..7) {
            EmvSource.fromCode(code).mask shouldBe code
        }
    }

    "EmvSource.fromDisplay maps every PDA label (preserves 'Terml' typo)" {
        EmvSource.fromDisplay("ICC") shouldBe EmvSource.ICC
        EmvSource.fromDisplay("Terminal") shouldBe EmvSource.TERMINAL
        EmvSource.fromDisplay("ICC/Terminal") shouldBe EmvSource.ICC_TERMINAL
        EmvSource.fromDisplay("Issuer") shouldBe EmvSource.ISSUER
        EmvSource.fromDisplay("ICC/Issuer") shouldBe EmvSource.ICC_ISSUER
        EmvSource.fromDisplay("Term/Issuer") shouldBe EmvSource.TERM_ISSUER
        EmvSource.fromDisplay("ICC/Terml/Issuer") shouldBe EmvSource.ICC_TERML_ISSUER
    }

    "EmvSource.displayName matches every label" {
        EmvSource.ICC.displayName shouldBe "ICC"
        EmvSource.TERMINAL.displayName shouldBe "Terminal"
        EmvSource.ICC_TERMINAL.displayName shouldBe "ICC/Terminal"
        EmvSource.ISSUER.displayName shouldBe "Issuer"
        EmvSource.ICC_ISSUER.displayName shouldBe "ICC/Issuer"
        EmvSource.TERM_ISSUER.displayName shouldBe "Term/Issuer"
        EmvSource.ICC_TERML_ISSUER.displayName shouldBe "ICC/Terml/Issuer"
    }

    "EmvSource rejects unknown inputs" {
        shouldThrow<IllegalArgumentException> { EmvSource.fromCode(0) }
        shouldThrow<IllegalArgumentException> { EmvSource.fromCode(8) }
        shouldThrow<IllegalArgumentException> { EmvSource.fromCode(-1) }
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
