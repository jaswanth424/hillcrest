// SplitBill rules without any screen or database code. Kotlin port: domain/SplitLogic.kt (tests mirror each other).

/** Shops offered in the New split list. "Other" lets people type any name and location. */
export const SHOPS = [
  { name: "Namste McDonald", location: "3037 Clayhill Rd, Mississauga, ON L5B 4L2" },
  { name: "Tim Hortons Central Pkwy", location: "325 Central Pkwy W, Mississauga, ON L5B 3J6" },
];
export const CURRENCIES = ["CAD", "USD", "EUR", "GBP", "INR", "AUD"];
export const MAX_NAME = 80;
const CODE_CHARS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"; // no 0/O, 1/I/L

const norm = (t) => String(t || "").trim().toLowerCase();
const pad = (n) => String(n).padStart(2, "0");

/** A 6-character bill code from 6 random bytes. */
export const codeFrom = (bytes) => [...bytes].slice(0, 6).map((x) => CODE_CHARS[x % CODE_CHARS.length]).join("");

/** Document id of one person's entry on a bill. */
export const splitId = (code, uid) => `${code}_${uid}`;

/** The bill code in a scanned QR link or in typed text, or null. */
export function parseCode(text) {
  const t = String(text || "");
  const m = /join[-/]([A-Z0-9]{6})(?![A-Z0-9])/i.exec(t) || /^\s*([A-Z0-9]{6})\s*$/i.exec(t);
  return m ? m[1].toUpperCase() : null;
}

/** "12.50", "$1,234.5" or "12,50" as cents; 0 when it isn't an amount. */
export function toCents(text) {
  let t = String(text ?? "").replace(/[^0-9.,]/g, "");
  if (!t.includes(".") && /,\d{1,2}$/.test(t)) t = t.replace(/,(\d{1,2})$/, ".$1"); // decimal comma
  t = t.replace(/,/g, "");
  if (!/^(\d+(\.\d*)?|\.\d+)$/.test(t)) return 0;
  return Math.round(parseFloat(t) * 100);
}

/** "Sam Lee" -> SL, "Sam" -> S */
export function initials(name) {
  const w = String(name || "").trim().split(/\s+/).filter(Boolean);
  if (!w.length) return "?";
  return (w.length > 1 ? [w[0], w[w.length - 1]] : [w[0]]).map((x) => [...x][0]).join("").toUpperCase();
}

/**
 * Equal shares in cents, never stored. The payer comes first, so the payer takes the extra cents.
 * @param bill {totalCents} @param entries [{uid, role, status, joinedAt}]
 */
export function calc(bill, entries) {
  const list = entries.slice().sort((a, b) =>
    (b.role === "payer") - (a.role === "payer") || (a.joinedAt || 0) - (b.joinedAt || 0) || (a.uid < b.uid ? -1 : a.uid > b.uid ? 1 : 0));
  const n = list.length || 1;
  const base = Math.floor(bill.totalCents / n);
  const rem = bill.totalCents - base * n;
  const members = list.map((s, i) => ({ s, share: base + (i < rem ? 1 : 0) }));
  const guests = members.filter((m) => m.s.role !== "payer");
  return {
    members, guests,
    settled: guests.filter((m) => m.s.status === "settled"),
    requests: guests.filter((m) => m.s.status === "requested"),
    outstanding: guests.filter((m) => m.s.status !== "settled").reduce((t, m) => t + m.share, 0),
  };
}

/** People for the friend picker: most shared splits first, then by name. counts: Map uid -> splits. */
export function rankPeople(people, counts, q) {
  const s = norm(q);
  return people.filter((p) => !s || norm(p.name).includes(s))
    .map((p) => ({ ...p, count: counts.get(p.id) || 0 }))
    .sort((a, b) => b.count - a.count || (norm(a.name) < norm(b.name) ? -1 : norm(a.name) > norm(b.name) ? 1 : 0));
}

/**
 * The names-only directory (members/{uid}) must list exactly the approved users. An admin's app
 * brings it in line: returns what to write and what to remove.
 */
export function directoryChanges(users, members) {
  const have = new Map(members.map((m) => [m.id, m.name]));
  const want = new Map(users.filter((u) => u.status === "approved" && u.name).map((u) => [u.uid, u.name.slice(0, MAX_NAME)]));
  return {
    set: [...want].filter(([id, name]) => have.get(id) !== name).map(([id, name]) => ({ id, name })),
    remove: [...have.keys()].filter((id) => !want.has(id)),
  };
}

/** A receipt belongs to a listed shop when its address has that postal code, or the name is the same. */
export function shopFromReceipt(r) {
  const flat = (s) => String(s || "").toUpperCase().replace(/\s/g, "");
  return SHOPS.find((s) => flat(r.location).includes(flat(s.location).slice(-6)) || (r.shop && norm(r.shop) === norm(s.name))) || null;
}

/** How far "Find coffee shops near me" looks, in metres: first NEAR_M, then WIDER_M when asked. */
export const NEAR_M = 100, WIDER_M = 500;
// OpenStreetMap files some coffee places (McDonald's, many Tim Hortons) under fast food; only those count from there.
const COFFEE = /coffee|caf[eé]|espresso|tim hortons|mcdonald|starbucks|second cup|country style|dunkin|do(ugh)?nut/i;

/** Metres between two points on the map. */
export function metresBetween(lat1, lon1, lat2, lon2) {
  const rad = Math.PI / 180, a = Math.sin(((lat2 - lat1) * rad) / 2) ** 2
    + Math.cos(lat1 * rad) * Math.cos(lat2 * rad) * Math.sin(((lon2 - lon1) * rad) / 2) ** 2;
  return Math.round(2 * 6371000 * Math.asin(Math.sqrt(a)));
}

/** Coffee shops within `radius` metres, nearest first. places: {name, kind, number, street, city, postcode, lat, lon}. */
export function nearbyShops(places, lat, lon, radius) {
  return places.filter((p) => p.name && (p.kind !== "fast_food" || COFFEE.test(p.name)))
    .map((p) => {
      const street = /drive-thr/i.test(p.street) ? "" : [p.number, p.street].filter(Boolean).join(" ");
      return { name: p.name.slice(0, 80), location: [street, p.city, p.postcode].filter(Boolean).join(", ").slice(0, 160), metres: metresBetween(lat, lon, p.lat, p.lon) };
    })
    .filter((s) => s.metres <= radius)
    .sort((a, b) => a.metres - b.metres);
}

const MONTHS = "janfebmaraprmayjunjulaugsepoctnovdec";

/** Shop, location, date (yyyy-mm-dd), time (HH:mm), total and currency found in receipt text. */
export function parseReceipt(text) {
  const lines = String(text || "").split(/\r?\n/).map((s) => s.trim()).filter(Boolean);
  const out = { shop: "", location: "", date: "", time: "", totalCents: 0, currency: "" };
  out.shop = (lines.find((l) => /[A-Za-z]{3,}/.test(l) && !/receipt|invoice|tel|phone|www\.|http|order|server/i.test(l)) || "").replace(/[^A-Za-z0-9_ &'.-]/g, "").trim();
  // The street and the postal code are often on two lines; the postal code is what finds a listed shop.
  const street = lines.find((l) => /\d+\s+[A-Za-z0-9_. ]+\b(st|street|ave|avenue|rd|road|blvd|dr|drive|way|ln|lane|hwy|cres|ct|pl|sq|pkwy|parkway)\b/i.test(l));
  const postal = lines.find((l) => /[A-Z]\d[A-Z]\s?\d[A-Z]\d/.test(l));
  out.location = [...new Set([street, postal].filter(Boolean))].join(", ") || lines.find((l) => /\b\d{5}(-\d{4})?\b/.test(l)) || "";
  let m;
  if ((m = text.match(/\b(20\d{2})[-/.](\d{1,2})[-/.](\d{1,2})\b/))) out.date = `${m[1]}-${pad(m[2])}-${pad(m[3])}`;
  else if ((m = text.match(/\b(\d{1,2})[-/.](\d{1,2})[-/.](\d{4}|\d{2})\b/))) {
    const a = +m[1], b = +m[2], y = +m[3] < 100 ? +m[3] + 2000 : +m[3];
    const [mo, d] = a > 12 ? [b, a] : [a, b];
    out.date = `${y}-${pad(mo)}-${pad(d)}`;
  } else if ((m = text.match(/\b(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\.?\s+(\d{1,2}),?\s+(20\d{2})\b/i))) {
    out.date = `${m[3]}-${pad(MONTHS.indexOf(m[1].toLowerCase()) / 3 + 1)}-${pad(m[2])}`;
  }
  if (out.date) { // a misread such as 2026-13-45 is worse than no date
    const [, mo, d] = out.date.split("-").map(Number);
    if (mo < 1 || mo > 12 || d < 1 || d > 31) out.date = "";
  }
  if ((m = text.match(/\b(\d{1,2}):([0-5]\d)(?::[0-5]\d)?\s*([AaPp])\.?[Mm]?\b/))) {
    out.time = `${pad((+m[1] % 12) + (/p/i.test(m[3]) ? 12 : 0))}:${m[2]}`;
  } else if ((m = text.match(/\b([01]?\d|2[0-3]):([0-5]\d)(?::[0-5]\d)?\b/))) out.time = `${pad(m[1])}:${m[2]}`;
  const amounts = (l) => [...l.matchAll(/(\d{1,3}(?:,\d{3})+|\d+)[.,](\d{2})\b/g)].map((x) => +x[1].replace(/,/g, "") * 100 + +x[2]);
  const totals = lines.filter((l) => /total|amount due|balance|amount paid|you paid/i.test(l) && !/sub\s*-?\s*total/i.test(l)).flatMap(amounts);
  const all = lines.flatMap(amounts);
  out.totalCents = totals.length ? Math.max(...totals) : all.length ? Math.max(...all) : 0;
  if (/€/.test(text)) out.currency = "EUR"; else if (/£/.test(text)) out.currency = "GBP"; else if (/₹|\bINR\b/.test(text)) out.currency = "INR";
  return out;
}
