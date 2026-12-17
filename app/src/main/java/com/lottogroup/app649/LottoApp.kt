package com.lottogroup.app649

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.lottogroup.app649.push.PubCheckWorker

class LottoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.USE_EMULATOR) {
            // "demo" build: the local Firebase emulators on the PC (tools/demo/run.mjs), seen from the Android emulator.
            FirebaseAuth.getInstance().useEmulator("10.0.2.2", 9099)
            FirebaseFirestore.getInstance().useEmulator("10.0.2.2", 8080)
        }
        val channel = NotificationChannel(
            CHANNEL_ID, "Your lottery numbers", NotificationManager.IMPORTANCE_HIGH
        ).apply { description = "Shows your numbers when the admin sends a round or publishes the final numbers" }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        PubCheckWorker.schedule(this)
    }

    companion object {
        const val CHANNEL_ID = "lotto_publications"
        const val EXTRA_PUBLICATION_ID = "publicationId"
    }
}
