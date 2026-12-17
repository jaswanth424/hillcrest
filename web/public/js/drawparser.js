// Pulls one draw (Lotto 6/49 or Lotto Max, see lotteries.js) out of text read from a photo (results page, screenshot, ticket check).
// Every field is a best guess: the admin reviews the filled-in form before saving.
// Keep in sync with app/.../domain/DrawParser.kt.

import { L649 } from "./lotteries.js?v=19";

const MONTHS = {
  jan: 1, january: 1, feb: 2, february: 2, mar: 3, march: 3, apr: 4, april: 4, may: 5, jun: 6, june: 6,
  jul: 7, july: 7, aug: 8, august: 8, sep: 9, sept: 9, september: 9, oct: 10, october: 10,
  nov: 11, november: 11, dec: 12, december: 12,
};
const MONTH_RE = "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sept?(?:ember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\.?";

const pad = (n) => String(n).padStart(2, "0");
function isoDate(y, m, d) {
  y = +y; m = +m; d = +d;
  if (y < 1982 || y > 2100 || m < 1 || m > 12 || d < 1 || d > 31) return null;
  const dt = new Date(Date.UTC(y, m - 1, d));
  if (dt.getUTCMonth() !== m - 1) return null;
  return `${y}-${pad(m)}-${pad(d)}`;
}

/**
 * @param {string} raw text recognised in the photo
 * @param {object} [lottery] Lotto 6/49 (default) or Lotto Max
 * @returns {{date:string, numbers:number[], bonus:number|null, golden:string, encore:string, found:number, total:number}}
 */
export function parseDrawText(raw, lottery = L649) {
  const pick = lottery.pick, top = lottery.max;
  // Common OCR mix-ups inside numbers: O→0, l/I→1.
  let t = " " + String(raw || "")
    .replace(/(?<=\d)[oO](?=\d)|(?<=\s)[oO](?=\d)|(?<=\d)[oO](?=\s)/g, "0")
    .replace(/(?<=\d)[lI|](?=\d)/g, "1")
    .replace(/[–—]/g, "-") + " ";
  const cut = (m) => { t = t.slice(0, m.index) + " ".repeat(m[0].length) + t.slice(m.index + m[0].length); };

  // Golden Ball: 8 digits, dash, 2 digits (Lotto 6/49 only).
  let golden = "";
  let m = lottery.goldBall ? /(?<!\d)(\d{8})\s?-\s?(\d{2})(?!\d)/.exec(t) : null;
  if (m) { golden = `${m[1]}-${m[2]}`; cut(m); }

  // Encore: 7 digits, preferably right after the word ENCORE.
  let encore = "";
  m = /encore\D{0,20}?(\d{7})(?!\d)/i.exec(t);
  if (m) { encore = m[1]; t = t.slice(0, m.index) + t.slice(m.index).replace(m[1], "       "); }
  else if ((m = /(?<![\d,.$])(\d{7})(?![\d,])/.exec(t))) { encore = m[1]; cut(m); }

  // Date.
  let date = "";
  let dateAt = -1; // balls are read from the date onwards (app tiles like "Ontario 49" sit above it)
  const datePatterns = [
    [/(?<!\d)(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})(?!\d)/, (x) => isoDate(x[1], x[2], x[3])],
    [new RegExp(`${MONTH_RE}\\s+(\\d{1,2})(?:st|nd|rd|th)?,?\\s+(\\d{4})`, "i"), (x) => isoDate(x[3], MONTHS[x[1].toLowerCase().replace(".", "")], x[2])],
    [new RegExp(`(\\d{1,2})(?:st|nd|rd|th)?\\s+${MONTH_RE},?\\s+(\\d{4})`, "i"), (x) => isoDate(x[3], MONTHS[x[2].toLowerCase().replace(".", "")], x[1])],
    [/(?<!\d)(\d{1,2})\/(\d{1,2})\/(\d{4})(?!\d)/, (x) => isoDate(x[3], x[1], x[2]) || isoDate(x[3], x[2], x[1])],
  ];
  for (const [re, fn] of datePatterns) {
    const x = re.exec(t);
    if (x && fn(x)) { date = fn(x); dateAt = x.index; cut(x); break; }
  }

  // Remove things that look like numbers but aren't balls.
  t = t
    .replace(/6\s*\/\s*49/g, " ")
    .replace(/max\s*millions/gi, " ")
    .replace(/\$\s?[\d,.]+(\s?(million|m))?/gi, " ")
    .replace(/\d{1,3}(,\d{3})+(\.\d+)?/g, " ")
    .replace(/\d{1,2}:\d{2}(\s?[ap]\.?m\.?)?/gi, " ")
    .replace(/\d+(\.\d+)?\s?%/g, " ")
    .replace(/\d+(st|nd|rd|th)\b/gi, " ");

  // Bonus: the number after a "+" that follows the winning numbers (6, or 7 for Lotto Max), else after
  // the word BONUS, else just before it (label under the ball). A "+" with fewer winning numbers before
  // it (e.g. a browser's new-tab "+" next to its tab counter) is ignored.
  let bonus = null;
  let plusAt = -1; // where the bonus "+" is: the winning numbers are the ones just before it
  const from = Math.max(dateAt, 0);
  const ballsBetween = (a, b) =>
    [...t.slice(a, b).matchAll(/(?<![\d.\-/])(\d{1,2})(?![\d.\-/])/g)].filter((x) => +x[1] >= 1 && +x[1] <= top).length;
  const take = (n, pos, len) => { bonus = n; t = t.slice(0, pos) + " ".repeat(len) + t.slice(pos + len); };
  for (const x of t.slice(from).matchAll(/\+\s*[(\[{|]?\s*(\d{1,2})(?!\d)/g)) {
    const at = from + x.index;
    if (+x[1] >= 1 && +x[1] <= top && ballsBetween(from, at) >= pick) { plusAt = at; take(+x[1], at + x[0].lastIndexOf(x[1]), x[1].length); break; }
  }
  if (bonus === null) {
    for (const re of [/bonus\D{0,15}?(?<!\d)(\d{1,2})(?!\d)/i, /(?<!\d)(\d{1,2})(?!\d)[^\d+]{0,6}bonus/i]) {
      const x = re.exec(t.slice(from));
      if (!x || +x[1] < 1 || +x[1] > top) continue;
      const pos = from + x.index + (re.source.startsWith("bonus") ? x[0].lastIndexOf(x[1]) : x[0].indexOf(x[1]));
      take(+x[1], pos, x[1].length);
      break;
    }
  }

  // Main numbers: prefer what follows the date (or "winning numbers"); first `pick` distinct 1..max tokens.
  const anchor = dateAt >= 0 ? { index: dateAt } : /winning\s+numbers?/i.exec(t);
  const pickFrom = (s) => {
    const out = [];
    for (const x of s.matchAll(/(?<![\d.\-/])(\d{1,2})(?![\d.\-/])/g)) {
      const n = +x[1];
      if (n >= 1 && n <= top && !out.includes(n) && n !== bonus) out.push(n);
      if (out.length === pick) break;
    }
    return out;
  };
  // With an anchor, never look above it (that's where app tiles and tab counters are); a partial
  // list is still useful because the admin completes it by hand.
  let numbers;
  if (plusAt >= 0) {
    // The last `pick` different ball numbers before the bonus "+".
    const before = [...t.slice(from, plusAt).matchAll(/(?<![\d.\-/])(\d{1,2})(?![\d.\-/])/g)].map((x) => +x[1]).filter((n) => n >= 1 && n <= top);
    numbers = [];
    for (let i = before.length - 1; i >= 0 && numbers.length < pick; i--) if (!numbers.includes(before[i])) numbers.unshift(before[i]);
  } else {
    numbers = anchor ? pickFrom(t.slice(anchor.index)) : pickFrom(t);
  }
  numbers = numbers.slice(0, pick).sort((a, b) => a - b);

  const found = (date ? 1 : 0) + (numbers.length === pick ? 1 : 0) + (bonus ? 1 : 0) + (golden ? 1 : 0) + (encore ? 1 : 0);
  const total = lottery.goldBall ? 5 : 4;
  return { date, numbers, bonus, golden, encore, found, total };
}
