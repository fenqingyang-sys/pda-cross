package cross.pda.codec

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Known-answer tests for the V11-aligned 17-algorithm hash set
 * (`→ 01_FUNCTIONAL_PLAN.md F13`, `→ B_algo_diff.md §3`).
 *
 * Existing 4 algorithms (MD5, SHA-1, SHA-256, SM3) are already pinned in
 * [HashTest]; this spec adds KAT for the 13 new V11 algorithms so the
 * extended [Hash.Algorithm] enum stays byte-stable.
 *
 * All KAT vectors are for empty input and sourced from:
 *   - RFC 1319 (MD2)
 *   - RFC 1320 (MD4)
 *   - FIPS 180-4 (SHA-224 / -384 / -512)
 *   - FIPS 202 / NIST CAVP (SHA3-224/256/384/512)
 *   - ISO/IEC 10118-3 (RIPEMD-160, Tiger, Whirlpool)
 *   - RFC 7693 (BLAKE2b-512)
 */
class Hash17Test : StringSpec({

    fun hex(bytes: ByteArray): String = Hex.encode(bytes, uppercase = false)

    "MD2 of empty matches RFC 1319" {
        hex(Hash.of(Hash.Algorithm.MD2, byteArrayOf())) shouldBe
            "8350e5a3e24c153df2275c9f80692773"
    }

    "MD4 of empty matches RFC 1320" {
        hex(Hash.of(Hash.Algorithm.MD4, byteArrayOf())) shouldBe
            "31d6cfe0d16ae931b73c59d7e0c089c0"
    }

    "SHA-224 of empty matches FIPS 180-4" {
        hex(Hash.of(Hash.Algorithm.SHA224, byteArrayOf())) shouldBe
            "d14a028c2a3a2bc9476102bb288234c415a2b01f828ea62ac5b3e42f"
    }

    "SHA-384 of empty matches FIPS 180-4" {
        hex(Hash.of(Hash.Algorithm.SHA384, byteArrayOf())) shouldBe
            "38b060a751ac96384cd9327eb1b1e36a21fdb71114be07434c0cc7bf63f6e1da274edebfe76f65fbd51ad2f14898b95b"
    }

    "SHA-512 of empty matches FIPS 180-4" {
        hex(Hash.of(Hash.Algorithm.SHA512, byteArrayOf())) shouldBe
            "cf83e1357eefb8bdf1542850d66d8007d620e4050b5715dc83f4a921d36ce9ce47d0d13c5d85f2b0ff8318d2877eec2f63b931bd47417a81a538327af927da3e"
    }

    "SHA3-224 of empty matches FIPS 202" {
        hex(Hash.of(Hash.Algorithm.SHA3_224, byteArrayOf())) shouldBe
            "6b4e03423667dbb73b6e15454f0eb1abd4597f9a1b078e3f5b5a6bc7"
    }

    "SHA3-256 of empty matches FIPS 202" {
        hex(Hash.of(Hash.Algorithm.SHA3_256, byteArrayOf())) shouldBe
            "a7ffc6f8bf1ed76651c14756a061d662f580ff4de43b49fa82d80a4b80f8434a"
    }

    "SHA3-384 of empty matches FIPS 202" {
        hex(Hash.of(Hash.Algorithm.SHA3_384, byteArrayOf())) shouldBe
            "0c63a75b845e4f7d01107d852e4c2485c51a50aaaa94fc61995e71bbee983a2ac3713831264adb47fb6bd1e058d5f004"
    }

    "SHA3-512 of empty matches FIPS 202" {
        hex(Hash.of(Hash.Algorithm.SHA3_512, byteArrayOf())) shouldBe
            "a69f73cca23a9ac5c8b567dc185a756e97c982164fe25859e0d1dcc1475c80a615b2123af1f5f94c11e3e9402c3ac558f500199d95b6d3e301758586281dcd26"
    }

    "RIPEMD-160 of empty matches ISO/IEC 10118-3" {
        hex(Hash.of(Hash.Algorithm.RIPEMD160, byteArrayOf())) shouldBe
            "9c1185a5c5e9fc54612808977ee8f548b2258d31"
    }

    "Tiger of empty matches BC test vector" {
        // Tiger digest of "" — 24 bytes / 48 hex chars
        hex(Hash.of(Hash.Algorithm.TIGER, byteArrayOf())) shouldBe
            "3293ac630c13f0245f92bbb1766e16167a4e58492dde73f3"
    }

    "Whirlpool of empty matches ISO/IEC 10118-3" {
        hex(Hash.of(Hash.Algorithm.WHIRLPOOL, byteArrayOf())) shouldBe
            "19fa61d75522a4669b44e39c1d2e1726c530232130d407f89afee0964997f7a73e83be698b288febcf88e3e03c4f0757ea8964e59b63d93708b138cc42a66eb3"
    }

    "BLAKE2b-512 of empty matches RFC 7693" {
        hex(Hash.of(Hash.Algorithm.BLAKE2B_512, byteArrayOf())) shouldBe
            "786a02f742015903c6c6fd852552d272912f4740e15847618a86e217f71f5419d25e1031afee585313896444934eb04b903a685b1448b755d56f701afe9be2ce"
    }

    "digest sizes for newly added algorithms match spec" {
        Hash.of(Hash.Algorithm.MD2, byteArrayOf()).size shouldBe 16
        Hash.of(Hash.Algorithm.MD4, byteArrayOf()).size shouldBe 16
        Hash.of(Hash.Algorithm.SHA224, byteArrayOf()).size shouldBe 28
        Hash.of(Hash.Algorithm.SHA384, byteArrayOf()).size shouldBe 48
        Hash.of(Hash.Algorithm.SHA512, byteArrayOf()).size shouldBe 64
        Hash.of(Hash.Algorithm.SHA3_224, byteArrayOf()).size shouldBe 28
        Hash.of(Hash.Algorithm.SHA3_256, byteArrayOf()).size shouldBe 32
        Hash.of(Hash.Algorithm.SHA3_384, byteArrayOf()).size shouldBe 48
        Hash.of(Hash.Algorithm.SHA3_512, byteArrayOf()).size shouldBe 64
        Hash.of(Hash.Algorithm.RIPEMD160, byteArrayOf()).size shouldBe 20
        Hash.of(Hash.Algorithm.TIGER, byteArrayOf()).size shouldBe 24
        Hash.of(Hash.Algorithm.WHIRLPOOL, byteArrayOf()).size shouldBe 64
        Hash.of(Hash.Algorithm.BLAKE2B_512, byteArrayOf()).size shouldBe 64
    }

    "Algorithm enum exposes the full V11 17-algorithm set" {
        // 4 retained (MD5/SHA1/SHA256/SM3) + 13 new = 17 V11-aligned algorithms.
        Hash.Algorithm.entries.size shouldBe 17
    }
})
