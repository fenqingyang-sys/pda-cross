package cross.pda.codec

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotBeEmpty

/**
 * Tests for [GbCompress] — the V11 Base64 page's "GB compress / decompress"
 * pair, which encodes the input as GBK, deflates the bytes (raw zlib /
 * `java.util.zip.Deflater`) and emits standard Base64.
 *
 * Round-trip is the contract: any string that survives GBK encoding (i.e.
 * any string composed of GBK-representable characters) must round-trip.
 */
class GbCompressTest : StringSpec({

    "round-trips ASCII text" {
        val s = "hello pda-cross"
        GbCompress.decompressGbkBase64(GbCompress.compressGbkBase64(s)) shouldBe s
    }

    "round-trips simple Chinese text" {
        val s = "你好"
        GbCompress.decompressGbkBase64(GbCompress.compressGbkBase64(s)) shouldBe s
    }

    "round-trips a longer mixed payload" {
        val s = "PDA · 你好世界 · 1234567890 · ABC abc"
        GbCompress.decompressGbkBase64(GbCompress.compressGbkBase64(s)) shouldBe s
    }

    "round-trips the empty string" {
        GbCompress.decompressGbkBase64(GbCompress.compressGbkBase64("")) shouldBe ""
    }

    "round-trips a >4KB highly-compressible payload" {
        val s = "你好世界 ".repeat(2048) // ~10 KB GBK source
        val packed = GbCompress.compressGbkBase64(s)
        // Deflate must shrink a payload this redundant well below the source.
        (packed.length < s.length / 2) shouldBe true
        GbCompress.decompressGbkBase64(packed) shouldBe s
    }

    "compressed Base64 of empty input is non-empty (zlib emits a 2-byte stored block)" {
        // Sanity: deflating an empty stream still produces the zlib header
        // and trailer, so the encoded string must not be blank.
        GbCompress.compressGbkBase64("").shouldNotBeEmpty()
    }

    "decompress rejects garbage Base64 / non-deflate bytes" {
        // Random Base64 that decodes fine but is not a valid Deflate stream.
        shouldThrow<IllegalArgumentException> {
            GbCompress.decompressGbkBase64("AAECAwQFBgc=")
        }
    }
})
