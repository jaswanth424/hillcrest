import { test } from "node:test";
import assert from "node:assert/strict";
import { decideAlerts } from "../public/js/pubalerts.js";

// Same cases as app/src/test/.../PubAlertsTest.kt
const nums = [44, 4, 12, 24, 37, 41];
const pub = ({ status = "open", locked = false, admin = "adm", numbers = nums } = {}) =>
  ({ id: "p1", groupName: "Hillcrest", status, adminUid: admin, myNumbers: numbers, myLockedIn: locked });
const keys = (r) => r.alerts.map((a) => a.key);

test("new round shows my numbers once", () => {
  const r = decideAlerts("me", [pub()], new Set(), false);
  assert.equal(r.alerts.length, 1);
  assert.equal(r.alerts[0].title, "Your numbers for Hillcrest");
  assert.equal(r.alerts[0].body, "04 12 24 37 41 44\nReview them, change them if you like, then lock them in.");
  assert.equal(decideAlerts("me", [pub()], r.seen, false).alerts.length, 0);
});

test("final numbers after the round", () => {
  const s1 = decideAlerts("me", [pub()], new Set(), false).seen;
  const r = decideAlerts("me", [pub({ status: "final", locked: true })], s1, false);
  assert.deepEqual(keys(r), ["p1|final"]);
  assert.equal(r.alerts[0].body, "Your final numbers: 04 12 24 37 41 44");
  assert.equal(decideAlerts("me", [pub({ status: "final", locked: true })], r.seen, false).alerts.length, 0);
});

test("final seen first gives only the final alert", () => {
  const r = decideAlerts("me", [pub({ status: "final", locked: true })], new Set(), false);
  assert.deepEqual(keys(r), ["p1|final"]);
  assert.ok(r.seen.has("p1|open"));
});

test("admin who sent it and non-members get nothing", () => {
  assert.equal(decideAlerts("adm", [pub()], new Set(), false).alerts.length, 0);
  assert.equal(decideAlerts("me", [pub({ numbers: null })], new Set(), false).alerts.length, 0);
});

test("released lock alerts each time", () => {
  let seen = decideAlerts("me", [pub()], new Set(), false).seen;
  const l = decideAlerts("me", [pub({ locked: true })], seen, false);
  assert.equal(l.alerts.length, 0);
  const r1 = decideAlerts("me", [pub()], l.seen, false);
  assert.deepEqual(keys(r1), ["p1|released"]);
  assert.equal(r1.alerts[0].title, "Hillcrest: you can change your numbers again");
  seen = decideAlerts("me", [pub({ locked: true })], r1.seen, false).seen;
  assert.deepEqual(keys(decideAlerts("me", [pub()], seen, false)), ["p1|released"]);
});

test("first run shows only rounds still waiting for me", () => {
  const pubs = [
    { id: "a", groupName: "G", status: "open", adminUid: "adm", myNumbers: nums, myLockedIn: false },
    { id: "b", groupName: "G", status: "open", adminUid: "adm", myNumbers: nums, myLockedIn: true },
    { id: "c", groupName: "G", status: "final", adminUid: "adm", myNumbers: nums, myLockedIn: true },
  ];
  const r = decideAlerts("me", pubs, new Set(), true);
  assert.deepEqual(keys(r), ["a|open"]);
  assert.equal(decideAlerts("me", pubs, r.seen, false).alerts.length, 0);
});
