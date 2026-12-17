import { test } from "node:test";
import assert from "node:assert/strict";
import { parseDrawText } from "../public/js/drawparser.js";

test("OLG results page layout", () => {
  const r = parseDrawText(`LOTTO 6/49
Winning Numbers
Wednesday, December 10, 2025
05 12 19
27 33 41
Bonus 08
Gold Ball Draw $68,000,000 Jackpot
Winning Number 12345678-90
ENCORE 1234567`);
  assert.equal(r.date, "2025-12-10");
  assert.deepEqual(r.numbers, [5, 12, 19, 27, 33, 41]);
  assert.equal(r.bonus, 8);
  assert.equal(r.golden, "12345678-90");
  assert.equal(r.encore, "1234567");
  assert.equal(r.found, 5);
});

test("ISO date, numbers on one line, OCR letter O for zero", () => {
  const r = parseDrawText("Draw 2026-11-28  O3 14 22 31 4O 49  BONUS: 17  Gold Ball 87654321 - 05  Encore 7654321");
  assert.equal(r.date, "2026-11-28");
  assert.deepEqual(r.numbers, [3, 14, 22, 31, 40, 49]);
  assert.equal(r.bonus, 17);
  assert.equal(r.golden, "87654321-05");
  assert.equal(r.encore, "7654321");
});

test("day-month-year and missing fields", () => {
  const r = parseDrawText("Sat 6 Dec 2025\n1 2 3 4 5 6\n");
  assert.equal(r.date, "2025-12-06");
  assert.deepEqual(r.numbers, [1, 2, 3, 4, 5, 6]);
  assert.equal(r.bonus, null);
  assert.equal(r.golden, "");
  assert.equal(r.encore, "");
  assert.equal(r.found, 2);
});

test("ignores prize amounts, times and percentages", () => {
  const r = parseDrawText("Dec 3, 2025 10:30 pm Prize $5,000,000 25% 11 12 13 14 15 16 Bonus 20");
  assert.deepEqual(r.numbers, [11, 12, 13, 14, 15, 16]);
  assert.equal(r.bonus, 20);
});

test("nothing recognisable", () => {
  const r = parseDrawText("hello world");
  assert.equal(r.found, 0);
  assert.deepEqual(r.numbers, []);
});

// Text as an on-device recognizer reads the OLG app and olg.ca screenshots.
test("OLG app screenshot: tiles above the date, bonus after +, label below", () => {
  const r = parseDrawText(`10:44
$0.20
Buy Tickets
Winning Numbers
Group Play
Lotto
MAX
LOTTO
649
Daily
GRAND
ONTARIO
49
LOTTO
649
Wednesday, Dec 9, 2026
CLASSIC
04
12
24
37
41
44
+
01
Bonus
GOLD BALL
$1 MILLION
50958596-01
ENCORE
ENCORE
ENCORE
8013687
SEE PRIZE PAYOUT DETAILS
Lottery Casino Scanner Sports Promos`);
  assert.equal(r.date, "2026-12-09");
  assert.deepEqual(r.numbers, [4, 12, 24, 37, 41, 44]);
  assert.equal(r.bonus, 1);
  assert.equal(r.golden, "50958596-01");
  assert.equal(r.encore, "8013687");
});

test("olg.ca screenshot with tab counter above", () => {
  const r = parseDrawText(`10:45
olg.ca/en/lottery/play-lotto
15
OLG
649
WINNING NUMBERS
WED, DEC 09, 2026
CLASSIC
04 12 24 37 41 44
+ 01
Bonus
GOLD BALL
$1 MILLION | 50958596-01
ENCORE 8013687
ABOUT WINNING NUMBERS GOLD BALL
EXPRESS PACKS`);
  assert.equal(r.date, "2026-12-09");
  assert.deepEqual(r.numbers, [4, 12, 24, 37, 41, 44]);
  assert.equal(r.bonus, 1);
  assert.equal(r.golden, "50958596-01");
  assert.equal(r.encore, "8013687");
});

test("bonus label below the ball without a plus sign", () => {
  const r = parseDrawText("Dec 9, 2026 04 12 24 37 41 44 01 Bonus");
  assert.deepEqual(r.numbers, [4, 12, 24, 37, 41, 44]);
  assert.equal(r.bonus, 1);
});

test("number before the + is not the bonus", () => {
  const r = parseDrawText("WED, DEC 09, 2026\nCLASSIC\n04 12 24 37 41 44\n+ of\nBonus\nGOLD BALL");
  assert.deepEqual(r.numbers, [4, 12, 24, 37, 41, 44]);
  assert.equal(r.bonus, null);
});

// Text order as Android's recognizer can return it: the browser toolbar ("+", tab counter "15")
// comes out after the date.
test("browser toolbar '+ 15' is not the bonus (olg.ca past results)", () => {
  const r = parseDrawText(`WEDNESDAY, DECEMBER 2, 2026
Select a Draw Date YYYY-MM-DD
2026-12-02
+ 15
11:20
olg.ca/en/lottery/play-lotto
APPLY
Winning Numbers
CLASSIC
16 21 24 32 35 46 + 12
Bonus
GOLD BALL
$1 MILLION | 07979938-01
ENCORE 9620704
Prize Payout Breakdown`);
  assert.equal(r.date, "2026-12-02");
  assert.deepEqual(r.numbers, [16, 21, 24, 32, 35, 46]);
  assert.equal(r.bonus, 12);
  assert.equal(r.golden, "07979938-01");
  assert.equal(r.encore, "9620704");
});

// ---------- Lotto Max (same cases as DrawParserTest.kt) ----------
import { LMAX as LOTTO_MAX } from "../public/js/lotteries.js?v=14";

test("Lotto Max results with + and MAXMILLIONS", () => {
  const r = parseDrawText("LOTTO MAX\nFriday, December 11, 2026\n03 09 17 25 31 44 50 + 12\nBONUS\nMAXMILLIONS\n01 02 06 08 10 20 30\nENCORE 8013687", LOTTO_MAX);
  assert.equal(r.date, "2026-12-11");
  assert.deepEqual(r.numbers, [3, 9, 17, 25, 31, 44, 50]);
  assert.equal(r.bonus, 12);
  assert.equal(r.golden, "");
  assert.equal(r.encore, "8013687");
  assert.equal(r.found, 4);
  assert.equal(r.total, 4);
});

test("Lotto Max: Bonus word and 52", () => {
  const r = parseDrawText("Tuesday Dec 8, 2026 Winning Numbers 05 11 19 27 33 41 52 Bonus 08 Encore 1234567", LOTTO_MAX);
  assert.equal(r.date, "2026-12-08");
  assert.deepEqual(r.numbers, [5, 11, 19, 27, 33, 41, 52]);
  assert.equal(r.bonus, 8);
});
