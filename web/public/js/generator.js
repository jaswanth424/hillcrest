// Combination engine for every lottery (Lotto 6/49 by default, Lotto Max: 7 numbers 1–52) — the same
// rules and key format as the Android app (app/src/main/java/com/lottogroup/app649/domain/NumberGenerator.kt),
// so both apps share one history.
//  1. lottery.pick different numbers 1..lottery.max per combination.
//  2. No two members of a publication get the same combination.
//  3. Past winning combinations are excluded.
//  4. Any combination ever published is excluded.
//  5. Up to lottery.exclusiveLimit members (8 for 6/49, 7 for Lotto Max): no shared numbers.
//     Bigger groups: dealt that many per shuffled deck, so overlap stays low.
// Throws NotEnoughCombinationsError rather than reuse an old combination.

import { L649 } from "./lotteries.js?v=22";

/**
 * Reserved combinations to release when a round is deleted: the ones it reserved or used, unless
 * another final round still has them. used: [{key, pubId}], others: the other final rounds [{id, keys}].
 */
export const combosToRelease = (roundId, roundKeys, used, others) => used
  .filter((u) => u.pubId === roundId || roundKeys.includes(u.key))
  .filter((u) => !others.some((o) => o.id === u.pubId || o.keys.includes(u.key)))
  .map((u) => u.key);

export const MIN = 1, MAX = 49, PICK = 6;
export const FULLY_EXCLUSIVE_LIMIT = Math.floor(MAX / PICK); // 8

export class NotEnoughCombinationsError extends Error {}

const pad = (n) => String(n).padStart(2, "0");
export const sortNums = (nums) => [...nums].sort((a, b) => a - b);

/** Canonical key, e.g. "01-08-15-22-30-41". Used as the usedCombos document id. */
export const comboKey = (nums) => sortNums(nums).map(pad).join("-");
export const parseKey = (key) => key.split("-").map(Number);

export function validate(nums, lottery = L649) {
  const { pick, max } = lottery;
  if (nums.length !== pick) return `Pick exactly ${pick} numbers.`;
  if (new Set(nums).size !== pick) return "Numbers must all be different.";
  if (nums.some((n) => !Number.isInteger(n) || n < MIN || n > max)) return `Numbers must be between ${MIN} and ${max}.`;
  return null;
}

function secureRandomInt(maxExclusive) {
  const c = globalThis.crypto;
  if (c && c.getRandomValues) {
    const buf = new Uint32Array(1);
    const limit = Math.floor(0x100000000 / maxExclusive) * maxExclusive;
    do { c.getRandomValues(buf); } while (buf[0] >= limit);
    return buf[0] % maxExclusive;
  }
  return Math.floor(Math.random() * maxExclusive);
}

function shuffledDeck(randInt, max) {
  const deck = Array.from({ length: max }, (_, i) => i + MIN);
  for (let i = deck.length - 1; i > 0; i--) {
    const j = randInt(i + 1);
    [deck[i], deck[j]] = [deck[j], deck[i]];
  }
  return deck;
}

/**
 * @param {number} memberCount
 * @param {Set<string>} excluded keys of winning and previously published combinations
 * @param {{randInt?: (n:number)=>number, maxAttempts?: number, lottery?: object}} [opts]
 * @returns {number[][]} sorted combinations, one per member
 */
export function generate(memberCount, excluded, opts = {}) {
  const randInt = opts.randInt || secureRandomInt;
  const maxAttempts = opts.maxAttempts ?? 50000;
  if (memberCount <= 0) throw new Error("The group has no eligible members.");
  const lottery = opts.lottery || L649;
  const pick = lottery.pick, perDeck = lottery.exclusiveLimit;

  if (memberCount <= perDeck) {
    for (let attempt = 0; attempt < maxAttempts; attempt++) {
      const deck = shuffledDeck(randInt, lottery.max);
      const combos = [];
      for (let i = 0; i < memberCount; i++) combos.push(sortNums(deck.slice(i * pick, i * pick + pick)));
      if (!combos.some((c) => excluded.has(comboKey(c)))) return combos;
    }
    throw new NotEnoughCombinationsError(
      `Could not find ${memberCount} non-overlapping combinations that were never published or drawn before. ` +
      "Nothing was reused; please review the exclusions.");
  }

  const result = [];
  const usedNow = new Set();
  let rejected = 0;
  while (result.length < memberCount) {
    const deck = shuffledDeck(randInt, lottery.max);
    for (let i = 0; i < perDeck && result.length < memberCount; i++) {
      const c = sortNums(deck.slice(i * pick, i * pick + pick));
      const k = comboKey(c);
      if (!excluded.has(k) && !usedNow.has(k)) {
        usedNow.add(k);
        result.push(c);
      } else if (++rejected > maxAttempts) {
        throw new NotEnoughCombinationsError(
          `Only ${result.length} of ${memberCount} eligible combinations could be found. ` +
          "Nothing was reused; please review the exclusions.");
      }
    }
  }
  return result;
}
