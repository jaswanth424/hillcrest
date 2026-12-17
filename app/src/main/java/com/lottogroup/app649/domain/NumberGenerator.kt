package com.lottogroup.app649.domain

import kotlin.random.Random

/**
 * Combination engine for every [Lottery] (Lotto 6/49 by default). Pure Kotlin so it can be unit
 * tested on the JVM. Same rules as web/public/js/generator.js.
 *
 * Rules (from the requirements document; Lotto Max: 7 numbers from 1 to 52):
 *  1. [Lottery.pick] different numbers between 1 and [Lottery.max] in every combination.
 *  2. No two members of a publication get the same combination.
 *  3. Historical winning combinations are never generated.
 *  4. A combination that was ever published before is never generated again.
 *  5. Groups of up to [Lottery.exclusiveLimit] members (8 for 6/49, 7 for Lotto Max): no number is
 *     shared between members. Larger groups: numbers may repeat across members, but overlap is
 *     kept low by dealing from shuffled "decks" of all the balls, that many disjoint combinations per deck.
 *
 * If not enough eligible combinations can be found the engine throws
 * [NotEnoughCombinationsException] instead of silently reusing an old combination.
 */
object NumberGenerator {
    const val MIN = 1
    const val MAX = 49
    const val PICK = 6
    /** Largest group size for which complete mutual exclusivity is enforced. */
    const val FULLY_EXCLUSIVE_LIMIT = MAX / PICK // 8

    class NotEnoughCombinationsException(message: String) : Exception(message)

    /** Canonical key of a combination, e.g. "01-08-15-22-30-41". Used as Firestore doc id. */
    fun key(numbers: Collection<Int>): String =
        numbers.sorted().joinToString("-") { it.toString().padStart(2, '0') }

    fun parseKey(key: String): List<Int> = key.split("-").map { it.toInt() }

    /** Returns null when valid, otherwise a human readable problem. */
    fun validate(numbers: Collection<Int>, lottery: Lottery = Lotteries.L649): String? = when {
        numbers.size != lottery.pick -> "Pick exactly ${lottery.pick} numbers."
        numbers.toSet().size != lottery.pick -> "Numbers must all be different."
        numbers.any { it < MIN || it > lottery.max } -> "Numbers must be between $MIN and ${lottery.max}."
        else -> null
    }

    /**
     * Generates [memberCount] combinations (each sorted ascending).
     *
     * @param excluded keys (see [key]) of winning and previously published combinations.
     */
    fun generate(
        memberCount: Int,
        excluded: Set<String>,
        random: Random = Random.Default,
        maxAttempts: Int = 50_000,
        lottery: Lottery = Lotteries.L649,
    ): List<List<Int>> {
        require(memberCount > 0) { "The group has no eligible members." }
        val balls = lottery.range.toList()
        val pick = lottery.pick
        val perDeck = lottery.exclusiveLimit

        if (memberCount <= perDeck) {
            // Deal every member from the same shuffled deck: no number is shared.
            repeat(maxAttempts) {
                val deck = balls.shuffled(random)
                val combos = (0 until memberCount).map { i ->
                    deck.subList(i * pick, i * pick + pick).sorted()
                }
                if (combos.none { key(it) in excluded }) return combos
            }
            throw NotEnoughCombinationsException(
                "Could not find $memberCount non-overlapping combinations that were never " +
                    "published or drawn before. Nothing was reused; please review the exclusions."
            )
        }

        // Bigger groups: numbers may repeat across members, combinations may not.
        val result = ArrayList<List<Int>>(memberCount)
        val usedNow = HashSet<String>()
        var rejected = 0
        while (result.size < memberCount) {
            val deck = balls.shuffled(random)
            for (i in 0 until perDeck) {
                if (result.size == memberCount) break
                val combo = deck.subList(i * pick, i * pick + pick).sorted()
                val k = key(combo)
                if (k !in excluded && usedNow.add(k)) {
                    result += combo
                } else if (++rejected > maxAttempts) {
                    throw NotEnoughCombinationsException(
                        "Only ${result.size} of $memberCount eligible combinations could be found. " +
                            "Nothing was reused; please review the exclusions."
                    )
                }
            }
        }
        return result
    }

    /**
     * Reserved combinations to release when a round is deleted: the ones it reserved or used, unless
     * another final round still has them. used: key to the round that reserved it; others: the other
     * final rounds (id to keys).
     */
    fun combosToRelease(roundId: String, roundKeys: List<String>, used: Map<String, String>, others: Map<String, List<String>>): List<String> =
        used.filter { (key, pubId) -> pubId == roundId || key in roundKeys }
            .filter { (key, pubId) -> pubId !in others && others.values.none { key in it } }
            .keys.toList()
}
