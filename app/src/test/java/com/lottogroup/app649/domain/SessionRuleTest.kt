package com.lottogroup.app649.domain

import com.lottogroup.app649.domain.SessionRule.Action
import org.junit.Assert.assertEquals
import org.junit.Test

/** Same cases as web/test/session.test.mjs. */
class SessionRuleTest {
    @Test fun deviceWithoutSessionClaimsOne() {
        assertEquals(Action.CLAIM, SessionRule.decide(null, null, false))
        assertEquals(Action.CLAIM, SessionRule.decide(null, "other", false))
        assertEquals(Action.CLAIM, SessionRule.decide("mine", null, false))
    }
    @Test fun activeDeviceStaysSignedIn() = assertEquals(Action.OK, SessionRule.decide("mine", "mine", false))
    @Test fun anotherSignInSignsThisDeviceOut() = assertEquals(Action.SIGN_OUT, SessionRule.decide("mine", "other", false))
    @Test fun nothingWhileClaimIsSaved() = assertEquals(Action.OK, SessionRule.decide("mine", "old", true))
}
