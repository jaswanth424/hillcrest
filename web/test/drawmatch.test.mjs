import { test } from "node:test";
import assert from "node:assert/strict";
import { torontoDay, nextDrawDate, matched } from "../public/js/drawmatch.js";
import { L649, LMAX } from "../public/js/lotteries.js";

// Same cases as app/src/test/.../DrawMatchTest.kt
test("6/49: the next Wednesday or Saturday after publishing", () => {
  assert.equal(nextDrawDate(L649, "2026-12-17"), "2026-12-19"); // Thursday → Saturday
  assert.equal(nextDrawDate(L649, "2026-12-20"), "2026-12-23"); // Sunday → Wednesday
});
test("Lotto Max: the next Tuesday or Friday after publishing", () => {
  assert.equal(nextDrawDate(LMAX, "2026-12-17"), "2026-12-18");
  assert.equal(nextDrawDate(LMAX, "2026-12-19"), "2026-12-22");
});
test("a draw on the publishing day doesn't count", () => {
  assert.equal(nextDrawDate(L649, "2026-12-16"), "2026-12-19");
  assert.equal(nextDrawDate(LMAX, "2026-12-18"), "2026-12-22");
});
test("month and year ends", () => {
  assert.equal(nextDrawDate(L649, "2026-12-30"), "2027-01-02");
  assert.equal(nextDrawDate(L649, "2028-02-28"), "2028-03-01");
});
test("the publishing day is the Toronto day", () => {
  assert.equal(torontoDay(new Date("2026-12-17T04:30:00Z")), "2026-12-16");
  assert.equal(torontoDay(new Date("2026-12-17T05:30:00Z")), "2026-12-17");
  assert.equal(torontoDay(new Date("2026-07-01T04:30:00Z")), "2026-07-01");
});
test("matched numbers", () => {
  assert.deepEqual(matched([44, 4, 20], [4, 12, 24, 37, 41, 44]), [4, 44]);
  assert.deepEqual(matched([1, 2], [4, 12]), []);
});
