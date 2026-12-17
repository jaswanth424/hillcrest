// Which winning draw a final round is checked against.
// Same rules as app/src/main/java/com/lottogroup/app649/domain/DrawMatch.kt; keep them identical.
//
// The group makes one publication for each draw, so a round belongs to the first draw of its lottery
// AFTER the day it was published (Toronto date). A draw on the publishing day itself doesn't count.
// If the admin hasn't added that draw yet there is nothing to compare, and no number is coloured.

const pad = (n) => String(n).padStart(2, "0");

/** The Toronto calendar day (yyyy-mm-dd) of a moment, whatever the device's time zone. */
export function torontoDay(date) {
  const p = Object.fromEntries(new Intl.DateTimeFormat("en-US", { timeZone: "America/Toronto", year: "numeric", month: "2-digit", day: "2-digit" }).formatToParts(date).map((x) => [x.type, x.value]));
  return `${p.year}-${p.month}-${p.day}`;
}

/** The first draw date of [lottery] after [day] (both yyyy-mm-dd). */
export function nextDrawDate(lottery, day) {
  const [y, m, d] = day.split("-").map(Number);
  for (let i = 1; ; i++) {
    const t = new Date(Date.UTC(y, m - 1, d + i));
    if (lottery.drawWeekdays.includes(t.getUTCDay())) return `${t.getUTCFullYear()}-${pad(t.getUTCMonth() + 1)}-${pad(t.getUTCDate())}`;
  }
}

/** The numbers of [numbers] that were drawn, sorted. The bonus number isn't one of the winning numbers. */
export const matched = (numbers, winning) => numbers.filter((n) => winning.includes(n)).sort((a, b) => a - b);
