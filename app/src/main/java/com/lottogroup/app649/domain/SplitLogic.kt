package com.lottogroup.app649.domain

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** One coffee shop bill. The 6-character code is its document id. */
data class SplitBill(
    val code: String,
    val shop: String,
    val location: String,
    /** yyyy-MM-dd */
    val date: String,
    /** HH:mm, may be empty */
    val time: String,
    val totalCents: Long,
    val currency: String,
    val payerId: String,
    val payerName: String,
    /** true once the payer finalized it: amounts are fixed and friends can settle. */
    val locked: Boolean,
    val createdAt: Long,
)

/** One person on a bill. Friends without an account have a uid starting with "m_". */
data class SplitEntry(
    val uid: String,
    val name: String,
    val role: String = "member",
    /** payer, owes, requested (says they paid) or settled (the payer confirmed) */
    val status: String = "owes",
    val manual: Boolean = false,
    val added: Boolean = false,
    val joinedAt: Long = 0,
    val declinedAt: Long = 0,
) {
    val isPayer get() = role == "payer"
}

data class SplitPerson(val id: String, val name: String, val manual: Boolean = false, val count: Int = 0)

/** SplitBill rules without any screen or database code. JS port: web/public/js/splitlogic.js (tests mirror each other). */
object SplitLogic {
    data class Shop(val name: String, val location: String)

    /** Shops offered in the New split list. "Other" lets people type any name and location. */
    val SHOPS = listOf(
        Shop("Namste McDonald", "3037 Clayhill Rd, Mississauga, ON L5B 4L2"),
        Shop("Tim Hortons Central Pkwy", "325 Central Pkwy W, Mississauga, ON L5B 3J6"),
    )
    val CURRENCIES = listOf("CAD", "USD", "EUR", "GBP", "INR", "AUD")
    const val MAX_NAME = 80
    private const val CODE_CHARS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789" // no 0/O, 1/I/L

    private fun norm(t: String) = t.trim().lowercase()
    private fun pad(n: Int) = n.toString().padStart(2, '0')

    /** A 6-character bill code from 6 random bytes. */
    fun codeFrom(bytes: ByteArray): String =
        bytes.take(6).joinToString("") { CODE_CHARS[(it.toInt() and 0xFF) % CODE_CHARS.length].toString() }

    /** Document id of one person's entry on a bill. */
    fun splitId(code: String, uid: String) = "${code}_$uid"

    private val LINK_CODE = Regex("join[-/]([A-Z0-9]{6})(?![A-Z0-9])", RegexOption.IGNORE_CASE)
    private val TYPED_CODE = Regex("^\\s*([A-Z0-9]{6})\\s*$", RegexOption.IGNORE_CASE)

    /** The bill code in a scanned QR link or in typed text, or null. */
    fun parseCode(text: String?): String? {
        val t = text.orEmpty()
        return (LINK_CODE.find(t) ?: TYPED_CODE.find(t))?.groupValues?.get(1)?.uppercase()
    }

    /** "12.50", "$1,234.5" or "12,50" as cents; 0 when it isn't an amount. */
    fun toCents(text: String): Long {
        var t = text.replace(Regex("[^0-9.,]"), "")
        if ('.' !in t) t = t.replace(Regex(",(\\d{1,2})$"), ".$1") // decimal comma
        t = t.replace(",", "")
        if (!Regex("(\\d+(\\.\\d*)?|\\.\\d+)").matches(t)) return 0
        return t.trimEnd('.').toBigDecimal().movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).toLong()
    }

    /** "Sam Lee" -> SL, "Sam" -> S */
    fun initials(name: String): String {
        val w = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (w.isEmpty()) return "?"
        return (if (w.size > 1) listOf(w.first(), w.last()) else w)
            .joinToString("") { String(Character.toChars(it.codePointAt(0))) }.uppercase()
    }

    data class Share(val s: SplitEntry, val cents: Long)
    data class Shares(val members: List<Share>) {
        val guests = members.filter { !it.s.isPayer }
        val settled = guests.filter { it.s.status == "settled" }
        val requests = guests.filter { it.s.status == "requested" }
        val outstanding = guests.filter { it.s.status != "settled" }.sumOf { it.cents }
    }

    /** Equal shares in cents, never stored. The payer comes first, so the payer takes the extra cents. */
    fun calc(totalCents: Long, entries: List<SplitEntry>): Shares {
        val list = entries.sortedWith(compareByDescending<SplitEntry> { it.isPayer }.thenBy { it.joinedAt }.thenBy { it.uid })
        val n = maxOf(1, list.size)
        val base = totalCents / n
        val rem = totalCents - base * n
        return Shares(list.mapIndexed { i, s -> Share(s, base + if (i < rem) 1 else 0) })
    }

    /** People for the friend picker: most shared splits first, then by name. */
    fun rankPeople(people: List<SplitPerson>, counts: Map<String, Int>, q: String): List<SplitPerson> =
        people.filter { norm(q) in norm(it.name) }
            .map { it.copy(count = counts[it.id] ?: 0) }
            .sortedWith(compareByDescending<SplitPerson> { it.count }.thenBy { norm(it.name) })

    data class DirectoryChanges(val set: Map<String, String>, val remove: List<String>)

    /**
     * The names-only directory (members/{uid}) must list exactly the approved users. An admin's app
     * brings it in line: returns what to write and what to remove.
     * @param approved uid to name of every approved user, @param members the directory now
     */
    fun directoryChanges(approved: Map<String, String>, members: Map<String, String>): DirectoryChanges {
        val want = approved.filterValues { it.isNotEmpty() }.mapValues { it.value.take(MAX_NAME) }
        return DirectoryChanges(want.filter { (id, name) -> members[id] != name }, members.keys.filter { it !in want })
    }

    data class Receipt(
        val shop: String = "", val location: String = "", val date: String = "", val time: String = "",
        val totalCents: Long = 0, val currency: String = "",
    ) {
        val foundAny get() = shop.isNotEmpty() || location.isNotEmpty() || date.isNotEmpty() || time.isNotEmpty() || totalCents > 0
    }

    /** A receipt belongs to a listed shop when its address has that postal code, or the name is the same. */
    fun shopFromReceipt(r: Receipt): Shop? {
        fun flat(s: String) = s.uppercase().replace(Regex("\\s"), "")
        return SHOPS.firstOrNull { s ->
            flat(s.location).takeLast(6) in flat(r.location) || (r.shop.isNotEmpty() && norm(r.shop) == norm(s.name))
        }
    }

    /** How far "Find coffee shops near me" looks, in metres: first NEAR_M, then WIDER_M when asked. */
    const val NEAR_M = 100
    const val WIDER_M = 500

    /** A place from the map. kind is cafe, fast_food or coffee. */
    data class Place(
        val name: String, val kind: String, val number: String = "", val street: String = "",
        val city: String = "", val postcode: String = "", val lat: Double, val lon: Double,
    )
    data class Nearby(val name: String, val location: String, val metres: Int)

    private val I = RegexOption.IGNORE_CASE
    // OpenStreetMap files some coffee places (McDonald's, many Tim Hortons) under fast food; only those count from there.
    private val COFFEE = Regex("coffee|caf[eé]|espresso|tim hortons|mcdonald|starbucks|second cup|country style|dunkin|do(ugh)?nut", I)

    /** Metres between two points on the map. */
    fun metresBetween(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Int {
        val rad = PI / 180
        val a = sin((lat2 - lat1) * rad / 2).pow(2) + cos(lat1 * rad) * cos(lat2 * rad) * sin((lon2 - lon1) * rad / 2).pow(2)
        return (2 * 6371000 * asin(sqrt(a))).roundToInt()
    }

    /** Coffee shops within [radius] metres, nearest first. */
    fun nearbyShops(places: List<Place>, lat: Double, lon: Double, radius: Int): List<Nearby> =
        places.filter { it.name.isNotEmpty() && (it.kind != "fast_food" || COFFEE.containsMatchIn(it.name)) }
            .map { p ->
                val street = if (p.street.contains("drive-thr", ignoreCase = true)) "" else listOf(p.number, p.street).filter { it.isNotEmpty() }.joinToString(" ")
                Nearby(p.name.take(80), listOf(street, p.city, p.postcode).filter { it.isNotEmpty() }.joinToString(", ").take(160), metresBetween(lat, lon, p.lat, p.lon))
            }
            .filter { it.metres <= radius }
            .sortedBy { it.metres }

    private val NOT_SHOP = Regex("receipt|invoice|tel|phone|www\\.|http|order|server", I)
    private val STREET = Regex("\\d+\\s+[A-Za-z0-9_. ]+\\b(st|street|ave|avenue|rd|road|blvd|dr|drive|way|ln|lane|hwy|cres|ct|pl|sq|pkwy|parkway)\\b", I)
    private val POSTAL = Regex("[A-Z]\\d[A-Z]\\s?\\d[A-Z]\\d")
    private val ZIP = Regex("\\b\\d{5}(-\\d{4})?\\b")
    private val DATE_YMD = Regex("\\b(20\\d{2})[-/.](\\d{1,2})[-/.](\\d{1,2})\\b")
    private val DATE_DMY = Regex("\\b(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{4}|\\d{2})\\b")
    private val DATE_WORDS = Regex("\\b(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\\.?\\s+(\\d{1,2}),?\\s+(20\\d{2})\\b", I)
    private val TIME_12 = Regex("\\b(\\d{1,2}):([0-5]\\d)(?::[0-5]\\d)?\\s*([AaPp])\\.?[Mm]?\\b")
    private val TIME_24 = Regex("\\b([01]?\\d|2[0-3]):([0-5]\\d)(?::[0-5]\\d)?\\b")
    private val AMOUNT = Regex("(\\d{1,3}(?:,\\d{3})+|\\d+)[.,](\\d{2})\\b")
    private val TOTAL = Regex("total|amount due|balance|amount paid|you paid", I)
    private val SUBTOTAL = Regex("sub\\s*-?\\s*total", I)
    private const val MONTHS = "janfebmaraprmayjunjulaugsepoctnovdec"

    /** Shop, location, date (yyyy-mm-dd), time (HH:mm), total and currency found in receipt text. */
    fun parseReceipt(text: String): Receipt {
        val lines = text.split(Regex("\\r?\\n")).map { it.trim() }.filter { it.isNotEmpty() }
        val shop = lines.firstOrNull { Regex("[A-Za-z]{3,}").containsMatchIn(it) && !NOT_SHOP.containsMatchIn(it) }
            .orEmpty().replace(Regex("[^A-Za-z0-9_ &'.-]"), "").trim()
        // The street and the postal code are often on two lines; the postal code is what finds a listed shop.
        val location = listOfNotNull(lines.firstOrNull { STREET.containsMatchIn(it) }, lines.firstOrNull { POSTAL.containsMatchIn(it) })
            .distinct().joinToString(", ").ifEmpty { lines.firstOrNull { ZIP.containsMatchIn(it) }.orEmpty() }

        val ymd = DATE_YMD.find(text)?.groupValues?.let { Triple(it[1].toInt(), it[2].toInt(), it[3].toInt()) }
            ?: DATE_DMY.find(text)?.groupValues?.let {
                val a = it[1].toInt()
                val b = it[2].toInt()
                val y = it[3].toInt().let { v -> if (v < 100) v + 2000 else v }
                if (a > 12) Triple(y, b, a) else Triple(y, a, b)
            }
            ?: DATE_WORDS.find(text)?.groupValues?.let { Triple(it[3].toInt(), MONTHS.indexOf(it[1].lowercase()) / 3 + 1, it[2].toInt()) }
        // A misread such as 2026-13-45 is worse than no date.
        val date = ymd?.takeIf { it.second in 1..12 && it.third in 1..31 }?.let { "${it.first}-${pad(it.second)}-${pad(it.third)}" }.orEmpty()

        val time = TIME_12.find(text)?.groupValues?.let { pad(it[1].toInt() % 12 + if (it[3].equals("p", true)) 12 else 0) + ":" + it[2] }
            ?: TIME_24.find(text)?.groupValues?.let { pad(it[1].toInt()) + ":" + it[2] }.orEmpty()

        fun amounts(l: String) = AMOUNT.findAll(l)
            .mapNotNull { m -> m.groupValues[1].replace(",", "").toIntOrNull()?.let { it * 100L + m.groupValues[2].toLong() } }.toList()
        val totals = lines.filter { TOTAL.containsMatchIn(it) && !SUBTOTAL.containsMatchIn(it) }.flatMap(::amounts)
        val total = totals.maxOrNull() ?: lines.flatMap(::amounts).maxOrNull() ?: 0L
        val currency = when {
            '€' in text -> "EUR"
            '£' in text -> "GBP"
            '₹' in text || Regex("\\bINR\\b").containsMatchIn(text) -> "INR"
            else -> ""
        }
        return Receipt(shop, location, date, time, total, currency)
    }
}
