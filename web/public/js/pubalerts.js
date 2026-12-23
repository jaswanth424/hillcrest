// Decides which "your numbers" notifications a member should get.
// Same rules as app/src/main/java/com/lottogroup/app649/domain/PubAlerts.kt and functions/index.js.
//
// Events, each shown once (remembered by key in `seen`):
//   "<id>|open"     a round was sent for review: shows the member's numbers.
//   "<id>|final"    the admin locked and published the final numbers.
//   "<id>|released" the admin released the member's lock (tracked with "<id>|locked").
// The admin who sent the round gets nothing for it. On the very first check on a device (firstRun)
// only open rounds the member hasn't locked in yet are shown; older events are just remembered.
// Lotto Max rounds used to be skipped, so the first check that includes them treats them the same way
// (MAX_READY in `seen` marks it done).
import { LOTTERIES, LMAX } from "./lotteries.js?v=23";

const MAX_READY = "max|ready";
const SIZES = LOTTERIES.map((l) => l.pick);

export const numbersText = (n) => [...n].sort((a, b) => a - b).map((x) => String(x).padStart(2, "0")).join(" ");

export const openAlert = (id, group, n) => ({
  key: `${id}|open`, publicationId: id, title: `Your numbers for ${group}`,
  body: `${numbersText(n)}\nReview them, change them if you like, then lock them in.`,
});
export const finalAlert = (id, group, n) => ({
  key: `${id}|final`, publicationId: id, title: `Final numbers for ${group}`,
  body: `Your final numbers: ${numbersText(n)}`,
});
export const releasedAlert = (id, group, n) => ({
  key: `${id}|released`, publicationId: id, title: `${group}: you can change your numbers again`,
  body: `Your numbers: ${numbersText(n)}\nChange them if you like, then lock them in again.`,
});

/** pubs: [{id, groupName, status, adminUid, myNumbers|null, myLockedIn}] → {alerts, seen} */
export function decideAlerts(uid, pubs, seen, firstRun) {
  const out = [], next = new Set(seen);
  if (pubs.length) next.add(MAX_READY);
  for (const p of pubs) {
    const n = p.myNumbers;
    if (!Array.isArray(n) || !SIZES.includes(n.length) || p.adminUid === uid) continue;
    const catchUp = firstRun || (n.length === LMAX.pick && !seen.has(MAX_READY));
    const isOpen = p.status === "open";
    const events = [];
    if (isOpen) {
      events.push(openAlert(p.id, p.groupName, n));
      const lockKey = `${p.id}|locked`;
      if (p.myLockedIn) { next.add(lockKey); next.delete(`${p.id}|released`); }
      else if (next.has(lockKey)) { next.delete(lockKey); events.push(releasedAlert(p.id, p.groupName, n)); }
    } else {
      events.push(finalAlert(p.id, p.groupName, n));
    }
    for (const e of events) {
      if (next.has(e.key)) continue;
      next.add(e.key);
      if (!catchUp || (e.key.endsWith("|open") && !p.myLockedIn)) out.push(e);
    }
    if (!isOpen) next.add(`${p.id}|open`);
  }
  return { alerts: out, seen: next };
}
