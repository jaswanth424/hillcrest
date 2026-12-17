// One active session per user. Each sign-in stores a new session ID on the user's profile; a device
// whose own ID no longer matches signs itself out. Same rule as domain/SessionRule.kt.
//   "claim"   this device has no session yet (fresh sign-in or first run): store a new ID.
//   "signOut" the account signed in on another device since.
//   "ok"      this device is the active session (or its claim is still being saved).
export function sessionAction(localId, profileId, claimPending) {
  if (claimPending) return "ok";
  if (!localId) return "claim";
  if (!profileId) return "claim";
  return profileId === localId ? "ok" : "signOut";
}
