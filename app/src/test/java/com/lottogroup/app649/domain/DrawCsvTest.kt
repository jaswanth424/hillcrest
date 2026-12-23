package com.lottogroup.app649.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Same cases as web/test/drawcsv.test.mjs. */
class DrawCsvTest {

    @Test
    fun readsExportedFileWithHeader() {
        val r = DrawCsv.parse(
            """drawDate,n1,n2,n3,n4,n5,n6,bonus,goldenBall,encore
2026-12-02,16,21,24,32,35,46,12,07979938-01,9620704
2026-12-09,04,12,24,37,41,44,01,50958596-01,8013687
"""
        )
        assertEquals(emptyList<DrawCsv.Problem>(), r.errors)
        assertEquals(2, r.draws.size)
        assertEquals(DrawCsv.Draw(3, "2026-12-09", listOf(4, 12, 24, 37, 41, 44), 1, "50958596-01", "8013687"), r.draws[1])
    }

    @Test
    fun spreadsheetResave() {
        val r = DrawCsv.parse("﻿2025/12/3;\"1\";3;13;25;38;49;6;77102149-02;185275\r\n")
        assertEquals(emptyList<DrawCsv.Problem>(), r.errors)
        assertEquals(DrawCsv.Draw(1, "2025-12-03", listOf(1, 3, 13, 25, 38, 49), 6, "77102149-02", "0185275"), r.draws[0])
    }

    @Test
    fun badRowsReportedGoodRowsKept() {
        val r = DrawCsv.parse(
            """drawDate,n1,n2,n3,n4,n5,n6,bonus,goldenBall,encore
2026-12-09,04,12,24,37,41,44,01,50958596-01,8013687
2026-12-05,20,25,27,33,36,50,04,08378219-03,2537369
2026-12-02,16,16,24,32,35,46,12,07979938-01,9620704
2026-11-28,09,15,19,22,37,46,46,68732880-05,3254729
2026-11-25,09,23,24,25,30,43,32,8246248101,6705877
2026-11-21,09,11,20,23,38,39,47,46130987-03,12345678
2026-11-18,10,25,28,37,42,49,32
2026-02-30,10,25,28,37,42,49,32,45734478-01,6067568
hello,1,2,3,4,5,6,7,12345678-12,1234567
2026-12-09,04,12,24,37,41,44,01,50958596-01,8013687"""
        )
        assertEquals(1, r.draws.size)
        assertEquals(listOf(3, 4, 5, 6, 7, 8, 9, 10, 11), r.errors.map { it.line })
        val m = r.errors.map { it.message }
        assertTrue(m[0].contains("01–49"))
        assertTrue(m[1].contains("different"))
        assertTrue(m[2].contains("Bonus number can't"))
        assertTrue(m[3].contains("Gold Ball"))
        assertTrue(m[4].contains("Encore"))
        assertTrue(m[5].contains("10 columns"))
        assertTrue(m[6].contains("not a draw date"))
        assertTrue(m[8].contains("line 2"))
    }

    @Test
    fun alreadySavedSkipped() {
        val r = DrawCsv.parse(
            """2026-12-02,16,21,24,32,35,46,12,07979938-01,9620704
2026-12-09,04,12,24,37,41,44,01,50958596-01,8013687"""
        )
        val (toAdd, saved) = DrawCsv.splitNew(r.draws, listOf("2026-12-09"))
        assertEquals(listOf("2026-12-02"), toAdd.map { it.drawDate })
        assertEquals(listOf("2026-12-09"), saved.map { it.drawDate })
    }

    @Test
    fun savedOlgYearFileReadsCleanly() {
        val f = listOf("../data", "data").map { File(it, "lotto649-olg-2025-12-03_to_2026-12-09.csv") }.first { it.exists() }
        val r = DrawCsv.parse(f.readText())
        assertEquals(emptyList<DrawCsv.Problem>(), r.errors)
        assertEquals(107, r.draws.size)
    }

    @Test
    fun goldBallAndEncoreMayBeBlank() {
        val r = DrawCsv.parse("1982-06-12,03,11,12,14,41,43,13,,\n2026-12-12,06,17,24,25,41,46,32,,1234567\n")
        assertEquals(emptyList<DrawCsv.Problem>(), r.errors)
        assertEquals(DrawCsv.Draw(1, "1982-06-12", listOf(3, 11, 12, 14, 41, 43), 13, "", ""), r.draws[0])
        assertEquals("1234567", r.draws[1].encore)
    }

    @Test
    fun builtInHistoryHasEveryDrawSince1982() {
        val f = listOf("../web/public/data", "web/public/data").map { File(it, "lotto649-history.csv") }.first { it.exists() }
        val r = DrawCsv.parse(f.readText())
        assertEquals(emptyList<DrawCsv.Problem>(), r.errors)
        assertEquals(4478, r.draws.size)
        assertEquals("1982-06-12", r.draws[0].drawDate)
        assertEquals(4478, r.draws.map { it.numbers }.toSet().size) // no combination has been drawn twice
    }

    // ---------- Lotto Max ----------

    @Test
    fun lottoMaxColumns() {
        val max = Lotteries.MAX
        assertEquals("drawDate,n1,n2,n3,n4,n5,n6,n7,bonus,encore", DrawCsv.columns(max))
        assertEquals(DrawCsv.COLUMNS, DrawCsv.columns(Lotteries.L649))
        val r = DrawCsv.parse(
            "drawDate,n1,n2,n3,n4,n5,n6,n7,bonus,encore\n" +
                "2026-12-11,50,03,09,17,25,31,44,12,13687\n" +
                "2026-12-08,01,02,03,04,05,06,53,08,1234567\n" +
                "2026-12-09,04,12,24,37,41,44,01,50958596-01,8013687\n",
            max,
        )
        assertEquals(1, r.draws.size)
        val d = r.draws[0]
        assertEquals(listOf(3, 9, 17, 25, 31, 44, 50), d.numbers)
        assertEquals(12, d.bonus)
        assertEquals("", d.goldenBall)
        assertEquals("0013687", d.encore)
        assertEquals(listOf(3, 4), r.errors.map { it.line })
        assertEquals("2026-12-08: The 7 numbers must each be 01–52.", r.errors[0].message)
        assertEquals("2026-12-09: Bonus number must be 01–52.", r.errors[1].message)
    }
}
