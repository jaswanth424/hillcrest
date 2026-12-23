// Lotto Group 6/49 — web app (Lotto 6/49 and Lotto Max). Same Firebase project, data model and security rules as the Android app.
import { initializeApp } from "https://www.gstatic.com/firebasejs/12.6.0/firebase-app.js";
import {
  getAuth, connectAuthEmulator, onAuthStateChanged, signInWithEmailAndPassword, createUserWithEmailAndPassword,
  sendPasswordResetEmail, signOut, deleteUser,
} from "https://www.gstatic.com/firebasejs/12.6.0/firebase-auth.js";
import {
  getFirestore, connectFirestoreEmulator, doc, collection, onSnapshot, query, where, orderBy, limit, writeBatch,
  serverTimestamp, arrayRemove, deleteField, getDocs, getDoc, setDoc, updateDoc, Timestamp,
} from "https://www.gstatic.com/firebasejs/12.6.0/firebase-firestore.js";
import { firebaseConfig, ADMIN_EMAIL } from "./config.js?v=23";
import { parseDrawText } from "./drawparser.js?v=23";
import { parseDrawCsv, splitNewDraws, csvColumns } from "./drawcsv.js?v=23";
import { L649, LOTTERIES, lotteryOf } from "./lotteries.js?v=23";
import { decideAlerts } from "./pubalerts.js?v=23";
import { torontoDay, nextDrawDate, matched } from "./drawmatch.js?v=23";
import { sessionAction } from "./session.js?v=23";
import { initSplit } from "./split.js?v=23";
import { LOTTERY_PLAYERS, SPLIT_PLAYERS, BENCH } from "./court.js?v=23";
import { generate, combosToRelease, comboKey, parseKey, validate, sortNums, NotEnoughCombinationsError } from "./generator.js?v=23";

// tools/demo/run.mjs sets LOTTO_DEMO to run against the local Firebase emulators instead of the live project.
const demo = ["localhost", "127.0.0.1"].includes(location.hostname) ? globalThis.LOTTO_DEMO : null;
const fbApp = initializeApp(demo ? demo.config : firebaseConfig);
const auth = getAuth(fbApp);
const db = getFirestore(fbApp);
if (demo) {
  connectAuthEmulator(auth, demo.authUrl, { disableWarnings: true });
  connectFirestoreEmulator(db, demo.host, demo.firestorePort);
}

// A browser can still hold an index.html from before SplitBill: add what that page lacks.
if (!document.querySelector('link[href^="split.css"]')) {
  document.head.append(Object.assign(document.createElement("link"), { rel: "stylesheet", href: "split.css?v=23" }));
}

// "Skip to content" link, first thing a keyboard user reaches (made here so an older cached index.html gets it too).
if (!document.getElementById("skipLink")) {
  const skip = Object.assign(document.createElement("a"), { id: "skipLink", className: "skip", href: "#", textContent: "Skip to content" });
  skip.onclick = (e) => { e.preventDefault(); focusPage(); };
  document.body.prepend(skip);
}

const ROLES = { admin: "Admin", trusted: "Trusted user", guest: "Guest user" };
// Past winning numbers used to be a permission too; every approved user can now see them.
const PERMS = [
  ["viewGroupMembers", "View member list of assigned groups"],
];

// ---------------------------------------------------------------- state
const S = {
  session: "loading", // loading | error | signedOut | missing | removed | ready
  me: null,
  users: [], groups: [], pubs: [], winning: [], audit: [],
  draftLottery: L649, // the lottery the admin is generating numbers for
  draft: null, draftGroupId: null,
  busy: 0,
};
let roleUnsubs = [];
let meUnsub = null;
let accessKey = null;

// ---------------------------------------------------------------- helpers
const $ = (sel) => document.querySelector(sel);
const esc = (v) => String(v ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const two = (n) => String(n).padStart(2, "0");
const toDate = (ts) => (ts && typeof ts.toDate === "function" ? ts.toDate() : null);
const fmt = (ts) => {
  const d = toDate(ts);
  if (!d) return "—";
  return `${d.getFullYear()}-${two(d.getMonth() + 1)}-${two(d.getDate())} ${two(d.getHours())}:${two(d.getMinutes())}`;
};
const cap = (s) => (s ? s[0].toUpperCase() + s.slice(1) : s);
const byName = (a, b) => (a.name || "").toLowerCase().localeCompare((b.name || "").toLowerCase());
const newestFirst = (a, b) => (toDate(b.createdAt)?.getTime() ?? Infinity) - (toDate(a.createdAt)?.getTime() ?? Infinity);

const isApproved = (u) => u && u.status === "approved";
const isAdmin = (u) => isApproved(u) && u.role === "admin";
const can = (u, perm) => isAdmin(u) || (u && u.role === "trusted" && u.permissions?.[perm] === true);

function toast(msg) {
  const el = document.createElement("div");
  el.className = "toast";
  el.textContent = msg;
  $("#toasts").appendChild(el);
  setTimeout(() => el.remove(), 4500);
}

function friendly(e) {
  const code = e?.code || "";
  if (code === "permission-denied") return "Not allowed: you don't have permission for this action.";
  if (code === "unavailable") return "You appear to be offline. Try again.";
  if (code === "auth/invalid-credential" || code === "auth/wrong-password" || code === "auth/user-not-found") return "Wrong e-mail or password.";
  if (code === "auth/email-already-in-use") return "That e-mail is already registered. Sign in instead.";
  if (code === "auth/weak-password") return "Password must be at least 6 characters.";
  if (code === "auth/invalid-email") return "Enter a valid e-mail.";
  if (code === "auth/too-many-requests") return "Too many attempts. Wait a moment and try again.";
  return e?.message || String(e);
}

function setBusy(delta) {
  S.busy = Math.max(0, S.busy + delta);
  $("#progress").hidden = S.busy === 0;
  document.querySelectorAll("[data-busy-disable]").forEach((b) => (b.disabled = S.busy > 0));
}

async function run(fn, success) {
  setBusy(1);
  try {
    const r = await fn();
    if (success) toast(success);
    return r;
  } catch (e) {
    console.error(e);
    toast(friendly(e));
    return undefined;
  } finally {
    setBusy(-1);
  }
}

// The page behind an open dialog: made inert so Tab and screen readers stay inside the dialog.
const behindModal = () => ["header.topbar", "#courtBanner", "#progress", "#main", "#toasts", "#skipLink"].map((q) => $(q)).filter(Boolean);
const FOCUSABLE = 'button:not([disabled]), [href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';
let modalReturn = null; // where focus goes back to when the dialog closes

function modal({ title, body, ok = "OK", cancel = "Cancel", onOk, wide }) {
  const root = $("#modalRoot");
  const wasOpen = !!root.firstChild;
  if (!wasOpen) modalReturn = document.activeElement;
  root.innerHTML = `<div class="modal-back"><div class="modal" role="dialog" aria-modal="true" aria-labelledby="modalTitle"${wide ? ' style="max-width:460px"' : ""}>
    <h3 id="modalTitle">${esc(title)}</h3><div class="modal-body">${body}</div>
    <div class="actions">${cancel ? `<button class="btn link" data-m="cancel">${esc(cancel)}</button>` : ""}
    <button class="btn" data-m="ok">${esc(ok)}</button></div></div></div>`;
  behindModal().forEach((el) => (el.inert = true));
  const box = root.querySelector(".modal");
  const close = () => {
    if (!box.isConnected) return; // already replaced by another dialog
    root.innerHTML = "";
    behindModal().forEach((el) => (el.inert = false));
    const back = modalReturn;
    modalReturn = null;
    // The control that opened it may have been redrawn meanwhile: then go to the page heading.
    if (back?.isConnected && back !== document.body) back.focus();
    else focusPage();
  };
  root.querySelector('[data-m="ok"]').onclick = async () => {
    const keep = onOk ? await onOk(root) : false;
    if (!keep) close();
  };
  const c = root.querySelector('[data-m="cancel"]');
  if (c) c.onclick = close;
  box.addEventListener("keydown", (e) => {
    if (e.key === "Escape") { e.preventDefault(); close(); return; }
    if (e.key !== "Tab") return;
    const items = [...box.querySelectorAll(FOCUSABLE)].filter((el) => el.offsetParent !== null);
    if (!items.length) return;
    const first = items[0], last = items[items.length - 1];
    if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus(); }
    else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus(); }
  });
  // Start on the first field or button of the dialog's own content, else on Cancel/OK.
  (box.querySelector(`.modal-body :is(input, select, textarea)`) || box.querySelector('.modal-body button.on, .modal-body button') || c || box.querySelector('[data-m="ok"]')).focus();
  return root;
}
const alertBox = (msg) => modal({ title: "Attention", body: `<p>${esc(msg)}</p>`, cancel: null });

const balls = (nums, cls = "", r = null) => `<div class="balls">${sortNums(nums).map((n) => `<span ${ballLook(n, r, `ball ${cls}`)}>${two(n)}</span>`).join("")}</div>`;

/** Grid of 1..lottery.max (49 for 6/49, 52 for Lotto Max), 7 per row. */
function pickerHtml(id, selected, lottery = L649) {
  let h = `<div class="picker" data-picker="${id}" role="group" aria-label="Numbers 1 to ${lottery.max}, choose ${lottery.pick}">`;
  for (let n = 1; n <= lottery.max; n++) h += `<button type="button" data-n="${n}" class="${selected.has(n) ? "on" : ""}" aria-pressed="${selected.has(n)}">${two(n)}</button>`;
  return h + `</div><div class="small muted" data-picker-count="${id}" aria-live="polite">${selected.size} of ${lottery.pick} selected</div>`;
}
/** Wires a number picker; `selected` is a Set that is updated in place. */
function bindPicker(container, id, selected, onChange, pick = 6) {
  const grid = container.querySelector(`[data-picker="${id}"]`);
  const count = container.querySelector(`[data-picker-count="${id}"]`);
  grid.addEventListener("click", (ev) => {
    const b = ev.target.closest("button[data-n]");
    if (!b) return;
    const n = Number(b.dataset.n);
    if (selected.has(n)) selected.delete(n);
    else if (selected.size < pick) selected.add(n);
    b.classList.toggle("on", selected.has(n));
    b.setAttribute("aria-pressed", String(selected.has(n)));
    count.textContent = `${selected.size} of ${pick} selected`;
    onChange?.();
  });
}

// ---------------------------------------------------------------- data
const fromUser = (d) => ({ uid: d.id, permissions: {}, ...d.data({ serverTimestamps: "estimate" }) });
const fromDoc = (d) => ({ id: d.id, ...d.data({ serverTimestamps: "estimate" }) });
const fromPub = (d) => {
  const x = fromDoc(d);
  const a = x.assignments || {};
  x.assignmentList = Object.entries(a).map(([uid, v]) => ({ uid, ...v })).sort(byName);
  x.isOpen = x.status === "open";
  x.lottery = lotteryOf(x.lottery); // publications from before Lotto Max are Lotto 6/49
  x.lockedCount = x.assignmentList.filter((m) => m.lockedIn).length;
  x.allLockedIn = x.assignmentList.length > 0 && x.lockedCount === x.assignmentList.length;
  x.statusLabel = x.isOpen ? `Waiting for confirmations (${x.lockedCount}/${x.assignmentList.length} locked in)` : "Final";
  return x;
};
/** Winning draw: lottery object, MAXMILLIONS sets (stored as keys) and every winning combination key. */
const fromWinning = (d) => {
  const x = fromDoc(d);
  x.lottery = lotteryOf(x.lottery);
  x.maxMillionsSets = (x.maxMillions || []).map(parseKey);
  x.comboKeys = [x.numbers, ...x.maxMillionsSets].filter((n) => Array.isArray(n) && n.length).map(comboKey);
  return x;
};

// Every Lotto 6/49 draw since 1982 comes with the site as one file, so it costs no Firestore reads.
// A draw the admin saved in Firestore replaces the built-in one of the same date.
let savedWinning = [], oldDraws = [], oldDrawsLoad = null;
function loadOldDraws() {
  oldDrawsLoad ??= (async () => {
    const res = await fetch("data/lotto649-history.csv?v=23");
    const { draws } = parseDrawCsv(res.ok ? await res.text() : "", L649);
    if (draws.length < 4000) throw new Error("The list of past draws couldn't be loaded. Check your connection and try again.");
    oldDraws = draws.map((d) => ({ ...d, id: `old-${d.drawDate}`, builtIn: true, lottery: L649, maxMillionsSets: [], comboKeys: [comboKey(d.numbers)] }));
    mergeWinning();
    scheduleRender();
    return oldDraws;
  })().catch((e) => { oldDrawsLoad = null; throw e; }); // the next use tries again
  return oldDrawsLoad;
}
function mergeWinning() {
  const old = splitNewDraws(oldDraws, savedWinning.filter((w) => w.lottery.id === L649.id).map((w) => w.drawDate)).toAdd;
  S.winning = [...savedWinning, ...old].sort((a, b) => (b.drawDate || "").localeCompare(a.drawDate || ""));
}

function listen(q, map, key, sort) {
  return onSnapshot(q, (snap) => {
    let list = snap.docs.map(map);
    if (sort) list.sort(sort);
    if (key === "winning") { savedWinning = list; mergeWinning(); } else S[key] = list;
    if (key === "pubs") checkPubAlerts(list);
    if (key === "users") splitBill.onUsers(list);
    scheduleRender();
  }, (e) => { console.error(e); toast(friendly(e)); if (key === "winning") { savedWinning = []; mergeWinning(); } else S[key] = []; scheduleRender(); });
}

// ---------------------------------------------------------------- "your numbers" notifications
// While the site is open (any tab), a member gets a browser notification with their own numbers
// when a round is sent, the final numbers are published, or their lock is released.
let swReg = null;
if ("serviceWorker" in navigator) {
  navigator.serviceWorker.register("sw.js").then((r) => { swReg = r; }).catch((e) => console.warn("Service worker:", e));
}
const notifySupported = () => "Notification" in window;

function checkPubAlerts(pubs) {
  const me = S.me;
  if (!me) return;
  const storeKey = `pubAlerts_${me.uid}`;
  let seen = null;
  try { seen = JSON.parse(localStorage.getItem(storeKey) || "null"); } catch { seen = null; }
  const firstRun = !Array.isArray(seen);
  const mine = pubs.filter((p) => (p.memberIds || []).includes(me.uid)).map((p) => {
    const a = (p.assignments || {})[me.uid];
    // The label names the lottery: "Hillcrest · Lotto Max".
    return { id: p.id, groupName: `${p.groupName} · ${p.lottery.name}`, status: p.isOpen ? "open" : "final", adminUid: p.adminUid, myNumbers: a ? a.numbers : null, myLockedIn: !!(a && a.lockedIn) };
  });
  const { alerts, seen: next } = decideAlerts(me.uid, mine, new Set(seen || []), firstRun);
  try { localStorage.setItem(storeKey, JSON.stringify([...next])); } catch { /* private mode */ }
  alerts.forEach(showPubAlert);
}

async function showPubAlert(a) {
  toast(`${a.title}: ${a.body.split("\n")[0]}`);
  if (!notifySupported() || Notification.permission !== "granted") return;
  const opts = { body: a.body, tag: `pub:${a.publicationId}`, data: { publicationId: a.publicationId } };
  try {
    const reg = swReg || (navigator.serviceWorker && await navigator.serviceWorker.getRegistration());
    if (reg) { await reg.showNotification(a.title, opts); return; }
    const n = new Notification(a.title, opts);
    n.onclick = () => { window.focus(); go(`pub/${a.publicationId}`); n.close(); };
  } catch (e) { console.warn("Notification:", e); }
}

function notifyCardHtml() {
  if (!notifySupported() || Notification.permission === "granted") return "";
  if (Notification.permission === "denied") {
    return `<div class="card"><h3>Notifications are blocked</h3><p class="muted small">To see your numbers in a notification when they are sent, allow notifications for this site in your browser settings.</p></div>`;
  }
  return `<div class="card"><h3>Get your numbers in a notification</h3>
    <p class="muted small">When the admin sends your numbers or publishes the final numbers, this browser shows them in a notification while the site is open (a tab in the background is enough). The Android app also notifies you when it's closed.</p>
    <button class="btn secondary" id="notifyOn">Turn on notifications</button></div>`;
}

function stopRoleListeners() {
  roleUnsubs.forEach((u) => u());
  roleUnsubs = [];
  splitBill.stop();
  S.users = []; S.groups = []; S.pubs = []; S.winning = []; S.audit = [];
  savedWinning = [];
}

function startRoleListeners(me) {
  stopRoleListeners();
  splitBill.start(me);
  const winQ = collection(db, "winningNumbers");
  roleUnsubs.push(listen(winQ, fromWinning, "winning"));
  loadOldDraws().catch((e) => console.warn("Past draws:", e));
  if (me.role === "admin") {
    roleUnsubs.push(listen(collection(db, "users"), fromUser, "users", byName));
    roleUnsubs.push(listen(collection(db, "groups"), fromDoc, "groups", byName));
    roleUnsubs.push(listen(collection(db, "publications"), fromPub, "pubs", newestFirst));
    roleUnsubs.push(listen(query(collection(db, "auditLog"), orderBy("at", "desc"), limit(300)), fromDoc, "audit"));
  } else {
    roleUnsubs.push(listen(query(collection(db, "groups"), where("memberIds", "array-contains", me.uid)), fromDoc, "groups", byName));
    roleUnsubs.push(listen(query(collection(db, "publications"), where("memberIds", "array-contains", me.uid)), fromPub, "pubs", newestFirst));
  }
}

// ---------------------------------------------------------------- one active session per user
// Each sign-in stores a new session ID on the profile; this browser signs out when it no longer matches.
const sessionKey = (uid) => `session_${uid}`;
let claimPending = false;
let sessionCheckOff = false; // set if the claim can't be saved, so nobody gets locked out
let signedOutElsewhere = false;

function clearLocalSessions() {
  try { Object.keys(localStorage).filter((k) => k.startsWith("session_")).forEach((k) => localStorage.removeItem(k)); } catch { /* private mode */ }
}

function checkSession(uid, profile) {
  if (sessionCheckOff) return true;
  let local = null;
  try { local = localStorage.getItem(sessionKey(uid)); } catch { /* private mode */ }
  const action = sessionAction(local, profile.sessionId, claimPending);
  if (action === "claim") {
    const id = (crypto.randomUUID ? crypto.randomUUID() : String(Math.random()).slice(2) + Date.now());
    try { localStorage.setItem(sessionKey(uid), id); } catch { sessionCheckOff = true; return true; }
    claimPending = true;
    updateDoc(doc(db, "users", uid), { sessionId: id, sessionAt: serverTimestamp(), sessionDevice: "Web" })
      .catch((e) => { console.warn("Session:", e); sessionCheckOff = true; try { localStorage.removeItem(sessionKey(uid)); } catch { /* ignore */ } })
      .finally(() => { claimPending = false; });
    return true;
  }
  if (action === "signOut") {
    try { localStorage.removeItem(sessionKey(uid)); } catch { /* ignore */ }
    signedOutElsewhere = true;
    signOut(auth);
    return false;
  }
  return true;
}

function userSignOut() {
  const uid = auth.currentUser && auth.currentUser.uid;
  if (uid) { try { localStorage.removeItem(sessionKey(uid)); } catch { /* ignore */ } }
  signOut(auth);
}

onAuthStateChanged(auth, (user) => {
  if (meUnsub) { meUnsub(); meUnsub = null; }
  if (!user) {
    stopRoleListeners();
    accessKey = null;
    S.session = "signedOut"; S.me = null; S.draft = null;
    rememberJoinLink();
    if (location.hash && location.hash !== "#/") location.hash = "#/";
    render();
    return;
  }
  S.session = "loading";
  render();
  meUnsub = onSnapshot(doc(db, "users", user.uid), (snap) => {
    if (!snap.exists()) {
      S.me = null;
      getDoc(doc(db, "removedUsers", user.uid))
        .then((r) => { S.session = r.exists() ? "removed" : "missing"; render(); })
        .catch(() => { S.session = "missing"; render(); });
      return;
    }
    S.me = fromUser(snap);
    if (!checkSession(user.uid, S.me)) return;
    S.session = "ready";
    const key = isApproved(S.me) ? `${S.me.uid}:${S.me.role}` : null;
    if (key !== accessKey) {
      accessKey = key;
      if (key) { startRoleListeners(S.me); openRememberedJoin(); } else { rememberJoinLink(); stopRoleListeners(); }
    }
    scheduleRender();
  }, (e) => { console.error(e); S.loadError = friendly(e); S.session = "error"; render(); });
});

const auditDoc = (action, details) => ({
  action, byUid: S.me.uid, byName: S.me.name, at: serverTimestamp(), details,
});

// ---------------------------------------------------------------- actions
/** A winning draw as stored in Firestore (MAXMILLIONS sets as keys: Firestore can't nest arrays). */
function winningData(r) {
  return {
    lottery: r.lottery.id, drawDate: r.drawDate, numbers: sortNums(r.numbers), comboKey: comboKey(r.numbers),
    bonus: r.bonus, goldenBall: r.goldenBall || "", encore: r.encore || "",
    maxMillions: (r.maxMillions || []).map(comboKey), updatedAt: serverTimestamp(),
  };
}

const A = {
  async register(name, email, phone, password) {
    const cred = await createUserWithEmailAndPassword(auth, email.trim(), password);
    const boot = email.trim().toLowerCase() === ADMIN_EMAIL.toLowerCase();
    try {
      await setDoc(doc(db, "users", cred.user.uid), {
        name: name.trim(), email: email.trim().toLowerCase(), phone: phone.trim(),
        role: boot ? "admin" : "guest", status: boot ? "approved" : "pending",
        permissions: {}, fcmTokens: [], createdAt: serverTimestamp(),
      });
    } catch (e) {
      try { await deleteUser(cred.user); } catch { /* ignore */ }
      await signOut(auth);
      throw e;
    }
  },

  async setStatus(u, status) {
    const b = writeBatch(db);
    b.update(doc(db, "users", u.uid), { status });
    if (status !== "approved") {
      S.groups.filter((g) => (g.memberIds || []).includes(u.uid)).forEach((g) => {
        b.update(doc(db, "groups", g.id), { memberIds: arrayRemove(u.uid), [`memberNames.${u.uid}`]: deleteField() });
      });
    }
    b.set(doc(collection(db, "auditLog")), auditDoc(status === "approved" ? "USER_APPROVED" : "USER_REJECTED", `${u.name} <${u.email}>`));
    await b.commit();
  },

  /** Removes a revoked user for good; past publications keep their numbers. */
  async deleteUser(u) {
    const b = writeBatch(db);
    b.set(doc(db, "removedUsers", u.uid), {
      name: u.name, email: u.email, removedAt: serverTimestamp(), removedByUid: S.me.uid, removedByName: S.me.name,
    });
    S.groups.filter((g) => (g.memberIds || []).includes(u.uid)).forEach((g) => {
      b.update(doc(db, "groups", g.id), { memberIds: arrayRemove(u.uid), [`memberNames.${u.uid}`]: deleteField() });
    });
    b.delete(doc(db, "users", u.uid));
    b.set(doc(collection(db, "auditLog")), auditDoc("USER_DELETED", `${u.name} <${u.email}> removed permanently`));
    await b.commit();
  },

  async setRole(u, role) {
    const b = writeBatch(db);
    b.update(doc(db, "users", u.uid), { role });
    b.set(doc(collection(db, "auditLog")), auditDoc("ROLE_CHANGED", `${u.name}: ${ROLES[u.role]} → ${ROLES[role]}`));
    await b.commit();
  },

  async setPermission(u, perm, on) {
    await setDoc(doc(db, "users", u.uid), { permissions: { [perm]: on } }, { merge: true });
  },

  async saveGroup(id, name, memberIds) {
    const members = S.users.filter((u) => memberIds.has(u.uid) && isApproved(u));
    const data = {
      name: name.trim(),
      memberIds: members.map((u) => u.uid),
      memberNames: Object.fromEntries(members.map((u) => [u.uid, u.name])),
    };
    const b = writeBatch(db);
    if (!id) {
      b.set(doc(collection(db, "groups")), { ...data, createdAt: serverTimestamp(), createdBy: S.me.uid });
      b.set(doc(collection(db, "auditLog")), auditDoc("GROUP_CREATED", `${data.name} (${members.length} members)`));
    } else {
      b.update(doc(db, "groups", id), data);
      b.set(doc(collection(db, "auditLog")), auditDoc("GROUP_UPDATED", `${data.name} (${members.length} members)`));
    }
    await b.commit();
  },

  async deleteGroup(g) {
    const b = writeBatch(db);
    b.delete(doc(db, "groups", g.id));
    b.set(doc(collection(db, "auditLog")), auditDoc("GROUP_DELETED", g.name));
    await b.commit();
  },

  // Adds many past draws at once (Import CSV). Firestore batches hold up to 500 writes.
  async importWinning(draws, lottery) {
    for (let i = 0; i < draws.length; i += 400) {
      const b = writeBatch(db);
      for (const r of draws.slice(i, i + 400)) b.set(doc(collection(db, "winningNumbers")), winningData({ ...r, lottery }));
      if (i + 400 >= draws.length) {
        const dates = draws.map((d) => d.drawDate).sort();
        b.set(doc(collection(db, "auditLog")), auditDoc("WINNING_IMPORTED", `${lottery.name}: ${draws.length} draws from CSV, ${dates[0]} to ${dates[dates.length - 1]}`));
      }
      await b.commit();
    }
  },

  async saveWinning(id, r) {
    const data = winningData(r);
    const b = writeBatch(db);
    const mm = r.maxMillions?.length ? `, ${r.maxMillions.length} MAXMILLIONS` : "";
    const details = `${r.lottery.name} ${r.drawDate}: ${comboKey(r.numbers)} bonus ${r.bonus}${mm}`;
    b.set(id ? doc(db, "winningNumbers", id) : doc(collection(db, "winningNumbers")), data);
    b.set(doc(collection(db, "auditLog")), auditDoc(id ? "WINNING_UPDATED" : "WINNING_ADDED", details));
    await b.commit();
  },

  async loadExcluded() {
    // Without the built-in draws this fails, so a past winner is never generated by mistake.
    const [used, won, old] = await Promise.all([getDocs(collection(db, "usedCombos")), getDocs(collection(db, "winningNumbers")), loadOldDraws()]);
    const set = new Set(used.docs.map((d) => d.id));
    // Main numbers and MAXMILLIONS sets of every lottery: a key's length tells the lotteries apart.
    won.docs.forEach((d) => fromWinning(d).comboKeys.forEach((k) => set.add(k)));
    old.forEach((d) => d.comboKeys.forEach((k) => set.add(k)));
    return set;
  },

  /** Sends generated numbers to the group for review (status "open"). Nothing is reserved yet. */
  async sendForReview(group, draft, lottery) {
    const pubRef = doc(collection(db, "publications"));
    const assignments = {};
    draft.forEach(({ user, nums }) => {
      assignments[user.uid] = {
        name: user.name, numbers: nums, originalNumbers: nums, modified: false, modifiedAt: null,
        modCount: 0, lockedIn: false, lockedAt: null, comboKey: comboKey(nums),
      };
    });
    const b = writeBatch(db);
    b.set(pubRef, {
      groupId: group.id, groupName: group.name, createdAt: serverTimestamp(),
      adminUid: S.me.uid, adminName: S.me.name,
      memberIds: draft.map((d) => d.user.uid), assignments, status: "open", lottery: lottery.id,
    });
    b.set(doc(collection(db, "auditLog")), auditDoc("NUMBERS_SENT_FOR_REVIEW", `${group.name} (${lottery.name}): ${draft.length} members, publication ${pubRef.id}`));
    await b.commit();
    return pubRef.id;
  },

  async isComboUsed(key) {
    return (await getDoc(doc(db, "usedCombos", key))).exists();
  },

  async changeMine(pub, nums, reused = false) {
    const cur = pub.assignmentList.find((a) => a.uid === S.me.uid);
    const sorted = sortNums(nums);
    const key = comboKey(sorted);
    const b = writeBatch(db);
    b.update(doc(db, "publications", pub.id), {
      [`assignments.${S.me.uid}`]: {
        name: cur.name, numbers: sorted, originalNumbers: cur.originalNumbers,
        modified: key !== comboKey(cur.originalNumbers), modifiedAt: Timestamp.now(),
        modCount: (cur.modCount || 0) + 1, lockedIn: false, lockedAt: null, comboKey: key,
      },
    });
    b.set(doc(collection(db, "auditLog")), auditDoc("NUMBERS_MODIFIED", `${pub.groupName}: ${comboKey(cur.numbers)} → ${key}${reused ? " (member confirmed reusing a past combination)" : ""} (publication ${pub.id})`));
    await b.commit();
  },

  async lockIn(pub, member) {
    const b = writeBatch(db);
    b.update(doc(db, "publications", pub.id), {
      [`assignments.${member.uid}.lockedIn`]: true,
      [`assignments.${member.uid}.lockedAt`]: Timestamp.now(),
    });
    const who = member.uid === S.me.uid ? "" : ` for ${member.name}`;
    b.set(doc(collection(db, "auditLog")), auditDoc("NUMBERS_LOCKED_IN", `${pub.groupName}${who}: ${comboKey(member.numbers)}`));
    await b.commit();
  },

  async releaseLock(pub, member) {
    const b = writeBatch(db);
    b.update(doc(db, "publications", pub.id), {
      [`assignments.${member.uid}.lockedIn`]: false,
      [`assignments.${member.uid}.lockedAt`]: null,
    });
    b.set(doc(collection(db, "auditLog")), auditDoc("LOCK_RELEASED", `${pub.groupName}: ${member.name} may change their numbers again`));
    await b.commit();
  },

  /** Locks the round and publishes the final numbers; reserves every combination for good. */
  async finalize(pub, alreadyUsed) {
    const b = writeBatch(db);
    b.update(doc(db, "publications", pub.id), {
      status: "final", finalizedAt: serverTimestamp(), finalizedByUid: S.me.uid, finalizedByName: S.me.name,
    });
    // Combinations a member knowingly reused are already reserved; only reserve new ones.
    pub.assignmentList.filter((a) => !alreadyUsed.has(comboKey(a.numbers))).forEach((a) => {
      b.set(doc(db, "usedCombos", comboKey(a.numbers)), { pubId: pub.id, uid: a.uid, groupId: pub.groupId, lottery: pub.lottery.id, type: "final", at: serverTimestamp() });
    });
    b.set(doc(collection(db, "auditLog")), auditDoc("NUMBERS_FINALIZED", `${pub.groupName} (${pub.lottery.name}): ${pub.assignmentList.length} members, publication ${pub.id}`));
    await b.commit();
  },

  /** Deletes a round for good and releases the combinations only it reserved. The audit entry keeps the numbers. */
  async deleteRound(pub, otherPubs) {
    const used = (await getDocs(collection(db, "usedCombos"))).docs.map((d) => ({ key: d.id, pubId: d.data().pubId }));
    const keysOf = (p) => p.assignmentList.map((a) => comboKey(a.numbers));
    const others = otherPubs.filter((p) => !p.isOpen && p.id !== pub.id).map((p) => ({ id: p.id, keys: keysOf(p) }));
    const release = combosToRelease(pub.id, keysOf(pub), used, others);
    const b = writeBatch(db);
    b.delete(doc(db, "publications", pub.id));
    release.forEach((k) => b.delete(doc(db, "usedCombos", k)));
    b.set(doc(collection(db, "auditLog")), auditDoc("ROUND_DELETED", `${pub.groupName} (${pub.lottery.name}), ${pub.isOpen ? "in review" : "final"}, publication ${pub.id}: ${pub.assignmentList.map((a) => `${a.name} ${comboKey(a.numbers)}`).join(", ")}. ${release.length} combinations released`));
    await b.commit();
  },
};

// ---------------------------------------------------------------- routing & rendering
const route = () => (location.hash.replace(/^#\/?/, "").split("/").filter(Boolean));
const go = (path) => { location.hash = "#/" + path; };

// ---------------------------------------------------------------- SplitBill
const splitBill = initSplit({
  db, toast, go,
  replace: (path) => location.replace("#/" + path),
  onChange: () => scheduleRender(),
});
// Someone who scans a split's QR code may have to sign in (or register) first: keep the code until then.
function rememberJoinLink() {
  const [a, b, code] = route();
  if (a === "split" && b === "join" && code) { try { sessionStorage.setItem("joinSplit", code); } catch { /* private mode */ } }
}
function openRememberedJoin() {
  let code = null;
  try { code = sessionStorage.getItem("joinSplit"); sessionStorage.removeItem("joinSplit"); } catch { /* private mode */ }
  if (code) go(`split/join/${encodeURIComponent(code)}`);
}

let renderPending = false;
let shownPage = null;
let jumpStart = {}; // when the matched numbers of a round started to jump on this page
/** Data updates re-render, but never while the user is typing in a field (it would lose focus). */
function scheduleRender() {
  const a = document.activeElement;
  if (a && $("#main").contains(a) && /INPUT|TEXTAREA|SELECT/.test(a.tagName)) {
    if (!renderPending) {
      renderPending = true;
      a.addEventListener("blur", () => { renderPending = false; setTimeout(render, 0); }, { once: true });
    }
    return;
  }
  render();
}

window.addEventListener("hashchange", () => { window.scrollTo(0, 0); render(); });
$("#backBtn").onclick = () => history.length > 1 ? history.back() : go("");
$("#signOutBtn").onclick = () => userSignOut();

const APP_TITLE = "Lotto Group 6/49";
let focusedPage = null; // the page whose heading last got focus

/** Puts focus on the page's heading, so screen readers announce the new page. */
function focusPage() {
  const main = $("#main");
  const h = main.querySelector("h1") || main;
  if (!h.hasAttribute("tabindex")) h.tabIndex = -1;
  h.focus({ preventScroll: true });
}

function render() {
  const before = shownPage;
  renderPage();
  const main = $("#main");
  const r = route();
  // Browser tab title: the page's heading, keeping SplitBill's "(2) " count of things waiting.
  const heading = main.querySelector("h1")?.textContent.trim();
  const brand = r[0] === "split" && S.session === "ready" ? "SplitBill" : APP_TITLE;
  const name = heading && heading !== brand && r.length ? `${heading} - ${brand}` : brand;
  const count = document.title.match(/^\(\d+\) /)?.[0] || "";
  if (document.title !== count + name) document.title = count + name;
  // A new page (not a data update): move focus to its heading, unless a dialog is open or this is the first page.
  if (shownPage !== before && before !== null && !before.startsWith("loading/") && !$("#modalRoot").firstChild && focusedPage !== shownPage) {
    focusedPage = shownPage;
    focusPage();
  }
}

function renderPage() {
  const main = $("#main");
  const r = route();
  const ready = S.session === "ready";
  $("#signOutBtn").hidden = S.session === "signedOut" || S.session === "loading";
  $("#who").textContent = ready && S.me ? `${S.me.name}, ${ROLES[S.me.role] || ""}` : "";
  $("#backBtn").hidden = !(ready && isApproved(S.me) && r.length > 0);
  // The banner is on the sign-in page (and while waiting for approval); on Home the court is the menu.
  $("#courtBanner").hidden = !(S.session === "signedOut" || (ready && !isApproved(S.me)));
  document.body.classList.toggle("on-court", ready && isApproved(S.me) && r.length === 0);
  const here = `${S.session}/${r.join("/")}`;
  main.classList.toggle("nav", here !== shownPage); // balls drop in when a page opens, not on every update
  if (here !== shownPage) jumpStart = {};
  shownPage = here;
  const inSplit = ready && isApproved(S.me) && r[0] === "split";
  const brand = $("#brandName"); // missing in an index.html cached from before SplitBill
  if (brand) brand.textContent = inSplit ? "SplitBill" : "Lotto Group 6/49";
  if (!inSplit) splitBill.leave();

  if (S.session === "loading") { main.innerHTML = `<p class="muted center">Loading…</p>`; return; }
  if (S.session === "error") return message(main, "Couldn't load your account", `${S.loadError} Reload the page to try again.`);
  if (S.session === "signedOut") return viewAuth(main);
  if (S.session === "removed") {
    return message(main, "Account removed", "An administrator removed this account from Lotto Group 6/49. Contact your group administrator if you think this is a mistake.");
  }
  if (S.session === "missing") {
    return message(main, "Finishing your profile…", "If this stays, your registration did not complete. Sign out and register again.");
  }
  const me = S.me;
  if (me.status === "rejected") return message(main, "Registration not approved", "An administrator rejected this registration. Contact your group administrator if this is a mistake.");
  if (me.status !== "approved") return message(main, "Waiting for approval", `Thanks for registering, ${me.name}. An administrator must approve your account before you can join lottery groups. This page updates automatically.`);

  const [page, id] = r;
  const adminOnly = (fn) => (isAdmin(me) ? fn() : notAllowed(main));
  switch (page) {
    case undefined: return viewHome(main);
    case "lottery": return viewLottery(main);
    case "split": return splitBill.render(main, r.slice(1));
    case "pubs": return viewPubs(main);
    case "pub": return viewPub(main, id);
    case "group": return viewGroup(main, id);
    case "winning": return viewWinning(main);
    case "users": return adminOnly(() => viewUsers(main, id));
    case "user": return adminOnly(() => viewUser(main, id));
    case "groups": return adminOnly(() => viewGroups(main));
    case "group-edit": return adminOnly(() => viewGroupEdit(main, id));
    case "winning-edit": return adminOnly(() => viewWinningEdit(main, id));
    case "generate": return adminOnly(() => viewGenerate(main));
    case "audit": return adminOnly(() => viewAudit(main));
    default: return notAllowed(main);
  }
}

function message(main, title, body) {
  main.innerHTML = `<div class="message"><h1>${esc(title)}</h1><p>${esc(body)}</p></div>`;
}
function notAllowed(main) {
  main.innerHTML = `<h1>Not available</h1><p class="muted">You don't have permission to open this page.</p>`;
}

// ---------------------------------------------------------------- auth view
const authForm = { mode: "signin", name: "", email: "", phone: "", password: "", confirm: "", error: "" };

function viewAuth(main) {
  const f = authForm;
  const reg = f.mode === "register";
  main.innerHTML = `<div class="auth">
    <h1>Lotto Group 6/49</h1>
    <p class="muted">${reg ? "Create an account. An administrator will approve it." : "Sign in to see your group's numbers."}</p>
    ${signedOutElsewhere ? `<div class="card notice"><b>You were signed out</b><br><span class="small">Your account signed in on another device. Only one device can be signed in at a time. Sign in again to use this one.</span></div>` : ""}
    <form id="authForm" novalidate>
      ${reg ? `<label class="field"><span>Full name</span><input type="text" name="name" autocomplete="name" value="${esc(f.name)}"></label>
      <label class="field"><span>Phone (optional)</span><input type="tel" name="phone" autocomplete="tel" value="${esc(f.phone)}"></label>` : ""}
      <label class="field"><span>E-mail</span><input type="email" name="email" autocomplete="email" value="${esc(f.email)}"></label>
      <label class="field"><span>Password</span><span class="pw"><input type="password" name="password" autocomplete="${reg ? "new-password" : "current-password"}"><button type="button" class="pw-toggle" aria-label="Show password">Show</button></span></label>
      ${reg ? `<label class="field"><span>Confirm password</span><span class="pw"><input type="password" name="confirm" autocomplete="new-password"><button type="button" class="pw-toggle" aria-label="Show password">Show</button></span></label>` : ""}
      <p class="error">${esc(f.error)}</p>
      <button class="btn block" type="submit" data-busy-disable>${reg ? "Register" : "Sign in"}</button>
    </form>
    <p><button class="btn link" id="toggleMode">${reg ? "Already registered? Sign in" : "New here? Register"}</button></p>
    ${reg ? "" : `<p><button class="btn link" id="forgot">Forgot password?</button></p>`}
    <p class="small muted">For group organisation and entertainment only. Avoiding past winning combinations does not change the odds of any future draw.</p>
  </div>`;
  const form = $("#authForm");
  // Show / hide password text without re-rendering, so what's typed stays in the field.
  form.querySelectorAll(".pw-toggle").forEach((btn) => {
    btn.onclick = (ev) => {
      ev.preventDefault();
      const input = btn.previousElementSibling;
      const show = input.type === "password";
      input.type = show ? "text" : "password";
      btn.textContent = show ? "Hide" : "Show";
      btn.setAttribute("aria-label", show ? "Hide password" : "Show password");
      input.focus();
    };
  });
  const read = () => { const d = new FormData(form); ["name", "email", "phone", "password", "confirm"].forEach((k) => { if (d.has(k)) f[k] = d.get(k); }); };
  $("#toggleMode").onclick = () => { read(); f.mode = reg ? "signin" : "register"; f.error = ""; render(); };
  const forgot = $("#forgot");
  if (forgot) forgot.onclick = () => {
    read();
    if (!f.email.includes("@")) { f.error = "Enter your e-mail first."; render(); return; }
    run(() => sendPasswordResetEmail(auth, f.email.trim()), "Password reset e-mail sent.");
  };
  form.onsubmit = async (ev) => {
    ev.preventDefault();
    read();
    f.error =
      !f.email.includes("@") ? "Enter a valid e-mail." :
      f.password.length < 6 ? "Password must be at least 6 characters." :
      reg && !f.name.trim() ? "Enter your name." :
      reg && f.password !== f.confirm ? "Passwords don't match." : "";
    if (f.error) { render(); return; }
    const pw = f.password;
    f.password = ""; f.confirm = "";
    // A fresh sign-in becomes the account's active session; other devices sign out.
    clearLocalSessions();
    signedOutElsewhere = false;
    if (reg) await run(() => A.register(f.name, f.email, f.phone, pw), "Registered. An administrator must approve your account.");
    else await run(() => signInWithEmailAndPassword(auth, f.email.trim(), pw));
  };
}

// ---------------------------------------------------------------- member views
const mineIn = (p) => p.assignmentList.find((a) => a.uid === S.me.uid);
const dayOf = (ts) => { const d = toDate(ts); return d ? d.toLocaleDateString("en-CA", { weekday: "long", month: "long", day: "numeric" }) : "just now"; };
const drawDay = (s) => {
  const [y, m, d] = String(s || "").split("-").map(Number);
  return y && m && d ? new Date(y, m - 1, d).toLocaleDateString("en-CA", { weekday: "long", year: "numeric", month: "long", day: "numeric" }) : String(s || "");
};
/** Lime = done, outlined = still waiting. */
const dots = (on, of) => (of > 0 && of <= 10 ? `<span class="dots" aria-hidden="true">${Array.from({ length: of }, (_, i) => `<i class="dot ${i < on ? "on" : ""}"></i>`).join("")}</span>` : "");
/** The draw a final round belongs to: its date, and the winning record once the admin has added it. */
function drawOf(p) {
  if (p.isOpen) return null;
  const date = nextDrawDate(p.lottery, torontoDay(toDate(p.finalizedAt || p.createdAt) || new Date()));
  const draw = S.winning.find((w) => w.lottery.id === p.lottery.id && w.drawDate === date) || null;
  const t = draw ? Date.now() - (jumpStart[p.id + draw.id] ??= Date.now()) : 0;
  return { date, draw, winning: draw?.numbers || [], wait: -t };
}
/** Class and style of a ball; a matched one is coloured and jumps once a second, 5 times. A data update in between carries on where it was. */
const ballLook = (n, r, cls = "", style = "") => {
  const win = r && r.winning.includes(n), jump = win && r.wait > -5000;
  return `class="${cls}${win ? " win" : ""}${jump ? " jump" : ""}" style="${style}${jump ? `--t:${r.wait}ms` : ""}"`;
};
const matchText = (nums, r) => { const m = matched(nums, r.winning); return !m.length ? "None of these numbers were drawn" : `${m.length} ${m.length === 1 ? "number" : "numbers"} matched: ${m.join(", ")}`; };
const bigBalls = (nums, r = null) => `<div class="mine-balls" role="img" aria-label="Your numbers: ${sortNums(nums).join(", ")}${r?.draw ? `. ${matchText(nums, r)}` : ""}">${sortNums(nums).map((n, i) => `<span ${ballLook(n, r, "", `--i:${i};`)}><b>${two(n)}</b></span>`).join("")}</div>`;
const miniBalls = (nums, r = null) => `<span class="mini ${nums.length > 6 ? "seven" : ""}" aria-hidden="true">${sortNums(nums).map((n) => `<b ${ballLook(n, r)}>${two(n)}</b>`).join("")}</span>`;

function pubCard(p) {
  const mine = mineIn(p), r = drawOf(p);
  return `<div class="card link" data-go="pub/${esc(p.id)}">
    <div class="row"><h3 class="grow">${esc(p.groupName)}, ${esc(p.lottery.name)}</h3><span class="muted small">${dayOf(p.createdAt)}</span></div>
    <div>${p.isOpen ? `${dots(p.lockedCount, p.assignmentList.length)}${p.lockedCount} of ${p.assignmentList.length} locked in` : `<span class="chip gold">Final</span>`}</div>
    ${mine ? balls(mine.numbers, !p.isOpen || mine.lockedIn ? "hi" : "", r) + (p.isOpen && !mine.lockedIn ? `<div>Review your numbers and lock them in</div>` : "")
      : `<div class="muted small">${p.assignmentList.length} members, sent by ${esc(p.adminName)}</div>`}
    ${r ? `<div class="muted small">${r.draw ? `Draw on ${esc(drawDay(r.date))}${mine ? `. ${matchText(mine.numbers, r)}` : ""}` : `For the draw on ${esc(drawDay(r.date))}. Winning numbers not added yet`}</div>` : ""}
  </div>`;
}

function tile(title, sub, path, extra = "") {
  return `<div class="card link" data-go="${path}"><div class="row"><div class="grow"><h3>${esc(title)}</h3><div class="muted">${esc(sub)}</div></div>${extra}</div></div>`;
}

function bindGo(main) {
  main.querySelectorAll("[data-go]").forEach((el) => {
    el.onclick = () => go(el.dataset.go);
    if (el.tagName !== "DIV") return;
    el.tabIndex = 0; el.setAttribute("role", "link");
    el.onkeydown = (e) => { if (e.key === "Enter" && e.target === el) go(el.dataset.go); };
  });
}

/** The round to show first: one I still have to lock in, then any open one, then my newest. */
function myRounds() {
  const mine = S.pubs.filter((p) => (p.memberIds || []).includes(S.me.uid) && mineIn(p));
  const first = mine.find((p) => p.isOpen && !mineIn(p).lockedIn) || mine.find((p) => p.isOpen) || mine[0] || null;
  return { mine, first };
}

/** Home: the court is the menu. Lottery on one side of the net, SplitBill on the other. */
function viewHome(main) {
  const { mine, first } = myRounds();
  const toLock = mine.filter((p) => p.isOpen && !mineIn(p).lockedIn);
  const toPublish = isAdmin(S.me) ? S.pubs.filter((p) => p.isOpen && p.allLockedIn) : [];
  const pending = isAdmin(S.me) ? S.users.filter((u) => u.status === "pending") : [];
  const money = splitBill.totals();
  const say = !first ? "Lotto 6/49 and Lotto Max numbers for your group."
    : !first.isOpen ? `Your final ${first.lottery.name} numbers.`
    : mineIn(first).lockedIn ? `You're locked in for ${first.lottery.name}.` : `Your ${first.lottery.name} numbers are ready to review.`;
  const item = (title, sub, label, path) => `<li><div><strong>${esc(title)}</strong><span>${esc(sub)}</span></div><button class="btn" data-go="${esc(path)}">${label}</button></li>`;
  const todo = [
    ...toLock.map((p) => item("Lock in your numbers", `${p.groupName}, ${p.lottery.name}`, "Review numbers", `pub/${p.id}`)),
    ...splitBill.toConfirm().map((t) => item(`${t.name} says they paid you ${t.amount}`, `${t.shop}, ${t.when}`, "Check payment", "split")),
    ...toPublish.map((p) => item("Everyone has locked in", `${p.groupName}, ${p.lottery.name}`, "Publish numbers", `pub/${p.id}`)),
    ...(pending.length === 1 ? [item(`${pending[0].name} wants to join`, `Registered ${dayOf(pending[0].createdAt)}`, "Review request", `user/${pending[0].uid}`)]
      : pending.length ? [item(`${pending.length} people want to join`, "They are waiting for your approval", "Review requests", "users")] : []),
  ];
  main.innerHTML = `<div class="court-wrap"><h1 class="sr">Home</h1><nav class="full" aria-label="Choose an app">
      <a class="half" href="#/lottery"><div class="say"><h2>Lottery</h2><p>${esc(say)}</p>${first ? bigBalls(mineIn(first).numbers, drawOf(first)) : ""}</div><div class="kitchen">${LOTTERY_PLAYERS}</div></a>
      <div class="net" aria-hidden="true"></div>
      <a class="half two" href="#/split"><div class="say"><h2>SplitBill</h2><p>Split a coffee bill and settle up with friends.</p>
        <div class="sums"><span>You owe<b class="big">${esc(money.owe)}</b></span><span>You're owed<b class="big">${esc(money.owed)}</b></span></div></div><div class="kitchen">${SPLIT_PLAYERS}</div></a>
    </nav></div>
    <section class="next"><div class="next-head"><h2>Next up</h2>${BENCH}</div>
      <ul class="todo">${todo.join("") || `<li><div><strong>You're all caught up</strong><span>New numbers and payments to check will show here.</span></div></li>`}</ul></section>`;
  bindGo(main);
}

/** My numbers large, everyone else's small below, and the admin's publish button. */
function roundHtml(p) {
  const admin = isAdmin(S.me);
  const mine = mineIn(p);
  const where = `${esc(p.groupName)}, ${esc(p.lottery.name)}.`;
  const total = p.assignmentList.length;
  const r = drawOf(p);
  const others = p.assignmentList.filter((a) => a !== mine).sort((a, b) => (p.isOpen ? (b.lockedIn ? 1 : 0) - (a.lockedIn ? 1 : 0) : 0) || byName(a, b));
  const title = !mine ? esc(p.groupName) : !p.isOpen ? "Your final numbers" : mine.lockedIn ? "You're locked in" : "Your numbers";
  const text = !p.isOpen ? `${where} Published ${dayOf(p.finalizedAt || p.createdAt)}. Nobody can change these now.`
    : !mine ? `${where} Sent ${dayOf(p.createdAt)} by ${esc(p.adminName)}.`
    : mine.lockedIn ? `${where} ${admin ? "Release your lock if you need to change them." : "Ask an admin if you need to change them."}`
    : `${where} Change them as often as you like until you lock in.`;
  const row = (a) => {
    const done = !p.isOpen || a.lockedIn;
    return `<li><button type="button" class="${done ? "on" : ""}" data-member="${esc(a.uid)}" aria-label="${esc(a.name)}: ${sortNums(a.numbers).join(", ")}. ${!p.isOpen ? "Final" : a.lockedIn ? "Locked in" : "Still choosing"}${r?.draw ? `. ${matchText(a.numbers, r)}` : ""}"><span class="nm">${esc(a.name)}</span>${miniBalls(a.numbers, r)}</button></li>`;
  };
  return `<section class="court"><div class="court-in"><h1>${title}</h1><p>${text}</p>
      ${mine ? bigBalls(mine.numbers, r) : ""}
      ${!r ? "" : !r.draw ? `<p>For the draw on ${esc(drawDay(r.date))}. When the winning numbers are added, the ones that match are coloured here.</p>`
        : `${mine ? `<p><strong>${matchText(mine.numbers, r)}.</strong></p>` : ""}<div class="drawn"><span>Winning numbers for ${esc(drawDay(r.date))}:</span>${balls(r.winning, "sm")}<span>Bonus ${two(r.draw.bonus)}</span></div>`}
      ${mine?.modified ? `<div class="was"><span>Changed ${mine.modCount > 1 ? `${mine.modCount} times` : "once"}. First numbers:</span>${balls(mine.originalNumbers, "sm")}</div>` : ""}
      ${mine && p.isOpen ? `<div class="acts">${mine.lockedIn ? (admin ? `<button class="btn" id="releaseMine" data-busy-disable>Release my lock</button>` : "")
        : `<button class="btn lime" id="lockMine" data-busy-disable>Lock in numbers</button><button class="btn" id="changeBtn" data-busy-disable>Change numbers</button>`}</div>` : ""}</div>
    <div class="kline"><div>
      <div class="crew-head"><h2>${mine ? "Everyone else" : "Everyone's numbers"}</h2><strong>${p.isOpen ? `${p.lockedCount} of ${total} locked in` : `${total} ${total === 1 ? "member" : "members"}`}</strong></div>
      ${others.length ? `<ul class="crew">${others.map(row).join("")}</ul>` : `<p>Nobody else is in this round.</p>`}
      ${p.isOpen && others.length ? `<p class="key" aria-hidden="true"><span><i class="dot on"></i>Locked in</span><span><i class="dot"></i>Still choosing</span></p>` : ""}
      ${admin && p.isOpen ? `<div class="admin-line"><p>${p.allLockedIn ? "Everyone has locked in. After you publish, nobody can change these numbers."
        : "Tap a name to lock in for that person or release their lock. You can publish when everyone has locked in."}</p>
        <button class="btn" id="finalBtn" ${p.allLockedIn ? "" : "disabled"}>Publish final numbers</button></div>` : ""}
    </div></div></section>`;
}

function bindRound(main, p) {
  const mine = mineIn(p), admin = isAdmin(S.me);
  const on = (id, fn) => { const b = main.querySelector(id); if (b) b.onclick = fn; };
  on("#changeBtn", () => openChange(p, mine));
  on("#lockMine", () => modal({
    title: "Lock in your numbers?",
    body: `${balls(mine.numbers, "hi")}<p>After this you can't change them unless an administrator releases your lock.</p>`,
    ok: "Lock in", onOk: () => { run(() => A.lockIn(p, mine), "Your numbers are locked in."); },
  }));
  on("#releaseMine", () => openMember(p, mine));
  main.querySelectorAll("[data-member]").forEach((b) => (b.onclick = () => openMember(p, p.assignmentList.find((a) => a.uid === b.dataset.member))));
  on("#finalBtn", () => modal({
    title: "Publish final numbers?",
    body: "<p>Nobody will be able to change these numbers again, and they are saved permanently.</p>",
    ok: "Publish", onOk: () => { finalizePub(p); },
  }));

  /** One member's numbers; an admin can also lock in for them or release their lock. */
  function openMember(pub, a) {
    const r = drawOf(pub);
    const self = a.uid === S.me.uid, name = esc(a.name), act = admin && pub.isOpen;
    const state = !pub.isOpen ? "These numbers are final." : a.lockedIn ? `Locked in ${dayOf(a.lockedAt)}.` : "Still choosing. These can change until they lock in.";
    const effect = !act ? "" : a.lockedIn ? `<p>${self ? "You" : name} will be able to change the numbers again, and must lock in again before you can publish.</p>`
      : `<p>${name} won't be able to change these unless you release the lock.</p>`;
    modal({
      title: a.name,
      body: `${balls(a.numbers, !pub.isOpen || a.lockedIn ? "hi" : "", r && { ...r, wait: -5000 })}<p>${r?.draw ? `${matchText(a.numbers, r)}. ` : ""}${state}</p>
        ${a.modified ? `<p class="muted">First numbers:</p>${balls(a.originalNumbers, "sm muted")}` : ""}${effect}`,
      cancel: act ? "Cancel" : null,
      ok: !act ? "Close" : a.lockedIn ? "Release lock" : "Lock in for them",
      onOk: () => {
        if (!act) return;
        if (a.lockedIn) run(() => A.releaseLock(pub, a), self ? "You can change your numbers again." : `${a.name} can change their numbers again.`);
        else run(() => A.lockIn(pub, a), `${a.name}'s numbers are locked in.`);
      },
    });
  }
}

function viewLottery(main) {
  const me = S.me;
  const { mine, first } = myRounds();
  const others = mine.filter((p) => p !== first).slice(0, 3);
  const groups = S.groups.filter((g) => (g.memberIds || []).includes(me.uid));
  const pending = S.users.filter((u) => u.status === "pending").length;
  let h = first ? roundHtml(first)
    : `<section class="court"><div class="court-in"><h1>Lottery</h1><p>No numbers have been sent to you yet. They show here as soon as your admin sends them.</p></div></section>`;
  h += notifyCardHtml();
  if (others.length) h += `<h2>Your other rounds</h2>${others.map(pubCard).join("")}`;
  for (const lot of LOTTERIES) {
    const w = S.winning.find((x) => x.lottery.id === lot.id);
    if (w) h += `<h2>Last ${esc(lot.name)} draw</h2><p class="muted">${esc(drawDay(w.drawDate))}. Bonus number ${two(w.bonus)}.</p>${balls(w.numbers || [])}`;
  }
  h += `<h2>Look up</h2>
    ${tile("Past winning numbers", "Lotto 6/49 and Lotto Max", "winning")}
    ${groups.map((g) => tile(g.name, `Your group, ${(g.memberIds || []).length} members`, `group/${esc(g.id)}`)).join("")}
    ${tile("Published numbers", isAdmin(me) ? "Every round, for all groups" : "Every round you've been part of", "pubs")}`;
  if (!groups.length) h += `<p class="muted">You aren't in a group yet. An admin can add you to one.</p>`;
  if (isAdmin(me)) {
    h += `<h2>Run the group</h2>
      ${tile("Users and approvals", "Approve people, set roles and permissions", "users", pending ? `<span class="badge">${pending} waiting</span>` : "")}
      ${tile("Groups", "Create groups and choose members", "groups")}
      ${tile("Generate numbers", "Start a new round for a group", "generate")}
      ${tile("Add a winning draw", "From a photo, a file or by hand", "winning")}
      ${tile("Audit trail", "Who changed what, and when", "audit")}`;
  }
  main.innerHTML = h;
  if (first) bindRound(main, first);
  bindGo(main);
  const on = main.querySelector("#notifyOn");
  if (on) on.onclick = async () => {
    const r = await Notification.requestPermission();
    if (r === "granted") toast("Notifications are on. You'll see your numbers as soon as they are sent.");
    render();
  };
}

let pubLottery = null; // the tab on Published numbers; starts on the lottery of the newest round
function viewPubs(main) {
  const lot = pubLottery || S.pubs[0]?.lottery || L649;
  const list = S.pubs.filter((p) => p.lottery.id === lot.id);
  main.innerHTML = `<h1>Published numbers</h1>
    <div class="tabs" role="tablist" aria-label="Lottery">${LOTTERIES.map((l) => `<button type="button" role="tab" id="tab-${l.id}" data-tab="${l.id}" aria-controls="pubList" aria-selected="${l.id === lot.id}" tabindex="${l.id === lot.id ? 0 : -1}">${esc(l.name)}</button>`).join("")}</div>
    <div role="tabpanel" id="pubList" aria-labelledby="tab-${lot.id}"><h2 class="sr">${esc(lot.name)} rounds</h2>${list.length ? list.map(pubCard).join("") : `<p class="muted">No ${esc(lot.name)} numbers have been published yet.</p>`}</div>`;
  main.querySelectorAll("[data-tab]").forEach((b) => {
    const show = (id) => { pubLottery = lotteryOf(id); viewPubs(main); main.querySelector(`#tab-${id}`).focus(); };
    b.onclick = () => show(b.dataset.tab);
    b.onkeydown = (e) => { if (e.key === "ArrowLeft" || e.key === "ArrowRight") show(LOTTERIES.find((l) => l.id !== b.dataset.tab).id); };
  });
  bindGo(main);
}

function viewGroup(main, id) {
  const g = S.groups.find((x) => x.id === id);
  if (!g) { main.innerHTML = `<h1>Group</h1><p class="muted">This group is not available.</p>`; return; }
  const names = (g.memberIds || []).map((u) => g.memberNames?.[u] || "Unknown").sort((a, b) => a.toLowerCase().localeCompare(b.toLowerCase()));
  const list = S.pubs.filter((p) => p.groupId === g.id);
  main.innerHTML = `<div class="band"><h1>${esc(g.name)}</h1><p>${names.length} ${names.length === 1 ? "member" : "members"}</p>
      ${isAdmin(S.me) ? `<div class="acts" style="margin-top:16px"><button class="btn lime" id="genHere">Generate numbers</button><button class="btn" data-go="group-edit/${esc(g.id)}">Edit group</button></div>` : ""}</div>
    <h2>Members</h2>
    ${can(S.me, "viewGroupMembers") ? `<p>${names.map(esc).join(", ")}</p>` : `<p class="muted">Your administrator has not enabled viewing the member list.</p>`}
    <h2>Numbers for this group</h2>
    ${list.length ? list.map(pubCard).join("") : `<p class="muted">No numbers have been sent to this group yet.</p>`}`;
  bindGo(main);
  const gh = $("#genHere");
  if (gh) gh.onclick = () => { S.draftGroupId = g.id; S.draft = null; go("generate"); };
}

function viewPub(main, id) {
  const p = S.pubs.find((x) => x.id === id);
  if (!p) { main.innerHTML = `<h1>Numbers</h1><p class="muted">Loading… If this stays empty, this round isn't available to you.</p>`; return; }
  main.innerHTML = `${roundHtml(p)}<p class="small muted" style="padding-top:16px">Sent ${fmt(p.createdAt)} by ${esc(p.adminName)}.${!p.isOpen && p.finalizedAt ? ` Final numbers published ${fmt(p.finalizedAt)} by ${esc(p.finalizedByName)}.` : ""} Round ${esc(p.id)}.</p>
    ${isAdmin(S.me) ? `<p style="padding-top:8px"><button class="btn danger block" id="delRound" data-busy-disable>Delete this round</button></p>` : ""}`;
  bindRound(main, p);
  const del = $("#delRound");
  if (del) del.onclick = () => modal({
    title: "Delete this round?",
    body: `<p>${esc(p.groupName)}, ${esc(p.lottery.name)}, ${p.isOpen ? "sent" : "published"} ${fmt(p.finalizedAt || p.createdAt)}.</p>
      <p>It disappears for everyone and can't be brought back.${p.isOpen ? "" : " Its combinations can be generated again, so don't delete a round you bought tickets for."}</p>`,
    ok: "Delete round",
    onOk: async () => {
      const ok = await run(() => A.deleteRound(p, S.pubs).then(() => true), "Round deleted");
      if (ok && route()[1] === p.id) go("pubs");
    },
  });
}

async function finalizePub(p) {
  if (!p.allLockedIn) { alertBox(`Every member has to lock in first (${p.lockedCount} of ${p.assignmentList.length} so far).`); return; }
  setBusy(1);
  try {
    const keys = p.assignmentList.map((a) => comboKey(a.numbers));
    const problems = p.assignmentList.filter((a, i) => keys.filter((k) => k === keys[i]).length > 1 || validate(a.numbers, p.lottery));
    if (problems.length) {
      alertBox(`These members have the same combination as another member: ${problems.map((a) => a.name).join(", ")}. Release their lock so they can choose different numbers.`);
      return;
    }
    const alreadyUsed = await A.loadExcluded();
    await A.finalize(p, alreadyUsed);
    toast("Locked. The final numbers are published.");
  } catch (e) {
    console.error(e);
    if (e?.code === "permission-denied") alertBox("Another round using one of these combinations was finalized at the same moment. Nothing was saved. Please try again.");
    else toast(friendly(e));
  } finally { setBusy(-1); }
}

const REUSE_WARNING = "That combination was already published before or appeared in a previous draw. Please choose different numbers.";

function openChange(pub, mine) {
  const picked = new Set(mine.numbers);
  const currentKey = comboKey(mine.numbers);
  let confirmReuse = false; // set after the member saw the warning and chose "Use anyway"
  const root = modal({
    title: `Choose your ${pub.lottery.pick} ${pub.lottery.name} numbers`,
    wide: true,
    ok: "Save numbers",
    body: `<p class="small muted">Pick any ${pub.lottery.pick} numbers from 1 to ${pub.lottery.max}. You can change them again until you lock in.</p>${pickerHtml("mod", picked, pub.lottery)}
      <div class="card mine" id="modWarn" hidden><strong>${esc(REUSE_WARNING)}</strong><div>Do you still want to use these numbers?</div></div>
      <p class="error" id="modErr"></p>`,
    onOk: async (r) => {
      const err = r.querySelector("#modErr");
      const warn = r.querySelector("#modWarn");
      const okBtn = r.querySelector('[data-m="ok"]');
      const nums = sortNums([...picked]);
      const key = comboKey(nums);
      const problem =
        validate(nums, pub.lottery) ||
        (key === currentKey ? "Pick a different combination." : null) ||
        (pub.assignmentList.some((a) => a.uid !== S.me.uid && comboKey(a.numbers) === key) ? "Another member already has that combination." : null);
      if (problem) { err.textContent = problem; return true; }
      setBusy(1);
      try {
        if (!confirmReuse) {
          await loadOldDraws();
          const wonBefore = S.winning.some((w) => w.lottery.id === pub.lottery.id && w.comboKeys.includes(key));
          if (wonBefore || await A.isComboUsed(key)) {
            confirmReuse = true;
            warn.hidden = false;
            okBtn.textContent = "Use anyway";
            return true;
          }
        }
        await A.changeMine(pub, nums, confirmReuse);
        toast("Your numbers were updated and shared with the group. Lock them in when you're happy.");
        return false;
      } catch (e) {
        console.error(e);
        err.textContent = e?.code === "permission-denied" ? "Your numbers couldn't be changed. They may be locked in, or the round may be final." : friendly(e);
        return true;
      } finally { setBusy(-1); }
    },
  });
  bindPicker(root, "mod", picked, () => {
    // Picking different numbers cancels a pending "use anyway".
    confirmReuse = false;
    root.querySelector("#modWarn").hidden = true;
    root.querySelector('[data-m="ok"]').textContent = "Save numbers";
    root.querySelector("#modErr").textContent = "";
  }, pub.lottery.pick);
}

// ---------------------------------------------------------------- admin: users
let userFilter = "pending";
function statusChip(s) { return `<span class="chip ${s === "approved" ? "gold" : s}">${esc(cap(s))}</span>`; }

function viewUsers(main) {
  const filters = [["pending", "Pending"], ["approved", "Approved"], ["rejected", "Rejected"], ["all", "All"]];
  const shown = userFilter === "all" ? S.users : S.users.filter((u) => u.status === userFilter);
  main.innerHTML = `<h1>Users and approvals</h1>
    <div class="chips">${filters.map(([k, l]) => `<button data-filter="${k}" class="${userFilter === k ? "on" : ""}" aria-pressed="${userFilter === k}">${l} (${k === "all" ? S.users.length : S.users.filter((u) => u.status === k).length})</button>`).join("")}</div>
    <h2 class="sr">${esc(filters.find(([k]) => k === userFilter)?.[1] || "All")} users</h2>
    ${shown.length ? shown.map((u) => `<div class="card link" data-go="user/${esc(u.uid)}">
      <h3>${esc(u.name)}</h3><div class="muted small">${esc(u.email)}</div>
      <div class="chips">${statusChip(u.status)}<span class="chip">${esc(ROLES[u.role] || u.role)}</span></div>
      ${u.status === "pending" ? `<div class="row"><button class="btn" data-approve="${esc(u.uid)}">Approve</button><button class="btn outline" data-reject="${esc(u.uid)}">Reject</button></div>` : ""}
    </div>`).join("") : `<p class="muted">No users here.</p>`}`;
  main.querySelectorAll("[data-filter]").forEach((b) => (b.onclick = () => { userFilter = b.dataset.filter; render(); }));
  main.querySelectorAll("[data-approve]").forEach((b) => (b.onclick = (ev) => { ev.stopPropagation(); const u = S.users.find((x) => x.uid === b.dataset.approve); run(() => A.setStatus(u, "approved"), `${u.name} approved`); }));
  main.querySelectorAll("[data-reject]").forEach((b) => (b.onclick = (ev) => { ev.stopPropagation(); const u = S.users.find((x) => x.uid === b.dataset.reject); run(() => A.setStatus(u, "rejected"), `${u.name} rejected`); }));
  bindGo(main);
}

function viewUser(main, uid) {
  const u = S.users.find((x) => x.uid === uid);
  if (!u) { main.innerHTML = `<h1>User</h1><p class="muted">User not found.</p>`; return; }
  const self = u.uid === S.me.uid;
  const theirs = S.groups.filter((g) => (g.memberIds || []).includes(u.uid));
  main.innerHTML = `<div class="band"><h1>${esc(u.name)}</h1><p>${esc(u.email)}${u.phone ? `, ${esc(u.phone)}` : ""}</p><p>Registered ${fmt(u.createdAt)}</p></div>
    <h2>Registration</h2>
    <p>${statusChip(u.status)}</p>
    <div class="acts">
      ${u.status !== "approved" ? `<button class="btn" id="approve">Approve</button>` : ""}
      ${u.status !== "rejected" && !self ? `<button class="btn danger" id="reject">${u.status === "approved" ? "Revoke access" : "Reject"}</button>` : ""}
    </div>
    ${u.status === "approved" && !self ? `<p class="small muted">Revoking access also removes the user from all groups.</p>` : ""}
    ${u.status === "rejected" && !self ? `<h2>Remove from the app</h2>
      <p class="small muted">Deletes ${esc(u.name)}'s profile for good. They can't sign in or register again with this account. Their numbers in past publications stay in the history.</p>
      <button class="btn danger" id="deleteUser" data-busy-disable>Delete user permanently</button>` : ""}
    <h2>Role</h2>
    <div class="chips">${[["guest", ROLES.guest], ["trusted", ROLES.trusted], ["admin", ROLES.admin]].map(([k, l]) =>
      `<button data-role="${k}" class="${u.role === k ? "on" : ""}" ${self ? "disabled" : ""}>${l}</button>`).join("")}</div>
    ${self ? `<p class="small muted">You can't change your own role.</p>` : ""}
    ${u.role === "trusted" ? `<h2>Trusted-user permissions</h2>${PERMS.map(([k, l]) => `<label class="switch-row"><span>${esc(l)}</span>
      <input type="checkbox" data-perm="${k}" ${u.permissions?.[k] ? "checked" : ""}></label>`).join("")}` : ""}
    <h2>Groups</h2>
    ${theirs.length ? theirs.map((g) => `<div class="card link" data-go="group/${esc(g.id)}">${esc(g.name)}</div>`).join("") : `<p class="muted">Not in any group.</p>`}`;
  const ap = $("#approve"); if (ap) ap.onclick = () => run(() => A.setStatus(u, "approved"), `${u.name} approved`);
  const rj = $("#reject"); if (rj) rj.onclick = () => run(() => A.setStatus(u, "rejected"), `${u.name} rejected`);
  const du = $("#deleteUser");
  if (du) du.onclick = () => modal({
    title: `Delete ${u.name} permanently?`,
    body: `<p>${esc(u.name)} (${esc(u.email)}) will be removed from the app and can't sign in or register again with this account. This can't be undone.</p>`,
    ok: "Delete permanently",
    onOk: async () => {
      const ok = await run(() => A.deleteUser(u).then(() => true), `${u.name} was removed from the app.`);
      if (ok) go("users");
    },
  });
  main.querySelectorAll("[data-role]").forEach((b) => (b.onclick = () => { if (b.dataset.role !== u.role) run(() => A.setRole(u, b.dataset.role), `${u.name} is now ${ROLES[b.dataset.role]}`); }));
  main.querySelectorAll("[data-perm]").forEach((c) => (c.onchange = () => run(() => A.setPermission(u, c.dataset.perm, c.checked))));
  bindGo(main);
}

// ---------------------------------------------------------------- admin: groups
function viewGroups(main) {
  main.innerHTML = `<h1>Groups</h1><h2 class="sr">All groups</h2>
    ${S.groups.length ? S.groups.map((g) => `<div class="card link" data-go="group/${esc(g.id)}"><h3>${esc(g.name)}</h3>
      <div class="muted small">${(g.memberIds || []).length} members, created ${dayOf(g.createdAt)}</div></div>`).join("") : `<p class="muted">No groups yet. Use + to create one.</p>`}
    <button class="btn fab" data-go="group-edit/new" title="New group" aria-label="New group">+</button>`;
  bindGo(main);
}

let groupForm = null;
function viewGroupEdit(main, id) {
  const existing = id && id !== "new" ? S.groups.find((g) => g.id === id) : null;
  const key = existing ? existing.id : "new";
  if (!groupForm || groupForm.key !== key) {
    groupForm = { key, name: existing?.name || "", members: new Set(existing?.memberIds || []) };
  }
  const f = groupForm;
  const approved = S.users.filter(isApproved);
  main.innerHTML = `<h1>${existing ? "Edit group" : "New group"}</h1>
    <label class="field"><span>Group name</span><input type="text" id="gName" value="${esc(f.name)}"></label>
    <h2>Members (<span id="mCount">${f.members.size}</span>)</h2>
    <p class="small muted">Only approved users can be added. Up to ${L649.exclusiveLimit} members (Lotto 6/49) or ${lotteryOf("max").exclusiveLimit} members (Lotto Max) get completely non-overlapping numbers.</p>
    ${approved.map((u) => `<label class="check"><input type="checkbox" data-member="${esc(u.uid)}" ${f.members.has(u.uid) ? "checked" : ""}>
      <span class="grow"><div>${esc(u.name)}</div><div class="small muted">${esc(u.email)}, ${esc(ROLES[u.role])}</div></span></label>`).join("")}
    <p><button class="btn block" id="saveGroup" data-busy-disable>Save group</button></p>
    ${existing ? `<p><button class="btn danger block" id="delGroup">Delete group</button></p>` : ""}`;
  $("#gName").oninput = (e) => (f.name = e.target.value);
  main.querySelectorAll("[data-member]").forEach((c) => (c.onchange = () => {
    if (c.checked) f.members.add(c.dataset.member); else f.members.delete(c.dataset.member);
    $("#mCount").textContent = f.members.size;
  }));
  $("#saveGroup").onclick = async () => {
    if (!f.name.trim()) { toast("Enter a group name."); return; }
    const ok = await run(() => A.saveGroup(existing?.id, f.name, f.members).then(() => true), "Group saved");
    if (ok) { groupForm = null; go(existing ? `group/${existing.id}` : "groups"); }
  };
  const del = $("#delGroup");
  if (del) del.onclick = () => modal({
    title: `Delete ${existing.name}?`, body: "<p>The group is removed. Its publications stay in the history.</p>", ok: "Delete",
    onOk: async () => { const ok = await run(() => A.deleteGroup(existing).then(() => true), "Group deleted"); if (ok) { groupForm = null; go("groups"); } },
  });
}

// ---------------------------------------------------------------- winning numbers
// Import CSV: the file is read in the browser; only the draws are saved.
let winImport = null; // { fileName, toAdd, alreadySaved, errors, lottery }
/** Which lottery the history page shows (and new draws / imports are for). */
let winLottery = L649;
/** The year the history page shows; the newest one when that lottery has no draws in it. */
let winYear = "";
const winDates = (lottery) => S.winning.filter((w) => w.lottery.id === lottery.id).map((w) => w.drawDate);

function lotteryChips(selected, attr) {
  return `<div class="chips" role="group" aria-label="Lottery">${LOTTERIES.map((l) =>
    `<button type="button" class="chip pick ${l.id === selected.id ? "on" : ""}" ${attr}="${l.id}" aria-pressed="${l.id === selected.id}">${esc(l.name)}</button>`).join("")}</div>`;
}

function importCardHtml() {
  if (!winImport) {
    const example = winLottery.goldBall ? "2026-12-09,04,12,24,37,41,44,01,50958596-01,8013687" : "2026-12-11,03,09,17,25,31,44,50,12,8013687";
    return `<div class="card"><h3>Import ${esc(winLottery.name)} draws from a CSV file</h3>
      <p class="muted small">Add many past draws at once. One draw per line: <code>${csvColumns(winLottery)}</code>, for example
      <code>${example}</code>. ${winLottery.goldBall ? "Gold Ball and Encore" : "Encore"} may be blank. Draws already in the list are skipped.</p>
      <label class="btn secondary">Import CSV<input type="file" id="csvFile" accept=".csv,text/csv,text/plain" hidden></label></div>`;
  }
  const { fileName, toAdd, alreadySaved, errors } = winImport;
  const dates = toAdd.map((d) => d.drawDate).sort();
  return `<div class="card"><h3>Import ${esc(fileName)} (${esc(winImport.lottery.name)})</h3>
    <ul class="small">
      <li><b>${toAdd.length}</b> new draw${toAdd.length === 1 ? "" : "s"} to add${toAdd.length ? ` (${esc(dates[0])} to ${esc(dates[dates.length - 1])})` : ""}</li>
      <li>${alreadySaved.length} already in the list, skipped</li>
      <li>${errors.length} line${errors.length === 1 ? "" : "s"} with problems, skipped</li>
    </ul>
    ${errors.length ? `<div class="small error-list">${errors.slice(0, 20).map((e) => `<div>Line ${e.line}: ${esc(e.message)}</div>`).join("")}${errors.length > 20 ? `<div>…and ${errors.length - 20} more</div>` : ""}</div>` : ""}
    <div class="row">
      <button class="btn ${toAdd.length ? "" : "disabled"}" id="csvGo" ${toAdd.length ? "" : "disabled"}>Import ${toAdd.length} draw${toAdd.length === 1 ? "" : "s"}</button>
      <button class="btn secondary" id="csvCancel">Cancel</button>
    </div></div>`;
}

function bindImport(main) {
  const input = main.querySelector("#csvFile");
  if (input) input.onchange = async () => {
    const file = input.files[0];
    input.value = "";
    if (!file) return;
    if (file.size > 2 * 1024 * 1024) { toast("That file is too large for a draw list (over 2 MB)."); return; }
    const lottery = winLottery;
    const { draws, errors } = parseDrawCsv(await file.text(), lottery);
    if (!draws.length && !errors.length) { toast("That file has no draws in it."); return; }
    const { toAdd, alreadySaved } = splitNewDraws(draws, winDates(lottery));
    winImport = { fileName: file.name, toAdd, alreadySaved, errors, lottery };
    viewWinning(main);
  };
  const cancel = main.querySelector("#csvCancel");
  if (cancel) cancel.onclick = () => { winImport = null; viewWinning(main); };
  const goBtn = main.querySelector("#csvGo");
  if (goBtn) goBtn.onclick = async () => {
    const plan = winImport;
    // Re-check against the latest list in case draws were added meanwhile.
    const { toAdd } = splitNewDraws(plan.toAdd, winDates(plan.lottery));
    if (!toAdd.length) { toast("Those draws are already in the list."); winImport = null; viewWinning(main); return; }
    const ok = await run(() => A.importWinning(toAdd, plan.lottery).then(() => true), `${toAdd.length} draw${toAdd.length === 1 ? "" : "s"} imported`);
    if (ok) { winImport = null; viewWinning(main); }
  };
}

function viewWinning(main) {
  const admin = isAdmin(S.me);
  const lot = winLottery;
  const all = S.winning.filter((w) => w.lottery.id === lot.id);
  const years = [...new Set(all.map((w) => w.drawDate.slice(0, 4)))];
  const year = years.includes(winYear) ? winYear : years[0] || "";
  const list = all.filter((w) => w.drawDate.startsWith(year));
  main.innerHTML = `<h1>Past winning numbers</h1>
    ${lotteryChips(lot, "data-winlot")}
    <p class="muted">${all.length} ${esc(lot.name)} draws recorded${years.length > 1 ? ` since ${esc(years[years.length - 1])}` : ""} (drawn every ${esc(lot.drawDays)}). These combinations are never generated again.</p>
    ${admin ? importCardHtml() : ""}
    ${years.length > 1 ? `<label class="field"><span>Year</span><select id="winYear">${years.map((y) => `<option${y === year ? " selected" : ""}>${esc(y)}</option>`).join("")}</select></label>` : ""}
    <h2 class="sr">${esc(lot.name)} draws ${esc(year)}</h2>
    ${list.map((w) => `<div class="card ${admin ? "link" : ""}" ${admin ? `data-go="winning-edit/${esc(w.id)}"` : ""}>
      <h3>${esc(drawDay(w.drawDate))}</h3>
      <div class="balls">${sortNums(w.numbers || []).map((n) => `<span class="ball">${two(n)}</span>`).join("")} <span>and bonus</span> <span class="ball">${two(w.bonus)}</span></div>
      ${w.goldenBall || w.encore ? `<div class="muted small">${[w.goldenBall ? `Golden Ball ${esc(w.goldenBall)}` : "", w.encore ? `Encore ${esc(w.encore)}` : ""].filter(Boolean).join(", ")}</div>` : ""}
      ${w.maxMillionsSets.length ? `<div class="muted small">MAXMILLIONS: ${w.maxMillionsSets.length} set${w.maxMillionsSets.length === 1 ? "" : "s"}</div>
        ${w.maxMillionsSets.map((set) => balls(set, "sm muted")).join("")}` : ""}</div>`).join("")}
    ${admin ? `<button class="btn fab" data-go="winning-edit/new" title="Add draw" aria-label="Add draw">+</button>` : ""}`;
  main.querySelectorAll("[data-winlot]").forEach((b) => (b.onclick = () => {
    winLottery = lotteryOf(b.dataset.winlot);
    if (winImport && winImport.lottery.id !== winLottery.id) winImport = null;
    viewWinning(main);
  }));
  const yearEl = main.querySelector("#winYear");
  if (yearEl) yearEl.onchange = () => { winYear = yearEl.value; viewWinning(main); main.querySelector("#winYear")?.focus(); };
  bindGo(main);
  if (admin) bindImport(main);
}

// ---- reading a draw from a photo, entirely in the browser (the photo is never uploaded or kept)
let tesseractMod = null;
/**
 * Finds the lottery balls in a grey image: a ball's ring is a dark, roughly round shape with a hole
 * that has other shapes (the digits) inside it.
 */
function findBallRings(gray, w, h) {
  const dark = new Uint8Array(w * h);
  for (let i = 0; i < w * h; i++) dark[i] = gray[i] < 150 ? 1 : 0;
  const label = new Int32Array(w * h);
  const comps = [];
  const stack = new Int32Array(w * h);
  for (let start = 0; start < w * h; start++) {
    if (!dark[start] || label[start]) continue;
    const id = comps.length + 1;
    let sp = 0, n = 0, x0 = w, y0 = h, x1 = 0, y1 = 0;
    stack[sp++] = start; label[start] = id;
    while (sp) {
      const p = stack[--sp]; n++;
      const x = p % w, y = (p / w) | 0;
      if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y;
      if (x > 0 && dark[p - 1] && !label[p - 1]) { label[p - 1] = id; stack[sp++] = p - 1; }
      if (x < w - 1 && dark[p + 1] && !label[p + 1]) { label[p + 1] = id; stack[sp++] = p + 1; }
      if (y > 0 && dark[p - w] && !label[p - w]) { label[p - w] = id; stack[sp++] = p - w; }
      if (y < h - 1 && dark[p + w] && !label[p + w]) { label[p + w] = id; stack[sp++] = p + w; }
    }
    comps.push({ n, x0, y0, x1, y1 });
  }
  const rings = [];
  for (const c of comps) {
    const bw = c.x1 - c.x0 + 1, bh = c.y1 - c.y0 + 1;
    if (bw < 24 || bw > w * 0.2 || bh / bw < 0.75 || bh / bw > 1.33) continue;
    if (c.n / (bw * bh) > 0.72) continue; // solid shapes aren't rings
    const inside = comps.some((d) => d !== c && d.n > 8 && d.x0 > c.x0 && d.x1 < c.x1 && d.y0 > c.y0 && d.y1 < c.y1 && (d.y1 - d.y0) > bh * 0.2);
    if (inside) rings.push({ cx: (c.x0 + c.x1) / 2, cy: (c.y0 + c.y1) / 2, r: (bw + bh) / 4 });
  }
  return rings;
}

/** Whitens each ball's outer band (ring plus soft edges), keeping only the middle with the number. */
function eraseBallRings(gray, w, h, rings) {
  for (const { cx, cy, r } of rings) {
    const keep = r * 0.68, reach = r * 1.15;
    for (let y = Math.max(0, Math.floor(cy - reach)); y <= Math.min(h - 1, Math.ceil(cy + reach)); y++)
      for (let x = Math.max(0, Math.floor(cx - reach)); x <= Math.min(w - 1, Math.ceil(cx + reach)); x++)
        if (Math.hypot(x - cx, y - cy) > keep) gray[y * w + x] = 255;
  }
}

/**
 * Reads the number inside each ball on its own (enlarged, black and white, digits only), then keeps
 * the balls that hold a two-digit 01–49 and are the same size as most of the others (drops icons).
 * Returns them in reading order: row by row, left to right.
 */
async function readBalls(worker, gray, w, rings, top = 49) {
  const S = 4, reads = [];
  await worker.setParameters({ tessedit_pageseg_mode: "7", tessedit_char_whitelist: "0123456789" });
  for (const { cx, cy, r } of rings) {
    // Retry with a darker and a lighter black/white cut-off if the first read isn't a valid number.
    for (const cut of [150, 120, 185]) {
    const keep = r * 0.66, size = Math.ceil(keep * 2) * S, padPx = 20;
    const k = document.createElement("canvas");
    k.width = k.height = size + padPx * 2;
    const kg = k.getContext("2d");
    const id = kg.createImageData(k.width, k.height);
    id.data.fill(255);
    for (let y = 0; y < size; y++)
      for (let x = 0; x < size; x++) {
        const sx = Math.round(cx - keep + x / S), sy = Math.round(cy - keep + y / S);
        if (Math.hypot(sx - cx, sy - cy) > keep || sx < 0 || sy < 0 || sx >= w) continue;
        const v = gray[sy * w + sx] < cut ? 0 : 255;
        const o = ((y + padPx) * k.width + (x + padPx)) * 4;
        id.data[o] = id.data[o + 1] = id.data[o + 2] = v;
      }
    kg.putImageData(id, 0, 0);
    const t = (await worker.recognize(k)).data.text.replace(/\D/g, "");
    k.width = k.height = 0;
    if (/^\d{2}$/.test(t) && +t >= 1 && +t <= top) { reads.push({ cx, cy, r, n: +t }); break; }
    }
  }
  await worker.setParameters({ tessedit_char_whitelist: "" });
  if (!reads.length) return [];
  const med = reads.map((b) => b.r).sort((a, b) => a - b)[Math.floor(reads.length / 2)];
  const balls = reads.filter((b) => Math.abs(b.r - med) <= med * 0.2);
  balls.sort((a, b) => (Math.abs(a.cy - b.cy) < med ? a.cx - b.cx : a.cy - b.cy));
  return balls.map((b) => b.n);
}

async function readPhotoText(file, onProgress, top = 49) {
  if (!tesseractMod) tesseractMod = await import("https://cdn.jsdelivr.net/npm/tesseract.js@5/dist/tesseract.esm.min.js");
  const Tesseract = tesseractMod.default || tesseractMod;
  const bmp = await createImageBitmap(file);
  // Balls are found and read at the photo's own size (enlarging first made some digits misread).
  const n = document.createElement("canvas");
  n.width = bmp.width; n.height = bmp.height;
  const ng = n.getContext("2d", { willReadFrequently: true });
  ng.drawImage(bmp, 0, 0);
  const nd = ng.getImageData(0, 0, n.width, n.height).data;
  const nGray = new Uint8ClampedArray(n.width * n.height);
  for (let i = 0, j = 0; j < nGray.length; i += 4, j++) nGray[j] = 0.299 * nd[i] + 0.587 * nd[i + 1] + 0.114 * nd[i + 2];
  const nRings = findBallRings(nGray, n.width, n.height);
  const nw = n.width;
  n.width = n.height = 0;
  const scale = Math.min(2, Math.max(1, 1400 / bmp.width), 2400 / bmp.width);
  const c = document.createElement("canvas");
  c.width = Math.round(bmp.width * scale); c.height = Math.round(bmp.height * scale);
  const g = c.getContext("2d", { willReadFrequently: true });
  g.drawImage(bmp, 0, 0, c.width, c.height);
  bmp.close();
  const img = g.getImageData(0, 0, c.width, c.height);
  const gray = new Uint8ClampedArray(c.width * c.height);
  for (let i = 0, j = 0; j < gray.length; i += 4, j++) gray[j] = 0.299 * img.data[i] + 0.587 * img.data[i + 1] + 0.114 * img.data[i + 2];
  const rings = nRings.map((b) => ({ cx: b.cx * scale, cy: b.cy * scale, r: b.r * scale }));
  const worker = await Tesseract.createWorker("eng", 1, { logger: (m) => m.status === "recognizing text" && onProgress?.(m.progress) });
  const cleaned = document.createElement("canvas");
  try {
    // 1) Each ball read on its own: the most reliable source for the numbers.
    const balls = await readBalls(worker, nGray, nw, nRings, top);
    // 2) Whole-page text (date, bonus, Gold Ball, Encore): rings erased, "scattered text" and block
    //    layouts, plus the untouched photo.
    eraseBallRings(gray, c.width, c.height, rings);
    for (let i = 0, j = 0; j < gray.length; i += 4, j++) { img.data[i] = img.data[i + 1] = img.data[i + 2] = gray[j]; img.data[i + 3] = 255; }
    cleaned.width = c.width; cleaned.height = c.height;
    cleaned.getContext("2d").putImageData(img, 0, 0);
    const texts = [];
    for (const psm of ["11", "6"]) {
      await worker.setParameters({ tessedit_pageseg_mode: psm });
      texts.push((await worker.recognize(cleaned)).data.text);
    }
    await worker.setParameters({ tessedit_pageseg_mode: "3" });
    texts.push((await worker.recognize(c)).data.text);
    return { texts, balls };
  } finally {
    await worker.terminate();
    c.width = c.height = cleaned.width = cleaned.height = 0;
  }
}

/**
 * Combines what each pass found, field by field. Numbers read ball by ball win when there are at
 * least 6 (the 7th ball in reading order is the bonus).
 */
function mergeDraws(results, balls = [], lottery = L649) {
  const pick = (fn) => results.map(fn).find((v) => v);
  const want = lottery.pick;
  const r = {
    date: pick((x) => x.date) || "",
    // A full set (6, or 7 for Lotto Max) if any pass found one, otherwise the longest partial list.
    numbers: pick((x) => (x.numbers.length === want ? x.numbers : null)) || results.map((x) => x.numbers).sort((a, b) => b.length - a.length)[0] || [],
    bonus: null,
    golden: pick((x) => x.golden) || "",
    encore: pick((x) => x.encore) || "",
  };
  const distinct = [...new Set(balls)];
  // Balls in reading order: the first `want` are the winning numbers, the next one is the bonus.
  if (distinct.length >= want) r.numbers = distinct.slice(0, want).sort((a, b) => a - b);
  r.bonus = (distinct.length >= want + 1 ? distinct[want] : null) ||
    results.map((x) => x.bonus).find((b) => b && !r.numbers.includes(b)) || null;
  r.found = (r.date ? 1 : 0) + (r.numbers.length === want ? 1 : 0) + (r.bonus ? 1 : 0) + (r.golden ? 1 : 0) + (r.encore ? 1 : 0);
  r.total = lottery.goldBall ? 5 : 4;
  return r;
}

let winForm = null;
function viewWinningEdit(main, id) {
  const existing = id && id !== "new" ? S.winning.find((w) => w.id === id) : null;
  const lot = existing ? existing.lottery : winLottery;
  const key = existing ? existing.id : `new-${lot.id}`;
  if (!winForm || winForm.key !== key) {
    winForm = {
      key, date: existing?.drawDate || "", numbers: new Set(existing?.numbers || []),
      bonus: existing ? two(existing.bonus) : "", golden: existing?.goldenBall || "", encore: existing?.encore || "",
      // MAXMILLIONS sets, one per line ("03 09 17 25 31 44 50").
      maxMillions: (existing?.maxMillionsSets || []).map((set) => set.map(two).join(" ")).join("\n"),
    };
  }
  const f = winForm;
  main.innerHTML = `<h1>${existing ? "Edit" : "Add"} ${esc(lot.name)} draw</h1>
    <div class="card">
      <h3>Scan from photo</h3>
      <p class="small muted">Choose or take a photo of the draw results (OLG app, olg.ca or a screenshot). The text is read in this browser and the photo isn't uploaded or kept.</p>
      <label class="btn secondary" id="scanLabel">Choose photo<input type="file" accept="image/*" id="scanFile" hidden></label>
      <p class="small ${f.scanError ? "error" : "muted"}" id="scanMsg">${esc(f.scanMsg || "")}</p>
    </div>
    <p class="small muted">Or enter the draw by hand:</p>
    <label class="field"><span>Draw date</span><input type="date" id="wDate" value="${esc(f.date)}"></label>
    <h2>Winning numbers</h2>${pickerHtml("win", f.numbers, lot)}
    <label class="field"><span>Bonus number (01–${lot.max})</span><input type="text" inputmode="numeric" id="wBonus" maxlength="2" value="${esc(f.bonus)}"></label>
    ${lot.goldBall ? `<label class="field"><span>Golden Ball (XXXXXXXX-XX, blank if unknown)</span><input type="text" inputmode="numeric" id="wGolden" maxlength="11" value="${esc(f.golden)}"></label>` : ""}
    <label class="field"><span>Encore (7 digits, blank if unknown)</span><input type="text" inputmode="numeric" id="wEncore" maxlength="7" value="${esc(f.encore)}"></label>
    ${lot.maxMillions ? `<label class="field"><span>MAXMILLIONS numbers (optional)</span>
      <textarea id="wMaxMillions" rows="3" placeholder="One set of ${lot.pick} numbers per line">${esc(f.maxMillions)}</textarea>
      <span class="small muted">Only on draws that had MAXMILLIONS.</span></label>` : ""}
    <p><button class="btn block" id="saveWin" data-busy-disable>Save</button></p>`;
  bindPicker(main, "win", f.numbers, null, lot.pick);
  $("#scanFile").onchange = async (e) => {
    const input = e.target;
    const file = input.files && input.files[0];
    input.value = ""; // let go of the photo straight away
    if (!file) return;
    const msg = $("#scanMsg");
    $("#scanLabel").classList.add("disabled");
    msg.className = "small muted";
    msg.textContent = "Reading the photo… (the first time also loads the text reader, about 10 MB)";
    setBusy(1);
    try {
      const { texts, balls } = await readPhotoText(file, (p) => { msg.textContent = `Reading the photo… ${Math.round(p * 100)}%`; }, lot.max);
      const r = mergeDraws(texts.map((t) => parseDrawText(t, lot)), balls, lot);
      if (r.found === 0 && !r.numbers.length) {
        f.scanError = true;
        f.scanMsg = "No draw details found in that photo. Try a sharper, closer photo, or enter the numbers by hand.";
      } else {
        if (r.date) f.date = r.date;
        if (r.numbers.length) f.numbers = new Set(r.numbers);
        if (r.bonus) f.bonus = two(r.bonus);
        if (r.golden) f.golden = r.golden;
        if (r.encore) f.encore = r.encore;
        f.scanError = false;
        f.scanMsg = `Filled in ${r.found} of ${r.total} details from the photo${r.numbers.length && r.numbers.length < lot.pick ? ` (only ${r.numbers.length} of the ${lot.pick} numbers were readable: add the rest)` : ""}. Check everything against the photo before saving.`;
      }
    } catch (err) {
      console.error(err);
      f.scanError = true;
      f.scanMsg = "Couldn't read the photo. You can enter the numbers by hand.";
    } finally {
      setBusy(-1);
      if (winForm === f && location.hash.includes("winning-edit")) viewWinningEdit(main, id);
    }
  };
  $("#wDate").oninput = (e) => (f.date = e.target.value);
  $("#wBonus").oninput = (e) => { e.target.value = e.target.value.replace(/\D/g, "").slice(0, 2); f.bonus = e.target.value; };
  const mmEl = $("#wMaxMillions");
  if (mmEl) mmEl.oninput = (e) => (f.maxMillions = e.target.value);
  const goldEl = $("#wGolden");
  if (goldEl) goldEl.oninput = (e) => {
    const d = e.target.value.replace(/\D/g, "").slice(0, 10);
    e.target.value = d.length > 8 ? `${d.slice(0, 8)}-${d.slice(8)}` : d;
    f.golden = e.target.value;
  };
  $("#wEncore").oninput = (e) => { e.target.value = e.target.value.replace(/\D/g, "").slice(0, 7); f.encore = e.target.value; };
  $("#saveWin").onclick = async () => {
    const nums = sortNums([...f.numbers]);
    const bonus = Number(f.bonus);
    const maxMillions = lot.maxMillions
      ? f.maxMillions.split(/\r?\n/).filter((l) => l.trim()).map((l) => sortNums((l.match(/\d{1,2}/g) || []).map(Number)))
      : [];
    const mmProblem = maxMillions.map((set, i) => { const v = validate(set, lot); return v ? `MAXMILLIONS line ${i + 1}: ${v}` : null; }).find(Boolean);
    const problem =
      validate(nums, lot) ||
      (!/^\d{4}-\d{2}-\d{2}$/.test(f.date) ? "Pick the draw date." : null) ||
      (!(bonus >= 1 && bonus <= lot.max) ? `Bonus number must be 01–${lot.max}.` : null) ||
      (nums.includes(bonus) ? `Bonus number can't be one of the ${lot.pick} winning numbers.` : null) ||
      (lot.goldBall && f.golden && !/^\d{8}-\d{2}$/.test(f.golden) ? "Golden Ball must look like XXXXXXXX-XX, or be blank." : null) ||
      (f.encore && !/^\d{7}$/.test(f.encore) ? "Encore must be 7 digits, or blank." : null) ||
      mmProblem ||
      (S.winning.some((w) => !w.builtIn && w.id !== existing?.id && w.lottery.id === lot.id && w.drawDate === f.date) ? `A ${lot.name} record for ${f.date} already exists.` : null);
    if (problem) { toast(problem); return; }
    const record = { lottery: lot, drawDate: f.date, numbers: nums, bonus, goldenBall: lot.goldBall ? f.golden : "", encore: f.encore, maxMillions };
    const ok = await run(() => A.saveWinning(existing?.builtIn ? null : existing?.id, record).then(() => true), "Winning numbers saved");
    if (ok) { winForm = null; winYear = f.date.slice(0, 4); go("winning"); }
  };
}

// ---------------------------------------------------------------- generate & publish
const eligible = (g) => S.users.filter((u) => (g.memberIds || []).includes(u.uid) && isApproved(u));

async function doGenerate(g) {
  const members = eligible(g);
  if (!members.length) { toast("This group has no approved members."); return; }
  S.draft = null; S.draftGroupId = g.id;
  const lot = S.draftLottery;
  await run(async () => {
    const excluded = await A.loadExcluded();
    // Combinations in rounds that are still open aren't reserved yet; avoid them too.
    S.pubs.filter((p) => p.isOpen).forEach((p) => p.assignmentList.forEach((a) => excluded.add(comboKey(a.numbers))));
    try {
      const combos = generate(members.length, excluded, { lottery: lot });
      S.draft = members.map((user, i) => ({ user, nums: combos[i] }));
      await setDoc(doc(collection(db, "auditLog")), auditDoc("NUMBERS_GENERATED", `${g.name}: ${combos.length} ${lot.name} combinations generated for review`));
    } catch (e) {
      if (e instanceof NotEnoughCombinationsError) alertBox(e.message); else throw e;
    }
  });
  render();
}

function viewGenerate(main) {
  const g = S.groups.find((x) => x.id === S.draftGroupId);
  const n = g ? eligible(g).length : 0;
  const lot = S.draftLottery;
  let h = `<h1>Generate numbers</h1>`;
  if (!S.draft) {
    h += `<h2>1. Choose the lottery</h2>${lotteryChips(lot, "data-genlot")}
      <p class="muted small">${esc(lot.name)}: ${lot.pick} numbers from 1 to ${lot.max}, drawn every ${esc(lot.drawDays)}.</p>`;
    h += `<h2>2. Choose a group</h2>`;
    h += S.groups.length ? S.groups.map((x) => `<label class="check"><input type="radio" name="grp" value="${esc(x.id)}" ${x.id === S.draftGroupId ? "checked" : ""}>
      <span class="grow"><div>${esc(x.name)}</div><div class="small muted">${eligible(x).length} approved members</div></span></label>`).join("") : `<p class="muted">Create a group first.</p>`;
    h += `<h2>3. Generate</h2><p class="muted">${!g ? "Select a group above." :
      n <= lot.exclusiveLimit ? `${n} members: every member gets ${lot.pick} numbers and no number is shared between members.`
        : `${n} members: numbers may repeat between members, but every combination is unique.`}</p>
      <p class="muted small">Past winning combinations and every combination ever published are excluded.</p>
      <button class="btn block" id="genBtn" ${g ? "" : "disabled"} data-busy-disable>Generate ${esc(lot.name)} combinations</button>`;
  } else {
    h += `<div class="card mine"><h3>Review: ${esc(g?.name || "")}, ${esc(lot.name)}</h3><div class="muted small">Not sent yet. Members see these after you send them for review.</div></div>`;
    h += S.draft.map(({ user, nums }) => `<div class="card"><h3>${esc(user.name)}</h3>${balls(nums)}</div>`).join("");
    h += `<div class="row" style="margin:12px 0"><button class="btn outline grow" id="regen" data-busy-disable>Regenerate</button>
      <button class="btn outline grow" id="discard" data-busy-disable>Discard</button></div>
      <button class="btn block" id="publish" data-busy-disable>Send to members for review</button>`;
  }
  h += `<p class="small muted" style="margin-top:20px">These combinations are for group organisation and entertainment. Excluding past winners does not improve the odds of any future draw.</p>`;
  main.innerHTML = h;
  main.querySelectorAll("[data-genlot]").forEach((b) => (b.onclick = () => { S.draftLottery = lotteryOf(b.dataset.genlot); render(); }));
  main.querySelectorAll('input[name="grp"]').forEach((r) => (r.onchange = () => { S.draftGroupId = r.value; render(); }));
  const gb = $("#genBtn"); if (gb) gb.onclick = () => g && doGenerate(g);
  const rg = $("#regen"); if (rg) rg.onclick = () => g && doGenerate(g);
  const ds = $("#discard"); if (ds) ds.onclick = () => { S.draft = null; render(); };
  const pb = $("#publish");
  if (pb) pb.onclick = () => modal({
    title: "Send to members?",
    body: `<p>Every member of ${esc(g?.name || "the group")} can review their ${esc(lot.name)} numbers, change them as often as they like, and lock them in. When everyone has locked in, you lock the round and publish the final numbers.</p>`,
    ok: "Send",
    onOk: async () => {
      setBusy(1);
      try {
        const pid = await A.sendForReview(g, S.draft, lot);
        S.draft = null;
        toast("Sent to the group. Members can now review and lock in their numbers.");
        go(`pub/${pid}`);
      } catch (e) {
        console.error(e);
        toast(friendly(e));
      } finally { setBusy(-1); }
      return false;
    },
  });
}

// ---------------------------------------------------------------- audit
function viewAudit(main) {
  main.innerHTML = `<h1>Audit trail</h1>` + (S.audit.length ? S.audit.map((e) => `<div class="card">
    <div class="row"><strong class="grow">${esc(cap((e.action || "").replace(/_/g, " ").toLowerCase()))}</strong><span class="muted small">${fmt(e.at)}</span></div>
    <div>${esc(e.details)}</div><div class="muted small">by ${esc(e.byName)}</div></div>`).join("") : `<p class="muted">No activity yet.</p>`);
}

render();
