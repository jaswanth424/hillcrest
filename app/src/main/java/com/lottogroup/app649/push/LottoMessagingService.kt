package com.lottogroup.app649.push

import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.lottogroup.app649.LottoApp
import com.lottogroup.app649.MainActivity
import com.lottogroup.app649.R
import com.lottogroup.app649.domain.PubAlerts

/**
 * Push messages from functions/index.js are data-only (high priority), so they reach this service
 * even when the app is in the background, and each member's message carries their own numbers.
 */
class LottoMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        FirebaseFirestore.getInstance().collection("users").document(uid)
            .update("fcmTokens", FieldValue.arrayUnion(token))
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val pubId = message.data[LottoApp.EXTRA_PUBLICATION_ID]
        val title = message.notification?.title ?: message.data["title"] ?: "New lottery numbers"
        val body = message.notification?.body ?: message.data["body"] ?: "New combinations were published for your group."
        val key = message.data["alertKey"]
        if (pubId != null && key != null) {
            // Data message from functions/index.js with this member's numbers. Shown once per device,
            // whether the push or the app's own check sees the event first.
            PubNotifier.showOnce(this, FirebaseAuth.getInstance().currentUser?.uid, PubAlerts.Alert(key, pubId, title, body))
            return
        }

        val open = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(LottoApp.EXTRA_PUBLICATION_ID, pubId)
        }
        val pi = PendingIntent.getActivity(
            this, (pubId ?: "").hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, LottoApp.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try {
            NotificationManagerCompat.from(this).notify((pubId ?: title).hashCode(), n)
        } catch (_: SecurityException) {
            // Notification permission not granted.
        }
    }
}
