package com.lottogroup.app649.push

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.lottogroup.app649.LottoApp
import com.lottogroup.app649.MainActivity
import com.lottogroup.app649.R
import com.lottogroup.app649.data.Publication
import com.lottogroup.app649.domain.PubAlerts

/**
 * Shows a member their own numbers in a notification as soon as this device sees a new round,
 * the final numbers, or a released lock. Fed by the app's live Firestore listener, the background
 * check ([PubCheckWorker]) and, once Cloud Functions are deployed, push messages. Each event is
 * shown once per device (remembered in shared preferences).
 */
object PubNotifier {
    private const val PREFS = "pub_alerts"

    fun toPub(uid: String, p: Publication): PubAlerts.Pub {
        val mine = p.assignments.firstOrNull { it.uid == uid }
        // The label names the lottery: "Hillcrest · Lotto Max".
        return PubAlerts.Pub(p.id, "${p.groupName} · ${p.lotteryDef.name}", if (p.isOpen) "open" else "final", p.adminUid, mine?.numbers, mine?.lockedIn == true)
    }

    @Synchronized
    fun process(context: Context, uid: String, pubs: List<Publication>) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val seenKey = "seen_$uid"
        val firstRun = !prefs.contains(seenKey)
        val seen = prefs.getStringSet(seenKey, emptySet()).orEmpty()
        val (alerts, next) = PubAlerts.decide(uid, pubs.filter { uid in it.memberIds }.map { toPub(uid, it) }, seen, firstRun)
        prefs.edit().putStringSet(seenKey, next).apply()
        alerts.forEach { show(context, it) }
    }

    /** For a push message: show it unless this device already showed the same event. */
    @Synchronized
    fun showOnce(context: Context, uid: String?, alert: PubAlerts.Alert) {
        if (uid != null) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val seenKey = "seen_$uid"
            val seen = prefs.getStringSet(seenKey, emptySet()).orEmpty()
            if (alert.key in seen) return
            prefs.edit().putStringSet(seenKey, seen + alert.key).apply()
        }
        show(context, alert)
    }

    private fun show(context: Context, a: PubAlerts.Alert) {
        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(LottoApp.EXTRA_PUBLICATION_ID, a.publicationId)
        }
        val pi = PendingIntent.getActivity(
            context, a.publicationId.hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, LottoApp.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(a.title)
            .setContentText(a.body.substringBefore('\n'))
            .setStyle(NotificationCompat.BigTextStyle().bigText(a.body))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try {
            // One notification per publication: the final numbers replace the review-round one.
            NotificationManagerCompat.from(context).notify("pub:${a.publicationId}", 0, n)
        } catch (_: SecurityException) {
            // Notification permission not granted.
        }
    }
}
