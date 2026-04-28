package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import java.nio.charset.Charset

class DmpCharsetTest : StringSpec({

    "decodes UTF-8 dump produced by the new exporter" {
        val text = "INSERT INTO t_ruledata VALUES(%d, 14, '无应答');"
        val bytes = text.toByteArray(Charsets.UTF_8)

        DmpCharset.decode(bytes) shouldBe text
    }

    "falls back to GBK for legacy Windows MFC dumps containing Chinese rule names" {
        // Legacy PDA writes via Windows ANSI codepage 936 (GBK). The byte
        // sequences for "无应答" and "收发包不一致" are not valid UTF-8, so
        // strict UTF-8 decode must fail and we must fall back to GBK to
        // recover the original characters (see issue: importing
        // "Base24 EDC Template.dmp" produced 乱码).
        val text = """
            01,7,Base24
            INSERT INTO t_ruledata VALUES(%d, 14, '无应答');
            INSERT INTO t_ruledata VALUES(%d, 18, '收发包不一致');
        """.trimIndent()
        val bytes = text.toByteArray(Charset.forName("GBK"))

        DmpCharset.decode(bytes) shouldBe text
    }

    "strips UTF-8 BOM if present" {
        val text = "00,PDA export file, please DO NOT edit!"
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val bytes = bom + text.toByteArray(Charsets.UTF_8)

        DmpCharset.decode(bytes) shouldBe text
    }

    "ASCII-only payload decodes identically as UTF-8" {
        // BMI.dmp / SBI.dmp are pure ASCII; they must decode without
        // triggering the GBK fallback path.
        val text = "INSERT INTO t_paramitem VALUES(0, %d, 'host', '127.0.0.1');"
        val bytes = text.toByteArray(Charsets.US_ASCII)

        DmpCharset.decode(bytes) shouldBe text
    }

    "empty payload decodes to empty string" {
        DmpCharset.decode(ByteArray(0)) shouldBe ""
    }
})
