package cross.pda.app.ui.pages

import cross.pda.codec.Hex
import cross.pda.iso8583.Iso8583Unpacker
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Guards the Nac tab's default spec dictionary + demo sample hex.
 *
 * If either changes without updating the other, the screenshot demo
 * breaks silently — so we assert that the shipped sample parses against
 * the shipped specs and yields the expected MTI + bit set.
 */
class DefaultIso8583SpecsTest : StringSpec({

    "default specs cover the screenshot bits exactly" {
        DefaultIso8583Specs.specs.keys shouldBe setOf(3, 4, 11, 12, 13, 24, 37, 38, 39, 41, 54, 55, 57, 64)
    }

    "sample hex unpacks against the default specs and yields MTI 0810" {
        val bytes = Hex.decode(DefaultIso8583Specs.SAMPLE_RECV_HEX)
        val msg = Iso8583Unpacker.unpack(bytes, DefaultIso8583Specs.specs)
        msg.mti shouldBe "0810"
        msg.fields.keys shouldBe setOf(3, 12, 13, 24, 41)
    }
})
