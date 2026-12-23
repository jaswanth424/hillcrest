package com.lottogroup.app649.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.lottogroup.app649.domain.Lotteries
import com.lottogroup.app649.domain.NumberGenerator

object Roles {
    const val ADMIN = "admin"
    const val TRUSTED = "trusted"
    const val GUEST = "guest"
    val all = listOf(GUEST, TRUSTED, ADMIN)
    fun label(role: String) = when (role) {
        ADMIN -> "Admin"; TRUSTED -> "Trusted user"; else -> "Guest user"
    }
}

object Status {
    const val PENDING = "pending"
    const val APPROVED = "approved"
    const val REJECTED = "rejected"
}

/**
 * Extra permissions an admin can give a trusted user.
 * (Past winning numbers used to be a permission too; every approved user can now see them.)
 */
object Perms {
    const val VIEW_GROUP_MEMBERS = "viewGroupMembers"
    val all = listOf(
        VIEW_GROUP_MEMBERS to "View member list of assigned groups",
    )
}

data class AppUser(
    val uid: String,
    val name: String,
    val email: String,
    val phone: String,
    val role: String,
    val status: String,
    val permissions: Map<String, Boolean>,
    val createdAt: Timestamp?,
    /** The device that signed in last (one active session per user). */
    val sessionId: String = "",
) {
    val isApproved get() = status == Status.APPROVED
    val isAdmin get() = isApproved && role == Roles.ADMIN
    fun can(perm: String) = isAdmin || (role == Roles.TRUSTED && permissions[perm] == true)

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun from(d: DocumentSnapshot) = AppUser(
            uid = d.id,
            name = d.getString("name").orEmpty(),
            email = d.getString("email").orEmpty(),
            phone = d.getString("phone").orEmpty(),
            role = d.getString("role") ?: Roles.GUEST,
            status = d.getString("status") ?: Status.PENDING,
            permissions = (d.get("permissions") as? Map<String, Boolean>).orEmpty(),
            createdAt = d.getTimestamp("createdAt"),
            sessionId = d.getString("sessionId").orEmpty(),
        )
    }
}

data class LottoGroup(
    val id: String,
    val name: String,
    val memberIds: List<String>,
    /** uid -> display name, so members can see names without reading other user profiles. */
    val memberNames: Map<String, String>,
    val createdAt: Timestamp?,
) {
    companion object {
        @Suppress("UNCHECKED_CAST")
        fun from(d: DocumentSnapshot) = LottoGroup(
            id = d.id,
            name = d.getString("name").orEmpty(),
            memberIds = (d.get("memberIds") as? List<String>).orEmpty(),
            memberNames = (d.get("memberNames") as? Map<String, String>).orEmpty(),
            createdAt = d.getTimestamp("createdAt"),
        )
    }
}

data class WinningRecord(
    val id: String,
    /** yyyy-MM-dd */
    val drawDate: String,
    val numbers: List<Int>,
    val bonus: Int,
    /** XXXXXXXX-XX */
    val goldenBall: String,
    /** 7 digits */
    val encore: String,
    /** "649" or "max" (see [Lotteries]); missing on records saved before Lotto Max was added. */
    val lottery: String = Lotteries.L649.id,
    /** Lotto Max only: the MAXMILLIONS sets of that draw, each sorted. */
    val maxMillions: List<List<Int>> = emptyList(),
    /** From the history file that comes with the app, not saved in Firestore. */
    val builtIn: Boolean = false,
) {
    val lotteryDef get() = Lotteries.of(lottery)
    /** Keys of every winning combination of this draw (main numbers and MAXMILLIONS sets). */
    val comboKeys get() = (listOf(numbers) + maxMillions).filter { it.isNotEmpty() }.map(NumberGenerator::key)

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun from(d: DocumentSnapshot) = WinningRecord(
            id = d.id,
            drawDate = d.getString("drawDate").orEmpty(),
            numbers = (d.get("numbers") as? List<Number>).orEmpty().map { it.toInt() }.sorted(),
            bonus = (d.getLong("bonus") ?: 0L).toInt(),
            goldenBall = d.getString("goldenBall").orEmpty(),
            encore = d.getString("encore").orEmpty(),
            lottery = Lotteries.of(d.getString("lottery")).id,
            // Firestore can't nest arrays, so MAXMILLIONS sets are stored as keys like "01-05-...".
            maxMillions = (d.get("maxMillions") as? List<String>).orEmpty().mapNotNull { k ->
                runCatching { NumberGenerator.parseKey(k) }.getOrNull()
            },
        )

        val GOLDEN_BALL = Regex("^\\d{8}-\\d{2}$")
        val ENCORE = Regex("^\\d{7}$")
        val DATE = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    }
}

data class Assignment(
    val uid: String,
    val name: String,
    val numbers: List<Int>,
    /** Numbers the admin generated, kept when the member changes theirs. */
    val originalNumbers: List<Int>,
    val modified: Boolean,
    val modifiedAt: Timestamp?,
    /** How many times the member changed their numbers in this round. */
    val modCount: Int,
    /** The member confirmed these numbers; only an admin can release the lock. */
    val lockedIn: Boolean,
    val lockedAt: Timestamp?,
) {
    fun toMap(): Map<String, Any?> = mapOf(
        "name" to name,
        "numbers" to numbers,
        "originalNumbers" to originalNumbers,
        "modified" to modified,
        "modifiedAt" to modifiedAt,
        "modCount" to modCount,
        "lockedIn" to lockedIn,
        "lockedAt" to lockedAt,
        "comboKey" to com.lottogroup.app649.domain.NumberGenerator.key(numbers),
    )

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun from(uid: String, m: Map<String, Any?>) = Assignment(
            uid = uid,
            name = m["name"] as? String ?: "",
            numbers = (m["numbers"] as? List<Number>).orEmpty().map { it.toInt() },
            originalNumbers = (m["originalNumbers"] as? List<Number>).orEmpty().map { it.toInt() },
            modified = m["modified"] as? Boolean ?: false,
            modifiedAt = m["modifiedAt"] as? Timestamp,
            modCount = (m["modCount"] as? Number)?.toInt() ?: 0,
            lockedIn = m["lockedIn"] as? Boolean ?: false,
            lockedAt = m["lockedAt"] as? Timestamp,
        )
    }
}

object PubStatus {
    /** Sent to members: they may change their numbers and lock them in. */
    const val OPEN = "open"
    /** Locked by the admin and published as final; combinations are reserved forever. */
    const val FINAL = "final"
    /** Publications made before the review round existed; treated as final. */
    const val LEGACY = "published"
}

data class Publication(
    val id: String,
    val groupId: String,
    val groupName: String,
    val createdAt: Timestamp?,
    val adminUid: String,
    val adminName: String,
    val memberIds: List<String>,
    val assignments: List<Assignment>,
    val status: String,
    val finalizedAt: Timestamp?,
    val finalizedByName: String,
    /** "649" or "max"; publications from before Lotto Max was added are Lotto 6/49. */
    val lottery: String = Lotteries.L649.id,
) {
    val lotteryDef get() = Lotteries.of(lottery)
    val isOpen get() = status == PubStatus.OPEN
    val lockedCount get() = assignments.count { it.lockedIn }
    val allLockedIn get() = assignments.isNotEmpty() && assignments.all { it.lockedIn }
    val statusLabel get() = if (isOpen) "Waiting for confirmations ($lockedCount/${assignments.size} locked in)" else "Final"

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun from(d: DocumentSnapshot): Publication {
            val raw = (d.get("assignments") as? Map<String, Map<String, Any?>>).orEmpty()
            return Publication(
                id = d.id,
                groupId = d.getString("groupId").orEmpty(),
                groupName = d.getString("groupName").orEmpty(),
                createdAt = d.getTimestamp("createdAt"),
                adminUid = d.getString("adminUid").orEmpty(),
                adminName = d.getString("adminName").orEmpty(),
                memberIds = (d.get("memberIds") as? List<String>).orEmpty(),
                assignments = raw.map { (uid, m) -> Assignment.from(uid, m) }.sortedBy { it.name.lowercase() },
                status = d.getString("status") ?: PubStatus.LEGACY,
                finalizedAt = d.getTimestamp("finalizedAt"),
                finalizedByName = d.getString("finalizedByName").orEmpty(),
                lottery = Lotteries.of(d.getString("lottery")).id,
            )
        }
    }
}

data class AuditEntry(
    val id: String,
    val action: String,
    val byName: String,
    val at: Timestamp?,
    val details: String,
) {
    companion object {
        fun from(d: DocumentSnapshot) = AuditEntry(
            id = d.id,
            action = d.getString("action").orEmpty(),
            byName = d.getString("byName").orEmpty(),
            at = d.getTimestamp("at"),
            details = d.getString("details").orEmpty(),
        )
    }
}
