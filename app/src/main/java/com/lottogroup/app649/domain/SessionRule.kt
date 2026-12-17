package com.lottogroup.app649.domain

/**
 * One active session per user. Each sign-in stores a new session ID on the user's profile; a device
 * whose own ID no longer matches signs itself out. Same rule as web/public/js/session.js.
 */
object SessionRule {
    enum class Action {
        /** This device has no session yet (fresh sign-in or first run): store a new ID. */
        CLAIM,
        /** The account signed in on another device since. */
        SIGN_OUT,
        /** This device is the active session (or its claim is still being saved). */
        OK,
    }

    fun decide(localId: String?, profileId: String?, claimPending: Boolean): Action = when {
        claimPending -> Action.OK
        localId.isNullOrEmpty() -> Action.CLAIM
        profileId.isNullOrEmpty() -> Action.CLAIM
        profileId == localId -> Action.OK
        else -> Action.SIGN_OUT
    }
}
