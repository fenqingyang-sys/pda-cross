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
import io.kotest.matchers.collections.shouldHaveAtLeastSize
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket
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
                criteria = 1, // BITMAP with empty value -> matches every 0100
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
}) {
    companion object {
        fun readOneFrame(sock: Socket, spec: FrameSpec): ByteArray {
            val din = DataInputStream(sock.getInputStream())
            val headerLen = spec.header.size
            val headerBuf = ByteArray(headerLen)
            if (headerLen > 0) din.readFully(headerBuf)
            val len = when (spec.lengthFormat) {
                LengthFormat.BCD -> {
                    val buf = ByteArray(2); din.readFully(buf); bcdToInt(buf)
                }
                LengthFormat.ASCII -> {
                    val buf = ByteArray(4); din.readFully(buf); String(buf, Charsets.US_ASCII).toInt()
                }
                LengthFormat.NONE -> error("readOneFrame helper does not support NONE")
            }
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
