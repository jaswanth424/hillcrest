package com.lottogroup.app649.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Mirrors web/test/splitlogic.test.mjs */
class SplitLogicTest {
    private fun entry(uid: String, status: String = "owes", joinedAt: Long = 1) = SplitEntry(uid, uid, status = status, joinedAt = joinedAt)
    private val payer = SplitEntry("pat", "Pat", role = "payer", status = "payer", joinedAt = 9)

    @Test fun `shares add up to the bill and the payer takes the extra cents`() {
        val c = SplitLogic.calc(1000, listOf(entry("a", joinedAt = 2), entry("b", joinedAt = 1), payer))
        assertEquals(listOf("pat" to 334L, "b" to 333L, "a" to 333L), c.members.map { it.s.uid to it.cents })
        assertEquals(1000L, c.members.sumOf { it.cents })
    }

    @Test fun `outstanding counts everyone who is not settled`() {
        val c = SplitLogic.calc(900, listOf(payer, entry("a", "settled"), entry("b", "requested")))
        assertEquals(300L, c.outstanding)
        assertEquals(1, c.settled.size)
        assertEquals(1, c.requests.size)
    }

    @Test fun `codes - random code, QR link, typed code`() {
        assertEquals("ABC9AH", SplitLogic.codeFrom(byteArrayOf(0, 1, 2, 30, 31, 255.toByte())))
        assertEquals("ABC234_u1", SplitLogic.splitId("ABC234", "u1"))
        assertEquals("ABC234", SplitLogic.parseCode("https://x.web.app/#/split/join/abc234"))
        assertEquals("ABC234", SplitLogic.parseCode("https://x.web.app/#join-ABC234"))
        assertEquals("ABC234", SplitLogic.parseCode("  abc234 "))
        assertNull(SplitLogic.parseCode("https://example.com/other"))
        assertNull(SplitLogic.parseCode("ABC2345"))
        assertNull(SplitLogic.parseCode(""))
    }

    @Test fun amounts() {
        assertEquals(1250L, SplitLogic.toCents("12.5"))
        assertEquals(123456L, SplitLogic.toCents("$1,234.56"))
        assertEquals(1250L, SplitLogic.toCents("12,50"))
        assertEquals(123400L, SplitLogic.toCents("1,234"))
        assertEquals(1999L, SplitLogic.toCents("19.99"))
        assertEquals(1200L, SplitLogic.toCents("12."))
        assertEquals(0L, SplitLogic.toCents("abc"))
        assertEquals(0L, SplitLogic.toCents("1.2.3"))
        assertEquals(0L, SplitLogic.toCents(""))
    }

    @Test fun initials() {
        assertEquals("SL", SplitLogic.initials("Sam Lee"))
        assertEquals("S", SplitLogic.initials("sam"))
        assertEquals("AC", SplitLogic.initials("Ana Maria Cruz"))
        assertEquals("?", SplitLogic.initials(" "))
    }

    @Test fun `friend picker - most shared splits first, then name, with search`() {
        val people = listOf(SplitPerson("1", "Zoe"), SplitPerson("2", "adam"), SplitPerson("3", "Bea"))
        assertEquals(listOf("Zoe", "adam", "Bea"), SplitLogic.rankPeople(people, mapOf("1" to 2), "").map { it.name })
        assertEquals(listOf("Bea"), SplitLogic.rankPeople(people, mapOf("1" to 2), " BE ").map { it.name })
    }

    @Test fun `directory lists exactly the approved users`() {
        val c = SplitLogic.directoryChanges(
            mapOf("a" to "Ann", "b" to "Bob"),
            mapOf("a" to "Ann", "b" to "Bobby", "c" to "Cat", "gone" to "Gus"),
        )
        assertEquals(mapOf("b" to "Bob"), c.set)
        assertEquals(listOf("c", "gone"), c.remove)
    }

    @Test fun `receipt - shop, address, date, time and total`() {
        val r = SplitLogic.parseReceipt(
            "Tim Hortons\n325 Central Pkwy W\nMississauga ON L5B 3J6\nTel 905-555-0100\n12/16/2026 3:05 PM\n" +
                "Coffee 2.10\nSubtotal 10.00\nTOTAL $11.30\nCash 20.00",
        )
        assertEquals(SplitLogic.Receipt("Tim Hortons", "325 Central Pkwy W, Mississauga ON L5B 3J6", "2026-12-16", "15:05", 1130, ""), r)
        assertEquals(SplitLogic.SHOPS[1], SplitLogic.shopFromReceipt(r))
    }

    @Test fun `receipt - other date styles, currency and bad dates`() {
        val r = SplitLogic.parseReceipt("Cafe Uno\nDec 5, 2026 14:20\n€7,50")
        assertEquals("2026-12-05", r.date)
        assertEquals(750L, r.totalCents)
        assertEquals("EUR", r.currency)
        assertEquals("2026-12-25", SplitLogic.parseReceipt("25/12/26").date)
        assertEquals("", SplitLogic.parseReceipt("2026-13-45").date)
        assertEquals(0L, SplitLogic.parseReceipt("").totalCents)
    }

    @Test fun `receipt - listed shop found by postal code or name`() {
        assertEquals(SplitLogic.SHOPS[1], SplitLogic.shopFromReceipt(SplitLogic.Receipt(shop = "x", location = "325 Central, L5B3J6")))
        assertEquals(SplitLogic.SHOPS[0], SplitLogic.shopFromReceipt(SplitLogic.Receipt(shop = "namste mcdonald")))
        assertNull(SplitLogic.shopFromReceipt(SplitLogic.Receipt(shop = "Other", location = "1 King St")))
    }

    @Test fun `nearby coffee shops - inside the radius, nearest first, no burger places`() {
        fun at(name: String, kind: String, dLat: Double, number: String = "", street: String = "", postcode: String = "") =
            SplitLogic.Place(name, kind, number, street, "Mississauga", postcode, 43.59 + dLat, -79.64)
        val places = listOf(
            at("Second Cup", "cafe", 0.0008, "4100", "Living Arts Drive", "L5B 4N3"),
            at("McDonald's", "fast_food", 0.0002, street = "Drive-thru for McDonald's", postcode = "L5B 4L2"),
            at("Popeyes", "fast_food", 0.0001), at("", "cafe", 0.0001), at("Far Cafe", "cafe", 0.002),
        )
        assertEquals(
            listOf(
                SplitLogic.Nearby("McDonald's", "Mississauga, L5B 4L2", 22),
                SplitLogic.Nearby("Second Cup", "4100 Living Arts Drive, Mississauga, L5B 4N3", 89),
            ),
            SplitLogic.nearbyShops(places, 43.59, -79.64, 100),
        )
        assertEquals(listOf("McDonald's", "Second Cup", "Far Cafe"), SplitLogic.nearbyShops(places, 43.59, -79.64, 500).map { it.name })
        assertEquals(161, SplitLogic.metresBetween(43.59, -79.64, 43.59, -79.638))
    }
}
