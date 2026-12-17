package com.lottogroup.app649.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/** Same cases as web/test/pubalerts.test.mjs. */
class PubAlertsTest {
    private val nums = listOf(44, 4, 12, 24, 37, 41)
    private fun pub(status: String = "open", locked: Boolean = false, admin: String = "adm", numbers: List<Int>? = nums) =
        PubAlerts.Pub("p1", "Hillcrest", status, admin, numbers, locked)

    @Test
    fun newRoundShowsMyNumbersOnce() {
        val (a, seen) = PubAlerts.decide("me", listOf(pub()), emptySet(), firstRun = false)
        assertEquals(1, a.size)
        assertEquals("Your numbers for Hillcrest", a[0].title)
        assertEquals("04 12 24 37 41 44\nReview them, change them if you like, then lock them in.", a[0].body)
        assertEquals("p1|open", a[0].key)
        assertEquals(0, PubAlerts.decide("me", listOf(pub()), seen, false).first.size)
    }

    @Test
    fun finalNumbersAfterTheRound() {
        val (_, s1) = PubAlerts.decide("me", listOf(pub()), emptySet(), false)
        val (a, s2) = PubAlerts.decide("me", listOf(pub("final", locked = true)), s1, false)
        assertEquals(listOf("p1|final"), a.map { it.key })
        assertEquals("Your final numbers: 04 12 24 37 41 44", a[0].body)
        assertEquals(0, PubAlerts.decide("me", listOf(pub("final", locked = true)), s2, false).first.size)
    }

    @Test
    fun finalSeenFirstGivesOnlyTheFinalAlert() {
        val (a, seen) = PubAlerts.decide("me", listOf(pub("final", locked = true)), emptySet(), false)
        assertEquals(listOf("p1|final"), a.map { it.key })
        assertEquals(true, "p1|open" in seen)
    }

    @Test
    fun adminWhoSentItAndNonMembersGetNothing() {
        assertEquals(0, PubAlerts.decide("adm", listOf(pub()), emptySet(), false).first.size)
        assertEquals(0, PubAlerts.decide("me", listOf(pub(numbers = null)), emptySet(), false).first.size)
    }

    @Test
    fun releasedLockAlertsEachTime() {
        var seen = PubAlerts.decide("me", listOf(pub()), emptySet(), false).second
        seen = PubAlerts.decide("me", listOf(pub(locked = true)), seen, false).also { assertEquals(0, it.first.size) }.second
        val r1 = PubAlerts.decide("me", listOf(pub(locked = false)), seen, false)
        assertEquals(listOf("p1|released"), r1.first.map { it.key })
        assertEquals("Hillcrest: you can change your numbers again", r1.first[0].title)
        seen = PubAlerts.decide("me", listOf(pub(locked = true)), r1.second, false).second
        assertEquals(listOf("p1|released"), PubAlerts.decide("me", listOf(pub(locked = false)), seen, false).first.map { it.key })
    }

    @Test
    fun firstRunShowsOnlyRoundsStillWaitingForMe() {
        val pubs = listOf(
            PubAlerts.Pub("a", "G", "open", "adm", nums, false),
            PubAlerts.Pub("b", "G", "open", "adm", nums, true),
            PubAlerts.Pub("c", "G", "final", "adm", nums, true),
        )
        val (a, seen) = PubAlerts.decide("me", pubs, emptySet(), firstRun = true)
        assertEquals(listOf("a|open"), a.map { it.key })
        assertEquals(0, PubAlerts.decide("me", pubs, seen, false).first.size)
    }

    private val maxNums = listOf(44, 4, 12, 24, 37, 41, 52)

    @Test
    fun lottoMaxRoundsAlertWithAll7Numbers() {
        val (a, seen) = PubAlerts.decide("me", listOf(pub(numbers = maxNums)), setOf("max|ready"), false)
        assertEquals(listOf("p1|open"), a.map { it.key })
        assertEquals("04 12 24 37 41 44 52", a[0].body.substringBefore('\n'))
        val f = PubAlerts.decide("me", listOf(pub("final", locked = true, numbers = maxNums)), seen, false).first
        assertEquals(listOf("p1|final"), f.map { it.key })
    }

    @Test
    fun firstCheckThatIncludesLottoMaxSkipsOldRounds() {
        val old = PubAlerts.Pub("old", "G", "final", "adm", maxNums, true)
        val wait = PubAlerts.Pub("wait", "G", "open", "adm", maxNums, false)
        val six = PubAlerts.Pub("six", "G", "final", "adm", nums, true)
        val (a, seen) = PubAlerts.decide("me", listOf(old, wait, six), setOf("x|final"), false)
        assertEquals(listOf("wait|open", "six|final"), a.map { it.key })
        assertEquals(0, PubAlerts.decide("me", listOf(old, wait, six), seen, false).first.size)
        val done = wait.copy(status = "final", myLockedIn = true)
        assertEquals(listOf("wait|final"), PubAlerts.decide("me", listOf(old, done, six), seen, false).first.map { it.key })
    }

    @Test
    fun aCheckWithNoRoundsYetDoesNotCountAsTheFirstLottoMaxCheck() {
        assertEquals(emptySet<String>(), PubAlerts.decide("me", emptyList(), emptySet(), false).second)
    }
}
