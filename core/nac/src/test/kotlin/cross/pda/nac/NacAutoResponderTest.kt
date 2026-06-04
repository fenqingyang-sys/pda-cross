package cross.pda.nac

import cross.pda.iso8583.BitSpec
import cross.pda.iso8583.DataType
import cross.pda.iso8583.Encoding
import cross.pda.iso8583.Iso8583Message
import cross.pda.iso8583.Iso8583Packer
import cross.pda.iso8583.Iso8583Unpacker
import cross.pda.iso8583.LengthType
import cross.pda.nac.generation.BitDataType
import cross.pda.nac.generation.MacProvider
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
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveAtLeastSize
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf

/**
 * End-to-end TDD spec for [NacAutoResponder]. Wires real DAOs (in-memory
 * SQLite) plus the production [BitDataGenerator] / [RspRuleMatcher] so the
 * test pins the wire-bytes-in → wire-bytes-out contract that the
 * `NacTcpServer` worker actually depends on.
 *
 * Fixture: a single profile (paramId=1) with one rule that matches every
 * `0100` request (no proc-code gate, no bit predicate) and returns
 * dataset 1, which is a minimal echo: bit 0 INCREASE `2|1` (so `0100 →
 * 0110`) plus bit 3 ECHO (mirror the request's processing code).
 */
class NacAutoResponderTest : StringSpec({

    val PARAM = 1
    val DATA = 1
    val MTI_REQ = "0100"
    val MTI_RESP = "0110"

    // Bit 3 spec mirrors BMI: numeric, fixed length 6 digits, BCD on wire.
    val bit3Spec = BitSpec(
        dataType = DataType.N,
        lengthType = LengthType.FIXED,
        maxLength = 6,
        dataEncoding = Encoding.BCD,
    )
    val profile = Iso8583FieldProfile(mtiSpec = null, fields = mapOf(3 to bit3Spec))
    val specs = profile.fields

    fun seed(db: Database) {
        // Persist a profile so Iso8583FieldDao.loadProfile reproduces it.
        Iso8583FieldDao(db).saveProfile(PARAM, profile)
        // Rule: msg=0100 only (no proc/bit gate). Use BITMAP criteria with
        // an empty mandatory set, which the matcher treats as a vacuous
        // pass — the simplest "match every 0100" pattern.
        RspRuleDao(db).upsert(
            RspRule(
                paramId = PARAM,
                msgCode = MTI_REQ,
                procCode = "",
                bitNo = 0,
                offset = 0,
                length = 0,
                criteria = Criteria.BITMAP.code,
                value = "",
                dataId = DATA,
            ),
        )
        // Dataset 1 is a known id — register so the harness is realistic.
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

    fun packRequest(): ByteArray {
        // Request: MTI 0100, bit 3 = "010000" (purchase).
        val message = Iso8583Message(
            mti = MTI_REQ,
            fields = mapOf(3 to "010000".toByteArray(Charsets.US_ASCII)),
        )
        return Iso8583Packer.pack(message, specs, mtiEncoding = Encoding.BCD)
    }

    "round-trips a 0100 request to 0110 response with echoed bit 3" {
        Database.inMemory().use { db ->
            seed(db)
            val responder = NacAutoResponder(
                paramId = { PARAM },
                fieldDao = Iso8583FieldDao(db),
                rspRuleDao = RspRuleDao(db),
                bitDataDao = BitDataDao(db),
                macProvider = MacProvider { ByteArray(8) },
            )

            val replyBytes = responder.respond(packRequest())
            val reply = Iso8583Unpacker.unpack(replyBytes, specs, mtiEncoding = Encoding.BCD)

            reply.mti shouldBe MTI_RESP
            reply.fields[3] shouldBe "010000".toByteArray(Charsets.US_ASCII)
        }
    }

    "no matching rule throws NoMatchException (a NacResponderException subclass) so the transport can drop silently" {
        Database.inMemory().use { db ->
            // Profile only — no rules at all. The matcher returns null.
            Iso8583FieldDao(db).saveProfile(PARAM, profile)
            val responder = NacAutoResponder(
                paramId = { PARAM },
                fieldDao = Iso8583FieldDao(db),
                rspRuleDao = RspRuleDao(db),
                bitDataDao = BitDataDao(db),
                macProvider = MacProvider { ByteArray(8) },
            )

            // Subclass relationship lets the transport keep its single
            // catch-NacResponderException branch while differentiating
            // "no rule, drop silently" from other failures.
            val ex = shouldThrow<NoMatchException> { responder.respond(packRequest()) }
            ex.shouldBeInstanceOf<NacResponderException>()
        }
    }

    "emits Request, MatchedRule, Response events for a happy round-trip" {
        Database.inMemory().use { db ->
            seed(db)
            val events = mutableListOf<NacResponderEvent>()
            val responder = NacAutoResponder(
                paramId = { PARAM },
                fieldDao = Iso8583FieldDao(db),
                rspRuleDao = RspRuleDao(db),
                bitDataDao = BitDataDao(db),
                macProvider = MacProvider { ByteArray(8) },
                onEvent = { events.add(it) },
            )

            responder.respond(packRequest())

            events shouldHaveAtLeastSize 3
            events.any { it is NacResponderEvent.Request }.shouldBe(true)
            events.any { it is NacResponderEvent.MatchedRule }.shouldBe(true)
            events.any { it is NacResponderEvent.Response }.shouldBe(true)
            events.filterIsInstance<NacResponderEvent.Response>().single().match.rule.dataId shouldBe DATA
        }
    }

    "emits NoMatch (not Error) event when no rule matches — silent-drop policy" {
        Database.inMemory().use { db ->
            Iso8583FieldDao(db).saveProfile(PARAM, profile)
            val events = mutableListOf<NacResponderEvent>()
            val responder = NacAutoResponder(
                paramId = { PARAM },
                fieldDao = Iso8583FieldDao(db),
                rspRuleDao = RspRuleDao(db),
                bitDataDao = BitDataDao(db),
                macProvider = MacProvider { ByteArray(8) },
                onEvent = { events.add(it) },
            )

            shouldThrow<NoMatchException> { responder.respond(packRequest()) }

            // No-match is not an "error" per PDA semantics (reports/16 §8: "No
            // response rule defined, skipping process."): the UI surfaces a
            // dedicated NoMatch event so it can show "skipped" rather than red.
            events.filterIsInstance<NacResponderEvent.Error>() shouldHaveSize 0
            events.filterIsInstance<NacResponderEvent.NoMatch>() shouldHaveSize 1
            events.first().shouldBeInstanceOf<NacResponderEvent.Request>()
        }
    }

    "emits Error event when request bytes are malformed" {
        Database.inMemory().use { db ->
            seed(db)
            val events = mutableListOf<NacResponderEvent>()
            val responder = NacAutoResponder(
                paramId = { PARAM },
                fieldDao = Iso8583FieldDao(db),
                rspRuleDao = RspRuleDao(db),
                bitDataDao = BitDataDao(db),
                macProvider = MacProvider { ByteArray(8) },
                onEvent = { events.add(it) },
            )

            // Bytes too short to be a valid ISO 8583 message.
            shouldThrow<NacResponderException> { responder.respond(byteArrayOf(0x01)) }

            events.filterIsInstance<NacResponderEvent.Error>() shouldHaveSize 1
        }
    }

    "delaySeconds=0 does not invoke the sleep function" {
        Database.inMemory().use { db ->
            seed(db)
            val sleepCalls = mutableListOf<Long>()
            val responder = NacAutoResponder(
                paramId = { PARAM },
                fieldDao = Iso8583FieldDao(db),
                rspRuleDao = RspRuleDao(db),
                bitDataDao = BitDataDao(db),
                macProvider = MacProvider { ByteArray(8) },
                delaySeconds = 0,
                sleeper = { ms -> sleepCalls.add(ms) },
            )

            responder.respond(packRequest())

            sleepCalls shouldHaveSize 0
        }
    }

    "delaySeconds=3 invokes sleep once with 3000 ms" {
        Database.inMemory().use { db ->
            seed(db)
            val sleepCalls = mutableListOf<Long>()
            val responder = NacAutoResponder(
                paramId = { PARAM },
                fieldDao = Iso8583FieldDao(db),
                rspRuleDao = RspRuleDao(db),
                bitDataDao = BitDataDao(db),
                macProvider = MacProvider { ByteArray(8) },
                delaySeconds = 3,
                sleeper = { ms -> sleepCalls.add(ms) },
            )

            responder.respond(packRequest())

            sleepCalls shouldHaveSize 1
            sleepCalls[0] shouldBe 3_000L
        }
    }

    "respond reloads the field profile from the DAO on each call (hot-swap of t_iso8583)" {
        Database.inMemory().use { db ->
            seed(db)
            val responder = NacAutoResponder(
                paramId = { PARAM },
                fieldDao = Iso8583FieldDao(db),
                rspRuleDao = RspRuleDao(db),
                bitDataDao = BitDataDao(db),
                macProvider = MacProvider { ByteArray(8) },
            )

            // First respond uses the original (bit 3, fixed length 6 BCD).
            responder.respond(packRequest())

            // Now mutate the profile in-flight: bit 3 keeps the same wire
            // shape but we add bit 11 (LLVAR ANS) to verify the new field
            // becomes addressable for unpacking the *next* request without
            // reconstructing the responder.
            val updatedProfile = Iso8583FieldProfile(
                mtiSpec = null,
                fields = mapOf(
                    3 to bit3Spec,
                    11 to BitSpec(
                        dataType = DataType.AN,
                        lengthType = LengthType.FIXED,
                        maxLength = 6,
                        dataEncoding = Encoding.ASCII,
                    ),
                ),
            )
            Iso8583FieldDao(db).saveProfile(PARAM, updatedProfile)

            // Build a request that uses the new bit 11 — would fail to
            // unpack against the old (bit-3-only) profile.
            val newRequest = Iso8583Packer.pack(
                Iso8583Message(
                    mti = MTI_REQ,
                    fields = mapOf(
                        3 to "010000".toByteArray(Charsets.US_ASCII),
                        11 to "000010".toByteArray(Charsets.US_ASCII),
                    ),
                ),
                updatedProfile.fields,
                mtiEncoding = Encoding.BCD,
            )

            // If the responder still held the original snapshot it would
            // throw on bit 11 absent from spec. With per-call reload the
            // request round-trips and yields a 0110 reply.
            val reply = Iso8583Unpacker.unpack(
                responder.respond(newRequest),
                updatedProfile.fields,
                mtiEncoding = Encoding.BCD,
            )
            reply.mti shouldBe MTI_RESP
        }
    }

    "negative delaySeconds is treated as no delay" {
        Database.inMemory().use { db ->
            seed(db)
            val sleepCalls = mutableListOf<Long>()
            val responder = NacAutoResponder(
                paramId = { PARAM },
                fieldDao = Iso8583FieldDao(db),
                rspRuleDao = RspRuleDao(db),
                bitDataDao = BitDataDao(db),
                macProvider = MacProvider { ByteArray(8) },
                delaySeconds = -5,
                sleeper = { ms -> sleepCalls.add(ms) },
            )

            responder.respond(packRequest())

            sleepCalls shouldHaveSize 0
        }
    }

    "auto-strips a 5-byte legacy TPDU prefix when payload starts with 0x60 and a BCD MTI follows" {
        // Wire framing in real PDA traffic is `[length][TPDU 5 bytes][ISO 8583]`.
        // NacTcpServer strips the length but leaves the TPDU intact when the
        // FrameSpec.header is empty, so the responder has to detect and strip
        // the legacy TPDU itself before unpack — otherwise `60 00` is read as
        // MTI and the bitmap parse derails on phantom bits.
        Database.inMemory().use { db ->
            seed(db)
            val responder = NacAutoResponder(
                paramId = { PARAM },
                fieldDao = Iso8583FieldDao(db),
                rspRuleDao = RspRuleDao(db),
                bitDataDao = BitDataDao(db),
                macProvider = MacProvider { ByteArray(8) },
            )

            // 60 = TPDU tag, 0054 / 0304 = arbitrary DST/SRC addresses (these
            // vary per terminal so we cannot pin them in FrameSpec.header).
            val tpdu = byteArrayOf(0x60, 0x00, 0x54, 0x03, 0x04)
            val replyBytes = responder.respond(tpdu + packRequest())

            // The reply must echo the TPDU back with src/dst reversed so the
            // peer terminal can route it. PDA wire-level convention: req
            // `60 SS SS DD DD` → resp `60 DD DD SS SS` (here 0054 / 0304 swap
            // to 0304 / 0054).
            replyBytes.copyOfRange(0, 5) shouldBe byteArrayOf(0x60, 0x03, 0x04, 0x00, 0x54)
            val reply = Iso8583Unpacker.unpack(
                replyBytes.copyOfRange(5, replyBytes.size),
                specs,
                mtiEncoding = Encoding.BCD,
            )

            reply.mti shouldBe MTI_RESP
            reply.fields[3] shouldBe "010000".toByteArray(Charsets.US_ASCII)
        }
    }

    "Request event carries TPDU-stripped bytes so the UI sees what the unpacker actually parses" {
        Database.inMemory().use { db ->
            seed(db)
            val events = mutableListOf<NacResponderEvent>()
            val responder = NacAutoResponder(
                paramId = { PARAM },
                fieldDao = Iso8583FieldDao(db),
                rspRuleDao = RspRuleDao(db),
                bitDataDao = BitDataDao(db),
                macProvider = MacProvider { ByteArray(8) },
                onEvent = { events.add(it) },
            )

            val tpdu = byteArrayOf(0x60, 0x00, 0x54, 0x03, 0x04)
            val pure = packRequest()
            responder.respond(tpdu + pure)

            val request = events.filterIsInstance<NacResponderEvent.Request>().single()
            request.bytes shouldBe pure
        }
    }

    "autoEnabled=false short-circuits before matcher and emits Skipped" {
        Database.inMemory().use { db ->
            seed(db)
            val events = mutableListOf<NacResponderEvent>()
            val responder = NacAutoResponder(
                paramId = { PARAM },
                fieldDao = Iso8583FieldDao(db),
                rspRuleDao = RspRuleDao(db),
                bitDataDao = BitDataDao(db),
                macProvider = MacProvider { ByteArray(8) },
                onEvent = { events.add(it) },
                autoEnabled = { false },
            )
            val request = packRequest()

            val ex = shouldThrow<AutoDisabledException> { responder.respond(request) }
            ex.mti shouldBe MTI_REQ

            events shouldHaveSize 2
            events[0].shouldBeInstanceOf<NacResponderEvent.Request>()
            events[1].shouldBeInstanceOf<NacResponderEvent.Skipped>()
            (events[1] as NacResponderEvent.Skipped).reason shouldBe
                NacResponderEvent.Skipped.SkipReason.AUTO_DISABLED
        }
    }

    // The paramId is delivered as a lambda so the UI can hot-swap profiles
    // (delete-and-reimport, profile-picker change) without tearing down
    // the listener — the running responder reads the latest active paramId
    // on every request. Without this, the stale paramId leaks empty
    // field/rule lookups and the unpacker throws "no BitSpec supplied
    // for bit X (present in bitmap)" on the next request.
    "respond reads the paramId lambda on each call (hot-swap of active profile)" {
        Database.inMemory().use { db ->
            seed(db)

            // Mirror profile 1 onto a second paramId. The fixture matches
            // every 0100 (no proc-code gate, no bit predicate); the only
            // difference between paramId=1 and paramId=2 is the rule's
            // bit-3 echo bitdata, so we can tell them apart from the wire.
            val PARAM2 = 2
            Iso8583FieldDao(db).saveProfile(PARAM2, profile)
            RspRuleDao(db).upsert(
                RspRule(
                    paramId = PARAM2,
                    msgCode = MTI_REQ,
                    procCode = "",
                    bitNo = 0,
                    offset = 0,
                    length = 0,
                    criteria = Criteria.BITMAP.code,
                    value = "",
                    dataId = DATA,
                ),
            )
            RuleDataDao(db).upsert(RuleData(paramId = PARAM2, id = DATA, name = "echo2"))
            BitDataDao(db).saveDataset(
                PARAM2,
                DATA,
                listOf(
                    BitDataRow(PARAM2, DATA, 0, BitDataType.INCREASE.code, "2|1"),
                    // FIXED 999999 instead of ECHO so paramId=2 is
                    // distinguishable from paramId=1 in the response.
                    BitDataRow(PARAM2, DATA, 3, BitDataType.FIXED.code, "999999"),
                ),
            )

            var activeParam = PARAM
            val responder = NacAutoResponder(
                paramId = { activeParam },
                fieldDao = Iso8583FieldDao(db),
                rspRuleDao = RspRuleDao(db),
                bitDataDao = BitDataDao(db),
                macProvider = MacProvider { ByteArray(8) },
            )

            // First call resolves to paramId=1 (echo bit 3).
            val reply1 = Iso8583Unpacker.unpack(
                responder.respond(packRequest()),
                specs,
                mtiEncoding = Encoding.BCD,
            )
            reply1.fields[3] shouldBe "010000".toByteArray(Charsets.US_ASCII)

            // Hot-swap: UI calls activateProfile(2) → controller mutates
            // its volatile activeParamId → next request lands on paramId=2
            // without restarting the listener.
            activeParam = PARAM2

            val reply2 = Iso8583Unpacker.unpack(
                responder.respond(packRequest()),
                specs,
                mtiEncoding = Encoding.BCD,
            )
            reply2.fields[3] shouldBe "999999".toByteArray(Charsets.US_ASCII)
        }
    }
})
