package com.lottogroup.app649.domain

/**
 * Decides which "your numbers" notifications a member should get.
 * Same rules as web/public/js/pubalerts.js and functions/index.js — keep the texts identical.
 *
 * Events, each shown once (remembered by key in [seen]):
 *  - "$id|open"  a round was sent for review: shows the member's numbers.
 *  - "$id|final" the admin locked and published the final numbers: shows the member's final numbers.
 *  - "$id|released" the admin released the member's lock (tracked with "$id|locked").
 * The admin who sent the round gets nothing for it. On the very first check after sign-in on a
 * device ([firstRun]) only open rounds the member hasn't locked in yet are shown; older events are
 * just remembered, so nobody is flooded with history. Lotto Max rounds used to be skipped, so the
 * first check that includes them treats them the same way ([MAX_READY] in [seen] marks it done).
 */
object PubAlerts {
    data class Pub(
        val id: String,
        val groupName: String,
        val status: String,
        val adminUid: String,
        /** null when the member has no numbers in this publication. */
        val myNumbers: List<Int>?,
        val myLockedIn: Boolean,
    )

    data class Alert(val key: String, val publicationId: String, val title: String, val body: String)

    private const val MAX_READY = "max|ready"
    private val SIZES = Lotteries.all.map { it.pick }

    fun numbersText(n: List<Int>) = n.sorted().joinToString(" ") { it.toString().padStart(2, '0') }

    fun openAlert(id: String, group: String, n: List<Int>) = Alert(
        "$id|open", id, "Your numbers for $group",
        "${numbersText(n)}\nReview them, change them if you like, then lock them in.",
    )

    fun finalAlert(id: String, group: String, n: List<Int>) = Alert(
        "$id|final", id, "Final numbers for $group",
        "Your final numbers: ${numbersText(n)}",
    )

    fun releasedAlert(id: String, group: String, n: List<Int>) = Alert(
        "$id|released", id, "$group: you can change your numbers again",
        "Your numbers: ${numbersText(n)}\nChange them if you like, then lock them in again.",
    )

    /** @return the alerts to show now and the new [seen] set to store. */
    fun decide(uid: String, pubs: List<Pub>, seen: Set<String>, firstRun: Boolean): Pair<List<Alert>, Set<String>> {
        val out = mutableListOf<Alert>()
        val next = seen.toMutableSet()
        if (pubs.isNotEmpty()) next += MAX_READY
        for (p in pubs) {
            val n = p.myNumbers ?: continue
            if (n.size !in SIZES || p.adminUid == uid) continue
            val catchUp = firstRun || (n.size == Lotteries.MAX.pick && MAX_READY !in seen)
            val isOpen = p.status == "open"
            val events = mutableListOf<Alert>()
            if (isOpen) {
                events += openAlert(p.id, p.groupName, n)
                val lockKey = "${p.id}|locked"
                if (p.myLockedIn) {
                    next += lockKey
                    next -= "${p.id}|released"
                } else if (lockKey in next) {
                    next -= lockKey
                    events += releasedAlert(p.id, p.groupName, n)
                }
            } else {
                events += finalAlert(p.id, p.groupName, n)
            }
            for (e in events) {
                if (e.key in next) continue
                next += e.key
                // First check: only a round still waiting for this member is shown.
                if (!catchUp || (e.key.endsWith("|open") && !p.myLockedIn)) out += e
            }
            if (!isOpen) next += "${p.id}|open"
        }
        return out to next
    }
}
