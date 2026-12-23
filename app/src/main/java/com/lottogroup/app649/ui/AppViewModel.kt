package com.lottogroup.app649.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.messaging.FirebaseMessaging
import com.lottogroup.app649.data.AppUser
import com.lottogroup.app649.data.Assignment
import com.lottogroup.app649.data.AuditEntry
import com.lottogroup.app649.data.LottoGroup
import com.lottogroup.app649.data.OldDraws
import com.lottogroup.app649.data.Perms
import com.lottogroup.app649.data.Publication
import com.lottogroup.app649.data.Repo
import com.lottogroup.app649.data.SplitRepo
import com.lottogroup.app649.data.Roles
import com.lottogroup.app649.data.Status
import com.lottogroup.app649.data.WinningRecord
import com.lottogroup.app649.domain.DrawCsv
import com.lottogroup.app649.push.PubNotifier
import com.lottogroup.app649.push.SessionStore
import com.lottogroup.app649.domain.SessionRule
import java.util.UUID
import kotlinx.coroutines.flow.combine
import com.lottogroup.app649.domain.Lotteries
import com.lottogroup.app649.domain.Lottery
import com.lottogroup.app649.domain.NumberGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

sealed interface Session {
    data object Loading : Session
    data object NoFirebase : Session
    data object SignedOut : Session
    data class ProfileMissing(val uid: String) : Session
    data object Removed : Session
    data class Ready(val user: AppUser) : Session
}

sealed interface Screen {
    data object Home : Screen
    data object Lottery : Screen
    data object SplitHome : Screen
    data object SplitNew : Screen
    data class SplitDetail(val code: String) : Screen
    data class SplitJoin(val code: String?) : Screen
    data object Users : Screen
    data class UserDetail(val uid: String) : Screen
    data object Groups : Screen
    data class GroupEdit(val groupId: String?) : Screen
    data class GroupDetail(val groupId: String) : Screen
    data object Winning : Screen
    data class WinningEdit(val recordId: String?) : Screen
    data object Generate : Screen
    data object Publications : Screen
    data class PublicationDetail(val pubId: String) : Screen
    data object Audit : Screen
}

private data class Access(val uid: String, val role: String)

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(app: Application) : AndroidViewModel(app) {

    val firebaseReady = FirebaseApp.getApps(app).isNotEmpty()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages

    private val repo: Repo? = if (firebaseReady) Repo { e -> toast(friendly(e)) } else null

    var busy by mutableStateOf(false)
        private set

    /** Blocking alert shown to the user, e.g. when the generator runs out of eligible combinations. */
    var alert by mutableStateOf<String?>(null)

    // ---------- navigation ----------
    val backStack = mutableStateListOf<Screen>(Screen.Home)
    val current: Screen get() = backStack.last()
    fun go(s: Screen) { backStack.add(s) }
    fun back(): Boolean = if (backStack.size > 1) { backStack.removeAt(backStack.lastIndex); true } else false
    /** Swaps the shown screen for another, if [only] is still the one shown. */
    fun replaceTop(s: Screen, only: Screen) { if (current == only) backStack[backStack.lastIndex] = s }
    fun closeIf(s: Screen) { if (current == s) back() }
    private fun resetNav() { backStack.clear(); backStack.add(Screen.Home) }

    /** Publication to open once the user is signed in (from a notification tap). */
    private var pendingPublicationId: String? = null

    fun openPublicationFromNotification(id: String?) {
        if (id.isNullOrBlank()) return
        pendingPublicationId = id
        tryOpenPending()
    }

    private fun tryOpenPending() {
        val id = pendingPublicationId ?: return
        val s = session.value
        if (s is Session.Ready && s.user.isApproved) {
            pendingPublicationId = null
            resetNav(); go(Screen.PublicationDetail(id))
        }
    }

    // ---------- session ----------
    private val authUid: StateFlow<String?> =
        if (repo == null) kotlinx.coroutines.flow.MutableStateFlow(null)
        else callbackFlow {
            val l = FirebaseAuth.AuthStateListener { trySend(it.currentUser?.uid) }
            repo.auth.addAuthStateListener(l)
            awaitClose { repo.auth.removeAuthStateListener(l) }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, repo.auth.currentUser?.uid)

    val session: StateFlow<Session> =
        if (repo == null) kotlinx.coroutines.flow.MutableStateFlow(Session.NoFirebase)
        else authUid.flatMapLatest { uid ->
            if (uid == null) flowOf(Session.SignedOut)
            else repo.observeUser(uid).flatMapLatest { u ->
                if (u != null) flowOf(Session.Ready(u))
                else repo.observeRemoved(uid).map { gone -> if (gone) Session.Removed else Session.ProfileMissing(uid) }
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, Session.Loading)

    val me: AppUser? get() = (session.value as? Session.Ready)?.user

    private val access = session.map { s ->
        (s as? Session.Ready)?.user?.takeIf { it.isApproved }?.let { Access(it.uid, it.role) }
    }.distinctUntilChanged()

    private fun <T> byAccess(admin: () -> kotlinx.coroutines.flow.Flow<List<T>>, member: (String) -> kotlinx.coroutines.flow.Flow<List<T>>): StateFlow<List<T>> =
        access.flatMapLatest { a ->
            when {
                repo == null || a == null -> flowOf(emptyList())
                a.role == Roles.ADMIN -> admin()
                else -> member(a.uid)
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val users: StateFlow<List<AppUser>> = byAccess({ repo!!.observeAllUsers().map { l -> l.sortedBy { it.name.lowercase() } } }, { flowOf(emptyList()) })
    val groups: StateFlow<List<LottoGroup>> = byAccess({ repo!!.observeAllGroups().sorted() }, { repo!!.observeMyGroups(it).sorted() })
    val publications: StateFlow<List<Publication>> = byAccess(
        { repo!!.observeAllPublications().map { l -> l.sortedByDescending { it.createdAt } } },
        { uid -> repo!!.observeMyPublications(uid).map { l -> l.sortedByDescending { it.createdAt } } },
    )

    /** SplitBill shares this app's sign-in and users. */
    val split = SplitState(app, viewModelScope, if (firebaseReady) SplitRepo() else null, ::toast)
    init {
        viewModelScope.launch {
            access.collect { a ->
                if (a != null) split.start(a.uid, me?.name.orEmpty()) else split.stop()
                split.onUsers(users.value)
            }
        }
        viewModelScope.launch { users.collect(split::onUsers) }
    }

    init {
        // Show the member's own numbers in a notification when a round arrives, is finalized,
        // or their lock is released (while the app is running; PubCheckWorker covers closed app).
        viewModelScope.launch {
            access.combine(publications) { a, pubs -> a to pubs }.collect { (a, pubs) ->
                if (a != null && pubs.isNotEmpty()) PubNotifier.process(getApplication(), a.uid, pubs)
            }
        }
    }

    /** Every Lotto 6/49 draw since 1982, read once from the app itself. */
    private val oldDraws = viewModelScope.async { OldDraws.load(getApplication()) }
    private fun allWinning() = repo!!.observeWinning()
        .combine(flow { emit(runCatching { oldDraws.await() }.getOrDefault(emptyList())) }, OldDraws::merge)
        .flowOn(Dispatchers.Default)

    val winning: StateFlow<List<WinningRecord>> = byAccess({ allWinning() }, { allWinning() })
    val audit: StateFlow<List<AuditEntry>> = byAccess({ repo!!.observeAudit() }, { flowOf(emptyList()) })

    private fun kotlinx.coroutines.flow.Flow<List<LottoGroup>>.sorted() = map { l -> l.sortedBy { it.name.lowercase() } }

    // One active session per user (declared before init, which starts collecting the session).
    private var claimPending = false
    private var sessionCheckOff = false // set if the claim can't be saved, so nobody gets locked out
    /** Shown on the sign-in screen after this device was signed out by a sign-in elsewhere. */
    var signedOutElsewhere by mutableStateOf(SessionStore.takeSignedOutElsewhere(app))
        private set

    private var tokenRegisteredFor: String? = null

    init {
        viewModelScope.launch {
            session.collect { s ->
                if (s is Session.Ready) {
                    if (!checkSession(s.user)) return@collect
                    registerPushToken(s.user.uid)
                    tryOpenPending()
                } else if (s is Session.SignedOut) {
                    tokenRegisteredFor = null
                    resetNav()
                }
            }
        }
    }

    // ---------- one active session per user ----------

    /** @return false when this device has been signed out because the account signed in elsewhere. */
    private fun checkSession(u: AppUser): Boolean {
        val r = repo ?: return true
        if (sessionCheckOff) return true
        val ctx = getApplication<Application>()
        when (SessionRule.decide(SessionStore.get(ctx, u.uid), u.sessionId, claimPending)) {
            SessionRule.Action.CLAIM -> {
                val id = UUID.randomUUID().toString()
                SessionStore.set(ctx, u.uid, id)
                claimPending = true
                viewModelScope.launch {
                    try {
                        r.claimSession(u.uid, id)
                    } catch (_: Exception) {
                        sessionCheckOff = true
                        SessionStore.remove(ctx, u.uid)
                    } finally {
                        claimPending = false
                    }
                }
            }
            SessionRule.Action.SIGN_OUT -> {
                SessionStore.remove(ctx, u.uid)
                signedOutElsewhere = true
                signOut()
                return false
            }
            SessionRule.Action.OK -> Unit
        }
        return true
    }

    private suspend fun registerPushToken(uid: String) {
        val r = repo ?: return
        if (tokenRegisteredFor == uid) return
        runCatching {
            val token = FirebaseMessaging.getInstance().token.await()
            r.addFcmToken(uid, token)
            tokenRegisteredFor = uid
        }
    }

    // ---------- generic action runner ----------
    private fun toast(msg: String) { _messages.tryEmit(msg) }

    private fun run(success: String? = null, block: suspend (Repo) -> Unit) {
        val r = repo ?: return
        viewModelScope.launch {
            busy = true
            try {
                block(r)
                success?.let(::toast)
            } catch (e: Exception) {
                toast(friendly(e))
            } finally {
                busy = false
            }
        }
    }

    private fun friendly(e: Exception): String = when (e) {
        is FirebaseFirestoreException -> when (e.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED -> "Not allowed: you don't have permission for this action."
            FirebaseFirestoreException.Code.UNAVAILABLE -> "You appear to be offline. Try again."
            else -> e.message ?: "Database error"
        }
        is FirebaseAuthException -> e.message ?: "Sign-in error"
        else -> e.message ?: e.toString()
    }

    // ---------- auth ----------
    // A fresh sign-in becomes the account's active session; other devices sign out.
    private fun startFreshSession() {
        SessionStore.clearAll(getApplication())
        signedOutElsewhere = false
    }
    fun signIn(email: String, password: String) { startFreshSession(); run { it.signIn(email, password) } }
    fun register(name: String, email: String, phone: String, password: String) {
        startFreshSession()
        run("Registered. An administrator must approve your account.") { it.register(name, email, phone, password) }
    }
    fun resetPassword(email: String) = run("Password reset e-mail sent.") { it.sendPasswordReset(email) }

    fun signOut() {
        val r = repo ?: return
        viewModelScope.launch {
            val uid = r.auth.currentUser?.uid
            if (uid != null) SessionStore.remove(getApplication(), uid)
            if (uid != null) runCatching {
                val token = FirebaseMessaging.getInstance().token.await()
                r.removeFcmToken(uid, token) // this phone must not get the next user's notifications
            }
            r.auth.signOut()
        }
    }

    // ---------- admin: users ----------
    fun setStatus(u: AppUser, status: String) {
        val by = me ?: return
        val theirGroups = groups.value.filter { u.uid in it.memberIds }
        run(if (status == Status.APPROVED) "${u.name} approved" else "${u.name} rejected") { it.setStatus(u, status, by, theirGroups) }
    }

    /** Admin only: permanently removes a user whose access was revoked. */
    fun deleteUserPermanently(u: AppUser, onDone: () -> Unit) {
        val by = me ?: return
        if (u.uid == by.uid) { toast("You can't remove yourself."); return }
        if (u.status != Status.REJECTED) { toast("Revoke ${u.name}'s access first."); return }
        val theirGroups = groups.value.filter { u.uid in it.memberIds }
        run("${u.name} was removed from the app.") { it.deleteUserPermanently(u, by, theirGroups); onDone() }
    }

    fun setRole(u: AppUser, role: String) {
        val by = me ?: return
        if (u.uid == by.uid) { toast("You can't change your own role."); return }
        run("${u.name} is now ${Roles.label(role)}") { it.setRole(u, role, by) }
    }

    fun setPermission(u: AppUser, perm: String, enabled: Boolean) = run { it.setPermission(u, perm, enabled) }

    // ---------- groups ----------
    fun saveGroup(id: String?, name: String, memberIds: Set<String>, onDone: () -> Unit) {
        val by = me ?: return
        if (name.isBlank()) { toast("Enter a group name."); return }
        val members = users.value.filter { it.uid in memberIds && it.isApproved }
        run("Group saved") { it.saveGroup(id, name, members, by); onDone() }
    }

    fun deleteGroup(g: LottoGroup, onDone: () -> Unit) {
        val by = me ?: return
        run("Group deleted") { it.deleteGroup(g, by); onDone() }
    }

    // ---------- winning numbers ----------
    /** The tab on Published numbers; null = the lottery of the newest round. */
    var pubLottery by mutableStateOf<Lottery?>(null)
    /** Which lottery the Winning numbers history shows (and new draws / imports are for). */
    var winningLottery by mutableStateOf(Lotteries.L649)
    /** The year that history shows; the newest one when that lottery has no draws in it. */
    var winningYear by mutableStateOf("")

    /** Draw dates of one lottery already in the list (Import CSV skips those). */
    fun winningDates(lottery: Lottery) = winning.value.filter { it.lottery == lottery.id }.map { it.drawDate }

    fun saveWinning(id: String?, r: WinningRecord, onDone: () -> Unit) {
        val by = me ?: return
        val lot = r.lotteryDef
        NumberGenerator.validate(r.numbers, lot)?.let { toast(it); return }
        when {
            !WinningRecord.DATE.matches(r.drawDate) -> { toast("Pick the draw date."); return }
            r.bonus !in lot.range -> { toast("Bonus number must be 01–${lot.max}."); return }
            r.bonus in r.numbers -> { toast("Bonus number can't be one of the ${lot.pick} winning numbers."); return }
            r.goldenBall.isNotEmpty() && !WinningRecord.GOLDEN_BALL.matches(r.goldenBall) -> { toast("Golden Ball must look like XXXXXXXX-XX, or be blank."); return }
            r.encore.isNotEmpty() && !WinningRecord.ENCORE.matches(r.encore) -> { toast("Encore must be 7 digits, or blank."); return }
        }
        r.maxMillions.forEachIndexed { i, set ->
            NumberGenerator.validate(set, lot)?.let { toast("MAXMILLIONS line ${i + 1}: $it"); return }
        }
        if (winning.value.any { !it.builtIn && it.id != id && it.lottery == r.lottery && it.drawDate == r.drawDate }) {
            toast("A ${lot.name} record for ${r.drawDate} already exists."); return
        }
        run("Winning numbers saved") { it.saveWinning(id, r, by); winningYear = r.drawDate.take(4); onDone() }
    }

    /** Import CSV: adds the draws whose date isn't saved yet for that lottery. */
    fun importWinning(draws: List<DrawCsv.Draw>, lottery: Lottery, onDone: () -> Unit) {
        val by = me ?: return
        val (toAdd, _) = DrawCsv.splitNew(draws, winningDates(lottery))
        if (toAdd.isEmpty()) { toast("Those draws are already in the list."); onDone(); return }
        val records = toAdd.map { WinningRecord("", it.drawDate, it.numbers, it.bonus, it.goldenBall, it.encore, lottery.id) }
        run("${records.size} draw${if (records.size == 1) "" else "s"} imported") { it.importWinning(records, by); onDone() }
    }

    // ---------- generation ----------
    var draftGroupId by mutableStateOf<String?>(null)
    /** The lottery the admin is generating numbers for. */
    var draftLottery by mutableStateOf(Lotteries.L649)
    var draft by mutableStateOf<List<Pair<AppUser, List<Int>>>?>(null)
        private set

    fun eligibleMembers(g: LottoGroup): List<AppUser> =
        users.value.filter { it.uid in g.memberIds && it.isApproved }

    fun generate(g: LottoGroup) {
        val by = me ?: return
        val members = eligibleMembers(g)
        if (members.isEmpty()) { toast("This group has no approved members."); return }
        draft = null
        draftGroupId = g.id
        val lot = draftLottery
        // Combinations sitting in rounds that are still open aren't reserved yet; avoid them too.
        val inOpenRounds = publications.value.filter { it.isOpen }
            .flatMap { p -> p.assignments.map { NumberGenerator.key(it.numbers) } }
        run { r ->
            // Without the built-in draws this fails, so a past winner is never generated by mistake.
            val excluded = r.loadExcludedKeys() + oldDraws.await().flatMap { it.comboKeys } + inOpenRounds
            try {
                val combos = NumberGenerator.generate(members.size, excluded, lottery = lot)
                draft = members.zip(combos)
                r.logGeneration(g, combos.size, by, lot)
            } catch (e: NumberGenerator.NotEnoughCombinationsException) {
                alert = e.message
            }
        }
    }

    fun discardDraft() { draft = null }

    /** Sends the reviewed draft to the group: members may now change and lock in their numbers. */
    fun sendDraftForReview() {
        val by = me ?: return
        val d = draft ?: return
        val g = groups.value.firstOrNull { it.id == draftGroupId } ?: return
        val r = repo ?: return
        viewModelScope.launch {
            busy = true
            try {
                val id = r.sendForReview(g, d, by, draftLottery)
                draft = null
                toast("Sent to the group. Members can now review and lock in their numbers.")
                resetNav(); go(Screen.PublicationDetail(id))
            } catch (e: Exception) {
                toast(friendly(e))
            } finally {
                busy = false
            }
        }
    }

    // ---------- review round ----------
    companion object {
        const val REUSE_WARNING =
            "That combination was already published before or appeared in a previous draw. Please choose different numbers."
    }

    /**
     * A member changes their numbers (any number of times, any numbers).
     * If the combination was in an earlier final publication or a previous draw, [onWarn] is called
     * with a warning instead; call again with force = true when the member confirms.
     * Returns an error message for problems that can't be overridden, or null.
     */
    fun changeMyNumbers(
        pub: Publication,
        newNumbers: List<Int>,
        force: Boolean,
        onWarn: (String) -> Unit,
        onDone: () -> Unit,
    ): String? {
        val u = me ?: return "Not signed in"
        val mine = pub.assignments.firstOrNull { it.uid == u.uid } ?: return "You are not part of this publication."
        if (!pub.isOpen) return "These numbers are final and can't be changed."
        if (mine.lockedIn) return "You have locked in your numbers. Ask an administrator to release them."
        NumberGenerator.validate(newNumbers, pub.lotteryDef)?.let { return it }
        val key = NumberGenerator.key(newNumbers)
        if (key == NumberGenerator.key(mine.numbers)) return "That is the combination you already have."
        if (pub.assignments.any { it.uid != u.uid && NumberGenerator.key(it.numbers) == key }) return "Another member already has that combination."
        val r = repo ?: return "Firebase not configured"
        viewModelScope.launch {
            busy = true
            try {
                if (!force) {
                    val wonBefore = (winning.value + oldDraws.await()).any { it.lottery == pub.lottery && key in it.comboKeys }
                    if (wonBefore || r.isComboUsed(key)) {
                        onWarn(REUSE_WARNING)
                        return@launch
                    }
                }
                r.changeMyNumbers(pub, u, newNumbers, reused = force)
                toast("Your numbers were updated and shared with the group. Lock them in when you're happy.")
                onDone()
            } catch (e: FirebaseFirestoreException) {
                alert = if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED)
                    "Your numbers couldn't be changed. They may be locked in, or the round may be final."
                else friendly(e)
            } catch (e: Exception) {
                toast(friendly(e))
            } finally {
                busy = false
            }
        }
        return null
    }

    /** Confirms a member's numbers. Members lock in their own; an admin can lock in for anyone. */
    fun lockIn(pub: Publication, member: Assignment) {
        val by = me ?: return
        if (!pub.isOpen) return
        if (member.uid != by.uid && !by.isAdmin) return
        val msg = if (member.uid == by.uid) "Your numbers are locked in." else "${member.name}'s numbers are locked in."
        run(msg) { it.lockIn(pub, member, by) }
    }

    /** Admin only: lets the member change their numbers again. */
    fun releaseLock(pub: Publication, member: Assignment) {
        val by = me ?: return
        if (!by.isAdmin || !pub.isOpen) return
        run("${member.name} can change their numbers again.") { it.releaseLock(pub, member, by) }
    }

    /** Admin only: locks the round so no one can change it, and publishes the final numbers. */
    fun finalizePublication(pub: Publication) {
        val by = me ?: return
        if (!by.isAdmin || !pub.isOpen) return
        if (!pub.allLockedIn) {
            alert = "Every member has to lock in first (${pub.lockedCount} of ${pub.assignments.size} so far). You can lock in for a member yourself."
            return
        }
        val r = repo ?: return
        viewModelScope.launch {
            busy = true
            try {
                // Final check against everything used before and within this round.
                val keys = pub.assignments.map { NumberGenerator.key(it.numbers) }
                val problems = pub.assignments.filter { a ->
                    val k = NumberGenerator.key(a.numbers)
                    keys.count { it == k } > 1 || NumberGenerator.validate(a.numbers, pub.lotteryDef) != null
                }
                if (problems.isNotEmpty()) {
                    alert = "These members have the same combination as another member: " +
                        problems.joinToString { it.name } + ". Release their lock so they can choose different numbers."
                    return@launch
                }
                // Members may knowingly reuse an older combination; those keys are already reserved.
                val alreadyUsed = r.loadExcludedKeys()
                r.finalizePublication(pub, by, alreadyUsed)
                toast("Locked. The final numbers are published.")
            } catch (e: FirebaseFirestoreException) {
                alert = if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED)
                    "Another round using one of these combinations was finalized at the same moment. Nothing was saved. Please try again."
                else friendly(e)
            } catch (e: Exception) {
                toast(friendly(e))
            } finally {
                busy = false
            }
        }
    }

    /** Admin only: deletes a round for good and releases its combinations. */
    fun deleteRound(pub: Publication) {
        val by = me ?: return
        if (!by.isAdmin) return
        run("Round deleted") { it.deleteRound(pub, publications.value, by); closeIf(Screen.PublicationDetail(pub.id)) }
    }

    fun canSeeMembers(u: AppUser) = u.can(Perms.VIEW_GROUP_MEMBERS)
}
