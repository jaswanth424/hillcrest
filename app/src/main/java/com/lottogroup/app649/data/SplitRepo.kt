package com.lottogroup.app649.data

import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.lottogroup.app649.domain.SplitBill
import com.lottogroup.app649.domain.SplitEntry
import com.lottogroup.app649.domain.SplitLogic
import com.lottogroup.app649.domain.SplitLogic.splitId
import com.lottogroup.app649.domain.SplitPerson
import kotlinx.coroutines.tasks.await

/**
 * Firebase access for SplitBill. Collections:
 *  members/{uid}                  names-only directory of approved users (no e-mails)
 *  users/{uid}/people/{m_...}     names I typed for friends without an account (private to me)
 *  bills/{CODE}                   one bill; can only be opened with its code
 *  bills/{CODE}/splits/{CODE_uid} one entry per person
 */
class SplitRepo {
    private val db = FirebaseFirestore.getInstance()
    private val bills = db.collection("bills")
    private val members = db.collection("members")
    private fun people(uid: String) = db.collection("users").document(uid).collection("people")
    private fun entries(code: String): CollectionReference = bills.document(code).collection("splits")
    private fun entry(code: String, uid: String) = entries(code).document(splitId(code, uid))

    private fun billOf(d: DocumentSnapshot) = SplitBill(
        code = d.id, shop = d.getString("shop").orEmpty(), location = d.getString("location").orEmpty(),
        date = d.getString("date").orEmpty(), time = d.getString("time").orEmpty(), totalCents = d.getLong("totalCents") ?: 0,
        currency = d.getString("currency") ?: "CAD", payerId = d.getString("payerId").orEmpty(), payerName = d.getString("payerName").orEmpty(),
        locked = d.getBoolean("locked") == true, createdAt = d.getLong("createdAt") ?: 0,
    )

    private fun entryOf(d: DocumentSnapshot) = SplitEntry(
        uid = d.getString("uid").orEmpty(), name = d.getString("name").orEmpty(), role = d.getString("role") ?: "member",
        status = d.getString("status") ?: "owes", manual = d.getBoolean("manual") == true, added = d.getBoolean("added") == true,
        joinedAt = d.getLong("joinedAt") ?: 0, declinedAt = d.getLong("declinedAt") ?: 0,
    )

    // ---------- live data ----------
    // MetadataChanges.INCLUDE also reports when the server confirms what was cached; without it a
    // "not found" can stay "Loading…".

    /** uid to name. [onData]'s second argument is false while the list only comes from this phone's cache. */
    fun onMembers(onError: (Exception) -> Unit, onData: (Map<String, String>, Boolean) -> Unit): ListenerRegistration =
        members.addSnapshotListener(MetadataChanges.INCLUDE) { s, e ->
            if (e != null) onError(e)
            else if (s != null) onData(s.documents.associate { it.id to it.getString("name").orEmpty() }, !s.metadata.isFromCache)
        }

    fun onPeople(uid: String, onError: (Exception) -> Unit, onData: (List<SplitPerson>) -> Unit): ListenerRegistration =
        people(uid).addSnapshotListener { s, e ->
            if (e != null) onError(e)
            else if (s != null) onData(s.documents.map { SplitPerson(it.id, it.getString("name").orEmpty(), manual = true) })
        }

    /** Codes of every bill I'm on. */
    fun onMyBills(uid: String, onError: (Exception) -> Unit, onData: (Set<String>) -> Unit): ListenerRegistration =
        db.collectionGroup("splits").whereEqualTo("uid", uid).addSnapshotListener { s, e ->
            if (e != null) onError(e)
            else if (s != null) onData(s.documents.mapNotNull { it.getString("billId") }.toSet())
        }

    /** The bill, or null when it doesn't exist (only reported once the server has answered). */
    fun onBill(code: String, onError: (Exception) -> Unit, onData: (SplitBill?) -> Unit): ListenerRegistration =
        bills.document(code).addSnapshotListener(MetadataChanges.INCLUDE) { s, e ->
            if (e != null) onError(e)
            else if (s != null && s.exists()) onData(billOf(s))
            else if (s != null && !s.metadata.isFromCache) onData(null)
        }

    fun onEntries(code: String, onError: (Exception) -> Unit, onData: (List<SplitEntry>) -> Unit): ListenerRegistration =
        entries(code).addSnapshotListener { s, e ->
            if (e != null) onError(e) else if (s != null) onData(s.documents.map(::entryOf))
        }

    // ---------- writes ----------

    suspend fun billExists(code: String) = bills.document(code).get().await().exists()

    suspend fun createBill(b: SplitBill) {
        bills.document(b.code).set(
            mapOf(
                "code" to b.code, "shop" to b.shop, "location" to b.location, "date" to b.date, "time" to b.time,
                "totalCents" to b.totalCents, "currency" to b.currency, "payerId" to b.payerId, "payerName" to b.payerName,
                "locked" to false, "createdAt" to b.createdAt,
            )
        ).await()
    }

    suspend fun addEntry(code: String, s: SplitEntry) {
        val data = mutableMapOf<String, Any>(
            "billId" to code, "uid" to s.uid, "name" to s.name.take(SplitLogic.MAX_NAME), "role" to s.role, "status" to s.status,
            "manual" to s.manual, "joinedAt" to s.joinedAt,
        )
        if (!s.isPayer) {
            data["requestedAt"] = 0L
            data["declinedAt"] = 0L
        }
        if (s.added) data["added"] = true
        entry(code, s.uid).set(data).await()
    }

    suspend fun updateEntry(code: String, uid: String, data: Map<String, Any>) { entry(code, uid).update(data).await() }
    suspend fun removeEntry(code: String, uid: String) { entry(code, uid).delete().await() }
    suspend fun setLocked(code: String, locked: Boolean) { bills.document(code).update("locked", locked).await() }

    /** In one step, so a lost connection can't leave a bill with only some of its people. */
    suspend fun deleteBill(code: String, uids: List<String>) {
        val b = db.batch()
        uids.forEach { b.delete(entry(code, it)) }
        b.delete(bills.document(code))
        b.commit().await()
    }

    suspend fun addPerson(owner: String, p: SplitPerson) {
        people(owner).document(p.id).set(mapOf("name" to p.name, "manual" to true, "addedAt" to System.currentTimeMillis())).await()
    }

    suspend fun publishName(uid: String, name: String) {
        members.document(uid).set(mapOf("name" to name, "addedAt" to System.currentTimeMillis())).await()
    }

    /** Admin only: see [SplitLogic.directoryChanges]. */
    suspend fun syncDirectory(c: SplitLogic.DirectoryChanges) {
        val b = db.batch()
        c.set.entries.take(200).forEach { (id, name) ->
            b.set(members.document(id), mapOf("name" to name, "addedAt" to System.currentTimeMillis()))
        }
        c.remove.take(200).forEach { b.delete(members.document(it)) }
        b.commit().await()
    }
}
