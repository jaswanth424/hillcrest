// SplitBill: split a coffee shop bill equally between friends (was the separate "Bean Split" app).
// Uses this app's sign-in, users and database. app.js calls initSplit() once and then:
//   start(me) / stop()          when an approved user is signed in / leaves
//   render(main, args) / leave() when a #/split/... page is shown / left
//   onUsers(users)              admins only: keeps the names-only directory in line with the approved users
// Build DOM with h() (text only). Never put database text into innerHTML.
import {
  doc, collection, collectionGroup, onSnapshot, query, where, getDoc, setDoc, updateDoc, deleteDoc, writeBatch,
} from "https://www.gstatic.com/firebasejs/12.6.0/firebase-firestore.js";
import {
  SHOPS, CURRENCIES, MAX_NAME, codeFrom, splitId, parseCode, toCents, initials, calc as calcShares, rankPeople,
  directoryChanges, shopFromReceipt, parseReceipt, nearbyShops, NEAR_M, WIDER_M,
} from "./splitlogic.js?v=23";

const QR_LIB = "https://cdnjs.cloudflare.com/ajax/libs/qrcode-generator/1.4.4/qrcode.min.js";
const SCAN_LIB = "https://cdn.jsdelivr.net/npm/jsqr@1.4.0/dist/jsQR.js";
const OCR_LIB = "https://cdn.jsdelivr.net/npm/tesseract.js@5/dist/tesseract.esm.min.js"; // same copy the photo scan uses

const PLACES = "https://photon.komoot.io/reverse"; // free search of OpenStreetMap; gets the position only when someone asks

// Also report when the server confirms what was cached; without it a "not found" can stay "Loading…".
const SERVER_TOO = { includeMetadataChanges: true };

// ---------------------------------------------------------------- helpers
const h = (tag, attrs, ...kids) => {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v == null || v === false) continue;
    if (k === "class") e.className = v;
    else if (k === "value") e.value = v;
    else if (k.startsWith("on")) e.addEventListener(k.slice(2), v);
    else e.setAttribute(k, v === true ? "" : v);
  }
  kids.flat(9).forEach((x) => { if (x != null && x !== false) e.append(x.nodeType ? x : document.createTextNode(String(x))); });
  return e;
};
const ICON = {
  plus: '<path d="M12 5v14M5 12h14"/>', check: '<path d="M20 6L9 17l-5-5"/>', up: '<path d="M21 15v4a2 2 0 01-2 2H5a2 2 0 01-2-2v-4M17 8l-5-5-5 5M12 3v12"/>',
  copy: '<rect x="9" y="9" width="13" height="13" rx="2"/><path d="M5 15H4a2 2 0 01-2-2V4a2 2 0 012-2h9a2 2 0 012 2v1"/>',
  x: '<path d="M18 6L6 18M6 6l12 12"/>', scan: '<path d="M3 7V5a2 2 0 012-2h2M17 3h2a2 2 0 012 2v2M21 17v2a2 2 0 01-2 2h-2M7 21H5a2 2 0 01-2-2v-2M7 12h10"/>',
  pin: '<path d="M21 10c0 7-9 13-9 13s-9-6-9-13a9 9 0 0118 0z"/><circle cx="12" cy="10" r="3"/>',
};
const ic = (n, s = 18) => {
  const v = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  for (const [k, x] of Object.entries({ viewBox: "0 0 24 24", width: s, height: s, fill: "none", stroke: "currentColor", "stroke-width": 2, "stroke-linecap": "round", "stroke-linejoin": "round", "aria-hidden": "true" })) v.setAttribute(k, x);
  v.innerHTML = ICON[n]; // fixed text above, never user data
  return v;
};
const norm = (t) => String(t || "").trim().toLowerCase();
const randomBytes = (n) => crypto.getRandomValues(new Uint8Array(n));
const money = (c, cur) => { try { return new Intl.NumberFormat("en-CA", { style: "currency", currency: cur || "CAD" }).format(c / 100); } catch { return (c / 100).toFixed(2); } };
const fmtWhen = (b) => {
  const d = new Date(`${b.date}T${b.time || "00:00"}`);
  if (isNaN(d)) return `${b.date || ""} ${b.time || ""}`.trim();
  return d.toLocaleDateString(undefined, { weekday: "short", month: "short", day: "numeric", year: "numeric" })
    + (b.time ? ", " + d.toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" }) : "");
};
const sumBy = (map) => Object.entries(map).filter(([, v]) => v > 0).map(([cur, v]) => money(v, cur)).join(" + ") || money(0, "CAD");
const chip = (t, k) => h("span", { class: "chip" + (k ? " " + k : "") }, t);

// Each person gets their own two-colour gradient: the next unused colour the first time this browser sees them.
const COLORS = (() => { try { return JSON.parse(localStorage.getItem("split_colors")) || {}; } catch { return {}; } })();
function colorFor(id) {
  if (!(id in COLORS)) {
    COLORS[id] = Math.max(-1, ...Object.values(COLORS)) + 1;
    try { localStorage.setItem("split_colors", JSON.stringify(COLORS)); } catch { /* private mode */ }
  }
  const hue = Math.round(COLORS[id] * 1375.08) / 10 % 360; // the golden angle keeps neighbours far apart
  return `background:linear-gradient(135deg,oklch(.56 .16 ${hue}),oklch(.42 .14 ${(hue + 70) % 360}))`;
}
const avatar = (name, id) => h("div", { class: "av", style: colorFor(id || name || "?"), "aria-hidden": "true" }, initials(name));

const scripts = {};
const loadScript = (src) => (scripts[src] ||= new Promise((res, rej) => {
  const s = document.createElement("script");
  s.src = src; s.onload = res;
  s.onerror = () => { delete scripts[src]; s.remove(); rej(new Error("Could not load " + src)); };
  document.head.append(s);
}));

/**
 * @param ctx {db, toast(text), go(path), replace(path), onChange()}: paths are the part after "#/".
 */
export function initSplit(ctx) {
  const { db, toast } = ctx;
  const newDraft = (currency = "CAD") => ({ pick: SHOPS[0].name, shop: "", location: "", date: "", time: "", total: "", currency, friends: [] });
  const fresh = () => ({
    me: null, bills: new Map(), entries: new Map(), mine: new Set(), watch: new Map(), lookup: {},
    people: new Map(), members: new Map(), membersLoaded: false, users: null, draft: newDraft(),
    seen: null, myStatus: new Map(), pendingJoin: null, unsubs: [], ready: false,
  });
  let S = fresh();
  let route = null;   // the shown page, e.g. "bill/ABC234"
  let sk = null;      // parts of the open bill page, patched in place
  let redraw = null;  // redraws the friend picker
  let stopCam = null;
  const root = h("div", { class: "bs" });

  const go = (p) => ctx.go("split" + (p ? "/" + p : ""));
  const replace = (p) => ctx.replace("split" + (p ? "/" + p : ""));

  // -------------------------------------------------------------- data
  const billRef = (code) => doc(db, "bills", code);
  const entryRef = (id) => doc(db, "bills", id.split("_")[0], "splits", id); // ids are CODE_uid
  const readError = (e) => {
    console.error("SplitBill:", e);
    if (S.me) toast("SplitBill can't read its data right now. Check your connection and try again.");
  };
  const safe = async (fn, msg) => {
    try { await fn(); return true; } catch (e) { console.error(e); toast(msg || "Could not save that. Check your connection and try again."); return false; }
  };

  function start(me) {
    if (S.me && S.me.uid === me.uid) return;
    stop();
    S.me = { uid: me.uid, name: (me.name || "Member").slice(0, MAX_NAME) };
    const mine = S; // ignore late results from a previous user
    const on = (ref, cb) => S.unsubs.push(onSnapshot(ref, SERVER_TOO, (s) => { if (S === mine) cb(s); }, readError));
    on(collection(db, "members"), (s) => {
      S.members = new Map(s.docs.map((d) => [d.id, { id: d.id, name: d.data().name || "" }]));
      if (!s.metadata.fromCache) { S.membersLoaded = true; publishMyName(); syncDirectory(); }
      changed();
    });
    on(collection(db, "users", me.uid, "people"), (s) => { S.people = new Map(s.docs.map((d) => [d.id, { ...d.data(), id: d.id }])); changed(); });
    on(query(collectionGroup(db, "splits"), where("uid", "==", me.uid)), (s) => {
      S.mine = new Set(s.docs.map((d) => d.data().billId));
      S.ready = true;
      S.mine.forEach(ensureWatch);
      changed();
    });
  }
  function stop() {
    leave();
    S.unsubs.forEach((u) => u());
    S.watch.forEach((l) => l.forEach((u) => u()));
    S = fresh();
    setTitle(0);
  }

  // The directory holds names only, so members can find each other without seeing e-mails.
  let publishing = false;
  function publishMyName() {
    if (publishing || S.members.get(S.me.uid)?.name === S.me.name) return;
    publishing = true;
    setDoc(doc(db, "members", S.me.uid), { name: S.me.name, addedAt: Date.now() }).catch((e) => console.warn("Directory:", e)).finally(() => { publishing = false; });
  }
  let syncing = false;
  async function syncDirectory() {
    if (!S.users || !S.membersLoaded || syncing) return;
    const c = directoryChanges(S.users, [...S.members.values()]);
    if (!c.set.length && !c.remove.length) return;
    syncing = true;
    let saved = false;
    try {
      const b = writeBatch(db);
      c.set.slice(0, 200).forEach((m) => b.set(doc(db, "members", m.id), { name: m.name, addedAt: Date.now() }));
      c.remove.slice(0, 200).forEach((id) => b.delete(doc(db, "members", id)));
      await b.commit();
      saved = true;
    } catch (e) { console.warn("Directory:", e); } finally { syncing = false; }
    if (saved) syncDirectory(); // someone may have been approved while this was being saved
  }
  function onUsers(users) { if (S.me && users.length) { S.users = users; syncDirectory(); } }

  function ensureWatch(code) {
    if (!S.me || S.watch.has(code)) return;
    const mine = S;
    const u1 = onSnapshot(billRef(code), SERVER_TOO, (s) => {
      if (S !== mine) return;
      if (s.exists()) { S.bills.set(code, s.data()); S.lookup[code] = "found"; }
      else { S.bills.delete(code); if (!s.metadata.fromCache) S.lookup[code] = "missing"; }
      changed();
    }, (e) => { if (S === mine) { S.lookup[code] = "error"; } readError(e); changed(); });
    const u2 = onSnapshot(collection(db, "bills", code, "splits"), (s) => {
      if (S !== mine) return;
      S.entries.set(code, s.docs.map((d) => ({ ...d.data(), _id: d.id })));
      changed();
    }, readError);
    S.watch.set(code, [u1, u2]);
  }

  function calc(code) {
    const bill = S.bills.get(code);
    return bill && S.entries.has(code) ? { bill, ...calcShares(bill, S.entries.get(code)) } : null;
  }
  const payerName = (c) => c.members.find((m) => m.s.role === "payer")?.s.name || c.bill.payerName || "The payer";
  const mineOf = (c) => c.members.find((m) => m.s.uid === S.me.uid);
  const toConfirm = () => [...S.mine].flatMap((id) => { const c = calc(id); return c && c.bill.payerId === S.me.uid ? c.requests.map((m) => ({ c, m })) : []; });

  let timer = 0;
  /** Coalesces database updates, then tells the user about news and refreshes what is on screen. */
  function changed() {
    if (timer) return;
    timer = setTimeout(() => {
      timer = 0;
      if (!S.me) return;
      notifyNews();
      if (root.isConnected) draw(false);
      redraw?.();
      ctx.onChange();
    }, 16);
  }

  // app.js names the tab after the page; only the "(n) " count of payments to confirm is added here.
  function setTitle(n) { document.title = (n ? `(${n}) ` : "") + document.title.replace(/^\(\d+\) /, ""); }
  function notifyNews() {
    const cur = new Set(), my = new Map();
    toConfirm().forEach(({ m }) => cur.add(m.s._id));
    for (const id of S.mine) {
      const c = calc(id), m = c && mineOf(c);
      if (m && m.s.role !== "payer") my.set(m.s._id, { st: m.s.status, shop: c.bill.shop, payer: payerName(c), declined: m.s.declinedAt });
    }
    if (S.seen) {
      const k = [...cur].find((x) => !S.seen.has(x));
      if (k) toast(`${toConfirm().find(({ m }) => m.s._id === k)?.m.s.name || "A friend"} says they settled up. Confirm it in SplitBill.`);
      for (const [id, v] of my) {
        const was = S.myStatus.get(id);
        if (was?.st === "requested" && v.st === "settled") toast(`${v.payer} confirmed your payment for ${v.shop}.`);
        else if (was?.st === "requested" && v.st === "owes" && v.declined) toast(`${v.payer} didn't confirm your payment for ${v.shop}.`);
      }
    }
    // Start comparing once every bill has loaded, so opening the app doesn't announce old requests.
    if (S.seen || (S.ready && [...S.mine].every((id) => S.entries.has(id) && (S.bills.has(id) || ["missing", "error"].includes(S.lookup[id]))))) { S.seen = cur; S.myStatus = my; }
    setTitle(cur.size);
  }

  // -------------------------------------------------------------- actions
  const memberEntry = (code, p, at) => ({ billId: code, uid: p.id, name: p.name.slice(0, MAX_NAME), role: "member", status: "owes", manual: !!p.manual, added: true, joinedAt: at, requestedAt: 0, declinedAt: 0 });
  const A = {
    async create(d) {
      let code = null;
      for (let i = 0; i < 5 && !code; i++) { const c = codeFrom(randomBytes(6)); if (!(await getDoc(billRef(c))).exists()) code = c; }
      if (!code) throw new Error("No free code");
      const now = Date.now(), me = S.me;
      await setDoc(billRef(code), { code, shop: d.shop, location: d.location, date: d.date, time: d.time, totalCents: d.totalCents, currency: d.currency, payerId: me.uid, payerName: me.name, locked: false, createdAt: now });
      await setDoc(entryRef(splitId(code, me.uid)), { billId: code, uid: me.uid, name: me.name, role: "payer", status: "payer", manual: false, joinedAt: now });
      const r = await Promise.allSettled(d.friends.map((p, i) => setDoc(entryRef(splitId(code, p.id)), memberEntry(code, p, now + i + 1))));
      if (r.some((x) => x.status === "rejected")) toast("The split was created, but some friends could not be added. Add them below.");
      return code;
    },
    addPerson: (code, p) => safe(() => setDoc(entryRef(splitId(code, p.id)), memberEntry(code, p, Date.now()))),
    async newPerson(name) {
      const id = "m_" + [...randomBytes(8)].map((x) => (x % 36).toString(36)).join("");
      return await safe(() => setDoc(doc(db, "users", S.me.uid, "people", id), { name, manual: true, addedAt: Date.now() })) ? { id, name, manual: true } : null;
    },
    remove: (s) => safe(() => deleteDoc(entryRef(s._id))),
    lock: (code, v) => safe(() => updateDoc(billRef(code), { locked: v })),
    async join(code) {
      S.pendingJoin = code;
      const ok = await safe(() => setDoc(entryRef(splitId(code, S.me.uid)), { billId: code, uid: S.me.uid, name: S.me.name, role: "member", status: "owes", manual: false, joinedAt: Date.now(), requestedAt: 0, declinedAt: 0 }),
        "Couldn't join. The split may have been finalized.");
      S.pendingJoin = null;
      if (ok) replace("bill/" + code); else changed();
    },
    request: (s) => safe(() => updateDoc(entryRef(s._id), { status: "requested", requestedAt: Date.now(), declinedAt: 0 })),
    undo: (s) => safe(() => updateDoc(entryRef(s._id), { status: "owes", requestedAt: 0 })),
    confirm: (s) => safe(() => updateDoc(entryRef(s._id), { status: "settled", settledAt: Date.now() })),
    decline: (s) => safe(() => updateDoc(entryRef(s._id), { status: "owes", declinedAt: Date.now(), requestedAt: 0 })),
    reopenPay: (s) => safe(() => updateDoc(entryRef(s._id), { status: "owes", requestedAt: 0, declinedAt: 0 })),
    async del(code) {
      // In one step, so a lost connection can't leave a bill with only some of its people.
      const b = writeBatch(db);
      (S.entries.get(code) || []).forEach((s) => b.delete(entryRef(s._id)));
      b.delete(billRef(code));
      const ok = await safe(() => b.commit());
      if (ok) { toast("Split deleted."); replace(""); }
    },
  };

  // -------------------------------------------------------------- rendering
  /** Shows the page for args (["new"], ["join", CODE], ["bill", CODE] or []). Safe to call on every data change. */
  function render(main, args) {
    const r = args.join("/");
    const nav = r !== route || root.parentNode !== main;
    if (nav) { stopScan(); sk = null; redraw = null; route = r; main.replaceChildren(root); }
    draw(nav);
  }
  function leave() { stopScan(); sk = null; redraw = null; route = null; root.replaceChildren(); root.remove(); }

  function draw(nav) {
    if (!S.me || route === null) return;
    const [view, a] = route.split("/");
    const code = (a || "").toUpperCase();
    // Pages with inputs aren't rebuilt when data arrives, so typing is never lost.
    if (!nav && (view === "new" || (view === "join" && !code))) return;
    if (view === "new") root.replaceChildren(viewNew());
    else if (view === "join") { if (code) ensureWatch(code); root.replaceChildren(viewJoin(code)); }
    else if (view === "bill" && code) { ensureWatch(code); if (!sk || sk.code !== code) root.replaceChildren(buildBill(code)); patchBill(); }
    else root.replaceChildren(viewHome());
  }

  /** What I owe and what I'm owed, per currency. */
  function sums() {
    const owe = {}, owed = {};
    if (S.me) [...S.mine].forEach((id) => {
      const c = calc(id); if (!c) return;
      const cur = c.bill.currency;
      if (c.bill.payerId === S.me.uid) owed[cur] = (owed[cur] || 0) + c.outstanding;
      else { const m = mineOf(c); if (m && m.s.status !== "settled") owe[cur] = (owe[cur] || 0) + m.share; }
    });
    return { owe: sumBy(owe), owed: sumBy(owed) };
  }
  // Lime = paid, outlined = still waiting.
  const dots = (on, of) => of > 0 && of <= 10 && h("span", { class: "dots", "aria-hidden": "true" }, Array.from({ length: of }, (_, i) => h("i", { class: "dot" + (i < on ? " on" : "") })));

  function viewHome() {
    const me = S.me.uid, sum = sums(), todo = toConfirm();
    const ids = [...S.mine].filter(calc).sort((a, b) => S.bills.get(b).createdAt - S.bills.get(a).createdAt);
    const amount = (t) => h("b", { class: "big" + (t.length > 9 ? " long" : "") }, t);
    const paper = h("div", { class: "paper" });
    const el = h("div", {}, h("section", { class: "court" }, h("div", { class: "court-in wide" }, h("h1", {}, "SplitBill"),
      h("div", { class: "score" }, h("div", {}, "You owe", amount(sum.owe)), h("i"), h("div", {}, "You're owed", amount(sum.owed))),
      h("div", { class: "acts" }, h("button", { class: "btn lime", onclick: () => go("new") }, "New split"), h("button", { class: "btn", onclick: () => go("join") }, "Join with code")))), paper);
    todo.forEach(({ c, m }) => paper.append(h("div", { class: "ask" },
      h("p", {}, h("b", {}, `${m.s.name} says they paid you ${money(m.share, c.bill.currency)}`), `${c.bill.shop}, ${fmtWhen(c.bill)}`),
      h("div", { class: "acts" }, h("button", { class: "btn", onclick: () => A.confirm(m.s) }, "Accept payment"), h("button", { class: "btn outline", onclick: () => A.decline(m.s) }, "Not received")))));
    paper.append(h("h2", {}, "Your splits"));
    if (!ids.length) {
      paper.append(S.ready && [...S.mine].every((id) => ["missing", "error"].includes(S.lookup[id]))
        ? h("p", { class: "muted" }, "No splits yet. Start one after you pay at the counter, or join a friend's split with their QR code.")
        : h("p", { class: "muted" }, "Loading…"));
      return el;
    }
    paper.append(h("div", { class: "rows" }, ids.map((id) => {
      const c = calc(id), b = c.bill, isP = b.payerId === me, mm = mineOf(c), paid = c.settled.length, of = c.guests.length;
      const [side, amt] = isP ? (!b.locked ? ["Still open", b.totalCents] : c.outstanding > 0 ? ["You're owed", c.outstanding] : ["Settled", b.totalCents])
        : [mm?.s.status === "settled" ? "Settled" : mm?.s.status === "requested" ? "Being checked" : b.locked ? "You owe" : "Your share so far", mm?.share || 0];
      return h("button", { class: "billrow", onclick: () => go("bill/" + id) },
        h("div", {}, h("b", {}, b.shop), h("div", { class: "muted" }, `${fmtWhen(b)}, ${isP ? "you" : payerName(c)} paid ${money(b.totalCents, b.currency)}`),
          h("div", {}, b.locked ? [dots(paid, of), of && paid === of ? "Everyone paid" : `${paid} of ${of} paid`] : `${c.members.length} ${c.members.length === 1 ? "person" : "people"} so far`)),
        h("div", { class: "amt" }, h("span", { class: "muted" }, side), h("b", { class: "big" }, money(amt, b.currency))));
    })));
    return el;
  }

  /** Reads a receipt in the browser. The photo is never uploaded or stored. */
  async function readReceipt(file, say, apply) {
    let url;
    try {
      say("Reading the receipt on your device…");
      url = URL.createObjectURL(file);
      const img = new Image(); img.src = url; await img.decode();
      const sc = Math.min(1, 1800 / Math.max(img.width, img.height)), cv = document.createElement("canvas");
      cv.width = img.width * sc; cv.height = img.height * sc;
      const g = cv.getContext("2d"); g.filter = "grayscale(1) contrast(1.4)"; g.drawImage(img, 0, 0, cv.width, cv.height);
      const ocr = await import(OCR_LIB);
      const w = await (ocr.default || ocr).createWorker("eng");
      let text = "";
      try { text = (await w.recognize(cv)).data.text || ""; } finally { await w.terminate(); }
      cv.width = cv.height = 0;
      const r = parseReceipt(text);
      const got = [r.shop, r.location, r.date, r.time, r.totalCents].some(Boolean);
      if (got) apply(r);
      say(got ? "Receipt read and photo discarded. Please check the details below." : "Could not read that photo. Please type the details.");
    } catch (e) { console.error(e); say("Could not read that photo. Please type the details."); } finally { if (url) URL.revokeObjectURL(url); }
  }

  // All approved users, plus the names I typed for friends without an account (private to me).
  const allPeople = () => [...[...S.members.values()].filter((p) => p.id !== S.me.uid).map((p) => ({ ...p, manual: false })), ...[...S.people.values()].filter((p) => p.manual)];
  function ranked(q) {
    const n = new Map();
    for (const id of S.mine) for (const s of S.entries.get(id) || []) n.set(s.uid, (n.get(s.uid) || 0) + 1);
    return rankPeople(allPeople(), n, q);
  }

  /** Search box + circles. isOn(id) says who is selected, toggle(person, on) changes it. */
  function peoplePicker(inputId, isOn, toggle) {
    const inp = h("input", { id: inputId, type: "text", placeholder: "Search or add, e.g. Sam Lee", maxlength: 30, autocomplete: "off", oninput: () => drawList() });
    const list = h("div", { class: "people", role: "group", "aria-label": "Your people" }), note = h("div", { class: "muted small", "aria-live": "polite" });
    const add = h("button", { class: "btn sm outline block", type: "button", onclick: () => addNew() });
    const exact = () => allPeople().find((p) => norm(p.name) === norm(inp.value));
    const pick = (p, on) => { toggle(p, on); drawList(); };
    let busy = false;
    async function addNew() {
      const n = inp.value.trim();
      if (!n || busy) return;
      busy = true;
      const p = await A.newPerson(n);
      busy = false;
      if (!p) return;
      inp.value = ""; S.people.set(p.id, p); pick(p, true); inp.focus();
    }
    inp.addEventListener("keydown", (e) => {
      if (e.key !== "Enter") return;
      e.preventDefault();
      const q = norm(inp.value);
      if (!q) return;
      const p = exact() || ranked(q)[0];
      if (!p) { addNew(); return; }
      inp.value = "";
      if (isOn(p.id)) drawList(); else pick(p, true);
    });
    function drawList() {
      const q = norm(inp.value), all = ranked(q), focus = list.contains(document.activeElement) ? document.activeElement.dataset.id : null;
      list.replaceChildren(...all.map((p) => {
        const on = !!isOn(p.id);
        return h("button", { class: "person" + (on ? " on" : ""), type: "button", "data-id": p.id, title: p.name, "aria-pressed": String(on), onclick: () => pick(p, !on) },
          h("span", { class: "ring" }, avatar(p.name, p.id), on && h("span", { class: "tick" }, ic("check", 12))), h("span", { class: "nm" }, p.name), h("span", { class: "muted ct" }, p.count ? `${p.count} ${p.count === 1 ? "split" : "splits"}` : "New"));
      }));
      if (focus) [...list.children].find((b) => b.dataset.id === focus)?.focus();
      note.textContent = all.length ? "" : q ? "Nobody with that name yet." : "Nobody else is here yet. Type a name to add a friend.";
      note.hidden = !note.textContent;
      add.hidden = !q || !!exact(); add.textContent = `Add “${inp.value.trim()}” as a friend without an account`;
    }
    redraw = drawList; drawList();
    return h("div", { class: "stack" }, inp, add, list, note);
  }

  const position = () => new Promise((ok, no) => {
    if (!navigator.geolocation) { no({ code: 2 }); return; }
    navigator.geolocation.getCurrentPosition((p) => ok(p.coords), no, { enableHighAccuracy: true, timeout: 15000, maximumAge: 30000 });
  });
  async function placesNear(lat, lon, radius) {
    const q = new URLSearchParams({ lat: lat.toFixed(5), lon: lon.toFixed(5), radius: String(radius / 1000), limit: "50" });
    for (const t of ["amenity:cafe", "amenity:fast_food", "shop:coffee"]) q.append("osm_tag", t);
    const stop = new AbortController(), timer = setTimeout(() => stop.abort(), 15000);
    try {
      const r = await fetch(`${PLACES}?${q}`, { signal: stop.signal, referrerPolicy: "no-referrer" });
      if (!r.ok) throw new Error("Places " + r.status);
      return (await r.json()).features.map(({ properties: p, geometry: g }) => ({ name: p.name || "", kind: p.osm_value, number: p.housenumber || "", street: p.street || "", city: p.city || "", postcode: p.postcode || "", lon: g.coordinates[0], lat: g.coordinates[1] }));
    } finally { clearTimeout(timer); }
  }

  /** "Find coffee shops near me": asks for the position, lists what is close, hands the chosen shop to onPick. */
  function nearbyFinder(onPick) {
    const note = h("div", { class: "muted small", "aria-live": "polite" }), list = h("div", { class: "rows", hidden: true });
    const say = (t) => { note.textContent = t; };
    const idle = () => say("Tapping sends your location once to an OpenStreetMap search service. We don't save it.");
    const wider = h("button", { class: "btn outline block", type: "button", hidden: true, onclick: () => find(WIDER_M) }, `Look within ${WIDER_M} metres`);
    const credit = h("div", { class: "muted small", hidden: true }, "Shop list from ", h("a", { href: "https://www.openstreetmap.org/copyright", target: "_blank", rel: "noopener" }, "© OpenStreetMap contributors"), ". Some shops may be missing.");
    const go = h("button", { class: "btn outline block", type: "button", onclick: () => find(NEAR_M) }, "Find coffee shops near me");
    const clear = () => { list.replaceChildren(); list.hidden = wider.hidden = credit.hidden = true; };
    async function find(radius) {
      clear(); go.disabled = true;
      try {
        say("Finding where you are…");
        const at = await position();
        say("Looking for coffee shops…");
        const shops = nearbyShops(await placesNear(at.latitude, at.longitude, radius), at.latitude, at.longitude, radius);
        const rough = at.accuracy > NEAR_M ? ` Your location is only accurate to about ${Math.round(at.accuracy)} metres, so the list may be off.` : "";
        say((shops.length ? `${shops.length} within ${radius} metres. Tap the one you're at.` : `No coffee shop found within ${radius} metres.${radius === WIDER_M ? " Choose Other and type its name." : ""}`) + rough);
        list.replaceChildren(...shops.map((s) => h("button", { class: "billrow", type: "button", onclick: () => { clear(); say(`${s.name} is filled in. You can still change it.`); onPick(s); } },
          h("div", {}, h("b", {}, s.name), s.location && h("div", { class: "muted small" }, s.location)), h("div", { class: "muted" }, `${s.metres} m`))));
        list.hidden = !shops.length; credit.hidden = false; wider.hidden = radius === WIDER_M;
      } catch (e) {
        console.warn("Nearby shops", e);
        say(e?.code === 1 ? "Location is turned off for this site. Allow it in your browser's site settings, or choose Other and type the shop."
          : e?.code === 2 || e?.code === 3 ? "Could not find where you are. Check that location is on and try again."
          : "Could not reach the shop search. Check your connection and try again.");
      } finally { go.disabled = false; }
    }
    idle();
    return h("div", { class: "stack near" }, go, note, list, wider, credit);
  }

  function viewNew() {
    const d = S.draft, now = new Date(), pad = (n) => String(n).padStart(2, "0");
    if (!d.date) { d.date = `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`; d.time = `${pad(now.getHours())}:${pad(now.getMinutes())}`; }
    const f = (id, label, type, key, extra) => h("div", {}, h("label", { class: "lbl", for: id }, label), h("input", { id, type, value: d[key], oninput: (e) => { d[key] = e.target.value; }, ...extra }));
    const msg = h("div", { class: "muted small", "aria-live": "polite" }, "Optional. The photo is read on your device and thrown away. It is never uploaded.");
    const fileIn = h("input", { type: "file", accept: "image/*", hidden: true, onchange: async (e) => {
      const file = e.target.files[0]; e.target.value = "";
      if (!file) return;
      await readReceipt(file, (t) => { msg.textContent = t; }, (r) => {
        const known = shopFromReceipt(r);
        if (known) d.pick = known.name;
        else if (r.shop || r.location) { d.pick = ""; d.shop = r.shop || d.shop; d.location = r.location || d.location; }
        if (r.date) d.date = r.date;
        if (r.time) d.time = r.time;
        if (r.totalCents) d.total = (r.totalCents / 100).toFixed(2);
        if (r.currency) d.currency = r.currency;
        shopSel.value = d.pick; drawShop();
        for (const [k, v] of Object.entries({ shop: d.shop, loc: d.location, date: d.date, time: d.time, total: d.total, cur: d.currency })) el.querySelector("#f-" + k).value = v;
      });
    } });
    const chips = h("div", { class: "chips" });
    const drawChips = () => chips.replaceChildren(...d.friends.map((p, i) => h("span", { class: "chip" }, p.name, h("button", { type: "button", class: "chip-x", "aria-label": "Remove " + p.name, onclick: () => { d.friends.splice(i, 1); drawChips(); redraw?.(); } }, ic("x", 14)))));
    const picker = peoplePicker("f-friend", (id) => d.friends.some((p) => p.id === id), (p, on) => { d.friends = d.friends.filter((x) => x.id !== p.id); if (on) d.friends.push({ id: p.id, name: p.name, manual: p.manual }); drawChips(); });
    const place = () => SHOPS.find((s) => s.name === d.pick);
    const shopSel = h("select", { id: "f-pick", onchange: (e) => { d.pick = e.target.value; drawShop(); } }, SHOPS.map((s) => h("option", { value: s.name, selected: s.name === d.pick }, s.name)), h("option", { value: "", selected: !place() }, "Other"));
    const shopAddr = h("div", { class: "muted small", "aria-live": "polite" });
    const shopOwn = h("div", { class: "stack" }, f("f-shop", "Shop name", "text", "shop", { placeholder: "Type any coffee shop", maxlength: 80 }), f("f-loc", "Location", "text", "location", { placeholder: "Street or area", maxlength: 160 }));
    const drawShop = () => { const s = place(); shopOwn.hidden = !!s; shopAddr.hidden = !s; shopAddr.textContent = s ? s.location : ""; };
    const near = nearbyFinder((s) => {
      d.pick = ""; d.shop = s.name; d.location = s.location;
      shopSel.value = ""; drawShop();
      el.querySelector("#f-shop").value = s.name; el.querySelector("#f-loc").value = s.location;
      shopSel.focus();
    });
    const create = h("button", { class: "btn block", type: "button", onclick: async () => {
      const cents = toCents(d.total);
      if (!cents) { toast("Enter the bill total."); el.querySelector("#f-total").focus(); return; }
      create.disabled = true;
      const p = place() || { name: d.shop.trim() || "Other", location: d.location.trim() };
      try {
        const code = await A.create({ shop: p.name, location: p.location, date: d.date, time: d.time, totalCents: cents, currency: d.currency, friends: d.friends });
        S.draft = newDraft(d.currency);
        replace("bill/" + code);
      } catch (e) { console.error(e); toast("Could not create the split. Check your connection and try again."); create.disabled = false; }
    } }, "Create split");
    const cur = h("select", { id: "f-cur", onchange: (e) => { d.currency = e.target.value; } }, CURRENCIES.map((c) => h("option", { value: c, selected: c === d.currency }, c)));
    const el = h("div", { class: "stack" }, h("h1", { class: "band" }, "New split"),
      h("label", { class: "drop" }, fileIn, ic("up", 22), h("div", {}, h("b", {}, "Scan or upload the bill photo")), msg),
      h("div", { class: "card stack" }, h("div", {}, h("label", { class: "lbl", for: "f-pick" }, "Coffee shop"), shopSel, shopAddr), near, shopOwn,
        h("div", { class: "grid2" }, f("f-date", "Date", "date", "date"), f("f-time", "Time", "time", "time")),
        h("div", { class: "grid2" }, f("f-total", "Bill total", "text", "total", { inputmode: "decimal", placeholder: "0.00" }), h("div", {}, h("label", { class: "lbl", for: "f-cur" }, "Currency"), cur))),
      h("div", { class: "card" }, h("label", { class: "lbl", for: "f-friend" }, "Friends with you (optional)"), picker, chips,
        h("div", { class: "muted small" }, "You can also let friends scan a QR code after you create the split. You're counted automatically.")),
      create);
    drawChips(); drawShop();
    return el;
  }

  function qrSvg(text) {
    const q = window.qrcode(0, "M"); q.addData(text); q.make();
    const n = q.getModuleCount(), ns = "http://www.w3.org/2000/svg";
    let p = "";
    for (let r = 0; r < n; r++) for (let c = 0; c < n; c++) if (q.isDark(r, c)) p += `M${c + 4} ${r + 4}h1v1h-1z`;
    const s = document.createElementNS(ns, "svg");
    for (const [k, v] of Object.entries({ viewBox: `0 0 ${n + 8} ${n + 8}`, "shape-rendering": "crispEdges", role: "img", "aria-label": "QR code to join this split" })) s.setAttribute(k, v);
    const path = document.createElementNS(ns, "path"); path.setAttribute("d", p); path.setAttribute("fill", "#111");
    s.append(path);
    return s;
  }
  const inviteLink = (code) => `${location.origin}${location.pathname}#/split/join/${code}`;

  function buildBill(code) {
    sk = { code, head: h("div", { class: "bleed" }), qr: h("div"), mem: h("div"), adm: h("div", { class: "stack" }) };
    const onBill = (id) => (S.entries.get(code) || []).find((s) => s.uid === id);
    sk.add = h("div", { class: "card", hidden: true }, h("label", { class: "lbl", for: "fname" }, "Add friends"),
      peoplePicker("fname", onBill, (p, on) => { if (on) A.addPerson(code, p); else { const s = onBill(p.id); if (s) A.remove(s); } }));
    return h("div", { class: "stack" }, sk.head, sk.qr, sk.mem, sk.add, sk.adm);
  }
  function drawQr(code, show) {
    if (!show) { sk.qr.replaceChildren(); sk.qrFor = null; return; }
    if (sk.qrFor === code) return;
    sk.qrFor = code;
    const link = inviteLink(code), box = h("div", { class: "qrbox" });
    sk.qr.replaceChildren(h("div", { class: "card center" }, box, h("div", { class: "code" }, code),
      h("p", { class: "muted small" }, "Friends open SplitBill, tap Join with code and scan this QR or type the code. Scanning with the phone's camera works too."),
      h("button", { class: "btn sm outline", onclick: async () => { try { await navigator.clipboard.writeText(link); toast("Invite link copied."); } catch { toast(link); } } }, ic("copy", 16), "Copy invite link")));
    loadScript(QR_LIB).then(() => box.replaceChildren(qrSvg(link))).catch(() => { box.replaceChildren(h("span", { class: "muted small" }, "The QR code can't be shown offline. Share the code below.")); });
  }
  function patchBill() {
    const code = sk.code, c = calc(code);
    if (!c) {
      const st = S.lookup[code];
      sk.head.replaceChildren(h("section", { class: "court" }, h("div", { class: "court-in" }, h("h1", {}, "Split"), h("p", {}, st === "missing" ? "This split does not exist (any more). Check the code." : st === "error" ? "This split can't be loaded right now." : "Loading…"))));
      drawQr(code, false); sk.mem.replaceChildren(); sk.adm.replaceChildren(); sk.admKey = null; sk.add.hidden = true;
      return;
    }
    const b = c.bill, isP = b.payerId === S.me.uid;
    if (!isP && !mineOf(c) && S.pendingJoin !== code) { replace("join/" + code); return; }
    const low = Math.min(...c.members.map((m) => m.share));
    const each = money(low, b.currency), n = c.members.length;
    sk.head.replaceChildren(h("section", { class: "court" }, h("div", { class: "court-in" }, h("h1", {}, b.shop),
      h("p", {}, [b.location, fmtWhen(b)].filter(Boolean).join(", ")), h("div", { class: "big total" }, money(b.totalCents, b.currency)),
      h("p", {}, `Paid by ${payerName(c)}. ${n === 1 ? "1 person so far." : `${n} people, ${c.members.some((m) => m.share !== low) ? "about " : ""}${each} each.`}`),
      h("p", {}, b.locked ? [dots(c.settled.length, c.guests.length), `${c.settled.length} of ${c.guests.length} paid, ${money(c.outstanding, b.currency)} still owed`] : "Still open. Amounts can change until the payer finalizes."))));
    drawQr(code, isP && !b.locked);
    sk.mem.replaceChildren(h("h2", {}, "Who was there"), h("div", { class: "rows" }, c.members.map((m) => memberRow(c, m, isP))));
    sk.add.hidden = !(isP && !b.locked);
    const key = isP ? `${b.locked}:${c.guests.some((m) => m.s.status !== "owes")}` : "";
    if (sk.admKey === key) return; // leave a half-confirmed Delete button alone
    sk.admKey = key;
    sk.adm.replaceChildren(...(isP ? [
      !b.locked ? h("div", { class: "card stack" }, h("div", { class: "muted small" }, "When everyone who was there has joined, finalize the split. The amounts lock and friends can settle up."), h("button", { class: "btn block", onclick: () => A.lock(code, true) }, "Finalize split"))
        : h("button", { class: "btn outline block", disabled: c.guests.some((m) => m.s.status !== "owes"), onclick: () => A.lock(code, false) }, "Reopen split (add or remove people)"),
      deleteButton(code)] : []));
  }
  function deleteButton(code) {
    let armed = false;
    const btn = h("button", { class: "btn danger block", onclick: () => {
      if (armed) { A.del(code); return; }
      armed = true; btn.textContent = "Tap again to delete for everyone";
      setTimeout(() => { armed = false; btn.textContent = "Delete this split"; }, 3500);
    } }, "Delete this split");
    return btn;
  }
  function memberRow(c, m, isP) {
    const s = m.s, b = c.bill, isMe = s.uid === S.me.uid, acts = [];
    let st;
    if (s.role === "payer") st = chip("Paid the bill", "ok");
    else if (s.status === "settled") st = chip("Settled", "ok");
    else if (s.status === "requested") st = chip(isP ? "Says paid" : "Awaiting confirm", "warn");
    else if (s.declinedAt) st = chip("Not confirmed", "bad");
    else st = chip(b.locked ? "Owes" : "Joined", "");
    if (s.role !== "payer" && isMe) {
      if (!b.locked) acts.push(h("span", { class: "muted small" }, "Waiting for the payer to finalize"));
      else if (s.status === "owes") acts.push(h("button", { class: "btn sm", onclick: () => A.request(s) }, ic("check", 16), "Settled up"));
      else if (s.status === "requested") acts.push(h("button", { class: "btn sm outline", onclick: () => A.undo(s) }, "Undo"));
    } else if (s.role !== "payer" && isP) {
      if (s.status === "requested") acts.push(h("button", { class: "btn sm", onclick: () => A.confirm(s) }, "Accept"), h("button", { class: "btn sm outline", onclick: () => A.decline(s) }, "Not received"));
      else if (s.status === "owes" && b.locked) acts.push(h("button", { class: "btn sm outline", onclick: () => A.confirm(s) }, "Mark paid"));
      else if (s.status === "settled") acts.push(h("button", { class: "btn sm outline", onclick: () => A.reopenPay(s) }, "Undo"));
      if (!b.locked) acts.push(h("button", { class: "btn sm link", "aria-label": "Remove " + s.name, onclick: () => A.remove(s) }, "Remove"));
    }
    return h("div", { class: "mem" }, avatar(s.name, s.uid), h("div", { class: "grow" }, h("div", {}, h("b", {}, s.name), isMe && h("span", { class: "muted" }, " (you)")), h("div", { class: "muted small" }, s.role === "payer" ? "Organizer" : s.manual || s.added ? "Added by payer" : "Joined with code")),
      h("div", { class: "right" }, h("b", {}, money(m.share, b.currency)), h("div", {}, st)), acts.length > 0 && h("div", { class: "row mem-acts" }, acts));
  }

  // -------------------------------------------------------------- join
  function stopScan() { if (stopCam) { stopCam(); stopCam = null; } }
  function viewJoin(code) {
    if (code) {
      const c = calc(code), el = h("div", { class: "stack" }, h("h1", { class: "band" }, "Join a split"));
      if (!c) {
        const st = S.lookup[code];
        el.append(h("div", { class: "card muted" }, st === "missing" ? `No split found for code ${code}.` : st === "error" ? "That split can't be loaded right now." : `Looking up ${code}…`), h("button", { class: "btn outline", onclick: () => replace("join") }, "Try another code"));
        return el;
      }
      const b = c.bill;
      if (mineOf(c) && S.pendingJoin !== code) { setTimeout(() => { if (route === "join/" + code || route?.toUpperCase() === "JOIN/" + code) replace("bill/" + code); }); return el; }
      const after = Math.floor(b.totalCents / (c.members.length + 1));
      el.append(h("div", { class: "card" }, h("b", { class: "big" }, b.shop), b.location && h("div", { class: "muted" }, b.location), h("div", { class: "muted" }, fmtWhen(b)), h("div", { class: "total" }, money(b.totalCents, b.currency)),
        h("div", { class: "muted" }, `Paid by ${payerName(c)}. ${c.members.length === 1 ? "1 person is" : c.members.length + " people are"} in so far. If you join, each pays about `, h("b", {}, money(after, b.currency)), ".")),
        b.locked ? h("div", { class: "card muted" }, `This split is already finalized. Ask ${payerName(c)} to reopen it.`)
          : h("button", { class: "btn block", disabled: S.pendingJoin === code, onclick: (e) => { e.currentTarget.disabled = true; A.join(code); } }, "Accept split"));
      return el;
    }
    const inp = h("input", { id: "jc", type: "text", class: "code-in", placeholder: "ABC234", maxlength: 80, autocapitalize: "characters", autocomplete: "off" });
    const find = (t) => { const c = parseCode(t); if (!c) { toast("That doesn't look like a SplitBill code or QR."); return; } go("join/" + c); };
    const decode = (source, w, hh) => {
      const cv = document.createElement("canvas"); cv.width = w; cv.height = hh;
      const g = cv.getContext("2d", { willReadFrequently: true }); g.drawImage(source, 0, 0, w, hh);
      return window.jsQR(g.getImageData(0, 0, w, hh).data, w, hh);
    };
    const video = h("video", { playsinline: true, muted: true, hidden: true }), vmsg = h("div", { class: "muted small", "aria-live": "polite" });
    const label = h("span", {}, "Scan QR with camera");
    const camBtn = h("button", { class: "btn block", type: "button", onclick: async () => {
      if (stopCam) { stopScan(); return; }
      try {
        await loadScript(SCAN_LIB);
        const st = await navigator.mediaDevices.getUserMedia({ video: { facingMode: "environment" } });
        if (!video.isConnected) { st.getTracks().forEach((t) => t.stop()); return; } // left the page meanwhile
        let on = true;
        stopCam = () => { on = false; st.getTracks().forEach((t) => t.stop()); video.hidden = true; vmsg.textContent = ""; label.textContent = "Scan QR with camera"; };
        video.srcObject = st; video.hidden = false; await video.play();
        vmsg.textContent = "Point the camera at the QR code."; label.textContent = "Stop camera";
        const tick = () => {
          if (!on) return;
          if (video.videoWidth) { const r = decode(video, video.videoWidth, video.videoHeight), c = r && parseCode(r.data); if (c) { stopScan(); find(c); return; } }
          setTimeout(tick, 120);
        };
        tick();
      } catch (e) { console.warn(e); stopScan(); vmsg.textContent = "Camera not available. Upload a photo of the QR code instead, or type the code."; }
    } }, ic("scan", 16), label);
    const up = h("input", { type: "file", accept: "image/*", hidden: true, onchange: async (e) => {
      const f = e.target.files[0]; e.target.value = "";
      if (!f) return;
      const u = URL.createObjectURL(f);
      try {
        await loadScript(SCAN_LIB);
        const im = new Image(); im.src = u; await im.decode();
        const sc = Math.min(1, 1600 / Math.max(im.width, im.height));
        const r = decode(im, Math.round(im.width * sc), Math.round(im.height * sc));
        if (r) find(r.data); else toast("No QR code found in that photo.");
      } catch { toast("Could not read that image."); } finally { URL.revokeObjectURL(u); }
    } });
    return h("div", { class: "stack" }, h("h1", { class: "band" }, "Join a split"), h("div", { class: "card stack" }, camBtn, video, vmsg, h("label", { class: "btn outline block" }, up, ic("up", 16), "Upload a photo of the QR")),
      h("form", { class: "card", onsubmit: (e) => { e.preventDefault(); find(inp.value); } }, h("label", { class: "lbl", for: "jc" }, "Or type the 6-character code"), h("div", { class: "row nowrap" }, inp, h("button", { class: "btn", type: "submit" }, "Find"))));
  }

  return {
    start, stop, onUsers, render, leave,
    /** For Home: what I owe and am owed, and payments waiting for my OK. */
    totals: sums,
    toConfirm: () => (S.me ? toConfirm().map(({ c, m }) => ({ code: c.bill.code, name: m.s.name, amount: money(m.share, c.bill.currency), shop: c.bill.shop, when: fmtWhen(c.bill) })) : []),
  };
}
