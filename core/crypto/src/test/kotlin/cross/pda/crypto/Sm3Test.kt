package cross.pda.crypto

import cross.pda.codec.Hex
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Known-answer tests for SM3 hash (GM/T 0004-2012, GB/T 32905-2016).
 *
 * SM3 is a 256-bit cryptographic hash function whose initial value (IV) and
 * compression function are defined in GM/T 0004-2012. The three KAT vectors
 * pinned below are the canonical "abc", empty input, and 64-byte ("abcd"
 * repeated 16 times) test cases used in both the GM/T standard and the
 * BouncyCastle SM3DigestTest suite.
 *
 * The dedicated [Sm3] object lives in `core/crypto/` (alongside SM4) so that
 * downstream consumers — primarily the V11 GM ARPC chain (CSU = 4 path,
 * SK_AC = SM3(IMK_AC || PAN || PSN || ATC || ...)) — can depend on it
 * directly without pulling in `core/codec/Hash.kt`'s broader algorithm enum.
 */
class Sm3Test : StringSpec({

    "SM3('abc') matches GM/T 0004-2012 vector" {
        Sm3.hash("abc".toByteArray(Charsets.US_ASCII)) shouldBe
            Hex.decode("66c7f0f462eeedd9d1f2d46bdc10e4e24167c4875cf2f7a2297da02b8f4ba8e0")
    }

    "SM3('') (empty) matches GM/T 0004-2012 vector" {
        // Authoritative value: matches BouncyCastle SM3DigestTest and the
        // pinned vector in `core/codec` HashTest.kt:46-48. (The 64-char hex
        // listed in some informal sources is mis-pasted.)
        Sm3.hash(ByteArray(0)) shouldBe
            Hex.decode("1ab21d8355cfa17f8e61194831e81a8f22bec8c728fefb747ed035eb5082aa2b")
    }

    "SM3('abcd' * 16) (64-byte block boundary) matches GM/T 0004-2012 vector" {
        val input = "abcd".repeat(16).toByteArray(Charsets.US_ASCII)
        input.size shouldBe 64
        Sm3.hash(input) shouldBe
            Hex.decode("debe9ff92275b8a138604889c18e5a4d6fdb70e5387e5765293dcba39c0c5732")
    }

    "SM3 output is always 32 bytes" {
        Sm3.hash(ByteArray(0)).size shouldBe 32
        Sm3.hash(ByteArray(1)).size shouldBe 32
        Sm3.hash(ByteArray(1024)).size shouldBe 32
    }

    "SM3 cross-checks against core/codec Hash.sm3" {
        // Both code paths use BouncyCastle SM3 underneath; outputs must match.
        val msg = "pda-cross SM3 cross-check".toByteArray(Charsets.US_ASCII)
        Sm3.hash(msg) shouldBe cross.pda.codec.Hash.sm3(msg)
    }
})
