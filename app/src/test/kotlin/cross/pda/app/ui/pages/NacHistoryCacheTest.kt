package cross.pda.app.ui.pages

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue

class NacHistoryCacheTest : StringSpec({

    "first parse context does not clear an empty history" {
        NacHistoryCache.shouldClear(
            previous = null,
            current = NacParseContextKey(profileId = 1, profileVersion = 0),
        ).shouldBeFalse()
    }

    "same parse context keeps cached history" {
        val context = NacParseContextKey(profileId = 1, profileVersion = 0)

        NacHistoryCache.shouldClear(
            previous = context,
            current = context,
        ).shouldBeFalse()
    }

    "profile switch clears cached history parsed with old field definitions" {
        NacHistoryCache.shouldClear(
            previous = NacParseContextKey(profileId = 1, profileVersion = 0),
            current = NacParseContextKey(profileId = 2, profileVersion = 1),
        ).shouldBeTrue()
    }

    "field-definition version change clears cached history for the same profile" {
        NacHistoryCache.shouldClear(
            previous = NacParseContextKey(profileId = 2, profileVersion = 1),
            current = NacParseContextKey(profileId = 2, profileVersion = 2),
        ).shouldBeTrue()
    }
})
