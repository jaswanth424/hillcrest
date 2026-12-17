// Security rules tests (SplitBill part, shared profiles, deleting rounds). Run `npm test` in this folder: it starts the Firestore emulator (needs Java 21+).
import { readFileSync } from 'node:fs';
import { test, before, beforeEach, after } from 'node:test';
import assert from 'node:assert/strict';
import { initializeTestEnvironment, assertSucceeds as ok, assertFails as no } from '@firebase/rules-unit-testing';
import { doc, writeBatch, getDoc, setDoc, updateDoc, deleteDoc, getDocs, collection, collectionGroup, query, where, setLogLevel } from 'firebase/firestore';

setLogLevel('silent');
const CODE = 'ABC234';
let env, payer, friend, stranger, anon, admin, outsider, revoked;
const billRef = db => doc(db, 'bills', CODE);
const splitRef = (db, uid, id = `${CODE}_${uid}`) => doc(db, 'bills', CODE, 'splits', id);
const bill = o => ({ code: CODE, shop: 'Cafe', location: '', date: '2026-12-16', time: '10:00', totalCents: 1000, currency: 'CAD', payerId: 'payer', payerName: 'Pat', locked: false, createdAt: 1, ...o });
const member = (uid, o) => ({ billId: CODE, uid, name: 'Sam', role: 'member', status: 'owes', manual: false, joinedAt: 1, requestedAt: 0, declinedAt: 0, ...o });
const payerSplit = { billId: CODE, uid: 'payer', name: 'Pat', role: 'payer', status: 'payer', manual: false, joinedAt: 1 };
// Puts a bill with a payer and one friend in place, bypassing the rules.
const seed = (locked, status = 'owes') => env.withSecurityRulesDisabled(async c => {
  const db = c.firestore();
  await setDoc(billRef(db), bill({ locked }));
  await setDoc(splitRef(db, 'payer'), payerSplit);
  await setDoc(splitRef(db, 'friend'), member('friend', { status }));
});

const as = (uid, email = `${uid}@x.com`) => env.authenticatedContext(uid, { email, email_verified: false }).firestore();
const profile = (uid, o) => ({ name: uid, email: `${uid}@x.com`, phone: '', role: 'guest', status: 'approved', permissions: {}, fcmTokens: [], ...o });

before(async () => {
  env = await initializeTestEnvironment({ projectId: 'demo-lotto', firestore: { rules: readFileSync(new URL('../../firestore.rules', import.meta.url), 'utf8') } });
  [payer, friend, stranger, admin, outsider, revoked] = ['payer', 'friend', 'stranger', 'boss', 'outsider', 'revoked'].map(u => as(u));
  anon = env.unauthenticatedContext().firestore();
});
// payer, friend, stranger (guests) and boss (admin) are approved; outsider is waiting; revoked lost access.
const seedUsers = () => env.withSecurityRulesDisabled(async c => {
  const set = (u, o) => setDoc(doc(c.firestore(), 'users', u), profile(u, o));
  await Promise.all([set('payer'), set('friend'), set('stranger'), set('boss', { role: 'admin' }), set('outsider', { status: 'pending' }), set('revoked', { status: 'rejected' })]);
});
beforeEach(async () => { await env.clearFirestore(); await seedUsers(); });
after(() => env.cleanup());

test('full happy path: create, join, finalize, request, confirm, delete', async () => {
  await ok(setDoc(billRef(payer), bill()));
  await ok(setDoc(splitRef(payer, 'payer'), payerSplit));
  await ok(setDoc(splitRef(payer, 'm_abc123'), { billId: CODE, uid: 'm_abc123', name: 'Lee', role: 'member', status: 'owes', manual: true, joinedAt: 2 }));
  await ok(getDoc(billRef(friend)));
  await ok(setDoc(splitRef(friend, 'friend'), member('friend')));
  await ok(updateDoc(billRef(payer), { locked: true }));
  await ok(updateDoc(splitRef(friend, 'friend'), { status: 'requested', requestedAt: 5, declinedAt: 0 }));
  await ok(updateDoc(splitRef(payer, 'friend'), { status: 'owes', declinedAt: 6, requestedAt: 0 }));
  await ok(updateDoc(splitRef(friend, 'friend'), { status: 'requested', requestedAt: 7, declinedAt: 0 }));
  await ok(updateDoc(splitRef(payer, 'friend'), { status: 'settled', settledAt: 8 }));
  await ok(updateDoc(splitRef(payer, 'm_abc123'), { status: 'settled', settledAt: 8 }));
  const remove = db => { const b = writeBatch(db); ['friend', 'm_abc123', 'payer'].forEach(u => b.delete(splitRef(db, u))); b.delete(billRef(db)); return b.commit(); };
  await no(remove(friend));
  await ok(remove(payer));
});

test('reads: the code opens a bill, nothing can be listed globally', async () => {
  await seed(false);
  await ok(getDoc(billRef(stranger)));
  await ok(getDocs(query(collection(stranger, 'bills', CODE, 'splits'), where('billId', '==', CODE))));
  const mine = await ok(getDocs(query(collectionGroup(friend, 'splits'), where('uid', '==', 'friend'))));
  assert.equal(mine.size, 1);
  await no(getDocs(collection(stranger, 'bills')));
  await no(getDocs(collectionGroup(stranger, 'splits')));
  await no(getDocs(query(collectionGroup(stranger, 'splits'), where('uid', '==', 'friend'))));
  await no(getDoc(billRef(anon)));
  await no(getDocs(collection(anon, 'bills', CODE, 'splits')));
});

test('bills: only valid bills, created as yourself', async () => {
  await no(setDoc(billRef(stranger), bill()));
  await no(setDoc(billRef(payer), bill({ totalCents: 0 })));
  await no(setDoc(billRef(payer), bill({ totalCents: 10.5 })));
  await no(setDoc(billRef(payer), bill({ code: 'ZZZZZZ' })));
});

test('bills: total and payer are fixed, only the payer finalizes or deletes', async () => {
  await seed(true);
  await no(updateDoc(billRef(payer), { totalCents: 999999 }));
  await no(updateDoc(billRef(payer), { payerId: 'friend' }));
  await no(updateDoc(billRef(friend), { locked: false }));
  await no(deleteDoc(billRef(friend)));
  await ok(updateDoc(billRef(payer), { locked: false }));
});

test('joining: only as yourself, once, while open', async () => {
  await seed(false);
  await no(setDoc(splitRef(stranger, 'stranger', `${CODE}_fake`), member('stranger')));
  await no(setDoc(splitRef(stranger, 'someone'), member('someone')));
  await no(setDoc(splitRef(stranger, 'stranger'), member('stranger', { status: 'settled' })));
  await no(setDoc(splitRef(stranger, 'stranger'), member('stranger', { role: 'payer', status: 'payer' })));
  await no(setDoc(splitRef(stranger, 'm_x'), member('m_x', { manual: true })));
  await no(setDoc(splitRef(stranger, 'stranger'), member('stranger', { name: 'x'.repeat(81) })));
  await ok(setDoc(splitRef(stranger, 'stranger'), member('stranger')));
});

test('joining: closed once finalized, and the payer cannot add unknown users', async () => {
  await seed(false);
  await no(setDoc(splitRef(payer, 'outsider'), member('outsider')));
  await ok(setDoc(splitRef(payer, 'stranger'), member('stranger', { added: true })));
  await env.clearFirestore(); await seedUsers();
  await seed(true);
  await no(setDoc(splitRef(stranger, 'stranger'), member('stranger')));
  await no(setDoc(splitRef(payer, 'm_x'), member('m_x', { manual: true })));
});

test('people: typed-in names are private to the owner', async () => {
  const person = (db, owner, id) => doc(db, 'users', owner, 'people', id);
  await ok(setDoc(person(payer, 'payer', 'm_lee'), { name: 'Lee', manual: true, addedAt: 1 }));
  await ok(getDocs(collection(payer, 'users', 'payer', 'people')));
  await no(getDocs(collection(stranger, 'users', 'payer', 'people')));
  await no(setDoc(person(stranger, 'payer', 'm_x'), { name: 'X', manual: true }));
  await no(setDoc(person(payer, 'payer', 'stranger'), { name: 'X', manual: true }));
});

test('people without approval reach nothing in SplitBill', async () => {
  await seed(false);
  for (const db of [outsider, revoked, anon]) {
    await no(getDoc(billRef(db)));
    await no(getDocs(collection(db, 'members')));
    await no(setDoc(doc(db, 'bills', 'ZZZ999'), bill({ code: 'ZZZ999', payerId: 'outsider' })));
  }
  await no(setDoc(splitRef(outsider, 'outsider'), member('outsider')));
});

test('directory: names only; admins manage it, others write only their own profile name', async () => {
  const m = (db, uid) => doc(db, 'members', uid);
  await ok(setDoc(m(friend, 'friend'), { name: 'friend', addedAt: 1 }));
  await no(setDoc(m(friend, 'friend'), { name: 'Somebody else', addedAt: 1 }));
  await no(setDoc(m(friend, 'payer'), { name: 'payer', addedAt: 1 }));
  await no(setDoc(m(friend, 'friend'), { name: 'friend', addedAt: 1, email: 'friend@x.com' }));
  await no(setDoc(m(outsider, 'outsider'), { name: 'outsider', addedAt: 1 }));
  await ok(setDoc(m(admin, 'payer'), { name: 'Pat', addedAt: 1 }));
  await ok(getDocs(collection(friend, 'members')));
  await no(deleteDoc(m(friend, 'payer')));
  await ok(deleteDoc(m(admin, 'payer')));
});

test('lottery profiles stay private and nobody can approve or promote themselves', async () => {
  await no(getDocs(collection(friend, 'users')));
  await no(getDoc(doc(friend, 'users/payer')));
  await ok(getDocs(collection(admin, 'users')));
  await no(updateDoc(doc(outsider, 'users/outsider'), { status: 'approved' }));
  await no(updateDoc(doc(friend, 'users/friend'), { role: 'admin' }));
  await ok(updateDoc(doc(friend, 'users/friend'), { sessionId: 's1' }));
});

test('settling: a friend cannot settle, rename, touch others or pay before finalize', async () => {
  await seed(false);
  await no(updateDoc(splitRef(friend, 'friend'), { status: 'requested', requestedAt: 1 }));
  await seed(true);
  await no(updateDoc(splitRef(friend, 'friend'), { status: 'settled' }));
  await no(updateDoc(splitRef(friend, 'friend'), { name: 'Other' }));
  await no(updateDoc(splitRef(stranger, 'friend'), { status: 'requested' }));
  await no(deleteDoc(splitRef(friend, 'friend')));
  await ok(updateDoc(splitRef(friend, 'friend'), { status: 'requested', requestedAt: 1 }));
  await ok(updateDoc(splitRef(friend, 'friend'), { status: 'owes', requestedAt: 0 }));
});

test('settling: confirmed payments can be undone only by the payer', async () => {
  await seed(true, 'settled');
  await no(updateDoc(splitRef(friend, 'friend'), { status: 'owes' }));
  await no(updateDoc(splitRef(payer, 'friend'), { name: 'Other' }));
  await ok(updateDoc(splitRef(payer, 'friend'), { status: 'owes', requestedAt: 0, declinedAt: 0 }));
});

test('deleting a round: admins only, and its combinations are released only with it', async () => {
  const KEY = '01-02-03-04-05-06';
  await env.withSecurityRulesDisabled(async c => {
    await setDoc(doc(c.firestore(), 'publications', 'r1'), { memberIds: ['friend'], adminUid: 'boss', status: 'final', assignments: {} });
    await setDoc(doc(c.firestore(), 'usedCombos', KEY), { pubId: 'r1' });
  });
  const round = db => doc(db, 'publications', 'r1'), combo = db => doc(db, 'usedCombos', KEY);
  const both = db => { const b = writeBatch(db); b.delete(round(db)); b.delete(combo(db)); return b.commit(); };
  await no(deleteDoc(round(friend)));
  await no(both(friend));
  await no(deleteDoc(combo(admin))); // the round still exists
  await no(updateDoc(combo(admin), { pubId: 'other' }));
  await ok(both(admin));
});
