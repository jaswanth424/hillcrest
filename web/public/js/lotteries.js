// The lotteries the app supports. Same definitions as
// app/src/main/java/com/lottogroup/app649/domain/Lottery.kt — keep them identical.
//
// Records without a "lottery" field (everything saved before Lotto Max was added) are Lotto 6/49.
// Combination keys can't clash between lotteries: a 6/49 key has 6 parts, a Lotto Max key 7.

const make = (l) => Object.freeze({ ...l, exclusiveLimit: Math.floor(l.max / l.pick) });

export const L649 = make({ id: "649", name: "Lotto 6/49", pick: 6, max: 49, drawDays: "Wednesday and Saturday", drawWeekdays: [3, 6], goldBall: true, maxMillions: false });
export const LMAX = make({ id: "max", name: "Lotto Max", pick: 7, max: 52, drawDays: "Tuesday and Friday", drawWeekdays: [2, 5], goldBall: false, maxMillions: true });
export const LOTTERIES = [L649, LMAX];

/** Unknown or missing ids are Lotto 6/49 (records from before Lotto Max was added). */
export const lotteryOf = (id) => LOTTERIES.find((l) => l.id === id) || L649;
