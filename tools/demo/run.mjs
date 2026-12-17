// Local demo: starts the Firebase emulators on this PC, fills them with made-up people and data,
// and serves the web app at http://localhost:5180. Nothing here touches the live project.
//   node tools/demo/run.mjs        (stop with Ctrl+C; all demo data is thrown away)
// Needs the Firebase CLI and Java 21+ (Android Studio's own Java is used when found).
import { spawn, execSync } from "node:child_process";
import { createServer } from "node:http";
import { readFile } from "node:fs/promises";
import { existsSync, readFileSync } from "node:fs";
import { dirname, extname, join, normalize, sep } from "node:path";
import { fileURLToPath } from "node:url";
import { nextDrawDate, torontoDay } from "../../web/public/js/drawmatch.js";
import { L649, LMAX } from "../../web/public/js/lotteries.js";

const here = dirname(fileURLToPath(import.meta.url)), root = join(here, "..", ".."), web = join(root, "web", "public");
const PROJECT = "demo-lotto", PORT = 5180, AUTH = "http://127.0.0.1:9099", FS = "http://127.0.0.1:8080";
const accounts = JSON.parse(readFileSync(join(here, "accounts.json"), "utf8"));

// ---------- emulators ----------
const env = { ...process.env };
const jbr = "C:\\Program Files\\Android\\Android Studio\\jbr";
if (existsSync(jbr)) {
  env.JAVA_HOME = jbr;
  const key = Object.keys(env).find((k) => k.toLowerCase() === "path") || "PATH";
  env[key] = `${jbr}\\bin;${env[key]}`;
}
const emu = spawn(`firebase emulators:start --only auth,firestore --project ${PROJECT}`, { cwd: root, env, shell: true, stdio: ["ignore", "pipe", "inherit"] });
let stopping = false;
const stop = () => {
  if (stopping) return;
  stopping = true;
  try { if (process.platform === "win32") execSync(`taskkill /pid ${emu.pid} /T /F`, { stdio: "ignore" }); else emu.kill("SIGINT"); } catch { /* already gone */ }
  process.exit();
};
process.on("SIGINT", stop); process.on("SIGTERM", stop);
await new Promise((res, rej) => {
  emu.stdout.on("data", (d) => { process.stdout.write(d); if (String(d).includes("All emulators ready")) res(); });
  emu.on("exit", (c) => { if (!stopping) rej(new Error(`The emulators stopped (code ${c}).`)); });
});

// ---------- demo data (written as "owner", which skips the security rules) ----------
const call = async (url, body, method = "POST") => {
  const r = await fetch(url, { method, headers: { "Content-Type": "application/json", Authorization: "Bearer owner" }, body: JSON.stringify(body) });
  if (!r.ok) throw new Error(`${url}: ${r.status} ${await r.text()}`);
};
const val = (v) => v === null ? { nullValue: null } : v instanceof Date ? { timestampValue: v.toISOString() } : Array.isArray(v) ? { arrayValue: { values: v.map(val) } }
  : typeof v === "object" ? { mapValue: { fields: fields(v) } } : typeof v === "boolean" ? { booleanValue: v } : typeof v === "number" ? { integerValue: String(v) } : { stringValue: v };
const fields = (o) => Object.fromEntries(Object.entries(o).map(([k, v]) => [k, val(v)]));
const put = (path, data) => call(`${FS}/v1/projects/${PROJECT}/databases/(default)/documents/${path}`, { fields: fields(data) }, "PATCH");

const now = Date.now(), ago = (h) => new Date(now - h * 3600e3), day = (h) => { const d = ago(h), p = (n) => String(n).padStart(2, "0"); return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`; };
const clock = (h) => `${String(ago(h).getHours()).padStart(2, "0")}:${String(ago(h).getMinutes()).padStart(2, "0")}`;
const name = Object.fromEntries(accounts.users.map((u) => [u.uid, u.name]));
for (const u of accounts.users) {
  await call(`${AUTH}/identitytoolkit.googleapis.com/v1/projects/${PROJECT}/accounts`, { localId: u.uid, email: u.email, password: accounts.password, displayName: u.name });
  await put(`users/${u.uid}`, { name: u.name, email: u.email, phone: "", role: u.role, status: u.status, permissions: {}, fcmTokens: [], createdAt: ago(100) });
}
const key = (n) => n.map((x) => String(x).padStart(2, "0")).join("-");
const people = ["demoAlex", "demoSam", "demoPriya", "demoMarco"];
const sets = [[3, 11, 19, 27, 34, 45], [5, 14, 22, 30, 38, 47], [1, 9, 17, 25, 33, 41], [7, 12, 20, 28, 36, 49]];
await put("groups/demoGroup", { name: "Hillcrest Demo", memberIds: people, memberNames: Object.fromEntries(people.map((p) => [p, name[p]])), createdAt: ago(90) });
await put("publications/demoRound", {
  lottery: "649", groupId: "demoGroup", groupName: "Hillcrest Demo", adminUid: "demoAlex", adminName: name.demoAlex, memberIds: people, status: "open", createdAt: ago(5),
  assignments: Object.fromEntries(people.map((p, i) => [p, { name: name[p], numbers: sets[i], originalNumbers: sets[i], comboKey: key(sets[i]), modified: false, modCount: 0, lockedIn: i === 1 }])),
});
await put("winningNumbers/demoDraw", { lottery: "649", drawDate: day(48), numbers: [4, 13, 21, 29, 37, 44], comboKey: "04-13-21-29-37-44", bonus: 8, goldenBall: "", encore: "0123456", maxMillions: [], updatedAt: ago(40) });

// Final rounds: 6/49 and Lotto Max with their draw added (some numbers match), and a 6/49 one still waiting for its draw.
const finalRound = async (id, lot, h, nums) => {
  for (const [i, n] of nums.entries()) await put(`usedCombos/${key(n)}`, { pubId: id, uid: people[i], groupId: "demoGroup", lottery: lot.id, type: "final", at: ago(h) });
  await put(`publications/${id}`, {
  lottery: lot.id, groupId: "demoGroup", groupName: "Hillcrest Demo", adminUid: "demoAlex", adminName: name.demoAlex, memberIds: people, status: "final", createdAt: ago(h + 5), finalizedAt: ago(h), finalizedByName: name.demoAlex,
  assignments: Object.fromEntries(people.map((p, i) => [p, { name: name[p], numbers: nums[i], originalNumbers: nums[i], comboKey: key(nums[i]), modified: false, modCount: 0, lockedIn: true, lockedAt: ago(h + 1) }])),
  });
};
const drawn = (id, lot, h, numbers, bonus) => put(`winningNumbers/${id}`, { lottery: lot.id, drawDate: nextDrawDate(lot, torontoDay(ago(h))), numbers, comboKey: key(numbers), bonus, goldenBall: "", encore: "7654321", maxMillions: [], updatedAt: ago(1) });
await finalRound("demoFinal649", L649, 200, [[2, 10, 18, 26, 34, 42], [4, 12, 20, 28, 36, 44], [6, 14, 22, 30, 38, 46], [8, 16, 24, 32, 40, 48]]);
await drawn("demoDraw649", L649, 200, [4, 18, 26, 34, 36, 47], 8);
await finalRound("demoFinalMax", LMAX, 210, [[1, 8, 15, 22, 29, 36, 43], [2, 9, 16, 23, 30, 37, 44], [3, 10, 17, 24, 31, 38, 45], [4, 11, 18, 25, 32, 39, 46]]);
await drawn("demoDrawMax", LMAX, 210, [8, 16, 23, 29, 43, 50, 51], 12);
await finalRound("demoFinalWait", L649, 1, [[5, 13, 21, 29, 37, 45], [7, 15, 23, 31, 39, 47], [9, 17, 25, 33, 41, 49], [1, 11, 19, 27, 35, 43]]);

// Two finalized splits, so the SplitBill pages aren't empty.
async function bill(code, b, payer, friends) {
  await put(`bills/${code}`, { code, currency: "CAD", payerId: payer, payerName: name[payer], locked: true, ...b });
  const entry = (uid, o) => put(`bills/${code}/splits/${code}_${uid}`, { billId: code, uid, manual: false, ...o });
  await entry(payer, { name: name[payer], role: "payer", status: "payer", joinedAt: b.createdAt });
  let i = 0;
  for (const [uid, status] of Object.entries(friends)) await entry(uid, { name: name[uid], role: "member", status, added: true, joinedAt: b.createdAt + ++i, requestedAt: status === "requested" ? now : 0, declinedAt: 0 });
}
await bill("DEMAB2", { shop: "Tim Hortons Central Pkwy", location: "325 Central Pkwy W, Mississauga, ON L5B 3J6", date: day(26), time: clock(26), totalCents: 2475, createdAt: now - 26 * 3600e3 }, "demoSam", { demoAlex: "owes", demoMarco: "settled" });
await bill("DEMCD3", { shop: "Namste McDonald", location: "3037 Clayhill Rd, Mississauga, ON L5B 4L2", date: day(3), time: clock(3), totalCents: 4130, createdAt: now - 3 * 3600e3 }, "demoAlex", { demoPriya: "requested", demoNina: "owes" });

// ---------- web server ----------
const TYPES = { ".html": "text/html; charset=utf-8", ".js": "text/javascript; charset=utf-8", ".css": "text/css; charset=utf-8", ".svg": "image/svg+xml", ".png": "image/png" };
const settings = { config: { apiKey: "demo", projectId: PROJECT, authDomain: "localhost" }, authUrl: AUTH, host: "127.0.0.1", firestorePort: 8080, accounts };
createServer(async (req, res) => {
  const path = decodeURIComponent(new URL(req.url, "http://x").pathname);
  const file = path === "/demo-panel.js" ? join(here, "panel.js") : normalize(join(web, path.endsWith("/") ? path + "index.html" : path));
  if (file !== join(here, "panel.js") && !file.startsWith(web + sep)) { res.writeHead(403).end(); return; }
  try {
    let body = await readFile(file);
    if (file.endsWith("index.html")) body = String(body).replace("</head>", `<script>window.LOTTO_DEMO = ${JSON.stringify(settings)};</script>\n<script type="module" src="/demo-panel.js"></script></head>`);
    res.writeHead(200, { "Content-Type": TYPES[extname(file)] || "application/octet-stream", "Cache-Control": "no-store" }).end(body);
  } catch { res.writeHead(404).end("Not found"); }
}).listen(PORT, "127.0.0.1", () => console.log(`\nLocal demo ready: http://localhost:${PORT}\nSecond person at the same time: http://127.0.0.1:${PORT}\n`));
