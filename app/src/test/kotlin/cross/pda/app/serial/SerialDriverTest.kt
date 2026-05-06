package cross.pda.app.serial

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeIn
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Coverage for [SerialDriver] that does not require real hardware.
 *
 * jSerialComm exposes the host's COM ports via static `getCommPorts()`;
 * on a CI box with no devices that returns an empty array. We therefore
 * pin tests to behaviours that are independent of the underlying port
 * inventory:
 *
 *   1. [SerialDriver.listAvailablePorts] returns a `List<String>` (never
 *      throws, never returns null) regardless of whether real ports
 *      exist.
 *   2. Opening a deliberately bogus port name fails fast — `open()`
 *      returns `false` and the events Flow gets a single
 *      [SerialEvent.Error]. This locks down the contract used by the
 *      SerMonPage UI to switch the status pill back to "Closed" without
 *      a stack trace.
 *   3. [SerialDriver.isOpen] starts `false`, stays `false` after a
 *      failed open, and `close()` is idempotent on a never-opened
 *      driver.
 *
 * Loopback / bytes-on-the-wire tests would need a real USB↔serial
 * adapter and are intentionally omitted from the CI surface.
 */
class SerialDriverTest : StringSpec({

    "listAvailablePorts returns a List of strings" {
        val ports = SerialDriver.listAvailablePorts()
        // Even on a portless CI box this is an empty list, never null.
        withClue("got: $ports") {
            ports.forEach { it.shouldBeInstanceOf<String>() }
        }
    }

    "open with a non-existent port returns false and emits Error" {
        val driver = SerialDriver(
            SerialConfig(portName = "/dev/no-such-port-xyz-pda-cross-test"),
        )
        val collected = mutableListOf<SerialEvent>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val job: Job = scope.launch {
            driver.events.collect { collected += it }
        }
        try {
            // Brief grace period so the SharedFlow subscriber attaches
            // before open() emits its Error.
            runBlocking {
                withTimeoutOrNull(500) {
                    // SharedFlow with replay=0 needs an active collector
                    // before emit; yield until the launch is scheduled.
                    while (job.isActive.not()) delay(5)
                    delay(20)
                }
            }
            val ok = driver.open()
            ok shouldBe false
            driver.isOpen shouldBe false

            runBlocking {
                withTimeoutOrNull(500) {
                    while (collected.none { it is SerialEvent.Error }) {
                        delay(5)
                    }
                }
            }
            val err = collected.firstOrNull { it is SerialEvent.Error }
                as? SerialEvent.Error
            check(err != null) { "expected SerialEvent.Error, got $collected" }
            err.msg.lowercase() shouldContain "open"
        } finally {
            job.cancel()
            scope.cancel()
            driver.close()
        }
    }

    "isOpen is false on a fresh driver and close() is idempotent" {
        val driver = SerialDriver(SerialConfig(portName = "ghost"))
        driver.isOpen shouldBe false
        // Repeated close() on a never-opened driver must not throw —
        // SerMonPage may invoke it in DisposableEffect even if Open
        // never happened.
        driver.close()
        driver.close()
        driver.isOpen shouldBe false
    }

    "StopBits and Parity enums cover the documented PDA RS232 values" {
        // PDA BMI.dmp page=13 only stores RS232Port; Data/Parity/Stop
        // come from the Compose UI defaults. Lock the enum surface so a
        // future refactor doesn't accidentally drop a value used by the
        // SerMonPage seg controls.
        val parities = Parity.entries.map { it.name }
        listOf("NONE", "ODD", "EVEN", "MARK", "SPACE").forEach {
            it shouldBeIn parities
        }
        val stopBits = StopBits.entries.map { it.name }
        listOf("ONE", "ONE_POINT_FIVE", "TWO").forEach {
            it shouldBeIn stopBits
        }
    }
})
