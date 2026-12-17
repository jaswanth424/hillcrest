package com.lottogroup.app649.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Same cases as web/test/drawparser.test.mjs. */
class DrawParserTest {

    @Test
    fun olgResultsPageLayout() {
        val r = DrawParser.parse(
            """LOTTO 6/49
Winning Numbers
Wednesday, December 10, 2025
05 12 19
27 33 41
Bonus 08
Gold Ball Draw ${'$'}68,000,000 Jackpot
Winning Number 12345678-90
ENCORE 1234567"""
        )
        assertEquals("2025-12-10", r.date)
        assertEquals(listOf(5, 12, 19, 27, 33, 41), r.numbers)
        assertEquals(8, r.bonus)
        assertEquals("12345678-90", r.golden)
        assertEquals("1234567", r.encore)
        assertEquals(5, r.found)
    }

    @Test
    fun isoDateOneLineAndLetterO() {
        val r = DrawParser.parse("Draw 2026-11-28  O3 14 22 31 4O 49  BONUS: 17  Gold Ball 87654321 - 05  Encore 7654321")
        assertEquals("2026-11-28", r.date)
        assertEquals(listOf(3, 14, 22, 31, 40, 49), r.numbers)
        assertEquals(17, r.bonus)
        assertEquals("87654321-05", r.golden)
        assertEquals("7654321", r.encore)
    }

    @Test
    fun dayMonthYearAndMissingFields() {
        val r = DrawParser.parse("Sat 6 Dec 2025\n1 2 3 4 5 6\n")
        assertEquals("2025-12-06", r.date)
        assertEquals(listOf(1, 2, 3, 4, 5, 6), r.numbers)
        assertNull(r.bonus)
        assertEquals("", r.golden)
        assertEquals("", r.encore)
        assertEquals(2, r.found)
    }

    @Test
    fun ignoresPrizesTimesAndPercentages() {
        val r = DrawParser.parse("Dec 3, 2025 10:30 pm Prize ${'$'}5,000,000 25% 11 12 13 14 15 16 Bonus 20")
        assertEquals(listOf(11, 12, 13, 14, 15, 16), r.numbers)
        assertEquals(20, r.bonus)
    }

    @Test
    fun nothingRecognisable() {
        val r = DrawParser.parse("hello world")
        assertEquals(0, r.found)
        assertEquals(emptyList<Int>(), r.numbers)
    }

    // Text as an on-device recognizer reads the OLG app and olg.ca screenshots.
    @Test
    fun olgAppScreenshot() {
        val r = DrawParser.parse(
            listOf(
                "10:44", "${'$'}0.20", "Buy Tickets", "Winning Numbers", "Group Play", "Lotto", "MAX", "LOTTO", "649",
                "Daily", "GRAND", "ONTARIO", "49", "LOTTO", "649", "Wednesday, Dec 9, 2026", "CLASSIC",
                "04", "12", "24", "37", "41", "44", "+", "01", "Bonus", "GOLD BALL", "${'$'}1 MILLION", "50958596-01",
                "ENCORE", "ENCORE", "ENCORE", "8013687", "SEE PRIZE PAYOUT DETAILS", "Lottery Casino Scanner Sports Promos",
            ).joinToString("\n")
        )
        assertEquals("2026-12-09", r.date)
        assertEquals(listOf(4, 12, 24, 37, 41, 44), r.numbers)
        assertEquals(1, r.bonus)
        assertEquals("50958596-01", r.golden)
        assertEquals("8013687", r.encore)
    }

    @Test
    fun olgWebsiteScreenshot() {
        val r = DrawParser.parse(
            "10:45\nolg.ca/en/lottery/play-lotto\n15\nOLG\n649\nWINNING NUMBERS\nWED, DEC 09, 2026\nCLASSIC\n" +
                "04 12 24 37 41 44\n+ 01\nBonus\nGOLD BALL\n${'$'}1 MILLION | 50958596-01\nENCORE 8013687\nEXPRESS PACKS"
        )
        assertEquals("2026-12-09", r.date)
        assertEquals(listOf(4, 12, 24, 37, 41, 44), r.numbers)
        assertEquals(1, r.bonus)
        assertEquals("50958596-01", r.golden)
        assertEquals("8013687", r.encore)
    }

    @Test
    fun bonusLabelBelowBall() {
        val r = DrawParser.parse("Dec 9, 2026 04 12 24 37 41 44 01 Bonus")
        assertEquals(listOf(4, 12, 24, 37, 41, 44), r.numbers)
        assertEquals(1, r.bonus)
    }

    @Test
    fun numberBeforePlusIsNotTheBonus() {
        val r = DrawParser.parse("WED, DEC 09, 2026\nCLASSIC\n04 12 24 37 41 44\n+ of\nBonus\nGOLD BALL")
        assertEquals(listOf(4, 12, 24, 37, 41, 44), r.numbers)
        assertNull(r.bonus)
    }

    // Text order as the recognizer can return it: the browser toolbar ("+", tab counter "15")
    // comes out after the date.
    @Test
    fun browserToolbarPlusIsNotTheBonus() {
        val r = DrawParser.parse(
            "WEDNESDAY, DECEMBER 2, 2026\nSelect a Draw Date YYYY-MM-DD\n2026-12-02\n+ 15\n11:20\nolg.ca/en/lottery/play-lotto\n" +
                "APPLY\nWinning Numbers\nCLASSIC\n16 21 24 32 35 46 + 12\nBonus\nGOLD BALL\n${'$'}1 MILLION | 07979938-01\nENCORE 9620704"
        )
        assertEquals("2026-12-02", r.date)
        assertEquals(listOf(16, 21, 24, 32, 35, 46), r.numbers)
        assertEquals(12, r.bonus)
        assertEquals("07979938-01", r.golden)
        assertEquals("9620704", r.encore)
    }

    // ---------- Lotto Max ----------

    @Test
    fun lottoMaxResultsWithPlusAndMaxMillions() {
        val r = DrawParser.parse(
            "LOTTO MAX\nFriday, December 11, 2026\n03 09 17 25 31 44 50 + 12\nBONUS\nMAXMILLIONS\n01 02 06 08 10 20 30\nENCORE 8013687",
            Lotteries.MAX,
        )
        assertEquals("2026-12-11", r.date)
        assertEquals(listOf(3, 9, 17, 25, 31, 44, 50), r.numbers)
        assertEquals(12, r.bonus)
        assertEquals("", r.golden)
        assertEquals("8013687", r.encore)
        assertEquals(4, r.found)
        assertEquals(4, r.total)
    }

    @Test
    fun lottoMaxBonusWordAndFiftyTwo() {
        val r = DrawParser.parse("Tuesday Dec 8, 2026 Winning Numbers 05 11 19 27 33 41 52 Bonus 08 Encore 1234567", Lotteries.MAX)
        assertEquals("2026-12-08", r.date)
        assertEquals(listOf(5, 11, 19, 27, 33, 41, 52), r.numbers)
        assertEquals(8, r.bonus)
    }
}
