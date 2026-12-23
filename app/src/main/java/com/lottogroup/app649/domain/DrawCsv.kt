package com.lottogroup.app649.domain

import java.time.LocalDate

/**
 * Reads a CSV file of past draws for the admin's "Import CSV", for one [Lottery] at a time.
 * Same rules as web/public/js/drawcsv.js — keep them identical.
 *
 * One draw per line, 10 columns:
 *   Lotto 6/49: drawDate,n1,n2,n3,n4,n5,n6,bonus,goldenBall,encore
 *   Lotto Max:  drawDate,n1,n2,n3,n4,n5,n6,n7,bonus,encore
 * A header line is optional. Commas, semicolons or tabs separate columns. Dates may be written
 * 2026-12-09 or 2026/12/9. Encore numbers that lost their leading zeros are padded back to 7 digits.
 */
object DrawCsv {
    const val COLUMNS = "drawDate,n1,n2,n3,n4,n5,n6,bonus,goldenBall,encore"

    /** The column list for [lottery]. */
    fun columns(lottery: Lottery): String =
        (listOf("drawDate") + (1..lottery.pick).map { "n$it" } + "bonus" +
            (if (lottery.goldBall) listOf("goldenBall") else emptyList()) + "encore").joinToString(",")

    data class Draw(val line: Int, val drawDate: String, val numbers: List<Int>, val bonus: Int, val goldenBall: String, val encore: String)
    data class Problem(val line: Int, val message: String)
    data class Result(val draws: List<Draw>, val errors: List<Problem>)

    private val DATE = Regex("^(\\d{4})[-/](\\d{1,2})[-/](\\d{1,2})$")
    private val GOLDEN = Regex("^\\d{8}-\\d{2}$")

    private fun normDate(s: String): String? {
        val m = DATE.matchEntire(s) ?: return null
        val (y, mo, d) = m.destructured
        return try { LocalDate.of(y.toInt(), mo.toInt(), d.toInt()).toString() } catch (_: Exception) { null }
    }

    private fun num(s: String): Int? = if (Regex("^\\d{1,2}$").matches(s)) s.toInt() else null

    fun parse(text: String, lottery: Lottery = Lotteries.L649): Result {
        val pick = lottery.pick
        val top = lottery.max
        val cols = columns(lottery)
        val width = cols.split(",").size
        val draws = mutableListOf<Draw>()
        val errors = mutableListOf<Problem>()
        val seen = mutableMapOf<String, Int>()
        var first = true
        text.removePrefix("﻿").split(Regex("\r\n|\r|\n")).forEachIndexed { i, raw ->
            val line = i + 1
            if (raw.isBlank()) return@forEachIndexed
            val f = raw.split(Regex("[,;\t]")).map { it.trim().removeSurrounding("\"").trim() }.toMutableList()
            while (f.size > width && f.last().isEmpty()) f.removeAt(f.size - 1)
            val isFirst = first
            first = false
            val date = normDate(f[0])
            if (date == null) {
                if (isFirst && raw.any { it.isLetter() }) return@forEachIndexed // header line
                errors += Problem(line, "\"${f[0]}\" is not a draw date (use yyyy-mm-dd).")
                return@forEachIndexed
            }
            if (f.size != width) {
                errors += Problem(line, "Expected $width columns ($cols), found ${f.size}.")
                return@forEachIndexed
            }
            val numbers = f.subList(1, 1 + pick).map(::num)
            val bonus = num(f[1 + pick])
            val golden = if (lottery.goldBall) f[2 + pick] else ""
            val e = f[width - 1]
            val encore = if (Regex("^\\d{1,7}$").matches(e)) e.padStart(7, '0') else e
            val message = when {
                numbers.any { it == null || it !in 1..top } -> "The $pick numbers must each be 01–$top."
                numbers.toSet().size != pick -> "The $pick numbers must all be different."
                bonus == null || bonus !in 1..top -> "Bonus number must be 01–$top."
                bonus in numbers -> "Bonus number can't be one of the $pick winning numbers."
                golden.isNotEmpty() && !GOLDEN.matches(golden) -> "Gold Ball must look like XXXXXXXX-XX, or be blank."
                encore.isNotEmpty() && !Regex("^\\d{7}$").matches(encore) -> "Encore must be 7 digits, or blank."
                date in seen -> "Same draw date as line ${seen[date]}."
                else -> null
            }
            if (message != null) { errors += Problem(line, "$date: $message"); return@forEachIndexed }
            seen[date] = line
            draws += Draw(line, date, numbers.map { it!! }.sorted(), bonus!!, golden, encore)
        }
        return Result(draws, errors)
    }

    /** Splits parsed draws into those to add and those whose date is already saved. */
    fun splitNew(draws: List<Draw>, existingDates: Collection<String>): Pair<List<Draw>, List<Draw>> {
        val have = existingDates.toSet()
        return draws.partition { it.drawDate !in have }
    }
}
