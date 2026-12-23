// Reads a CSV file of past draws for the admin's "Import CSV", one lottery at a time.
// Same rules as app/src/main/java/com/lottogroup/app649/domain/DrawCsv.kt — keep them identical.
//
// One draw per line, 10 columns:
//   Lotto 6/49: drawDate,n1,n2,n3,n4,n5,n6,bonus,goldenBall,encore   2026-12-09,04,12,24,37,41,44,01,50958596-01,8013687
//   Lotto Max:  drawDate,n1,n2,n3,n4,n5,n6,n7,bonus,encore           2026-12-11,03,09,17,25,31,44,50,12,8013687
// goldenBall and encore may be blank (the Gold Ball only started in 2022). A header line is optional. Commas, semicolons or tabs separate columns. Dates may be written
// 2026-12-09 or 2026/12/9. Encore numbers that lost their leading zeros (spreadsheets do that) are
// padded back to 7 digits.

import { L649 } from "./lotteries.js?v=23";

export const CSV_COLUMNS = "drawDate,n1,n2,n3,n4,n5,n6,bonus,goldenBall,encore";

/** The column list for a lottery. */
export const csvColumns = (lottery = L649) =>
  ["drawDate", ...Array.from({ length: lottery.pick }, (_, i) => `n${i + 1}`), "bonus", ...(lottery.goldBall ? ["goldenBall"] : []), "encore"].join(",");

function normDate(s) {
  const m = /^(\d{4})[-/](\d{1,2})[-/](\d{1,2})$/.exec(s);
  if (!m) return null;
  const y = +m[1], mo = +m[2], d = +m[3];
  const dt = new Date(Date.UTC(y, mo - 1, d));
  if (dt.getUTCFullYear() !== y || dt.getUTCMonth() !== mo - 1 || dt.getUTCDate() !== d) return null;
  return `${m[1]}-${String(mo).padStart(2, "0")}-${String(d).padStart(2, "0")}`;
}

function num(s) {
  return /^\d{1,2}$/.test(s) ? Number(s) : NaN;
}

/** @returns {{draws: {line:number, drawDate:string, numbers:number[], bonus:number, goldenBall:string, encore:string}[], errors: {line:number, message:string}[]}} */
export function parseDrawCsv(text, lottery = L649) {
  const draws = [], errors = [], seen = new Map();
  const { pick, max: top } = lottery;
  const cols = csvColumns(lottery), width = cols.split(",").length;
  const lines = String(text || "").replace(/^﻿/, "").split(/\r\n|\r|\n/);
  let first = true;
  lines.forEach((raw, i) => {
    const line = i + 1;
    if (!raw.trim()) return;
    const f = raw.split(/[,;\t]/).map((x) => x.trim().replace(/^"(.*)"$/, "$1").trim());
    while (f.length > width && f[f.length - 1] === "") f.pop();
    const isFirst = first;
    first = false;
    const date = normDate(f[0]);
    if (!date) {
      if (isFirst && /[a-z]/i.test(raw)) return; // header line
      errors.push({ line, message: `"${f[0]}" is not a draw date (use yyyy-mm-dd).` });
      return;
    }
    if (f.length !== width) { errors.push({ line, message: `Expected ${width} columns (${cols}), found ${f.length}.` }); return; }
    const numbers = f.slice(1, 1 + pick).map(num);
    const bonus = num(f[1 + pick]);
    const goldenBall = lottery.goldBall ? f[2 + pick] : "";
    const e = f[width - 1];
    const encore = /^\d{1,7}$/.test(e) ? e.padStart(7, "0") : e;
    let message = null;
    if (numbers.some((n) => !(n >= 1 && n <= top))) message = `The ${pick} numbers must each be 01–${top}.`;
    else if (new Set(numbers).size !== pick) message = `The ${pick} numbers must all be different.`;
    else if (!(bonus >= 1 && bonus <= top)) message = `Bonus number must be 01–${top}.`;
    else if (numbers.includes(bonus)) message = `Bonus number can't be one of the ${pick} winning numbers.`;
    else if (goldenBall && !/^\d{8}-\d{2}$/.test(goldenBall)) message = "Gold Ball must look like XXXXXXXX-XX, or be blank.";
    else if (encore && !/^\d{7}$/.test(encore)) message = "Encore must be 7 digits, or blank.";
    else if (seen.has(date)) message = `Same draw date as line ${seen.get(date)}.`;
    if (message) { errors.push({ line, message: `${date}: ${message}` }); return; }
    seen.set(date, line);
    draws.push({ line, drawDate: date, numbers: [...numbers].sort((a, b) => a - b), bonus, goldenBall, encore });
  });
  return { draws, errors };
}

/** Splits parsed draws into those to add and those whose date is already saved. */
export function splitNewDraws(draws, existingDates) {
  const have = new Set(existingDates);
  return { toAdd: draws.filter((d) => !have.has(d.drawDate)), alreadySaved: draws.filter((d) => have.has(d.drawDate)) };
}
