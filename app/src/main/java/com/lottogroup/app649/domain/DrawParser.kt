package com.lottogroup.app649.domain

import java.time.LocalDate

/**
 * Pulls one draw (Lotto 6/49 or Lotto Max, see [Lottery]) out of text read from a photo (results page, screenshot, ticket check).
 * Every field is a best guess: the admin reviews the filled-in form before saving.
 * Keep in sync with web/public/js/drawparser.js.
 */
object DrawParser {

    data class Result(
        val date: String,
        val numbers: List<Int>,
        val bonus: Int?,
        val golden: String,
        val encore: String,
        val lottery: Lottery = Lotteries.L649,
    ) {
        val found: Int
            get() = listOfNotNull(
                date.isNotEmpty(), numbers.size == lottery.pick, bonus != null,
                golden.isNotEmpty().takeIf { lottery.goldBall }, encore.isNotEmpty(),
            ).count { it }
        /** How many details this lottery's results have (5 for 6/49, 4 for Lotto Max). */
        val total: Int get() = if (lottery.goldBall) 5 else 4
    }

    private val MONTHS = mapOf(
        "jan" to 1, "january" to 1, "feb" to 2, "february" to 2, "mar" to 3, "march" to 3, "apr" to 4, "april" to 4,
        "may" to 5, "jun" to 6, "june" to 6, "jul" to 7, "july" to 7, "aug" to 8, "august" to 8, "sep" to 9,
        "sept" to 9, "september" to 9, "oct" to 10, "october" to 10, "nov" to 11, "november" to 11,
        "dec" to 12, "december" to 12,
    )
    private const val MONTH_RE =
        "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sept?(?:ember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\.?"

    private fun month(s: String) = MONTHS[s.lowercase().removeSuffix(".")]

    private fun isoDate(y: Int?, m: Int?, d: Int?): String? {
        if (y == null || m == null || d == null || y !in 1982..2100) return null
        return runCatching { LocalDate.of(y, m, d).toString() }.getOrNull()
    }

    fun parse(raw: String, lottery: Lottery = Lotteries.L649): Result {
        val pick = lottery.pick
        val top = lottery.max
        // Common OCR mix-ups inside numbers: O→0, l/I→1.
        var t = " " + raw
            .replace(Regex("(?<=\\d)[oO](?=\\d)|(?<=\\s)[oO](?=\\d)|(?<=\\d)[oO](?=\\s)"), "0")
            .replace(Regex("(?<=\\d)[lI|](?=\\d)"), "1")
            .replace('–', '-').replace('—', '-') + " "

        fun blank(r: IntRange) {
            t = t.substring(0, r.first) + " ".repeat(r.last - r.first + 1) + t.substring(r.last + 1)
        }

        // Golden Ball: 8 digits, dash, 2 digits (Lotto 6/49 only).
        var golden = ""
        if (lottery.goldBall) Regex("(?<!\\d)(\\d{8})\\s?-\\s?(\\d{2})(?!\\d)").find(t)?.let {
            golden = "${it.groupValues[1]}-${it.groupValues[2]}"; blank(it.range)
        }

        // Encore: 7 digits, preferably right after the word ENCORE.
        var encore = ""
        val enc = Regex("(?i)encore\\D{0,20}?(\\d{7})(?!\\d)").find(t)
        if (enc != null) {
            encore = enc.groupValues[1]; blank(enc.groups[1]!!.range)
        } else {
            Regex("(?<![\\d,.$])(\\d{7})(?![\\d,])").find(t)?.let { encore = it.groupValues[1]; blank(it.range) }
        }

        // Date.
        var date = ""
        var dateAt = -1 // balls are read from the date onwards (app tiles like "Ontario 49" sit above it)
        val patterns: List<Pair<Regex, (MatchResult) -> String?>> = listOf(
            Regex("(?<!\\d)(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})(?!\\d)") to { m ->
                isoDate(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
            },
            Regex("(?i)$MONTH_RE\\s+(\\d{1,2})(?:st|nd|rd|th)?,?\\s+(\\d{4})") to { m ->
                isoDate(m.groupValues[3].toInt(), month(m.groupValues[1]), m.groupValues[2].toInt())
            },
            Regex("(?i)(\\d{1,2})(?:st|nd|rd|th)?\\s+$MONTH_RE,?\\s+(\\d{4})") to { m ->
                isoDate(m.groupValues[3].toInt(), month(m.groupValues[2]), m.groupValues[1].toInt())
            },
            Regex("(?<!\\d)(\\d{1,2})/(\\d{1,2})/(\\d{4})(?!\\d)") to { m ->
                val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toInt(); val y = m.groupValues[3].toInt()
                isoDate(y, a, b) ?: isoDate(y, b, a)
            },
        )
        for ((re, fn) in patterns) {
            val m = re.find(t) ?: continue
            val d = fn(m) ?: continue
            date = d; dateAt = m.range.first; blank(m.range); break
        }

        // Remove things that look like numbers but aren't balls.
        t = t
            .replace(Regex("6\\s*/\\s*49"), " ")
            .replace(Regex("(?i)max\\s*millions"), " ")
            .replace(Regex("(?i)\\$\\s?[\\d,.]+(\\s?(million|m))?"), " ")
            .replace(Regex("\\d{1,3}(,\\d{3})+(\\.\\d+)?"), " ")
            .replace(Regex("(?i)\\d{1,2}:\\d{2}(\\s?[ap]\\.?m\\.?)?"), " ")
            .replace(Regex("\\d+(\\.\\d+)?\\s?%"), " ")
            .replace(Regex("(?i)\\d+(st|nd|rd|th)\\b"), " ")

        // Bonus: the number after a "+" that follows the winning numbers (6, or 7 for Lotto Max), else
        // after the word BONUS, else just before it (label under the ball). A "+" with fewer winning
        // numbers before it (e.g. a browser's new-tab "+" next to its tab counter) is ignored.
        var bonus: Int? = null
        var plusAt = -1 // where the bonus "+" is: the winning numbers are the ones just before it
        val from = maxOf(dateAt, 0)
        val token = Regex("(?<![\\d.\\-/])(\\d{1,2})(?![\\d.\\-/])")
        fun ballsBetween(a: Int, b: Int) = token.findAll(t.substring(a, b)).count { it.groupValues[1].toInt() in 1..top }
        for (m in Regex("\\+\\s*[(\\[{|]?\\s*(\\d{1,2})(?!\\d)").findAll(t, from)) {
            val n = m.groupValues[1].toInt()
            if (n in 1..top && ballsBetween(from, m.range.first) >= pick) { plusAt = m.range.first; bonus = n; blank(m.groups[1]!!.range); break }
        }
        if (bonus == null) {
            for (re in listOf(
                Regex("(?i)bonus\\D{0,15}?(?<!\\d)(\\d{1,2})(?!\\d)"),
                Regex("(?i)(?<!\\d)(\\d{1,2})(?!\\d)[^\\d+]{0,6}bonus"),
            )) {
                val m = re.find(t, from) ?: continue
                val n = m.groupValues[1].toInt()
                if (n !in 1..top) continue
                bonus = n
                blank(m.groups[1]!!.range)
                break
            }
        }

        // Main numbers: prefer what follows the date (or "winning numbers"); first `pick` distinct 1..max tokens.
        fun pickFrom(s: String): List<Int> {
            val out = mutableListOf<Int>()
            for (m in Regex("(?<![\\d.\\-/])(\\d{1,2})(?![\\d.\\-/])").findAll(s)) {
                val n = m.groupValues[1].toInt()
                if (n in 1..top && n !in out && n != bonus) out += n
                if (out.size == pick) break
            }
            return out
        }
        val anchorAt = if (dateAt >= 0) dateAt else Regex("(?i)winning\\s+numbers?").find(t)?.range?.first ?: -1
        // With an anchor, never look above it (that's where app tiles and tab counters are); a partial
        // list is still useful because the admin completes it by hand.
        val numbers = if (plusAt >= 0) {
            // The last `pick` different ball numbers before the bonus "+".
            val before = token.findAll(t.substring(from, plusAt)).map { it.groupValues[1].toInt() }.filter { it in 1..top }.toList()
            val out = ArrayDeque<Int>()
            for (n in before.asReversed()) { if (out.size == pick) break; if (n !in out) out.addFirst(n) }
            out.toList()
        } else if (anchorAt >= 0) pickFrom(t.substring(anchorAt)) else pickFrom(t)

        return Result(date, numbers.take(pick).sorted(), bonus, golden, encore, lottery)
    }
}
