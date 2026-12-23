import { test } from "node:test";
import assert from "node:assert/strict";
import { parseDrawCsv, splitNewDraws } from "../public/js/drawcsv.js";

test("reads the exported OLG file with header", () => {
  const r = parseDrawCsv(`drawDate,n1,n2,n3,n4,n5,n6,bonus,goldenBall,encore
2026-12-02,16,21,24,32,35,46,12,07979938-01,9620704
2026-12-09,04,12,24,37,41,44,01,50958596-01,8013687
`);
  assert.deepEqual(r.errors, []);
  assert.equal(r.draws.length, 2);
  assert.deepEqual(r.draws[1], { line: 3, drawDate: "2026-12-09", numbers: [4, 12, 24, 37, 41, 44], bonus: 1, goldenBall: "50958596-01", encore: "8013687" });
});

test("spreadsheet re-save: slashes, single digits, lost zeros, quotes, semicolons, CRLF", () => {
  const r = parseDrawCsv('﻿2025/12/3;"1";3;13;25;38;49;6;77102149-02;185275\r\n');
  assert.deepEqual(r.errors, []);
  assert.deepEqual(r.draws[0], { line: 1, drawDate: "2025-12-03", numbers: [1, 3, 13, 25, 38, 49], bonus: 6, goldenBall: "77102149-02", encore: "0185275" });
});

test("bad rows are reported with their line and the good rows kept", () => {
  const r = parseDrawCsv(`drawDate,n1,n2,n3,n4,n5,n6,bonus,goldenBall,encore
2026-12-09,04,12,24,37,41,44,01,50958596-01,8013687
2026-12-05,20,25,27,33,36,50,04,08378219-03,2537369
2026-12-02,16,16,24,32,35,46,12,07979938-01,9620704
2026-11-28,09,15,19,22,37,46,46,68732880-05,3254729
2026-11-25,09,23,24,25,30,43,32,8246248101,6705877
2026-11-21,09,11,20,23,38,39,47,46130987-03,12345678
2026-11-18,10,25,28,37,42,49,32
2026-02-30,10,25,28,37,42,49,32,45734478-01,6067568
hello,1,2,3,4,5,6,7,12345678-12,1234567
2026-12-09,04,12,24,37,41,44,01,50958596-01,8013687`);
  assert.equal(r.draws.length, 1);
  assert.deepEqual(r.errors.map((e) => e.line), [3, 4, 5, 6, 7, 8, 9, 10, 11]);
  assert.match(r.errors[0].message, /01–49/);
  assert.match(r.errors[1].message, /different/);
  assert.match(r.errors[2].message, /Bonus number can't/);
  assert.match(r.errors[3].message, /Gold Ball/);
  assert.match(r.errors[4].message, /Encore/);
  assert.match(r.errors[5].message, /10 columns/);
  assert.match(r.errors[6].message, /not a draw date/);
  assert.match(r.errors[8].message, /line 2/);
});

test("draws already saved are skipped", () => {
  const { draws } = parseDrawCsv(`2026-12-02,16,21,24,32,35,46,12,07979938-01,9620704
2026-12-09,04,12,24,37,41,44,01,50958596-01,8013687`);
  const s = splitNewDraws(draws, ["2026-12-09"]);
  assert.deepEqual(s.toAdd.map((d) => d.drawDate), ["2026-12-02"]);
  assert.deepEqual(s.alreadySaved.map((d) => d.drawDate), ["2026-12-09"]);
});

test("the saved OLG year file reads cleanly", async () => {
  const { readFile } = await import("node:fs/promises");
  const text = await readFile(new URL("../../data/lotto649-olg-2025-12-03_to_2026-12-09.csv", import.meta.url), "utf8");
  const r = parseDrawCsv(text);
  assert.deepEqual(r.errors, []);
  assert.equal(r.draws.length, 107);
});

// ---------- Lotto Max (same case as DrawCsvTest.kt) ----------
import { LMAX, L649 } from "../public/js/lotteries.js?v=14";
import { csvColumns, CSV_COLUMNS } from "../public/js/drawcsv.js";

test("Lotto Max columns", () => {
  assert.equal(csvColumns(LMAX), "drawDate,n1,n2,n3,n4,n5,n6,n7,bonus,encore");
  assert.equal(csvColumns(L649), CSV_COLUMNS);
  const r = parseDrawCsv(
    "drawDate,n1,n2,n3,n4,n5,n6,n7,bonus,encore\n" +
    "2026-12-11,50,03,09,17,25,31,44,12,13687\n" +
    "2026-12-08,01,02,03,04,05,06,53,08,1234567\n" +
    "2026-12-09,04,12,24,37,41,44,01,50958596-01,8013687\n", LMAX);
  assert.equal(r.draws.length, 1);
  assert.deepEqual(r.draws[0].numbers, [3, 9, 17, 25, 31, 44, 50]);
  assert.equal(r.draws[0].bonus, 12);
  assert.equal(r.draws[0].goldenBall, "");
  assert.equal(r.draws[0].encore, "0013687");
  assert.deepEqual(r.errors.map((e) => e.line), [3, 4]);
  assert.equal(r.errors[0].message, "2026-12-08: The 7 numbers must each be 01–52.");
  assert.equal(r.errors[1].message, "2026-12-09: Bonus number must be 01–52.");
});

test("Gold Ball and Encore may be blank", () => {
  const r = parseDrawCsv("1982-06-12,03,11,12,14,41,43,13,,\n2026-12-12,06,17,24,25,41,46,32,,1234567\n");
  assert.deepEqual(r.errors, []);
  assert.deepEqual(r.draws[0], { line: 1, drawDate: "1982-06-12", numbers: [3, 11, 12, 14, 41, 43], bonus: 13, goldenBall: "", encore: "" });
  assert.equal(r.draws[1].encore, "1234567");
});

test("the built-in history has every draw since 1982", async () => {
  const { readFile } = await import("node:fs/promises");
  const r = parseDrawCsv(await readFile(new URL("../public/data/lotto649-history.csv", import.meta.url), "utf8"));
  assert.deepEqual(r.errors, []);
  assert.equal(r.draws.length, 4478);
  assert.equal(r.draws[0].drawDate, "1982-06-12");
  assert.equal(new Set(r.draws.map((d) => d.numbers.join("-"))).size, 4478); // no combination has been drawn twice
});
