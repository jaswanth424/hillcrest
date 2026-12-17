// Run with:  node --test web/test
import test from "node:test";
import assert from "node:assert/strict";
import { generate, combosToRelease, comboKey, parseKey, validate, NotEnoughCombinationsError } from "../public/js/generator.js";

function seeded(seed) {
  let s = seed >>> 0 || 1;
  return (n) => { s ^= s << 13; s >>>= 0; s ^= s >>> 17; s ^= s << 5; s >>>= 0; return s % n; };
}

function assertValid(combos, n) {
  assert.equal(combos.length, n);
  combos.forEach((c) => assert.equal(validate(c), null));
  assert.equal(new Set(combos.map(comboKey)).size, n, "combinations must be unique");
}

test("groups up to 8 share no numbers", () => {
  for (let n = 1; n <= 8; n++) for (let seed = 1; seed <= 200; seed++) {
    const combos = generate(n, new Set(), { randInt: seeded(seed * 31 + n) });
    assertValid(combos, n);
    const all = combos.flat();
    assert.equal(new Set(all).size, all.length);
  }
});

test("larger groups get unique combinations, 8 per deck without overlap", () => {
  for (const n of [9, 15, 40, 200]) {
    const combos = generate(n, new Set(), { randInt: seeded(n) });
    assertValid(combos, n);
    for (let i = 0; i < n; i += 8) {
      const block = combos.slice(i, i + 8).flat();
      assert.equal(new Set(block).size, block.length);
    }
  }
});

test("excluded combinations are never generated", () => {
  const excluded = new Set();
  const randInt = seeded(7);
  for (let r = 0; r < 300; r++) {
    const combos = generate(12, excluded, { randInt });
    combos.forEach((c) => { assert.ok(!excluded.has(comboKey(c))); excluded.add(comboKey(c)); });
  }
  assert.equal(excluded.size, 3600);
});

test("stops instead of reusing when nothing is eligible", () => {
  const all = { has: () => true };
  assert.throws(() => generate(3, all, { maxAttempts: 20 }), NotEnoughCombinationsError);
  assert.throws(() => generate(10, all, { maxAttempts: 20 }), NotEnoughCombinationsError);
});

test("key format matches the Android app", () => {
  assert.equal(comboKey([41, 1, 22, 8, 30, 15]), "01-08-15-22-30-41");
  assert.deepEqual(parseKey("01-08-15-22-30-41"), [1, 8, 15, 22, 30, 41]);
});

test("validation", () => {
  assert.equal(validate([1, 2, 3, 4, 5, 49]), null);
  assert.ok(validate([1, 2, 3, 4, 5]));
  assert.ok(validate([1, 1, 3, 4, 5, 6]));
  assert.ok(validate([0, 2, 3, 4, 5, 6]));
  assert.ok(validate([1, 2, 3, 4, 5, 50]));
});

// ---------- Lotto Max: 7 numbers from 1 to 52 (same cases as NumberGeneratorTest.kt) ----------
import { LMAX } from "../public/js/lotteries.js?v=14";

test("Lotto Max: 7 members share no numbers", () => {
  assert.equal(LMAX.exclusiveLimit, 7);
  for (let i = 0; i < 50; i++) {
    const combos = generate(7, new Set(), { lottery: LMAX });
    assert.equal(combos.length, 7);
    for (const c of combos) { assert.equal(validate(c, LMAX), null); assert.ok(c.every((n) => n >= 1 && n <= 52)); }
    assert.equal(new Set(combos.flat()).size, 49);
  }
});

test("Lotto Max: big group has unique combinations", () => {
  const combos = generate(30, new Set(), { lottery: LMAX });
  assert.equal(combos.length, 30);
  assert.equal(new Set(combos.map(comboKey)).size, 30);
  for (const c of combos) assert.equal(validate(c, LMAX), null);
});

test("Lotto Max: validation and keys", () => {
  assert.equal(validate([1, 9, 17, 25, 31, 44, 52], LMAX), null);
  assert.equal(validate([1, 2, 3, 4, 5, 6], LMAX), "Pick exactly 7 numbers.");
  assert.equal(validate([1, 2, 3, 4, 5, 52]), "Numbers must be between 1 and 49.");
  assert.equal(comboKey([52, 1, 9, 17, 25, 31, 44]), "01-09-17-25-31-44-52");
  const first = generate(1, new Set(), { lottery: LMAX })[0];
  const again = generate(1, new Set([comboKey(first)]), { lottery: LMAX })[0];
  assert.notEqual(comboKey(first), comboKey(again));
});

test("deleting a round releases only combinations no other final round has", () => {
  // r1 reserved a, b and old (an earlier number); r2 reused b; c was reserved by r2 and reused by r1; d by a deleted round.
  const u = (o) => Object.entries(o).map(([key, pubId]) => ({ key, pubId }));
  const r3 = { id: "r3", keys: ["x"] };
  assert.deepEqual(combosToRelease("r1", ["a", "b", "c", "d"], u({ a: "r1", b: "r1", old: "r1", c: "r2", d: "gone", x: "r3" }), [{ id: "r2", keys: ["b", "c"] }, r3]), ["a", "old", "d"]);
  // Once r1 is gone too, deleting r2 releases what r1 had reserved.
  assert.deepEqual(combosToRelease("r2", ["b", "c"], u({ b: "r1", c: "r2", x: "r3" }), [r3]), ["b", "c"]);
});
