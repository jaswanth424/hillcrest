package com.lottogroup.app649.domain

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

/** Same cases as web/test/drawmatch.test.mjs. */
class DrawMatchTest {
    private fun next(l: Lottery, day: String) = DrawMatch.nextDrawDate(l, day)
    private fun day(s: String) = DrawMatch.torontoDay(Instant.parse(s).toEpochMilli())

    @Test fun nextWednesdayOrSaturdayFor649() {
        assertEquals("2026-12-19", next(Lotteries.L649, "2026-12-17"))
        assertEquals("2026-12-23", next(Lotteries.L649, "2026-12-20"))
    }
    @Test fun nextTuesdayOrFridayForLottoMax() {
        assertEquals("2026-12-18", next(Lotteries.MAX, "2026-12-17"))
        assertEquals("2026-12-22", next(Lotteries.MAX, "2026-12-19"))
    }
    @Test fun drawOnPublishingDayDoesNotCount() {
        assertEquals("2026-12-19", next(Lotteries.L649, "2026-12-16"))
        assertEquals("2026-12-22", next(Lotteries.MAX, "2026-12-18"))
    }
    @Test fun monthAndYearEnds() {
        assertEquals("2027-01-02", next(Lotteries.L649, "2026-12-30"))
        assertEquals("2028-03-01", next(Lotteries.L649, "2028-02-28"))
    }
    @Test fun publishingDayIsTheTorontoDay() {
        assertEquals("2026-12-16", day("2026-12-17T04:30:00Z"))
        assertEquals("2026-12-17", day("2026-12-17T05:30:00Z"))
        assertEquals("2026-07-01", day("2026-07-01T04:30:00Z"))
    }
    @Test fun matchedNumbers() {
        assertEquals(listOf(4, 44), DrawMatch.matched(listOf(44, 4, 20), listOf(4, 12, 24, 37, 41, 44)))
        assertEquals(emptyList<Int>(), DrawMatch.matched(listOf(1, 2), listOf(4, 12)))
    }
}
