package cross.pda.app.ui.pages

import cross.pda.app.AppServices
import cross.pda.app.ui.pages.PageParamEmvTlvParams.Companion.PAGE_ID
import cross.pda.app.ui.pages.PageParamEmvTlvParams.Companion.PARAM_FF_AS_NULL
import cross.pda.storage.Database
import cross.pda.storage.EmvDataClass
import cross.pda.storage.EmvSource
import cross.pda.storage.EmvSpec
import cross.pda.storage.EmvTag
import cross.pda.storage.EmvTagDao
import cross.pda.storage.PageParamDao
import cross.pda.storage.SysParamDao
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Pure-logic tests for the F23 Load button.
 *
 * The Load button must trigger a fresh dictionary read so external
 * edits (the F25 DIY-tags dialog, a `.dmp` import, …) become visible
 * without restarting the app. This test wires a counting fake
 * [EmvDictionary] under the page state and asserts every reload
 * increments the read counter.
 *
 * The page composable invokes `state.reload()` from the Load button's
 * onClick — this test pins that contract at the state-holder layer
 * (where it's testable without Compose).
 */
class EmvTlvPageLoadTest : StringSpec({

    fun seed(tag: String, name: String): EmvTag = EmvTag(
        tag = tag,
        spec = EmvSpec.GENERAL,
        source = EmvSource.TERMINAL,
        type = EmvDataClass.NUMERIC,
        maxlen = "6",
        comment = name,
    )

    /**
     * Build an [EmvDictionary] backed by a mutable list and a counter
     * that ticks every time `listAll()` is invoked. The closure
     * captures `state` so tests can update `rows` between reload calls.
     */
    class CountingDictState {
        var rows: List<EmvTag> = emptyList()
        var listAllCalls: Int = 0
    }

    fun countingDictionary(state: CountingDictState): EmvDictionary =
        EmvDictionary.fromLambdas(
            listAll = {
                state.listAllCalls++
                state.rows
            },
            findByTag = { needle ->
                state.rows.filter { it.tag.equals(needle, ignoreCase = true) }
            },
            searchByName = { needle ->
                if (needle.isEmpty()) state.rows
                else state.rows.filter { it.comment.contains(needle, ignoreCase = true) }
            },
        )

    "reload() invokes EmvDictionary.listAll exactly once per call" {
        val dict = CountingDictState().also { it.rows = listOf(seed("9F02", "Amount")) }
        val state = EmvTlvPageState(
            tagLookup = TagLookup.fromMap(emptyMap()),
            params = InMemoryEmvTlvParams(),
            dictionary = countingDictionary(dict),
        )

        // Initial state: not yet loaded.
        dict.listAllCalls shouldBe 0

        state.reload()
        dict.listAllCalls shouldBe 1
        state.dictionarySnapshot.map { it.tag } shouldBe listOf("9F02")

        // A second reload picks up new rows (mutability of the
        // underlying source is the whole point of the button).
        dict.rows = dict.rows + seed("42", "IIN")
        state.reload()
        dict.listAllCalls shouldBe 2
        state.dictionarySnapshot.map { it.tag } shouldBe listOf("9F02", "42")
    }

    "reload() resets searchQuery so the next searchDictionary returns the full snapshot" {
        val dict = CountingDictState().also {
            it.rows = listOf(seed("9F02", "Amount"), seed("42", "IIN"))
        }
        val state = EmvTlvPageState(
            tagLookup = TagLookup.fromMap(emptyMap()),
            params = InMemoryEmvTlvParams(),
            dictionary = countingDictionary(dict),
        )

        state.setSearchQuery("9F02")
        state.searchDictionary().map { it.tag } shouldBe listOf("9F02")

        state.reload()
        state.searchQuery shouldBe ""
        // After a clean reload, an empty-query search returns everything.
        state.searchDictionary().map { it.tag } shouldBe listOf("9F02", "42")
    }

    "reload() called twice in a row triggers two listAll invocations" {
        val dict = CountingDictState()
        val state = EmvTlvPageState(
            tagLookup = TagLookup.fromMap(emptyMap()),
            params = InMemoryEmvTlvParams(),
            dictionary = countingDictionary(dict),
        )

        state.reload()
        state.reload()
        state.reload()
        dict.listAllCalls shouldBe 3
    }

    "createEmvTlvPageState wires page params to the AppServices database and active profile" {
        Database.inMemory().use { db ->
            SysParamDao(db).upsert(7, "Active")
            val services = AppServices(db)
            services.setActiveProfileId(7)

            val state = createEmvTlvPageState(services)
            state.setFfAsNull(true)

            PageParamDao(db).findValue(PAGE_ID, 7, PARAM_FF_AS_NULL) shouldBe "1"
        }
    }

    "createEmvTlvPageState resolves dictionary names from the AppServices database" {
        Database.inMemory().use { db ->
            val services = AppServices(db)
            EmvTagDao(db).saveAll(listOf(seed("9F02", "Amount from real DB")))

            val state = createEmvTlvPageState(services)

            state.lookupTagName("9F02") shouldBe "Amount from real DB"
        }
    }
})
