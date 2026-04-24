package cross.pda.codec

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Known-answer tests for MD5, SHA-1, SHA-256, SM3.
 *
 * Vectors sourced from:
 *  - RFC 1321 (MD5)
 *  - RFC 3174 (SHA-1)
 *  - FIPS 180-4 appendix (SHA-256)
 *  - BouncyCastle SM3DigestTest + GB/T 32905-2016 (SM3; cross-verified)
 */
@Suppress("DEPRECATION")
class HashTest : StringSpec({

    fun hex(bytes: ByteArray): String = Hex.encode(bytes, uppercase = false)

    "md5 of empty matches RFC 1321" {
        hex(Hash.md5(byteArrayOf())) shouldBe "d41d8cd98f00b204e9800998ecf8427e"
    }

    "md5 of 'abc' matches RFC 1321" {
        hex(Hash.md5("abc".toByteArray())) shouldBe "900150983cd24fb0d6963f7d28e17f72"
    }

    "sha1 of empty matches RFC 3174" {
        hex(Hash.sha1(byteArrayOf())) shouldBe "da39a3ee5e6b4b0d3255bfef95601890afd80709"
    }

    "sha1 of 'abc' matches RFC 3174" {
        hex(Hash.sha1("abc".toByteArray())) shouldBe "a9993e364706816aba3e25717850c26c9cd0d89d"
    }

    "sha256 of empty matches FIPS 180-4" {
        hex(Hash.sha256(byteArrayOf())) shouldBe
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
    }

    "sha256 of 'abc' matches FIPS 180-4" {
        hex(Hash.sha256("abc".toByteArray())) shouldBe
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    }

    "sm3 of empty matches GB/T 32905-2016" {
        hex(Hash.sm3(byteArrayOf())) shouldBe
            "1ab21d8355cfa17f8e61194831e81a8f22bec8c728fefb747ed035eb5082aa2b"
    }

    "sm3 of 'abc' matches GB/T 32905-2016" {
        hex(Hash.sm3("abc".toByteArray())) shouldBe
            "66c7f0f462eeedd9d1f2d46bdc10e4e24167c4875cf2f7a2297da02b8f4ba8e0"
    }

    "of(Algorithm.X, input) delegates to the right digest" {
        Hash.of(Hash.Algorithm.MD5, "abc".toByteArray()) shouldBe Hash.md5("abc".toByteArray())
        Hash.of(Hash.Algorithm.SHA1, "abc".toByteArray()) shouldBe Hash.sha1("abc".toByteArray())
        Hash.of(Hash.Algorithm.SHA256, "abc".toByteArray()) shouldBe Hash.sha256("abc".toByteArray())
        Hash.of(Hash.Algorithm.SM3, "abc".toByteArray()) shouldBe Hash.sm3("abc".toByteArray())
    }

    "digest sizes match algorithm output length" {
        Hash.md5(byteArrayOf()).size shouldBe 16
        Hash.sha1(byteArrayOf()).size shouldBe 20
        Hash.sha256(byteArrayOf()).size shouldBe 32
        Hash.sm3(byteArrayOf()).size shouldBe 32
    }

    "each call returns a fresh array (no shared mutable state)" {
        val a = Hash.md5("abc".toByteArray())
        val b = Hash.md5("abc".toByteArray())
        (a === b) shouldBe false
        a shouldBe b
    }
})
