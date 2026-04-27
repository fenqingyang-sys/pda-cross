package cross.pda.app.nac

import cross.pda.app.AppServices
import cross.pda.iso8583.BitSpec
import cross.pda.iso8583.DataType
import cross.pda.iso8583.Encoding
import cross.pda.iso8583.Iso8583Message
import cross.pda.iso8583.Iso8583Packer
import cross.pda.iso8583.Iso8583Unpacker
import cross.pda.iso8583.LengthType
import cross.pda.nac.FrameCodec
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
import cross.pda.storage.SysParamDao
import cross.pda.transport.SendOutcome
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveAtLeastSize
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Integration test that drives [NacServerController] through a real
 * `NacTcpServer` listening on an ephemeral port. Confirms:
 *
 *  - `start` binds, `stop` releases (boundPort > 0 / repeated stop is safe)
 *  - the controller wires `NacAutoResponder` so a 0100 ISO 8583 wire
 *    frame in produces a 0110 frame out
 *  - lifecycle events (Request, MatchedRule, Response) propagate to
 *    subscribers
 */
class NacServerControllerTest : StringSpec({

    val PARAM = 1
    val DATA = 1

    val bit3Spec = BitSpec(
        dataType = DataType.N,
        lengthType = LengthType.FIXED,
        maxLength = 6,
        dataEncoding = Encoding.BCD,
    )
    val profile = Iso8583FieldProfile(mtiSpec = null, fields = mapOf(3 to bit3Spec))
    val frameSpec = FrameSpec(LengthFormat.BCD)

    fun seed(db: Database) {
        Iso8583FieldDao(db).saveProfile(PARAM, profile)
        RspRuleDao(db).upsert(
            RspRule(
                paramId = PARAM,
                msgCode = "0100",
                procCode = "",
                bitNo = 0,
                offset = 0,
                length = 0,
                criteria = Criteria.BITMAP.code, // BITMAP with empty value -> matches every 0100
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

    "start and stop bind / release the listener cleanly" {
        Database.inMemory().use { db ->
            seed(db)
            val controller = NacServerController(AppServices(db))
            try {
                controller.start(
                    NacServerController.Config(paramId = PARAM, port = 0, frameSpec = frameSpec),
                )
                controller.boundPort() shouldBeGreaterThan 0
            } finally {
                controller.stop()
                controller.stop() // idempotent
            }
        }
    }

    "responder echoes a 0100 request as 0110 with bit 3 mirrored" {
        Database.inMemory().use { db ->
            seed(db)
            val controller = NacServerController(AppServices(db))
            try {
                controller.start(
                    NacServerController.Config(paramId = PARAM, port = 0, frameSpec = frameSpec),
                )
                val request = Iso8583Packer.pack(
                    Iso8583Message(
                        mti = "0100",
                        fields = mapOf(3 to "010000".toByteArray(Charsets.US_ASCII)),
                    ),
                    profile.fields,
                    mtiEncoding = Encoding.BCD,
                )
                val frame = FrameCodec.encode(request, frameSpec)

                Socket().use { sock ->
                    sock.connect(InetSocketAddress("127.0.0.1", controller.boundPort()), 2_000)
                    sock.soTimeout = 3_000
                    sock.getOutputStream().apply { write(frame); flush() }

                    val replyPayload = readOneFrame(sock, frameSpec)
                    val reply = Iso8583Unpacker.unpack(replyPayload, profile.fields, Encoding.BCD)
                    reply.mti shouldBe "0110"
                    reply.fields[3] shouldBe "010000".toByteArray(Charsets.US_ASCII)
                }
            } finally {
                controller.stop()
            }
        }
    }

    "binary length + TPDU header wire order works for auto response and sendNow" {
        Database.inMemory().use { db ->
            seed(db)
            val controller = NacServerController(AppServices(db))
            val binaryHeaderSpec = FrameSpec(
                LengthFormat.BINARY,
                header = byteArrayOf(0x60, 0x00, 0x54, 0x03, 0x04),
            )
            try {
                controller.start(
                    NacServerController.Config(paramId = PARAM, port = 0, frameSpec = binaryHeaderSpec),
                )
                val requestPayload = Iso8583Packer.pack(
                    Iso8583Message(
                        mti = "0100",
                        fields = mapOf(3 to "010000".toByteArray(Charsets.US_ASCII)),
                    ),
                    profile.fields,
                    mtiEncoding = Encoding.BCD,
                )
                val requestWire = byteArrayOf(0x00, requestPayload.size.toByte()) +
                    binaryHeaderSpec.header + requestPayload

                Socket().use { sock ->
                    sock.connect(InetSocketAddress("127.0.0.1", controller.boundPort()), 2_000)
                    sock.soTimeout = 3_000
                    sock.getOutputStream().apply { write(requestWire); flush() }

                    val autoReplyPayload = readOneFrame(sock, binaryHeaderSpec)
                    val autoReply = Iso8583Unpacker.unpack(autoReplyPayload, profile.fields, Encoding.BCD)
                    autoReply.mti shouldBe "0110"
                    autoReply.fields[3] shouldBe "010000".toByteArray(Charsets.US_ASCII)

                    val pushed = byteArrayOf(0x30, 0x38, 0x31, 0x30)
                    controller.sendNow(pushed).shouldBeInstanceOf<SendOutcome.Sent>()
                    readOneFrame(sock, binaryHeaderSpec) shouldBe pushed
                }
            } finally {
                controller.stop()
            }
        }
    }

    "legacy TPDU direct packet is tolerated in BINARY mode and still auto-responds" {
        Database.inMemory().use { db ->
            seed(db)
            val controller = NacServerController(AppServices(db))
            try {
                controller.start(
                    NacServerController.Config(
                        paramId = PARAM,
                        port = 0,
                        frameSpec = FrameSpec(LengthFormat.BINARY),
                    ),
                )
                val requestPayload = Iso8583Packer.pack(
                    Iso8583Message(
                        mti = "0100",
                        fields = mapOf(3 to "010000".toByteArray(Charsets.US_ASCII)),
                    ),
                    profile.fields,
                    mtiEncoding = Encoding.BCD,
                )
                val legacyDirect = byteArrayOf(0x60, 0x00, 0x00, 0x05, 0x55) + requestPayload

                Socket().use { sock ->
                    sock.connect(InetSocketAddress("127.0.0.1", controller.boundPort()), 2_000)
                    sock.soTimeout = 3_000
                    sock.getOutputStream().apply { write(legacyDirect); flush() }

                    val replyPayload = readOneFrame(sock, FrameSpec(LengthFormat.BINARY))
                    val reply = Iso8583Unpacker.unpack(replyPayload, profile.fields, Encoding.BCD)
                    reply.mti shouldBe "0110"
                    reply.fields[3] shouldBe "010000".toByteArray(Charsets.US_ASCII)
                }
            } finally {
                controller.stop()
            }
        }
    }

    "events surface to a registered subscriber on the worker thread" {
        Database.inMemory().use { db ->
            seed(db)
            val seen = mutableListOf<NacResponderEvent>()
            val gotResponse = CountDownLatch(1)
            val controller = NacServerController(AppServices(db))
            try {
                controller.subscribe { event ->
                    synchronized(seen) {
                        seen.add(event)
                        if (event is NacResponderEvent.Response) gotResponse.countDown()
                    }
                }
                controller.start(
                    NacServerController.Config(paramId = PARAM, port = 0, frameSpec = frameSpec),
                )
                val request = Iso8583Packer.pack(
                    Iso8583Message(
                        mti = "0100",
                        fields = mapOf(3 to "010000".toByteArray(Charsets.US_ASCII)),
                    ),
                    profile.fields,
                    mtiEncoding = Encoding.BCD,
                )
                Socket().use { sock ->
                    sock.connect(InetSocketAddress("127.0.0.1", controller.boundPort()), 2_000)
                    sock.soTimeout = 3_000
                    sock.getOutputStream().apply {
                        write(FrameCodec.encode(request, frameSpec)); flush()
                    }
                    // Drain the reply so the worker finishes the txn.
                    readOneFrame(sock, frameSpec)
                }
                gotResponse.await(3, TimeUnit.SECONDS) shouldBe true

                val snapshot = synchronized(seen) { seen.toList() }
                snapshot.any { it is NacResponderEvent.Request } shouldBe true
                snapshot.any { it is NacResponderEvent.MatchedRule } shouldBe true
                snapshot.any { it is NacResponderEvent.Response } shouldBe true
                snapshot shouldHaveAtLeastSize 3
            } finally {
                controller.stop()
            }
        }
    }

    "sendNow with no active client returns NoActiveClient" {
        Database.inMemory().use { db ->
            seed(db)
            val controller = NacServerController(AppServices(db))
            try {
                controller.start(
                    NacServerController.Config(paramId = PARAM, port = 0, frameSpec = frameSpec),
                )
                controller.sendNow(byteArrayOf(0x30, 0x30)) shouldBe SendOutcome.NoActiveClient
            } finally {
                controller.stop()
            }
        }
    }

    "sendNow pushes packed bytes to the connected client" {
        Database.inMemory().use { db ->
            seed(db)
            val controller = NacServerController(AppServices(db))
            try {
                controller.start(
                    NacServerController.Config(paramId = PARAM, port = 0, frameSpec = frameSpec),
                )
                Socket().use { sock ->
                    sock.connect(InetSocketAddress("127.0.0.1", controller.boundPort()), 2_000)
                    sock.soTimeout = 2_000

                    // First send a 0100 → server replies 0110 → activeClient is now bound.
                    val req0100 = Iso8583Packer.pack(
                        Iso8583Message(
                            mti = "0100",
                            fields = mapOf(3 to "010000".toByteArray(Charsets.US_ASCII)),
                        ),
                        profile.fields,
                        mtiEncoding = Encoding.BCD,
                    )
                    val frame = FrameCodec.encode(req0100, frameSpec)
                    sock.getOutputStream().apply { write(frame); flush() }
                    readOneFrame(sock, frameSpec) // discard auto reply

                    // Manual push: server should deliver these bytes (length-prefixed).
                    val pushed = byteArrayOf(0x30, 0x38, 0x30, 0x30, 0x77, 0x88.toByte())
                    val outcome = controller.sendNow(pushed)
                    outcome.shouldBeInstanceOf<SendOutcome.Sent>()
                    readOneFrame(sock, frameSpec) shouldBe pushed
                }
            } finally {
                controller.stop()
            }
        }
    }

    "closeCurrentClient drops the peer but leaves listener bound" {
        Database.inMemory().use { db ->
            seed(db)
            val controller = NacServerController(AppServices(db))
            try {
                controller.start(
                    NacServerController.Config(paramId = PARAM, port = 0, frameSpec = frameSpec),
                )
                Socket().use { sock ->
                    sock.connect(InetSocketAddress("127.0.0.1", controller.boundPort()), 2_000)
                    sock.soTimeout = 2_000

                    // Provoke registration as activeClient by sending a real 0100 → wait for reply.
                    val req0100 = Iso8583Packer.pack(
                        Iso8583Message(
                            mti = "0100",
                            fields = mapOf(3 to "010000".toByteArray(Charsets.US_ASCII)),
                        ),
                        profile.fields,
                        mtiEncoding = Encoding.BCD,
                    )
                    sock.getOutputStream().apply {
                        write(FrameCodec.encode(req0100, frameSpec)); flush()
                    }
                    readOneFrame(sock, frameSpec) // wait for auto reply → activeClient set

                    controller.closeCurrentClient() shouldBe true
                }

                // Listener still alive — second connect succeeds.
                Socket().use { sock ->
                    sock.connect(InetSocketAddress("127.0.0.1", controller.boundPort()), 2_000)
                    // If we got here without IOException, the listener is alive.
                }
            } finally {
                controller.stop()
            }
        }
    }

    "closeCurrentClient dispatches ClientClosed when a peer was actually closed" {
        Database.inMemory().use { db ->
            seed(db)
            val controller = NacServerController(AppServices(db))
            val seen = mutableListOf<NacResponderEvent>()
            val unsubscribe = controller.subscribe { event ->
                synchronized(seen) { seen.add(event) }
            }
            try {
                controller.start(
                    NacServerController.Config(paramId = PARAM, port = 0, frameSpec = frameSpec),
                )
                // Drive a real txn so activeClient gets registered before
                // the close call — closeActiveClient returns false (and
                // therefore ClientClosed is not dispatched) when nothing
                // is registered. Mirrors the existing closeCurrentClient
                // happy-path test setup.
                val gotResponse = CountDownLatch(1)
                val unsubResp = controller.subscribe { event ->
                    if (event is NacResponderEvent.Response) gotResponse.countDown()
                }
                Socket().use { sock ->
                    sock.connect(InetSocketAddress("127.0.0.1", controller.boundPort()), 2_000)
                    sock.soTimeout = 2_000
                    val req = Iso8583Packer.pack(
                        Iso8583Message(
                            mti = "0100",
                            fields = mapOf(3 to "010000".toByteArray(Charsets.US_ASCII)),
                        ),
                        profile.fields,
                        mtiEncoding = Encoding.BCD,
                    )
                    sock.getOutputStream().apply {
                        write(FrameCodec.encode(req, frameSpec)); flush()
                    }
                    readOneFrame(sock, frameSpec)
                    gotResponse.await(3, TimeUnit.SECONDS) shouldBe true
                    unsubResp()

                    controller.closeCurrentClient() shouldBe true
                }
                synchronized(seen) {
                    seen.any { it is NacResponderEvent.ClientClosed } shouldBe true
                }
            } finally {
                unsubscribe()
                controller.stop()
            }
        }
    }

    "closeCurrentClient does NOT dispatch ClientClosed when no peer was connected" {
        Database.inMemory().use { db ->
            seed(db)
            val controller = NacServerController(AppServices(db))
            val seen = mutableListOf<NacResponderEvent>()
            val unsubscribe = controller.subscribe { event ->
                synchronized(seen) { seen.add(event) }
            }
            try {
                controller.start(
                    NacServerController.Config(paramId = PARAM, port = 0, frameSpec = frameSpec),
                )
                controller.closeCurrentClient() shouldBe false
                synchronized(seen) {
                    seen.any { it is NacResponderEvent.ClientClosed } shouldBe false
                }
            } finally {
                unsubscribe()
                controller.stop()
            }
        }
    }

    "stop dispatches ClientClosed before tearing the server down" {
        Database.inMemory().use { db ->
            seed(db)
            val controller = NacServerController(AppServices(db))
            val seen = mutableListOf<NacResponderEvent>()
            val unsubscribe = controller.subscribe { event ->
                synchronized(seen) { seen.add(event) }
            }
            try {
                controller.start(
                    NacServerController.Config(paramId = PARAM, port = 0, frameSpec = frameSpec),
                )
                controller.stop()
                synchronized(seen) {
                    seen.any { it is NacResponderEvent.ClientClosed } shouldBe true
                }
            } finally {
                unsubscribe()
                // stop is idempotent — extra call from finally is safe.
                controller.stop()
            }
        }
    }

    "updateResponderConfig(autoEnabled=false) silences subsequent replies" {
        Database.inMemory().use { db ->
            seed(db)
            val replies = mutableListOf<NacResponderEvent>()
            val gotSkipped = CountDownLatch(1)
            val controller = NacServerController(AppServices(db))
            val unsubscribe = controller.subscribe { event ->
                synchronized(replies) {
                    replies.add(event)
                    if (event is NacResponderEvent.Skipped) gotSkipped.countDown()
                }
            }
            try {
                controller.start(
                    NacServerController.Config(paramId = PARAM, port = 0, frameSpec = frameSpec),
                )
                controller.updateResponderConfig(autoEnabled = false)

                Socket().use { sock ->
                    sock.connect(InetSocketAddress("127.0.0.1", controller.boundPort()), 2_000)
                    sock.soTimeout = 1_000
                    val req0100 = Iso8583Packer.pack(
                        Iso8583Message(
                            mti = "0100",
                            fields = mapOf(3 to "010000".toByteArray(Charsets.US_ASCII)),
                        ),
                        profile.fields,
                        mtiEncoding = Encoding.BCD,
                    )
                    sock.getOutputStream().apply {
                        write(FrameCodec.encode(req0100, frameSpec)); flush()
                    }

                    // No reply expected within soTimeout (server short-circuits).
                    shouldThrow<IOException> { readOneFrame(sock, frameSpec) }
                }

                gotSkipped.await(3, TimeUnit.SECONDS) shouldBe true
                synchronized(replies) {
                    replies.any { it is NacResponderEvent.Skipped } shouldBe true
                }
            } finally {
                unsubscribe()
                controller.stop()
            }
        }
    }

    "dispatches PeerConnected with the remote host/port on accept" {
        Database.inMemory().use { db ->
            seed(db)
            val controller = NacServerController(AppServices(db))
            val gotPeer = CountDownLatch(1)
            val peer = java.util.concurrent.atomic.AtomicReference<NacResponderEvent.PeerConnected?>(null)
            val unsubscribe = controller.subscribe { event ->
                if (event is NacResponderEvent.PeerConnected) {
                    peer.set(event)
                    gotPeer.countDown()
                }
            }
            try {
                controller.start(
                    NacServerController.Config(paramId = PARAM, port = 0, frameSpec = frameSpec),
                )
                Socket().use { sock ->
                    sock.connect(InetSocketAddress("127.0.0.1", controller.boundPort()), 2_000)
                    gotPeer.await(2, TimeUnit.SECONDS) shouldBe true
                    val event = peer.get()!!
                    event.host.isNotBlank() shouldBe true
                    (event.port > 0) shouldBe true
                }
            } finally {
                unsubscribe()
                controller.stop()
            }
        }
    }

    "starts NacLogger when saveLog=true and writes log file under user.home" {
        Database.inMemory().use { db ->
            seed(db)
            // sysparam name drives the log file name. Pick something that
            // exercises the 8-char take + sanitiser (nothing illegal here,
            // we just want a deterministic suffix to assert against).
            SysParamDao(db).upsert(PARAM, "BMI12345")

            // Overlay user.home so the logger lands inside an isolated
            // tempdir instead of polluting the developer's real ~.
            val tempHome = Files.createTempDirectory("nac-savelog-test")
            val originalHome = System.getProperty("user.home")
            System.setProperty("user.home", tempHome.toString())
            val controller = NacServerController(AppServices(db))
            val gotResponse = CountDownLatch(1)
            val unsubscribe = controller.subscribe { event ->
                if (event is NacResponderEvent.Response) gotResponse.countDown()
            }
            try {
                controller.start(
                    NacServerController.Config(
                        paramId = PARAM,
                        port = 0,
                        frameSpec = frameSpec,
                        saveLog = true,
                    ),
                )
                Socket().use { sock ->
                    sock.connect(InetSocketAddress("127.0.0.1", controller.boundPort()), 2_000)
                    sock.soTimeout = 3_000
                    val req0100 = Iso8583Packer.pack(
                        Iso8583Message(
                            mti = "0100",
                            fields = mapOf(3 to "010000".toByteArray(Charsets.US_ASCII)),
                        ),
                        profile.fields,
                        mtiEncoding = Encoding.BCD,
                    )
                    sock.getOutputStream().apply {
                        write(FrameCodec.encode(req0100, frameSpec)); flush()
                    }
                    readOneFrame(sock, frameSpec) // drain reply so the worker finishes
                }
                gotResponse.await(3, TimeUnit.SECONDS) shouldBe true
                // Stop the controller before reading so the FileChannel is
                // closed and Files.readAllBytes sees the flushed bytes on
                // every platform.
                unsubscribe()
                controller.stop()

                val logFile = tempHome.resolve(".pda-cross").resolve("logs").resolve("nac_BMI12345.log")
                Files.exists(logFile) shouldBe true
                val content = Files.readAllBytes(logFile)
                content.isNotEmpty() shouldBe true
                // First record's direction byte is 'R' (Request inbound).
                content[0] shouldBe 'R'.code.toByte()
            } finally {
                unsubscribe()
                controller.stop()
                if (originalHome != null) {
                    System.setProperty("user.home", originalHome)
                } else {
                    System.clearProperty("user.home")
                }
                tempHome.toFile().deleteRecursively()
            }
        }
    }
}) {
    companion object {
        fun readOneFrame(sock: Socket, spec: FrameSpec): ByteArray {
            val din = DataInputStream(sock.getInputStream())
            val len = when (spec.lengthFormat) {
                LengthFormat.BCD -> {
                    val buf = ByteArray(2); din.readFully(buf); bcdToInt(buf)
                }
                LengthFormat.ASCII -> {
                    val buf = ByteArray(4); din.readFully(buf); String(buf, Charsets.US_ASCII).toInt()
                }
                LengthFormat.BINARY -> {
                    val buf = ByteArray(2); din.readFully(buf)
                    ((buf[0].toInt() and 0xFF) shl 8) or (buf[1].toInt() and 0xFF)
                }
                LengthFormat.NONE -> error("readOneFrame helper does not support NONE")
            }
            val headerLen = spec.header.size
            val headerBuf = ByteArray(headerLen)
            if (headerLen > 0) din.readFully(headerBuf)
            val payload = ByteArray(len)
            if (len > 0) din.readFully(payload)
            return payload
        }

        private fun bcdToInt(b: ByteArray): Int {
            val n0 = (b[0].toInt() ushr 4) and 0xF
            val n1 = b[0].toInt() and 0xF
            val n2 = (b[1].toInt() ushr 4) and 0xF
            val n3 = b[1].toInt() and 0xF
            return n0 * 1000 + n1 * 100 + n2 * 10 + n3
        }
    }
}
