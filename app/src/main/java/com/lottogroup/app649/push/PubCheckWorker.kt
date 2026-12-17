package com.lottogroup.app649.push

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.lottogroup.app649.data.Publication
import com.lottogroup.app649.domain.SessionRule
import com.google.firebase.firestore.FieldValue
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

/**
 * Background check while the app is closed: about every 15 minutes (Android's minimum; it may wait
 * longer to save battery) it looks for new rounds or final numbers for the signed-in member and
 * shows them in a notification. Works on the free Firebase plan; instant pushes need Cloud Functions.
 */
class PubCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (FirebaseApp.getApps(applicationContext).isEmpty()) return Result.success()
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return Result.success()
        return try {
            // One active session per user: if the account signed in on another device, sign out here.
            val profile = FirebaseFirestore.getInstance().collection("users").document(uid).get().await()
            val local = SessionStore.get(applicationContext, uid)
            if (local != null && SessionRule.decide(local, profile.getString("sessionId"), false) == SessionRule.Action.SIGN_OUT) {
                runCatching {
                    val token = FirebaseMessaging.getInstance().token.await()
                    profile.reference.update("fcmTokens", FieldValue.arrayRemove(token)).await()
                }
                SessionStore.remove(applicationContext, uid)
                SessionStore.markSignedOutElsewhere(applicationContext)
                FirebaseAuth.getInstance().signOut()
                return Result.success()
            }
            val pubs = FirebaseFirestore.getInstance().collection("publications")
                .whereArrayContains("memberIds", uid).get().await()
                .documents.map(Publication::from)
            PubNotifier.process(applicationContext, uid, pubs)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<PubCheckWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("pub-check", ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
