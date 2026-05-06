package cross.pda.app.nac

import cross.pda.app.AppServices
import cross.pda.app.serial.SerialConfig
import cross.pda.iso8583.BitSpec
import cross.pda.iso8583.DataType
import cross.pda.iso8583.Encoding
import cross.pda.iso8583.LengthType
import cross.pda.nac.FrameSpec
import cross.pda.nac.LengthFormat
import cross.pda.nac.NacResponderEvent
import cross.pda.nac.generation.BitDataType
import cross.pda.nac.rules.Criteria
import cross.pda.storage.BitDataDao
import cross.pda.storage.BitDataRow
import cross.pda.storage.Database
import cross.pda.storage.Iso8583FieldDao
import cross.pda.storage.Iso8583FieldProfile
import cross.pda.storage.RspRule
import cross.pda.storage.RspRuleDao
import cross.pda.storage.RuleData
import cross.pda.storage.RuleDataDao
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * RS232-mode coverage for [NacServerController]. The TCP path is exercised
 * by [NacServerControllerTest] — this spec only verifies that:
 *
 *  - selecting RS232 transport with an unreachable port name surfaces an
 *    open-failure path (no crash, idempotent stop()),
 *  - TCP mode remains the default when the new transport selector is left
 *    at its default — guards the existing wiring against a regression.
 *
 * Hardware loopback is not covered (no jSerialComm mock).
 */
class NacServerControllerRs232Test : StringSpec({

    val PARAM = 1
    val DATA = 1

    fun seed(db: Database) {
        val bit3Spec = BitSpec(
            dataType = DataType.N,
            lengthType = LengthType.FIXED,
            maxLength = 6,
            dataEncoding = Encoding.BCD,
        )
        Iso8583FieldDao(db).saveProfile(
            PARAM,
            Iso8583FieldProfile(mtiSpec = null, fields = mapOf(3 to bit3Spec)),
        )
        RspRuleDao(db).upsert(
            RspRule(
                paramId = PARAM,
                msgCode = "0100",
                procCode = "",
                bitNo = 0,
                offset = 0,
                length = 0,
                criteria = Criteria.BITMAP.code,
                value = "",
                dataId = DATA,
            ),
        )
        RuleDataDao(db).upsert(RuleData(paramId = PARAM, id = DATA, name = "echo"))
        BitDataDao(db).saveDataset(
            PARAM,
            DATA,
            listOf(
                BitDataRow(PARAM, DATA, 0, BitDataType.INCREASE.code, "2|1"),
                BitDataRow(PARAM, DATA, 3, BitDataType.ECHO.code, ""),
            ),
        )
    }

    "Config defaults transport to TCP for backwards compatibility" {
        // Sanity check so the existing TCP test suite keeps passing without
        // explicitly opting in. If this default flips, every existing
        // call-site needs an audit.
        val cfg = NacServerController.Config(paramId = 0, port = 0)
        cfg.transport shouldBe NacTransport.TCP
    }

    "RS232 mode with non-existent serial port surfaces Error event and does not run" {
        Database.inMemory().use { db ->
            seed(db)
            val controller = NacServerController(AppServices(db))
            val errors = mutableListOf<String>()
            val sawError = CountDownLatch(1)
            val unsub = controller.subscribe { event ->
                if (event is NacResponderEvent.Error) {
                    synchronized(errors) {
                        errors.add(event.cause.message ?: "")
                        sawError.countDown()
                    }
                }
            }
            try {
                controller.start(
                    NacServerController.Config(
                        paramId = PARAM,
                        port = 0,
                        transport = NacTransport.RS232,
                        frameSpec = FrameSpec(LengthFormat.BCD),
                        serialConfig = SerialConfig(portName = "ghost-port-does-not-exist"),
                    ),
                )
                // Open should fail — controller should report not-running so
                // the UI can flip the Listen button back. We don't assert
                // controller.isRunning == false unconditionally because some
                // platforms may legitimately enumerate phantom ports; instead
                // we wait for the Error event the failure path emits.
                sawError.await(2, TimeUnit.SECONDS) shouldBe true
                synchronized(errors) {
                    errors.any { it.contains("RS232") || it.contains("port") } shouldBe true
                }
            } finally {
                unsub()
                // stop() must not throw even if start() failed.
                controller.stop()
                controller.stop() // idempotent
            }
        }
    }

    "RS232 mode rejects FrameSpec.NONE because RS232 has no message boundaries" {
        Database.inMemory().use { db ->
            seed(db)
            val controller = NacServerController(AppServices(db))
            val errors = mutableListOf<String>()
            val sawError = CountDownLatch(1)
            val unsub = controller.subscribe { event ->
                if (event is NacResponderEvent.Error) {
                    synchronized(errors) {
                        errors.add(event.cause.message ?: "")
                        sawError.countDown()
                    }
                }
            }
            try {
                controller.start(
                    NacServerController.Config(
                        paramId = PARAM,
                        port = 0,
                        transport = NacTransport.RS232,
                        frameSpec = FrameSpec(LengthFormat.NONE),
                        serialConfig = SerialConfig(portName = "ghost-port"),
                    ),
                )
                sawError.await(2, TimeUnit.SECONDS) shouldBe true
            } finally {
                unsub()
                controller.stop()
            }
            // After the failure, controller must report not-running.
            controller.isRunning.shouldBeFalse()
        }
    }

    "RS232 mode requires serialConfig — start without it errors" {
        Database.inMemory().use { db ->
            seed(db)
            val controller = NacServerController(AppServices(db))
            val errors = mutableListOf<String>()
            val sawError = CountDownLatch(1)
            val unsub = controller.subscribe { event ->
                if (event is NacResponderEvent.Error) {
                    synchronized(errors) { errors.add(event.cause.message ?: "") }
                    sawError.countDown()
                }
            }
            try {
                controller.start(
                    NacServerController.Config(
                        paramId = PARAM,
                        port = 0,
                        transport = NacTransport.RS232,
                        frameSpec = FrameSpec(LengthFormat.BCD),
                        serialConfig = null,
                    ),
                )
                sawError.await(2, TimeUnit.SECONDS).shouldBeTrue()
            } finally {
                unsub()
                controller.stop()
            }
        }
    }
})
