package cross.pda.iso8583

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

/**
 * Contract tests for [Iso8583Message].
 *
 * Covers MTI validation, bit-range validation, convenience operators
 * (`get` / `contains`) and value-based equality/hashCode across
 * `ByteArray` fields — the key reason we override those two methods
 * rather than relying on the data-class defaults.
 */
class Iso8583MessageTest : StringSpec({

    // ---- MTI round-trip ------------------------------------------------------

    "round-trips the MTI string" {
        val msg = Iso8583Message(mti = "0200", fields = emptyMap())
        msg.mti shouldBe "0200"
    }

    // ---- get / contains operators -------------------------------------------

    "get(bit) returns the stored bytes when present" {
        val pan = "4111111111111111".toByteArray()
        val msg = Iso8583Message(mti = "0200", fields = mapOf(2 to pan))
        msg[2] shouldBe pan
    }

    "get(bit) returns null when the bit is absent" {
        val msg = Iso8583Message(mti = "0200", fields = emptyMap())
        msg[2] shouldBe null
    }

    "contains(bit) is true iff the bit is present" {
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(
                2 to byteArrayOf(0x01),
                3 to byteArrayOf(0x02),
            ),
        )
        (2 in msg) shouldBe true
        (3 in msg) shouldBe true
        (4 in msg) shouldBe false
        (128 in msg) shouldBe false
    }

    // ---- equals / hashCode compare by ByteArray value -----------------------

    "equals compares ByteArray values, not reference identity" {
        val bytesA = byteArrayOf(0x12, 0x34, 0x56)
        val bytesB = byteArrayOf(0x12, 0x34, 0x56) // separate instance, same content
        // Sanity: distinct references.
        (bytesA === bytesB) shouldBe false

        val left = Iso8583Message(mti = "0200", fields = mapOf(2 to bytesA, 39 to byteArrayOf(0x30, 0x30)))
        val right = Iso8583Message(mti = "0200", fields = mapOf(2 to bytesB, 39 to byteArrayOf(0x30, 0x30)))
        left shouldBe right
    }

    "hashCode is equal for messages that compare equal via ByteArray content" {
        val left = Iso8583Message(
            mti = "0200",
            fields = mapOf(2 to byteArrayOf(0x12, 0x34)),
        )
        val right = Iso8583Message(
            mti = "0200",
            fields = mapOf(2 to byteArrayOf(0x12, 0x34)),
        )
        left.hashCode() shouldBe right.hashCode()
    }

    "equals is false when a field's ByteArray content differs" {
        val left = Iso8583Message(
            mti = "0200",
            fields = mapOf(2 to byteArrayOf(0x12, 0x34)),
        )
        val right = Iso8583Message(
            mti = "0200",
            fields = mapOf(2 to byteArrayOf(0x12, 0x35)),
        )
        left shouldNotBe right
    }

    "equals is false when the MTI differs" {
        val left = Iso8583Message(mti = "0200", fields = emptyMap())
        val right = Iso8583Message(mti = "0210", fields = emptyMap())
        left shouldNotBe right
    }

    "equals is false when the present-bit set differs" {
        val left = Iso8583Message(
            mti = "0200",
            fields = mapOf(2 to byteArrayOf(0x01)),
        )
        val right = Iso8583Message(
            mti = "0200",
            fields = mapOf(3 to byteArrayOf(0x01)),
        )
        left shouldNotBe right
    }

    "is not equal to null or to another type" {
        val msg = Iso8583Message(mti = "0200", fields = emptyMap())
        @Suppress("SENSELESS_COMPARISON", "EqualsBetweenInconvertibleTypes")
        (msg.equals(null)) shouldBe false
        @Suppress("EqualsBetweenInconvertibleTypes")
        (msg.equals("0200")) shouldBe false
    }

    "is equal to itself" {
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(2 to byteArrayOf(0x01)),
        )
        (msg == msg) shouldBe true
    }

    // ---- MTI validation ------------------------------------------------------

    "rejects an MTI that is not exactly 4 characters" {
        shouldThrow<IllegalArgumentException> {
            Iso8583Message(mti = "020", fields = emptyMap())
        }
        shouldThrow<IllegalArgumentException> {
            Iso8583Message(mti = "02000", fields = emptyMap())
        }
        shouldThrow<IllegalArgumentException> {
            Iso8583Message(mti = "", fields = emptyMap())
        }
    }

    "rejects an MTI that contains non-digit characters" {
        shouldThrow<IllegalArgumentException> {
            Iso8583Message(mti = "020A", fields = emptyMap())
        }
        shouldThrow<IllegalArgumentException> {
            Iso8583Message(mti = "02 0", fields = emptyMap())
        }
    }

    // ---- Bit-range validation ------------------------------------------------

    "rejects bit 1 in fields (reserved for the secondary bitmap flag)" {
        shouldThrow<IllegalArgumentException> {
            Iso8583Message(mti = "0200", fields = mapOf(1 to byteArrayOf(0x00)))
        }
    }

    "rejects bit 0 in fields" {
        shouldThrow<IllegalArgumentException> {
            Iso8583Message(mti = "0200", fields = mapOf(0 to byteArrayOf(0x00)))
        }
    }

    "rejects a negative bit in fields" {
        shouldThrow<IllegalArgumentException> {
            Iso8583Message(mti = "0200", fields = mapOf(-1 to byteArrayOf(0x00)))
        }
    }

    "rejects bit > 128 in fields" {
        shouldThrow<IllegalArgumentException> {
            Iso8583Message(mti = "0200", fields = mapOf(129 to byteArrayOf(0x00)))
        }
    }

    "accepts the full legal range of data bits (2 and 128)" {
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(
                2 to byteArrayOf(0x01),
                128 to byteArrayOf(0x02),
            ),
        )
        (2 in msg) shouldBe true
        (128 in msg) shouldBe true
    }
})
