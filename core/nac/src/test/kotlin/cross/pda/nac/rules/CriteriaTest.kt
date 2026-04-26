package cross.pda.nac.rules

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Pins [Criteria] enum codes against the real PDA `BMI.dmp` values
 * (reports/16 §3.3): NORMAL=-1, EXTRABIT=0, BITMAP=1.
 *
 * Legacy code 2 (formerly EXTRABIT under the Wave 2 working assumption)
 * is now an unknown criteria — [Criteria.of] returns null so
 * `RspRuleMatcher` silently skips such rows, per the future-compat
 * contract documented on [Criteria.of].
 */
class CriteriaTest : StringSpec({

    "Criteria.of(-1) == NORMAL" {
        Criteria.of(-1) shouldBe Criteria.NORMAL
    }

    "Criteria.of(0) == EXTRABIT" {
        Criteria.of(0) shouldBe Criteria.EXTRABIT
    }

    "Criteria.of(1) == BITMAP" {
        Criteria.of(1) shouldBe Criteria.BITMAP
    }

    "Criteria.of(2) returns null (legacy code now unknown)" {
        Criteria.of(2) shouldBe null
    }

    "Criteria.NORMAL.code == -1" {
        Criteria.NORMAL.code shouldBe -1
    }

    "Criteria.EXTRABIT.code == 0" {
        Criteria.EXTRABIT.code shouldBe 0
    }
})
