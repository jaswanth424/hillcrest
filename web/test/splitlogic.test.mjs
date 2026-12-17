// Mirrors app/src/test/.../SplitLogicTest.kt
import { test } from "node:test";
import assert from "node:assert/strict";
import { calc, codeFrom, directoryChanges, initials, metresBetween, nearbyShops, parseCode, parseReceipt, rankPeople, shopFromReceipt, splitId, toCents, SHOPS } from "../public/js/splitlogic.js";

const entry = (uid, o = {}) => ({ uid, role: "member", status: "owes", joinedAt: 1, ...o });
const payer = entry("pat", { role: "payer", status: "payer", joinedAt: 9 });

test("shares add up to the bill and the payer takes the extra cents", () => {
  const c = calc({ totalCents: 1000 }, [entry("a", { joinedAt: 2 }), entry("b", { joinedAt: 1 }), payer]);
  assert.deepEqual(c.members.map((m) => [m.s.uid, m.share]), [["pat", 334], ["b", 333], ["a", 333]]);
  assert.equal(c.members.reduce((t, m) => t + m.share, 0), 1000);
});

test("outstanding counts everyone who isn't settled", () => {
  const c = calc({ totalCents: 900 }, [payer, entry("a", { status: "settled" }), entry("b", { status: "requested" })]);
  assert.equal(c.outstanding, 300);
  assert.equal(c.settled.length, 1);
  assert.equal(c.requests.length, 1);
});

test("codes: random code, QR link, typed code", () => {
  assert.equal(codeFrom([0, 1, 2, 30, 31, 255]), "ABC9AH");
  assert.equal(splitId("ABC234", "u1"), "ABC234_u1");
  assert.equal(parseCode("https://x.web.app/#/split/join/abc234"), "ABC234");
  assert.equal(parseCode("https://x.web.app/#join-ABC234"), "ABC234");
  assert.equal(parseCode("  abc234 "), "ABC234");
  assert.equal(parseCode("https://example.com/other"), null);
  assert.equal(parseCode("ABC2345"), null);
  assert.equal(parseCode(""), null);
});

test("amounts", () => {
  assert.equal(toCents("12.5"), 1250);
  assert.equal(toCents("$1,234.56"), 123456);
  assert.equal(toCents("12,50"), 1250);
  assert.equal(toCents("1,234"), 123400);
  assert.equal(toCents("19.99"), 1999);
  assert.equal(toCents("abc"), 0);
  assert.equal(toCents("1.2.3"), 0);
  assert.equal(toCents(""), 0);
});

test("initials", () => {
  assert.equal(initials("Sam Lee"), "SL");
  assert.equal(initials("sam"), "S");
  assert.equal(initials("Ana Maria Cruz"), "AC");
  assert.equal(initials(" "), "?");
});

test("friend picker: most shared splits first, then name, with search", () => {
  const people = [{ id: "1", name: "Zoe" }, { id: "2", name: "adam" }, { id: "3", name: "Bea" }];
  const counts = new Map([["1", 2]]);
  assert.deepEqual(rankPeople(people, counts, "").map((p) => p.name), ["Zoe", "adam", "Bea"]);
  assert.deepEqual(rankPeople(people, counts, " BE ").map((p) => p.name), ["Bea"]);
});

test("directory lists exactly the approved users", () => {
  const users = [{ uid: "a", name: "Ann", status: "approved" }, { uid: "b", name: "Bob", status: "approved" },
    { uid: "c", name: "Cat", status: "rejected" }, { uid: "d", name: "Dan", status: "pending" }];
  const members = [{ id: "a", name: "Ann" }, { id: "b", name: "Bobby" }, { id: "c", name: "Cat" }, { id: "gone", name: "Gus" }];
  assert.deepEqual(directoryChanges(users, members), { set: [{ id: "b", name: "Bob" }], remove: ["c", "gone"] });
});

test("receipt: shop, address, date, time and total", () => {
  const r = parseReceipt("Tim Hortons\n325 Central Pkwy W\nMississauga ON L5B 3J6\nTel 905-555-0100\n12/16/2026 3:05 PM\nCoffee 2.10\nSubtotal 10.00\nTOTAL $11.30\nCash 20.00");
  assert.equal(r.shop, "Tim Hortons");
  assert.equal(r.location, "325 Central Pkwy W, Mississauga ON L5B 3J6");
  assert.equal(shopFromReceipt(r), SHOPS[1]);
  assert.equal(r.date, "2026-12-16");
  assert.equal(r.time, "15:05");
  assert.equal(r.totalCents, 1130);
  assert.equal(r.currency, "");
});

test("receipt: other date styles, currency and bad dates", () => {
  assert.equal(parseReceipt("Cafe Uno\nDec 5, 2026 14:20\n€7,50").date, "2026-12-05");
  assert.equal(parseReceipt("Cafe Uno\nDec 5, 2026 14:20\n€7,50").totalCents, 750);
  assert.equal(parseReceipt("Cafe Uno\nDec 5, 2026 14:20\n€7,50").currency, "EUR");
  assert.equal(parseReceipt("25/12/26").date, "2026-12-25");
  assert.equal(parseReceipt("2026-13-45").date, "");
  assert.equal(parseReceipt("").totalCents, 0);
});

test("receipt: listed shop found by postal code or name", () => {
  assert.equal(shopFromReceipt({ shop: "x", location: "325 Central, L5B3J6" }), SHOPS[1]);
  assert.equal(shopFromReceipt({ shop: "namste mcdonald", location: "" }), SHOPS[0]);
  assert.equal(shopFromReceipt({ shop: "Other", location: "1 King St" }), null);
});

test("nearby coffee shops: inside the radius, nearest first, no burger places", () => {
  const at = (name, kind, dLat, o = {}) => ({ name, kind, number: "", street: "", city: "Mississauga", postcode: "", lat: 43.59 + dLat, lon: -79.64, ...o });
  const places = [
    at("Second Cup", "cafe", 0.0008, { number: "4100", street: "Living Arts Drive", postcode: "L5B 4N3" }),
    at("McDonald's", "fast_food", 0.0002, { street: "Drive-thru for McDonald's", postcode: "L5B 4L2" }),
    at("Popeyes", "fast_food", 0.0001), at("", "cafe", 0.0001), at("Far Cafe", "cafe", 0.002),
  ];
  assert.deepEqual(nearbyShops(places, 43.59, -79.64, 100), [
    { name: "McDonald's", location: "Mississauga, L5B 4L2", metres: 22 },
    { name: "Second Cup", location: "4100 Living Arts Drive, Mississauga, L5B 4N3", metres: 89 },
  ]);
  assert.deepEqual(nearbyShops(places, 43.59, -79.64, 500).map((s) => s.name), ["McDonald's", "Second Cup", "Far Cafe"]);
  assert.equal(metresBetween(43.59, -79.64, 43.59, -79.638), 161);
});
