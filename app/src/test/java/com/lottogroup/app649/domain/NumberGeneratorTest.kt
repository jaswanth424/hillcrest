package com.lottogroup.app649.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class NumberGeneratorTest {

    private fun assertValid(combos: List<List<Int>>, count: Int) {
        assertEquals(count, combos.size)
        combos.forEach { assertNull(NumberGenerator.validate(it)) }
        assertEquals("combinations must be unique", count, combos.map { NumberGenerator.key(it) }.toSet().size)
    }

    @Test
    fun smallGroupsAreFullyMutuallyExclusive() {
        for (n in 1..8) repeat(200) { seed ->
            val combos = NumberGenerator.generate(n, emptySet(), Random(seed))
            assertValid(combos, n)
            val all = combos.flatten()
            assertEquals("no shared numbers for $n members", all.size, all.toSet().size)
        }
    }

    @Test
    fun largeGroupsHaveUniqueCombinations() {
        for (n in listOf(9, 15, 40, 200)) {
            val combos = NumberGenerator.generate(n, emptySet(), Random(n))
            assertValid(combos, n)
            // Each block of 8 is dealt from one deck, so it has no shared numbers.
            combos.chunked(8).forEach { block ->
                val all = block.flatten()
                assertEquals(all.size, all.toSet().size)
            }
        }
    }

    @Test
    fun excludedCombinationsAreNeverGenerated() {
        val rnd = Random(7)
        val excluded = HashSet<String>()
        repeat(300) {
            val combos = NumberGenerator.generate(12, excluded, rnd)
            combos.forEach { assertFalse(NumberGenerator.key(it) in excluded) }
            combos.forEach { excluded += NumberGenerator.key(it) } // they become "published"
        }
        assertEquals(300 * 12, excluded.size)
    }

    @Test
    fun stopsInsteadOfReusingWhenNothingIsEligible() {
        // Exclude everything a deterministic generator could pick by making attempts tiny.
        val excludeAll = object : AbstractSet<String>() {
            override val size = Int.MAX_VALUE
            override fun iterator(): Iterator<String> = emptyList<String>().iterator()
            override fun contains(element: String) = true
        }
        var threw = false
        try {
            NumberGenerator.generate(3, excludeAll, Random(1), maxAttempts = 20)
        } catch (e: NumberGenerator.NotEnoughCombinationsException) {
            threw = true
        }
        assertTrue(threw)
        threw = false
        try {
            NumberGenerator.generate(10, excludeAll, Random(1), maxAttempts = 20)
        } catch (e: NumberGenerator.NotEnoughCombinationsException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun keyIsCanonical() {
        assertEquals("01-08-15-22-30-41", NumberGenerator.key(listOf(41, 1, 22, 8, 30, 15)))
        assertEquals(listOf(1, 8, 15, 22, 30, 41), NumberGenerator.parseKey("01-08-15-22-30-41"))
    }

    @Test
    fun validation() {
        assertNull(NumberGenerator.validate(listOf(1, 2, 3, 4, 5, 49)))
        assertTrue(NumberGenerator.validate(listOf(1, 2, 3, 4, 5)) != null)
        assertTrue(NumberGenerator.validate(listOf(1, 1, 3, 4, 5, 6)) != null)
        assertTrue(NumberGenerator.validate(listOf(0, 2, 3, 4, 5, 6)) != null)
        assertTrue(NumberGenerator.validate(listOf(1, 2, 3, 4, 5, 50)) != null)
    }

    // ---------- Lotto Max: 7 numbers from 1 to 52 ----------

    @Test
    fun lottoMaxSevenMembersShareNoNumbers() {
        val max = Lotteries.MAX
        assertEquals(7, max.exclusiveLimit)
        repeat(50) { seed ->
            val combos = NumberGenerator.generate(7, emptySet(), Random(seed), lottery = max)
            assertEquals(7, combos.size)
            combos.forEach { c -> assertNull(NumberGenerator.validate(c, max)); assertTrue(c.all { it in 1..52 }) }
            assertEquals(49, combos.flatten().toSet().size)
        }
    }

    @Test
    fun lottoMaxBigGroupHasUniqueCombinations() {
        val max = Lotteries.MAX
        val combos = NumberGenerator.generate(30, emptySet(), Random(7), lottery = max)
        assertEquals(30, combos.size)
        assertEquals(30, combos.map(NumberGenerator::key).toSet().size)
        combos.forEach { assertNull(NumberGenerator.validate(it, max)) }
    }

    @Test
    fun lottoMaxValidationAndExclusions() {
        val max = Lotteries.MAX
        assertNull(NumberGenerator.validate(listOf(1, 9, 17, 25, 31, 44, 52), max))
        assertEquals("Pick exactly 7 numbers.", NumberGenerator.validate(listOf(1, 2, 3, 4, 5, 6), max))
        assertEquals("Numbers must be between 1 and 49.", NumberGenerator.validate(listOf(1, 2, 3, 4, 5, 52)))
        // A 7-number key never collides with a 6/49 key.
        assertEquals("01-09-17-25-31-44-52", NumberGenerator.key(listOf(52, 1, 9, 17, 25, 31, 44)))
        val first = NumberGenerator.generate(1, emptySet(), Random(3), lottery = max).single()
        val again = NumberGenerator.generate(1, setOf(NumberGenerator.key(first)), Random(3), lottery = max).single()
        assertFalse(first == again)
    }

    @Test
    fun deletingARoundReleasesOnlyCombinationsNoOtherFinalRoundHas() {
        // r1 reserved a, b and old (an earlier number); r2 reused b; c was reserved by r2 and reused by r1; d by a deleted round.
        val used = mapOf("a" to "r1", "b" to "r1", "old" to "r1", "c" to "r2", "d" to "gone", "x" to "r3")
        val others = mapOf("r2" to listOf("b", "c"), "r3" to listOf("x"))
        assertEquals(listOf("a", "old", "d"), NumberGenerator.combosToRelease("r1", listOf("a", "b", "c", "d"), used, others))
        // Once r1 is gone too, deleting r2 releases what r1 had reserved.
        assertEquals(listOf("b", "c"), NumberGenerator.combosToRelease("r2", listOf("b", "c"), mapOf("b" to "r1", "c" to "r2", "x" to "r3"), mapOf("r3" to listOf("x"))))
    }
}
