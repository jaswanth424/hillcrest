package com.lottogroup.app649.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Which winning draw a final round is checked against.
 * Same rules as web/public/js/drawmatch.js; keep them identical.
 *
 * The group makes one publication for each draw, so a round belongs to the first draw of its lottery
 * AFTER the day it was published (Toronto date). A draw on the publishing day itself doesn't count.
 * If the admin hasn't added that draw yet there is nothing to compare, and no number is coloured.
 */
object DrawMatch {
    private val toronto = ZoneId.of("America/Toronto")

    /** The Toronto calendar day (yyyy-MM-dd) of a moment, whatever the device's time zone. */
    fun torontoDay(millis: Long): String = Instant.ofEpochMilli(millis).atZone(toronto).toLocalDate().toString()

    /** The first draw date of [lottery] after [day] (both yyyy-MM-dd). */
    fun nextDrawDate(lottery: Lottery, day: String): String =
        generateSequence(LocalDate.parse(day).plusDays(1)) { it.plusDays(1) }
            .first { it.dayOfWeek.value in lottery.drawWeekdays }.toString()

    /** The numbers of [numbers] that were drawn, sorted. The bonus number isn't one of the winning numbers. */
    fun matched(numbers: List<Int>, winning: List<Int>): List<Int> = numbers.filter { it in winning }.sorted()
}
