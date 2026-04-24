package cross.pda.codec

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.byte
import io.kotest.property.arbitrary.byteArray
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll

class Base64CodecTest : StringSpec({

    "encode known vector 'foobar' uses standard alphabet with padding" {
        Base64Codec.encode("foobar".toByteArray()) shouldBe "Zm9vYmFy"
    }

    "encode with padding for non-3-aligned input" {
        Base64Codec.encode("f".toByteArray()) shouldBe "Zg=="
        Base64Codec.encode("fo".toByteArray()) shouldBe "Zm8="
        Base64Codec.encode("foo".toByteArray()) shouldBe "Zm9v"
    }

    "encode empty" {
        Base64Codec.encode(byteArrayOf()) shouldBe ""
    }

    "url-safe encode replaces + and / and drops padding" {
        val raw = byteArrayOf(0xFB.toByte(), 0xFF.toByte(), 0xBF.toByte())
        Base64Codec.encode(raw, urlSafe = true) shouldBe "-_-_"
        Base64Codec.encode(raw, urlSafe = false) shouldBe "+/+/"
    }

    "decode accepts both standard and url-safe alphabets" {
        Base64Codec.decode("Zm9vYmFy") shouldBe "foobar".toByteArray()
        Base64Codec.decode("-_-_") shouldBe byteArrayOf(0xFB.toByte(), 0xFF.toByte(), 0xBF.toByte())
        Base64Codec.decode("+/+/") shouldBe byteArrayOf(0xFB.toByte(), 0xFF.toByte(), 0xBF.toByte())
    }

    "decode tolerates whitespace" {
        Base64Codec.decode("Zm9v\n YmFy") shouldBe "foobar".toByteArray()
    }

    "decode rejects invalid characters" {
        shouldThrow<IllegalArgumentException> { Base64Codec.decode("Zm9v\$mFy") }
    }

    "round-trip preserves data" {
        checkAll(Arb.byteArray(Arb.int(0..128), Arb.byte())) { bytes ->
            Base64Codec.decode(Base64Codec.encode(bytes)) shouldBe bytes
        }
    }
})
