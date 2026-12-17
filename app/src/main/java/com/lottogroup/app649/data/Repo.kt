package com.lottogroup.app649.data

import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.lottogroup.app649.BuildConfig
import com.lottogroup.app649.domain.Lottery
import com.lottogroup.app649.domain.NumberGenerator
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/**
 * All Firebase access. Firestore collections:
 *  users/{uid}            profile, role, status, permissions, fcmTokens
 *  groups/{id}            name, memberIds, memberNames
 *  winningNumbers/{id}    historical draws
 *  publications/{id}      published combinations (an admin can delete a round)
 *  usedCombos/{comboKey}  every combination in a final round; released only when that round is deleted
 *  auditLog/{id}          audit trail
 *  removedUsers/{uid}     users an admin deleted permanently; blocks them from re-creating a profile
 */
class Repo(private val onListenError: (Exception) -> Unit) {
    val auth: FirebaseAuth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()

    private val users = db.collection("users")
    private val groups = db.collection("groups")
    private val winning = db.collection("winningNumbers")
    private val publications = db.collection("publications")
    private val usedCombos = db.collection("usedCombos")
    private val audit = db.collection("auditLog")
    private val removed = db.collection("removedUsers")

    // ---------- helpers ----------

    private fun <T> Query.listen(map: (DocumentSnapshot) -> T): Flow<List<T>> = callbackFlow {
        val reg = addSnapshotListener { snap, e ->
            if (e != null) {
                onListenError(e)
                trySend(emptyList())
            } else {
                trySend(snap?.documents.orEmpty().map(map))
            }
        }
        awaitClose { reg.remove() }
    }

    private fun auditMap(action: String, by: AppUser, details: String) = mapOf(
        "action" to action,
        "byUid" to by.uid,
        "byName" to by.name,
        "at" to FieldValue.serverTimestamp(),
        "details" to details,
    )

    // ---------- auth & profile ----------

    suspend fun signIn(email: String, password: String) {
        auth.signInWithEmailAndPassword(email.trim(), password).await()
    }

    suspend fun register(name: String, email: String, phone: String, password: String) {
        val result = auth.createUserWithEmailAndPassword(email.trim(), password).await()
        val uid = result.user!!.uid
        val bootstrapAdmin = email.trim().equals(BuildConfig.ADMIN_EMAIL, ignoreCase = true)
        try {
            users.document(uid).set(
                mapOf(
                    "name" to name.trim(),
                    "email" to email.trim().lowercase(),
                    "phone" to phone.trim(),
                    "role" to if (bootstrapAdmin) Roles.ADMIN else Roles.GUEST,
                    "status" to if (bootstrapAdmin) Status.APPROVED else Status.PENDING,
                    "permissions" to emptyMap<String, Boolean>(),
                    "fcmTokens" to emptyList<String>(),
                    "createdAt" to FieldValue.serverTimestamp(),
                )
            ).await()
        } catch (e: Exception) {
            // Don't leave an auth account without a profile behind.
            runCatching { result.user?.delete()?.await() }
            auth.signOut()
            throw e
        }
    }

    suspend fun sendPasswordReset(email: String) {
        auth.sendPasswordResetEmail(email.trim()).await()
    }

    fun observeUser(uid: String): Flow<AppUser?> = callbackFlow {
        val reg = users.document(uid).addSnapshotListener { snap, e ->
            if (e != null) {
                onListenError(e); trySend(null)
            } else {
                trySend(if (snap != null && snap.exists()) AppUser.from(snap) else null)
            }
        }
        awaitClose { reg.remove() }
    }

    /** Makes this device the account's active session; other devices sign themselves out. */
    suspend fun claimSession(uid: String, sessionId: String) {
        users.document(uid).update(
            mapOf("sessionId" to sessionId, "sessionAt" to FieldValue.serverTimestamp(), "sessionDevice" to "Android")
        ).await()
    }

    suspend fun addFcmToken(uid: String, token: String) {
        users.document(uid).update("fcmTokens", FieldValue.arrayUnion(token)).await()
    }

    suspend fun removeFcmToken(uid: String, token: String) {
        users.document(uid).update("fcmTokens", FieldValue.arrayRemove(token)).await()
    }

    // ---------- admin: users ----------

    fun observeAllUsers(): Flow<List<AppUser>> = users.listen(AppUser::from)

    suspend fun setStatus(target: AppUser, status: String, by: AppUser, groupsOfUser: List<LottoGroup>) {
        val batch = db.batch()
        batch.update(users.document(target.uid), "status", status)
        if (status != Status.APPROVED) {
            // Only approved users may participate in groups.
            groupsOfUser.forEach { g ->
                batch.update(
                    groups.document(g.id),
                    mapOf(
                        "memberIds" to FieldValue.arrayRemove(target.uid),
                        "memberNames.${target.uid}" to FieldValue.delete(),
                    )
                )
            }
        }
        val action = if (status == Status.APPROVED) "USER_APPROVED" else "USER_REJECTED"
        batch.set(audit.document(), auditMap(action, by, "${target.name} <${target.email}>"))
        batch.commit().await()
    }

    /** True while the signed-in account has been removed permanently by an admin. */
    fun observeRemoved(uid: String): Flow<Boolean> = callbackFlow {
        val reg = removed.document(uid).addSnapshotListener { snap, e ->
            trySend(e == null && snap != null && snap.exists())
        }
        awaitClose { reg.remove() }
    }

    /**
     * Admin only: removes a revoked user from the app for good. Their profile (and push tokens) are
     * deleted, they leave every group, and a removedUsers record stops them from signing up again
     * with the same account. Their numbers in past publications stay in the history.
     */
    suspend fun deleteUserPermanently(target: AppUser, by: AppUser, groupsOfUser: List<LottoGroup>) {
        val batch = db.batch()
        batch.set(
            removed.document(target.uid),
            mapOf(
                "name" to target.name,
                "email" to target.email,
                "removedAt" to FieldValue.serverTimestamp(),
                "removedByUid" to by.uid,
                "removedByName" to by.name,
            )
        )
        groupsOfUser.forEach { g ->
            batch.update(
                groups.document(g.id),
                mapOf("memberIds" to FieldValue.arrayRemove(target.uid), "memberNames.${target.uid}" to FieldValue.delete())
            )
        }
        batch.delete(users.document(target.uid))
        batch.set(audit.document(), auditMap("USER_DELETED", by, "${target.name} <${target.email}> removed permanently"))
        batch.commit().await()
    }

    suspend fun setRole(target: AppUser, role: String, by: AppUser) {
        val batch = db.batch()
        batch.update(users.document(target.uid), "role", role)
        batch.set(audit.document(), auditMap("ROLE_CHANGED", by, "${target.name}: ${Roles.label(target.role)} → ${Roles.label(role)}"))
        batch.commit().await()
    }

    suspend fun setPermission(target: AppUser, perm: String, enabled: Boolean) {
        users.document(target.uid).set(
            mapOf("permissions" to mapOf(perm to enabled)), SetOptions.merge()
        ).await()
    }

    // ---------- groups ----------

    fun observeAllGroups(): Flow<List<LottoGroup>> = groups.listen(LottoGroup::from)

    fun observeMyGroups(uid: String): Flow<List<LottoGroup>> =
        groups.whereArrayContains("memberIds", uid).listen(LottoGroup::from)

    suspend fun saveGroup(existingId: String?, name: String, members: List<AppUser>, by: AppUser) {
        val data = mapOf(
            "name" to name.trim(),
            "memberIds" to members.map { it.uid },
            "memberNames" to members.associate { it.uid to it.name },
        )
        val batch = db.batch()
        if (existingId == null) {
            batch.set(groups.document(), data + mapOf("createdAt" to FieldValue.serverTimestamp(), "createdBy" to by.uid))
            batch.set(audit.document(), auditMap("GROUP_CREATED", by, "${name.trim()} (${members.size} members)"))
        } else {
            batch.update(groups.document(existingId), data)
            batch.set(audit.document(), auditMap("GROUP_UPDATED", by, "${name.trim()} (${members.size} members)"))
        }
        batch.commit().await()
    }

    suspend fun deleteGroup(group: LottoGroup, by: AppUser) {
        val batch = db.batch()
        batch.delete(groups.document(group.id))
        batch.set(audit.document(), auditMap("GROUP_DELETED", by, group.name))
        batch.commit().await()
    }

    // ---------- winning numbers ----------

    fun observeWinning(): Flow<List<WinningRecord>> = winning.listen(WinningRecord::from)

    /** Adds many past draws at once (Import CSV). Firestore batches hold up to 500 writes. */
    suspend fun importWinning(draws: List<WinningRecord>, by: AppUser) {
        draws.chunked(400).forEachIndexed { i, chunk ->
            val batch = db.batch()
            chunk.forEach { r -> batch.set(winning.document(), winningMap(r)) }
            if ((i + 1) * 400 >= draws.size) {
                val dates = draws.map { it.drawDate }.sorted()
                val lot = draws.first().lotteryDef.name
                batch.set(audit.document(), auditMap("WINNING_IMPORTED", by, "$lot: ${draws.size} draws from CSV, ${dates.first()} to ${dates.last()}"))
            }
            batch.commit().await()
        }
    }

    private fun winningMap(r: WinningRecord) = mapOf(
        "lottery" to r.lottery,
        "drawDate" to r.drawDate,
        "numbers" to r.numbers.sorted(),
        "comboKey" to NumberGenerator.key(r.numbers),
        "bonus" to r.bonus,
        "goldenBall" to r.goldenBall,
        "encore" to r.encore,
        "maxMillions" to r.maxMillions.map(NumberGenerator::key),
        "updatedAt" to FieldValue.serverTimestamp(),
    )

    suspend fun saveWinning(existingId: String?, r: WinningRecord, by: AppUser) {
        val data = winningMap(r)
        val batch = db.batch()
        val extra = if (r.maxMillions.isEmpty()) "" else ", ${r.maxMillions.size} MAXMILLIONS"
        val details = "${r.lotteryDef.name} ${r.drawDate}: ${NumberGenerator.key(r.numbers)} bonus ${r.bonus}$extra"
        if (existingId == null) {
            batch.set(winning.document(), data)
            batch.set(audit.document(), auditMap("WINNING_ADDED", by, details))
        } else {
            batch.set(winning.document(existingId), data)
            batch.set(audit.document(), auditMap("WINNING_UPDATED", by, details))
        }
        batch.commit().await()
    }

    // ---------- generation & review round & final publication ----------
    //
    // 1. The admin generates combinations and sends them to the group (status "open").
    // 2. Members may change their numbers any number of times, then lock them in.
    //    Only an admin can release a lock so the member can change again.
    // 3. When every member has locked in, the admin locks the round and publishes the final
    //    numbers (status "final"). Only then are the combinations reserved in usedCombos, so a
    //    final combination can never be used again.

    /**
     * Keys of every combination that must never be generated: finally published before or a past
     * winner (main numbers and MAXMILLIONS sets). Covers every lottery: a key's length tells them apart.
     */
    suspend fun loadExcludedKeys(): Set<String> {
        val used = usedCombos.get().await().documents.map { it.id }
        val won = winning.get().await().documents.flatMap { d -> WinningRecord.from(d).comboKeys }
        return (used + won).toHashSet()
    }

    /** True if this combination was in an earlier final publication. Any approved user may check one key. */
    suspend fun isComboUsed(key: String): Boolean = usedCombos.document(key).get().await().exists()

    suspend fun logGeneration(group: LottoGroup, count: Int, by: AppUser, lottery: Lottery) {
        audit.document().set(auditMap("NUMBERS_GENERATED", by, "${group.name}: $count ${lottery.name} combinations generated for review")).await()
    }

    /** Sends the generated combinations to the group members for review. Nothing is reserved yet. */
    suspend fun sendForReview(group: LottoGroup, draft: List<Pair<AppUser, List<Int>>>, by: AppUser, lottery: Lottery): String {
        val pubRef = publications.document()
        val assignments = draft.associate { (u, nums) ->
            u.uid to Assignment(u.uid, u.name, nums, nums, false, null, 0, false, null).toMap()
        }
        val batch = db.batch()
        batch.set(
            pubRef,
            mapOf(
                "groupId" to group.id,
                "groupName" to group.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "adminUid" to by.uid,
                "adminName" to by.name,
                "memberIds" to draft.map { it.first.uid },
                "assignments" to assignments,
                "status" to PubStatus.OPEN,
                "lottery" to lottery.id,
            )
        )
        batch.set(audit.document(), auditMap("NUMBERS_SENT_FOR_REVIEW", by, "${group.name} (${lottery.name}): ${draft.size} members, publication ${pubRef.id}"))
        batch.commit().await()
        return pubRef.id
    }

    fun observeAllPublications(): Flow<List<Publication>> = publications.listen(Publication::from)

    fun observeMyPublications(uid: String): Flow<List<Publication>> =
        publications.whereArrayContains("memberIds", uid).listen(Publication::from)

    /** A member replaces their own combination while the round is open and they haven't locked in. */
    suspend fun changeMyNumbers(pub: Publication, me: AppUser, newNumbers: List<Int>, reused: Boolean = false) {
        val current = pub.assignments.first { it.uid == me.uid }
        val sorted = newNumbers.sorted()
        val key = NumberGenerator.key(sorted)
        val updated = current.copy(
            numbers = sorted,
            modified = key != NumberGenerator.key(current.originalNumbers),
            modifiedAt = Timestamp.now(),
            modCount = current.modCount + 1,
        )
        val batch = db.batch()
        batch.update(publications.document(pub.id), "assignments.${me.uid}", updated.toMap())
        batch.set(audit.document(), auditMap("NUMBERS_MODIFIED", me, "${pub.groupName}: ${NumberGenerator.key(current.numbers)} → $key${if (reused) " (member confirmed reusing a past combination)" else ""} (publication ${pub.id})"))
        batch.commit().await()
    }

    /** Confirms a member's current numbers. A member locks in their own; an admin may lock in for anyone. */
    suspend fun lockIn(pub: Publication, member: Assignment, by: AppUser) {
        val batch = db.batch()
        batch.update(
            publications.document(pub.id),
            mapOf(
                "assignments.${member.uid}.lockedIn" to true,
                "assignments.${member.uid}.lockedAt" to Timestamp.now(),
            )
        )
        val who = if (member.uid == by.uid) "" else " for ${member.name}"
        batch.set(audit.document(), auditMap("NUMBERS_LOCKED_IN", by, "${pub.groupName}$who: ${NumberGenerator.key(member.numbers)}"))
        batch.commit().await()
    }

    /** Admin only: unlocks a member so they can change their numbers again. */
    suspend fun releaseLock(pub: Publication, member: Assignment, by: AppUser) {
        val batch = db.batch()
        batch.update(
            publications.document(pub.id),
            mapOf("assignments.${member.uid}.lockedIn" to false, "assignments.${member.uid}.lockedAt" to null)
        )
        batch.set(audit.document(), auditMap("LOCK_RELEASED", by, "${pub.groupName}: ${member.name} may change their numbers again"))
        batch.commit().await()
    }

    /**
     * Admin only: locks the round and publishes the final numbers. Every new combination is
     * reserved in usedCombos in the same atomic batch (create-only in the security rules).
     * Combinations in [alreadyUsed] were reused knowingly by a member and are already reserved.
     */
    suspend fun finalizePublication(pub: Publication, by: AppUser, alreadyUsed: Set<String>) {
        val batch = db.batch()
        batch.update(
            publications.document(pub.id),
            mapOf(
                "status" to PubStatus.FINAL,
                "finalizedAt" to FieldValue.serverTimestamp(),
                "finalizedByUid" to by.uid,
                "finalizedByName" to by.name,
            )
        )
        pub.assignments.filter { NumberGenerator.key(it.numbers) !in alreadyUsed }.forEach { a ->
            batch.set(
                usedCombos.document(NumberGenerator.key(a.numbers)),
                mapOf("pubId" to pub.id, "uid" to a.uid, "groupId" to pub.groupId, "lottery" to pub.lottery, "type" to "final", "at" to FieldValue.serverTimestamp())
            )
        }
        batch.set(audit.document(), auditMap("NUMBERS_FINALIZED", by, "${pub.groupName} (${pub.lotteryDef.name}): ${pub.assignments.size} members, publication ${pub.id}"))
        batch.commit().await()
    }

    /** Admin only: deletes a round for good and releases the combinations only it reserved. The audit entry keeps the numbers. */
    suspend fun deleteRound(pub: Publication, allPubs: List<Publication>, by: AppUser) {
        fun keysOf(p: Publication) = p.assignments.map { NumberGenerator.key(it.numbers) }
        val used = usedCombos.get().await().documents.associate { it.id to it.getString("pubId").orEmpty() }
        val others = allPubs.filter { !it.isOpen && it.id != pub.id }.associate { it.id to keysOf(it) }
        val release = NumberGenerator.combosToRelease(pub.id, keysOf(pub), used, others)
        val batch = db.batch()
        batch.delete(publications.document(pub.id))
        release.forEach { batch.delete(usedCombos.document(it)) }
        val numbers = pub.assignments.joinToString { "${it.name} ${NumberGenerator.key(it.numbers)}" }
        batch.set(audit.document(), auditMap("ROUND_DELETED", by, "${pub.groupName} (${pub.lotteryDef.name}), ${if (pub.isOpen) "in review" else "final"}, publication ${pub.id}: $numbers. ${release.size} combinations released"))
        batch.commit().await()
    }

    // ---------- audit ----------

    fun observeAudit(): Flow<List<AuditEntry>> =
        audit.orderBy("at", Query.Direction.DESCENDING).limit(300).listen(AuditEntry::from)
}
