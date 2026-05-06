package cross.pda.app.bootstrap

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

/**
 * Tests for [PdaCliConfig] — the V11-aligned CLI argument parser.
 *
 * V11 supports 9 flags on `pda.exe`:
 *  - `-func <name>`: launch directly into a tab
 *  - `-template <file.json>`: pre-load a saved profile
 *  - `-ip <addr>` / `-port <num>`: socket transport overrides
 *  - `-com <name>` / `-baudrate <num>`: serial transport overrides
 *  - `-start`: auto-trigger the active tab's primary action after load
 *  - `-help` / `-version`: print and exit (handled at the call site)
 */
class PdaCliConfigTest : StringSpec({

    "empty args produces all-default config" {
        val cfg = PdaCliConfig.parse(emptyArray())
        cfg.func shouldBe null
        cfg.templateFile shouldBe null
        cfg.ip shouldBe null
        cfg.port shouldBe null
        cfg.com shouldBe null
        cfg.baudrate shouldBe null
        cfg.autoStart shouldBe false
        cfg.help shouldBe false
        cfg.version shouldBe false
    }

    // ---- Single-flag parses -------------------------------------------------

    "-ip captures the next token as a string" {
        PdaCliConfig.parse(arrayOf("-ip", "1.2.3.4")).ip shouldBe "1.2.3.4"
    }

    "-port parses a numeric string into an Int" {
        PdaCliConfig.parse(arrayOf("-port", "9000")).port shouldBe 9000
    }

    "-com captures the next token as a string" {
        PdaCliConfig.parse(arrayOf("-com", "COM3")).com shouldBe "COM3"
    }

    "-baudrate parses a numeric string into an Int" {
        PdaCliConfig.parse(arrayOf("-baudrate", "115200")).baudrate shouldBe 115200
    }

    "-func captures the next token as the tab name" {
        PdaCliConfig.parse(arrayOf("-func", "Nac")).func shouldBe "Nac"
    }

    "-template captures the next token as a file path" {
        PdaCliConfig.parse(arrayOf("-template", "profile.json")).templateFile shouldBe "profile.json"
    }

    "-start sets the autoStart boolean and consumes no value" {
        PdaCliConfig.parse(arrayOf("-start")).autoStart shouldBe true
    }

    "-help sets the help boolean" {
        PdaCliConfig.parse(arrayOf("-help")).help shouldBe true
    }

    "-version sets the version boolean" {
        PdaCliConfig.parse(arrayOf("-version")).version shouldBe true
    }

    // ---- Multi-flag combinations -------------------------------------------

    "parses a realistic socket-mode launch" {
        val cfg = PdaCliConfig.parse(
            arrayOf(
                "-func", "Socket",
                "-ip", "10.0.0.5",
                "-port", "5432",
                "-start",
            ),
        )
        cfg.func shouldBe "Socket"
        cfg.ip shouldBe "10.0.0.5"
        cfg.port shouldBe 5432
        cfg.autoStart shouldBe true
        cfg.com shouldBe null
        cfg.baudrate shouldBe null
    }

    "parses a realistic serial-mode launch" {
        val cfg = PdaCliConfig.parse(
            arrayOf(
                "-func", "SerMon",
                "-com", "/dev/tty.usbserial",
                "-baudrate", "9600",
                "-template", "/tmp/p.json",
            ),
        )
        cfg.func shouldBe "SerMon"
        cfg.com shouldBe "/dev/tty.usbserial"
        cfg.baudrate shouldBe 9600
        cfg.templateFile shouldBe "/tmp/p.json"
        cfg.autoStart shouldBe false
    }

    // ---- Error handling -----------------------------------------------------

    "unknown flag throws IllegalArgumentException quoting the offender" {
        val ex = shouldThrow<IllegalArgumentException> {
            PdaCliConfig.parse(arrayOf("-bogus", "x"))
        }
        ex.message!!.shouldContain("-bogus")
    }

    "value-bearing flag without a value throws IllegalArgumentException" {
        shouldThrow<IllegalArgumentException> {
            PdaCliConfig.parse(arrayOf("-ip"))
        }
    }

    "non-numeric -port throws IllegalArgumentException" {
        shouldThrow<IllegalArgumentException> {
            PdaCliConfig.parse(arrayOf("-port", "not-a-number"))
        }
    }

    "non-numeric -baudrate throws IllegalArgumentException" {
        shouldThrow<IllegalArgumentException> {
            PdaCliConfig.parse(arrayOf("-baudrate", "fast"))
        }
    }

    "USAGE banner mentions every supported flag" {
        val u = PdaCliConfig.USAGE
        u.shouldContain("-func")
        u.shouldContain("-template")
        u.shouldContain("-ip")
        u.shouldContain("-port")
        u.shouldContain("-com")
        u.shouldContain("-baudrate")
        u.shouldContain("-start")
        u.shouldContain("-help")
        u.shouldContain("-version")
    }
})
