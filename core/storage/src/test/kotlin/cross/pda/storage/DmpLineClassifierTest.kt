package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class DmpLineClassifierTest : StringSpec({

    "00, header is Ignore" {
        classify("00,PDA export file, please DO NOT edit!") shouldBe DmpLine.Ignore
    }

    "01,<id>,<name> is ProfileHeader with both fields" {
        classify("01,24,BMI") shouldBe DmpLine.ProfileHeader(oldId = 24, name = "BMI")
    }

    "01,<id>, with trailing empty name defaults to New Parameter" {
        classify("01,5,") shouldBe DmpLine.ProfileHeader(oldId = 5, name = "New Parameter")
    }

    "01,<id> with no trailing comma still yields ProfileHeader with default name" {
        classify("01,5") shouldBe DmpLine.ProfileHeader(oldId = 5, name = "New Parameter")
    }

    "02,<sql> strips prefix and enables profile-id substitution" {
        val line = "02,INSERT INTO t_sysparam VALUES(1, 'x');"
        classify(line) shouldBe DmpLine.Sql(
            text = "INSERT INTO t_sysparam VALUES(1, 'x');",
            substituteProfileId = true,
        )
    }

    "03,<sql> strips prefix and disables profile-id substitution" {
        val line = "03,DELETE FROM t_filedata WHERE type=6;"
        classify(line) shouldBe DmpLine.Sql(
            text = "DELETE FROM t_filedata WHERE type=6;",
            substituteProfileId = false,
        )
    }

    "plain SQL without control code is Sql with substitution enabled" {
        val line = "INSERT INTO t_paramitem VALUES(1, %d, 'DesAlgo', '1');"
        classify(line) shouldBe DmpLine.Sql(text = line, substituteProfileId = true)
    }

    "hash-prefixed line is Ignore" {
        classify("# this is a comment") shouldBe DmpLine.Ignore
    }

    "slash-slash prefixed line is Ignore" {
        classify("// inline comment") shouldBe DmpLine.Ignore
    }

    "whitespace-only line is Ignore" {
        classify("   ") shouldBe DmpLine.Ignore
    }

    "empty line is Ignore" {
        classify("") shouldBe DmpLine.Ignore
    }

    "unknown numeric code is Ignore" {
        classify("99,payload here") shouldBe DmpLine.Ignore
    }

    "non-digit two-char prefix falls through to default SQL branch" {
        val line = "ab,not a control code"
        classify(line) shouldBe DmpLine.Sql(text = line, substituteProfileId = true)
    }

    "leading and trailing whitespace is trimmed before classification" {
        classify("   01,7,TestName   ") shouldBe DmpLine.ProfileHeader(oldId = 7, name = "TestName")
    }

    "01 header with non-numeric id is Ignore (malformed)" {
        classify("01,abc,Name") shouldBe DmpLine.Ignore
    }

    "01 header with whitespace-padded name is trimmed (no leak into t_sysparam)" {
        classify("01,5,BMI   ") shouldBe DmpLine.ProfileHeader(oldId = 5, name = "BMI")
    }

    "01 header whose name is only whitespace falls back to New Parameter" {
        classify("01,5,   ") shouldBe DmpLine.ProfileHeader(oldId = 5, name = "New Parameter")
    }
})
