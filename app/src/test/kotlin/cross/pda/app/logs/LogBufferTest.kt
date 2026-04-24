package cross.pda.app.logs

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class LogBufferTest : StringSpec({

    "append stores an entry" {
        val buffer = LogBuffer()
        buffer.append(LogLevel.INFO, "hello")
        buffer.size() shouldBe 1
        buffer.snapshot().first().message shouldBe "hello"
    }

    "append assigns monotonically increasing seq" {
        val buffer = LogBuffer()
        val a = buffer.append(LogLevel.INFO, "a")
        val b = buffer.append(LogLevel.WARN, "b")
        val c = buffer.append(LogLevel.ERROR, "c")
        a.seq shouldBe 0L
        b.seq shouldBe 1L
        c.seq shouldBe 2L
    }

    "append with maxLines evicts the oldest" {
        val buffer = LogBuffer(maxLines = 2)
        buffer.append(LogLevel.INFO, "a")
        buffer.append(LogLevel.INFO, "b")
        buffer.append(LogLevel.INFO, "c")
        buffer.size() shouldBe 2
        buffer.snapshot().map { it.message } shouldContainExactly listOf("b", "c")
    }

    "append at exactly maxLines does not evict" {
        val buffer = LogBuffer(maxLines = 3)
        buffer.append(LogLevel.INFO, "a")
        buffer.append(LogLevel.INFO, "b")
        buffer.append(LogLevel.INFO, "c")
        buffer.size() shouldBe 3
        buffer.snapshot().map { it.message } shouldContainExactly listOf("a", "b", "c")
    }

    "clear empties the buffer but does not reset seq" {
        val buffer = LogBuffer()
        buffer.append(LogLevel.INFO, "x")
        buffer.clear()
        buffer.size() shouldBe 0
        buffer.snapshot() shouldBe emptyList()
        val after = buffer.append(LogLevel.INFO, "y")
        after.seq shouldBe 1L
    }

    "append uses the injected clock" {
        val fixed = Clock.fixed(Instant.parse("2026-04-24T08:00:00Z"), ZoneOffset.UTC)
        val buffer = LogBuffer(clock = fixed)
        val entry = buffer.append(LogLevel.WARN, "fixed")
        entry.timestamp shouldBe Instant.parse("2026-04-24T08:00:00Z")
        entry.level shouldBe LogLevel.WARN
    }

    "snapshot returns an independent copy" {
        val buffer = LogBuffer()
        buffer.append(LogLevel.INFO, "a")
        val before = buffer.snapshot()
        buffer.append(LogLevel.INFO, "b")
        before.size shouldBe 1
        buffer.size() shouldBe 2
    }

    "entries is a live view not a copy" {
        val buffer = LogBuffer()
        val live = buffer.entries
        buffer.append(LogLevel.INFO, "a")
        live.size shouldBe 1
    }

    "entries rejects external mutation via downcast" {
        val buffer = LogBuffer()
        buffer.append(LogLevel.INFO, "a")
        @Suppress("UNCHECKED_CAST")
        val asMutable = buffer.entries as MutableList<LogEntry>
        shouldThrow<UnsupportedOperationException> {
            asMutable.removeAt(0)
        }
    }
})
