package com.lottogroup.app649.ui

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration
import com.lottogroup.app649.data.AppUser
import com.lottogroup.app649.data.SplitRepo
import com.lottogroup.app649.domain.SplitBill
import com.lottogroup.app649.domain.SplitEntry
import com.lottogroup.app649.domain.SplitLogic
import com.lottogroup.app649.domain.SplitPerson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.security.SecureRandom

/** What is typed on the New split screen. Kept here so it survives leaving and coming back. */
class SplitDraft(currency: String = "CAD") {
    /** Chosen shop from the list, or "" for Other. */
    var pick by mutableStateOf(SplitLogic.SHOPS[0].name)
    var shop by mutableStateOf("")
    var location by mutableStateOf("")
    /** Empty until the screen opens, so the date and time are those of the split, not of the app's start. */
    var date by mutableStateOf("")
    var time by mutableStateOf("")
    var total by mutableStateOf("")
    var currency by mutableStateOf(currency)
    val friends = mutableStateListOf<SplitPerson>()

    fun fillNow() {
        if (date.isNotEmpty()) return
        date = java.time.LocalDate.now().toString()
        time = java.time.LocalTime.now().toString().take(5)
    }
}

/** SplitBill's live data and actions. Uses the app's sign-in: start() for an approved user, stop() when they leave. */
class SplitState(
    private val context: Context,
    private val scope: CoroutineScope,
    firebase: SplitRepo?,
    private val toast: (String) -> Unit,
) {
    /** Only used after start(), which needs a signed-in user and so Firebase. */
    private val repo: SplitRepo by lazy { firebase!! }

    class Open(val bill: SplitBill, val shares: SplitLogic.Shares) {
        val payerName get() = shares.members.firstOrNull { it.s.isPayer }?.s?.name ?: bill.payerName.ifEmpty { "The payer" }
        fun of(uid: String) = shares.members.firstOrNull { it.s.uid == uid }
    }
    enum class Lookup { FOUND, MISSING, ERROR }

    var uid by mutableStateOf("")
        private set
    private var name = ""
    private var ready by mutableStateOf(false)
    var draft by mutableStateOf(SplitDraft())
        private set
    var creating by mutableStateOf(false)
        private set
    var joining by mutableStateOf(false)
        private set

    private val bills = mutableStateMapOf<String, SplitBill>()
    private val entries = mutableStateMapOf<String, List<SplitEntry>>()
    val lookup = mutableStateMapOf<String, Lookup>()
    private var mine by mutableStateOf<Set<String>>(emptySet())
    private var members by mutableStateOf<Map<String, String>>(emptyMap())
    private var people by mutableStateOf<List<SplitPerson>>(emptyList())
    private val listeners = mutableListOf<ListenerRegistration>()
    private val watched = mutableSetOf<String>()

    // Names-only directory: members can't read each other's profiles.
    private var directoryLoaded = false
    private var approved: Map<String, String>? = null
    private var syncing = false

    // What was already announced.
    private data class Mine(val status: String, val shop: String, val payer: String, val declined: Boolean)
    private var seen: Set<String>? = null
    private var myStatus: Map<String, Mine> = emptyMap()

    // ---------- start / stop ----------

    fun start(uid: String, name: String) {
        if (this.uid == uid) return
        stop()
        this.uid = uid
        this.name = name.ifBlank { "Member" }.take(SplitLogic.MAX_NAME)
        listeners += repo.onMembers(::readError) { m, fromServer ->
            members = m
            if (fromServer) {
                directoryLoaded = true
                publishMyName()
                syncDirectory()
            }
        }
        listeners += repo.onPeople(uid, ::readError) { people = it }
        listeners += repo.onMyBills(uid, ::readError) { codes ->
            mine = codes
            ready = true
            codes.forEach(::watch)
            changed()
        }
    }

    fun stop() {
        listeners.forEach { it.remove() }
        listeners.clear()
        watched.clear()
        uid = ""; name = ""; ready = false; draft = SplitDraft(); creating = false; joining = false
        bills.clear(); entries.clear(); lookup.clear()
        mine = emptySet(); members = emptyMap(); people = emptyList()
        directoryLoaded = false; approved = null; seen = null; myStatus = emptyMap()
    }

    private fun readError(e: Exception) {
        Log.w(TAG, e)
        if (uid.isNotEmpty() && FirebaseAuth.getInstance().currentUser?.uid == uid) {
            toast("SplitBill can't read its data right now. Check your connection and try again.")
        }
    }

    /** Follows one bill: mine, or one whose code I entered. */
    fun watch(code: String) {
        if (uid.isEmpty() || !watched.add(code)) return
        listeners += repo.onBill(code, { lookup[code] = Lookup.ERROR; readError(it) }) { b ->
            if (b != null) {
                bills[code] = b
                lookup[code] = Lookup.FOUND
            } else {
                bills.remove(code)
                lookup[code] = Lookup.MISSING
            }
            changed()
        }
        listeners += repo.onEntries(code, ::readError) { entries[code] = it; changed() }
    }

    private fun publishMyName() {
        if (members[uid] == name) return
        val id = uid
        val n = name
        scope.launch { runCatching { repo.publishName(id, n) } }
    }

    /** Admins only: every user, so the directory can be kept in line with who is approved. */
    fun onUsers(users: List<AppUser>) {
        if (uid.isEmpty() || users.isEmpty()) return
        approved = users.filter { it.isApproved }.associate { it.uid to it.name }
        syncDirectory()
    }

    private fun syncDirectory() {
        val a = approved ?: return
        if (!directoryLoaded || syncing) return
        val c = SplitLogic.directoryChanges(a, members)
        if (c.set.isEmpty() && c.remove.isEmpty()) return
        syncing = true
        scope.launch {
            val saved = runCatching { repo.syncDirectory(c) }.isSuccess
            syncing = false
            if (saved) syncDirectory() // someone may have been approved while this was being saved
        }
    }

    // ---------- derived ----------

    fun open(code: String): Open? {
        val b = bills[code] ?: return null
        return Open(b, SplitLogic.calc(b.totalCents, entries[code] ?: return null))
    }

    val myBills: List<Open> get() = mine.mapNotNull(::open).sortedByDescending { it.bill.createdAt }

    /** True when every bill I'm on has loaded (or turned out to be gone). */
    val allLoaded: Boolean get() = ready && mine.all { open(it) != null || lookup[it] == Lookup.MISSING || lookup[it] == Lookup.ERROR }

    /** Friends who say they paid me and wait for my answer. */
    val toConfirm: List<Pair<Open, SplitLogic.Share>>
        get() = myBills.filter { it.bill.payerId == uid }.flatMap { o -> o.shares.requests.map { o to it } }

    private val allPeople get() = members.filterKeys { it != uid }.map { (id, n) -> SplitPerson(id, n) } + people

    fun ranked(q: String): List<SplitPerson> {
        val counts = mine.flatMap { entries[it].orEmpty() }.groupingBy { it.uid }.eachCount()
        return SplitLogic.rankPeople(allPeople, counts, q)
    }

    fun named(n: String) = allPeople.firstOrNull { it.name.trim().equals(n.trim(), ignoreCase = true) }

    // ---------- news: shown as a message while the app is open ----------

    private fun changed() {
        val cur = toConfirm.associate { (o, m) -> SplitLogic.splitId(o.bill.code, m.s.uid) to m.s.name }
        val my = myBills.mapNotNull { o ->
            o.of(uid)?.takeIf { !it.s.isPayer }?.let { o.bill.code to Mine(it.s.status, o.bill.shop, o.payerName, it.s.declinedAt > 0) }
        }.toMap()
        val before = seen
        if (before != null) {
            cur.entries.firstOrNull { it.key !in before }?.let { toast("${it.value} says they settled up. Confirm it in SplitBill.") }
            my.forEach { (code, v) ->
                if (myStatus[code]?.status == "requested") {
                    if (v.status == "settled") toast("${v.payer} confirmed your payment for ${v.shop}.")
                    else if (v.status == "owes" && v.declined) toast("${v.payer} didn't confirm your payment for ${v.shop}.")
                }
            }
        }
        // Start comparing once everything has loaded, so opening the app doesn't announce old requests.
        if (before != null || allLoaded) {
            seen = cur.keys.toSet()
            myStatus = my
        }
    }

    // ---------- actions ----------

    private fun act(
        error: String = "Could not save that. Check your connection and try again.",
        onDone: (Boolean) -> Unit = {},
        block: suspend () -> Unit,
    ) {
        scope.launch {
            val ok = try {
                block()
                true
            } catch (e: Exception) {
                Log.w(TAG, e)
                toast(error)
                false
            }
            onDone(ok)
        }
    }

    private val random = SecureRandom()
    private fun bytes(n: Int) = ByteArray(n).also(random::nextBytes)
    private fun now() = System.currentTimeMillis()
    private fun entryFor(p: SplitPerson, at: Long) = SplitEntry(p.id, p.name, manual = p.manual, added = true, joinedAt = at)

    fun create(onCreated: (String) -> Unit) {
        val d = draft
        val cents = SplitLogic.toCents(d.total)
        if (cents <= 0) { toast("Enter the bill total."); return }
        if (creating) return
        creating = true
        val place = SplitLogic.SHOPS.firstOrNull { it.name == d.pick } ?: SplitLogic.Shop(d.shop.trim().ifEmpty { "Other" }, d.location.trim())
        val friends = d.friends.toList()
        var code = ""
        act("Could not create the split. Check your connection and try again.", { ok ->
            creating = false
            if (ok) {
                draft = SplitDraft(d.currency)
                onCreated(code)
            }
        }) {
            for (i in 1..5) {
                val c = SplitLogic.codeFrom(bytes(6))
                if (!repo.billExists(c)) { code = c; break }
            }
            check(code.isNotEmpty()) { "No free code" }
            val t = now()
            repo.createBill(SplitBill(code, place.name, place.location, d.date, d.time, cents, d.currency, uid, name, false, t))
            repo.addEntry(code, SplitEntry(uid, name, role = "payer", status = "payer", joinedAt = t))
            var failed = false
            friends.forEachIndexed { i, p -> if (runCatching { repo.addEntry(code, entryFor(p, t + i + 1)) }.isFailure) failed = true }
            if (failed) toast("The split was created, but some friends could not be added. Add them below.")
        }
    }

    /** Saves a typed-in name for later splits, then hands the person to [onAdded]. */
    fun newPerson(typed: String, onAdded: (SplitPerson) -> Unit) {
        val id = "m_" + bytes(8).joinToString("") { ((it.toInt() and 0xFF) % 36).toString(36) }
        val p = SplitPerson(id, typed.trim(), manual = true)
        act(onDone = { if (it) onAdded(p) }) { repo.addPerson(uid, p) }
    }

    fun add(code: String, p: SplitPerson) = act { repo.addEntry(code, entryFor(p, now())) }
    fun remove(code: String, who: String) = act { repo.removeEntry(code, who) }
    fun setLocked(code: String, locked: Boolean) = act { repo.setLocked(code, locked) }

    fun join(code: String, onJoined: () -> Unit) {
        if (joining) return
        joining = true
        act("Couldn't join. The split may have been finalized.", { joining = false; if (it) onJoined() }) {
            repo.addEntry(code, SplitEntry(uid, name, joinedAt = now()))
        }
    }

    fun request(code: String) = act { repo.updateEntry(code, uid, mapOf("status" to "requested", "requestedAt" to now(), "declinedAt" to 0L)) }
    fun undo(code: String) = act { repo.updateEntry(code, uid, mapOf("status" to "owes", "requestedAt" to 0L)) }
    fun confirm(code: String, who: String) = act { repo.updateEntry(code, who, mapOf("status" to "settled", "settledAt" to now())) }
    fun decline(code: String, who: String) =
        act { repo.updateEntry(code, who, mapOf("status" to "owes", "declinedAt" to now(), "requestedAt" to 0L)) }
    fun reopenPay(code: String, who: String) =
        act { repo.updateEntry(code, who, mapOf("status" to "owes", "requestedAt" to 0L, "declinedAt" to 0L)) }

    fun delete(code: String, onDeleted: () -> Unit) {
        val uids = entries[code].orEmpty().map { it.uid }
        act(onDone = { if (it) { toast("Split deleted."); onDeleted() } }) { repo.deleteBill(code, uids) }
    }

    fun say(message: String) = toast(message)

    // ---------- avatar colours: the next unused one the first time this phone sees a person ----------

    private val colors by lazy { context.getSharedPreferences("split_colors", Context.MODE_PRIVATE) }
    fun hueOf(id: String): Float {
        if (!colors.contains(id)) colors.edit().putInt(id, colors.all.size).apply()
        return (colors.getInt(id, 0) * 137.508f) % 360f // the golden angle keeps neighbours far apart
    }

    private companion object { const val TAG = "SplitBill" }
}
