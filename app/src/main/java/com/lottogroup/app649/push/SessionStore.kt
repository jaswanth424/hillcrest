package com.lottogroup.app649.push

import android.content.Context

/** This device's session ID per user (one active session per user; see domain/SessionRule.kt). */
object SessionStore {
    private const val PREFS = "session"
    private const val ELSEWHERE = "signed_out_elsewhere"
    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(c: Context, uid: String): String? = prefs(c).getString("id_$uid", null)
    fun set(c: Context, uid: String, id: String) = prefs(c).edit().putString("id_$uid", id).apply()
    fun remove(c: Context, uid: String) = prefs(c).edit().remove("id_$uid").apply()
    fun clearAll(c: Context) = prefs(c).edit().clear().apply()

    /** Remembered when the background check signs this device out, so the app can explain why. */
    fun markSignedOutElsewhere(c: Context) = prefs(c).edit().putBoolean(ELSEWHERE, true).apply()
    fun takeSignedOutElsewhere(c: Context): Boolean {
        val v = prefs(c).getBoolean(ELSEWHERE, false)
        if (v) prefs(c).edit().remove(ELSEWHERE).apply()
        return v
    }
}
