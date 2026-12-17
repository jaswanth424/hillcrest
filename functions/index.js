// Push notifications for Lotto Group 6/49.
// Requires the Firebase "Blaze" plan (pay-as-you-go; these small functions stay within the free quota).
//
// The triggers fire only AFTER a publication document has been saved in Firestore, which satisfies
// "every publication must be saved in Firestore before notifications are sent".
// Only the tokens of the publication's members are used, so users outside the group get nothing.
const { onDocumentCreated, onDocumentUpdated } = require("firebase-functions/v2/firestore");
const admin = require("firebase-admin");

admin.initializeApp();
const db = admin.firestore();

async function tokensFor(uids) {
  const tokens = new Map(); // token -> uid
  for (let i = 0; i < uids.length; i += 30) {
    const refs = uids.slice(i, i + 30).map((u) => db.collection("users").doc(u));
    const snaps = await db.getAll(...refs);
    for (const s of snaps) {
      if (!s.exists || s.get("status") !== "approved") continue;
      for (const t of s.get("fcmTokens") || []) tokens.set(t, s.id);
    }
  }
  return tokens;
}

// Texts match PubAlerts.kt / pubalerts.js, so the app shows the same notification whether the push
// or its own check sees the event first (it keeps one per publication and event).
const two = (n) => String(n).padStart(2, "0");
const numbersText = (n) => [...n].sort((a, b) => a - b).map(two).join(" ");
const PUSH_TTL_MS = 3 * 24 * 60 * 60 * 1000; // 3 days
const ALERTS = {
  open: (g, n) => [`Your numbers for ${g}`, `${numbersText(n)}\nReview them, change them if you like, then lock them in.`],
  final: (g, n) => [`Final numbers for ${g}`, `Your final numbers: ${numbersText(n)}`],
  released: (g, n) => [`${g}: you can change your numbers again`, `Your numbers: ${numbersText(n)}\nChange them if you like, then lock them in again.`],
};

// One message per member, carrying that member's own numbers. Data-only + high priority, so the
// Android app's LottoMessagingService receives it even in the background and shows it once.
async function sendNumbers(pubId, pub, uids, kind) {
  const targets = uids.filter((u) => u !== pub.adminUid);
  const tokenMap = await tokensFor(targets);
  const messages = [];
  for (const [token, uid] of tokenMap) {
    const a = (pub.assignments || {})[uid];
    if (!a || !Array.isArray(a.numbers)) continue;
    // The label names the lottery, like the apps: "Hillcrest · Lotto Max" (missing = Lotto 6/49).
    const lottery = pub.lottery === "max" ? "Lotto Max" : "Lotto 6/49";
    const [title, body] = ALERTS[kind](`${pub.groupName} · ${lottery}`, a.numbers);
    messages.push({
      token,
      data: { publicationId: pubId, alertKey: `${pubId}|${kind}`, title, body },
      // Firebase keeps an undelivered push (phone off or offline) for up to 28 days by default;
      // drop it after 3 days instead. Nothing else about notifications is stored in Firebase.
      android: { priority: "high", ttl: PUSH_TTL_MS },
    });
  }
  for (let i = 0; i < messages.length; i += 500) {
    const batch = messages.slice(i, i + 500);
    const res = await admin.messaging().sendEach(batch);
    // Remove tokens of uninstalled apps.
    const cleanup = [];
    res.responses.forEach((r, idx) => {
      const code = r.error && r.error.code;
      if (code === "messaging/registration-token-not-registered" || code === "messaging/invalid-registration-token") {
        const t = batch[idx].token;
        cleanup.push(db.collection("users").doc(tokenMap.get(t))
          .update({ fcmTokens: admin.firestore.FieldValue.arrayRemove(t) }));
      }
    });
    await Promise.all(cleanup);
  }
}

// The admin sent a round for review: every member gets their numbers.
exports.notifyPublication = onDocumentCreated("publications/{pubId}", async (event) => {
  const d = event.data && event.data.data();
  if (!d) return;
  await sendNumbers(event.params.pubId, d, d.memberIds || [], d.status === "open" ? "open" : "final");
});

// Final numbers published (the admin locked the round), or a member's lock was released.
exports.notifyPublicationUpdate = onDocumentUpdated("publications/{pubId}", async (event) => {
  const before = event.data.before.data();
  const after = event.data.after.data();
  if (before.status !== "final" && after.status === "final") {
    await sendNumbers(event.params.pubId, after, after.memberIds || [], "final");
    return;
  }
  const a = after.assignments || {};
  const b = before.assignments || {};
  const released = Object.keys(a).filter((uid) => b[uid] && b[uid].lockedIn && !a[uid].lockedIn);
  if (released.length) await sendNumbers(event.params.pubId, after, released, "released");
});

// When an admin removes a user permanently, also delete their sign-in account.
// (Without this function the removedUsers record still blocks them from using the app.)
exports.deleteRemovedUserAccount = onDocumentCreated("removedUsers/{uid}", async (event) => {
  try {
    await admin.auth().deleteUser(event.params.uid);
  } catch (e) {
    if (e.code !== "auth/user-not-found") throw e;
  }
});
