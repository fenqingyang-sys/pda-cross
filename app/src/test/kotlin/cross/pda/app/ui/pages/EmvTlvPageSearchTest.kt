package cross.pda.app.ui.pages

import cross.pda.storage.Database
import cross.pda.storage.EmvDataClass
import cross.pda.storage.EmvSource
import cross.pda.storage.EmvSpec
import cross.pda.storage.EmvTag
import cross.pda.storage.EmvTagDao
import cross.pda.storage.EmvTagSeed
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldHaveAtLeastSize
import io.kotest.matchers.shouldBe

/**
 * Pure-logic tests for the F22 EmvtlvPage Search feature.
 *
 * The page exposes a Search field bound to [EmvTlvPageState.searchDictionary]:
 *   - empty query → returns the full dictionary
 *   - tag-prefix query → DAO `findByTag` returns the exact tag rows
 *   - name substring → DAO `searchByName` returns rows whose comment
 *     contains the query
 *
 * Tests use a tiny hand-seeded DAO so they don't depend on the bundled
 * 330-row TSV; one test exercises the seeded TSV path to confirm the
 * end-to-end wiring.
 */
class EmvTlvPageSearchTest : StringSpec({

    fun seed(
        tag: String,
        name: String,
        spec: EmvSpec = EmvSpec.GENERAL,
    ) = EmvTag(
        tag = tag,
        spec = spec,
        source = EmvSource.TERMINAL,
        type = EmvDataClass.NUMERIC,
        maxlen = "6",
        comment = name,
    )

    fun newState(dao: EmvTagDao): EmvTlvPageState =
        EmvTlvPageState(
            tagLookup = TagLookup.fromDao(dao),
            params = InMemoryEmvTlvParams(EmvTlvParamSet(ffAsNull = true)),
            dictionary = EmvDictionary.fromDao(dao),
        )

    "searchDictionary with an empty query returns the full row list" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(
                listOf(
                    seed("42", "IIN"),
                    seed("9F02", "Amount, Authorised"),
                    seed("9F03", "Amount, Other"),
                ),
            )
            val state = newState(dao)
            state.setSearchQuery("")
            val results = state.searchDictionary()
            results.map { it.tag } shouldContainExactlyInAnyOrder
                listOf("42", "9F02", "9F03")
        }
    }

    "searchDictionary with a tag query returns the exact-tag rows" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(
                listOf(
                    seed("42", "IIN"),
                    seed("9F02", "Amount, Authorised"),
                    seed("9F03", "Amount, Other"),
                ),
            )
            val state = newState(dao)
            state.setSearchQuery("9F02")
            val results = state.searchDictionary()
            results.map { it.tag } shouldBe listOf("9F02")
        }
    }

    "searchDictionary with a tag query is case-insensitive (relies on DAO)" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(listOf(seed("9F02", "Amount, Authorised")))
            val state = newState(dao)
            state.setSearchQuery("9f02")
            val results = state.searchDictionary()
            results.map { it.tag } shouldBe listOf("9F02")
        }
    }

    "searchDictionary with a non-hex query falls back to name substring search" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(
                listOf(
                    seed("42", "IIN"),
                    seed("9F02", "Amount, Authorised"),
                    seed("9F03", "Amount, Other"),
                    seed("50", "Application Label"),
                ),
            )
            val state = newState(dao)
            state.setSearchQuery("Amount")
            val results = state.searchDictionary()
            results.map { it.tag } shouldContainExactlyInAnyOrder
                listOf("9F02", "9F03")
        }
    }

    "searchDictionary name search is case-insensitive" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(
                listOf(
                    seed("9F02", "Amount, Authorised"),
                    seed("9F03", "Amount, Other"),
                ),
            )
            val state = newState(dao)
            state.setSearchQuery("amount")
            val results = state.searchDictionary()
            results.map { it.tag } shouldContainExactlyInAnyOrder
                listOf("9F02", "9F03")
        }
    }

    "searchDictionary returns an empty list when nothing matches" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            dao.saveAll(listOf(seed("42", "IIN")))
            val state = newState(dao)
            state.setSearchQuery("NONESUCH")
            state.searchDictionary() shouldBe emptyList()
        }
    }

    // ---------------------------------------------------------------
    // End-to-end: bundled 330-row dictionary
    // ---------------------------------------------------------------

    "searchDictionary against bundled seed finds canonical tag 9F02" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            EmvTagSeed.seedIfEmpty(dao)
            val state = newState(dao)

            state.setSearchQuery("9F02")
            val byTag = state.searchDictionary()
            byTag shouldHaveAtLeastSize 1
            byTag.first().tag shouldBe "9F02"
        }
    }

    // ---------------------------------------------------------------
    // setSearchQuery contract — the EmvTlvPageState already stores
    // the query, but let's lock the storage path the search reads from.
    // ---------------------------------------------------------------

    "setSearchQuery stores the query verbatim for the next searchDictionary call" {
        Database.inMemory().use { db ->
            val dao = EmvTagDao(db)
            val state = newState(dao)
            state.setSearchQuery("Amount")
            state.searchQuery shouldBe "Amount"
        }
    }
})
