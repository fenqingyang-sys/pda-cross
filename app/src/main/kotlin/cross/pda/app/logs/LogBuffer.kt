package cross.pda.app.logs

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import java.time.Clock
import java.time.Instant
import java.util.Collections

enum class LogLevel { INFO, WARN, ERROR }

/**
 * A single log entry. `seq` is a monotonically increasing counter scoped to the
 * owning [LogBuffer], used as a stable Compose LazyColumn key since [timestamp]
 * precision is not guaranteed to be unique under a fast-firing clock.
 */
data class LogEntry(
    val seq: Long,
    val timestamp: Instant,
    val level: LogLevel,
    val message: String,
)

/**
 * A bounded, Compose-observable log buffer.
 *
 * Backed by a [SnapshotStateList] so Composables that read [entries] during
 * composition will be invalidated on [append] and [clear].
 *
 * Threading: not thread-safe. All calls must come from the same thread
 * (typically the UI thread). Phase 7 introduces background socket logging and
 * must dispatch onto the main thread (`withContext(Dispatchers.Main)`) before
 * calling [append].
 */
class LogBuffer(
    private val maxLines: Int = 1000,
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    private val backing: SnapshotStateList<LogEntry> = mutableStateListOf()

    /**
     * Live, unmodifiable view of the buffered entries. Observable by Compose;
     * callers cannot mutate it (attempts throw [UnsupportedOperationException]).
     */
    val entries: List<LogEntry> = Collections.unmodifiableList(backing)

    private var nextSeq: Long = 0

    fun append(level: LogLevel, message: String): LogEntry {
        val entry = LogEntry(nextSeq++, clock.instant(), level, message)
        backing.add(entry)
        if (backing.size > maxLines) backing.removeAt(0)
        return entry
    }

    /** Defensive copy, independent of future mutations. Prefer [entries] for Compose. */
    fun snapshot(): List<LogEntry> = backing.toList()

    fun size(): Int = backing.size

    fun clear() {
        backing.clear()
    }
}
