package com.lottogroup.app649.domain

/**
 * The lotteries the app supports. Same definitions as web/public/js/lotteries.js — keep them identical.
 *
 * Records without a "lottery" field (everything saved before Lotto Max was added) are Lotto 6/49.
 * Combination keys can't clash between lotteries: a 6/49 key has 6 parts, a Lotto Max key 7.
 */
data class Lottery(
    /** Stored in Firestore ("649" or "max"). */
    val id: String,
    val name: String,
    /** Numbers on one line. */
    val pick: Int,
    /** Highest number (lowest is always 1). */
    val max: Int,
    val drawDays: String,
    /** The same days as numbers: Monday = 1 ... Saturday = 6. */
    val drawWeekdays: List<Int>,
    /** Lotto 6/49 has a Gold Ball draw (XXXXXXXX-XX). */
    val goldBall: Boolean,
    /** Lotto Max has MAXMILLIONS draws: extra sets of [pick] numbers on big-jackpot draws. */
    val maxMillions: Boolean,
) {
    /** Largest group in which no member shares a number with another (49/6 = 8, 52/7 = 7). */
    val exclusiveLimit get() = max / pick
    val range get() = 1..max
}

object Lotteries {
    val L649 = Lottery("649", "Lotto 6/49", pick = 6, max = 49, drawDays = "Wednesday and Saturday", drawWeekdays = listOf(3, 6), goldBall = true, maxMillions = false)
    val MAX = Lottery("max", "Lotto Max", pick = 7, max = 52, drawDays = "Tuesday and Friday", drawWeekdays = listOf(2, 5), goldBall = false, maxMillions = true)
    val all = listOf(L649, MAX)

    /** Unknown or missing ids are Lotto 6/49 (records from before Lotto Max was added). */
    fun of(id: String?): Lottery = all.firstOrNull { it.id == id } ?: L649
}
