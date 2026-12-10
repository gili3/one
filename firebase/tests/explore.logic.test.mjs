// Needs `npm run build` in firebase/functions first (CI does it before the tests).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const X = require('../functions/lib/exploreLogic.js');
const { EXPLORE: C } = X;

const H = 3600 * 1000;
const DAY = 24 * H;
const NOW = Date.UTC(2026, 11, 10);
const exp = (id, ageMs, over = {}) => ({ id, status: 'approved', createdAtMillis: NOW - ageMs, photoCount: 1, textLength: 0, ...over });
const counts = (o) => new Map(Object.entries(o));

test('P7 only approved experiences with enough content are eligible', () => {
  assert.equal(X.isExploreEligible(exp('a', DAY)), true);
  for (const status of ['pending', 'rejected', 'hidden', 'deleted']) assert.equal(X.isExploreEligible(exp('a', DAY, { status })), false);
  assert.equal(X.isExploreEligible(exp('a', DAY, { photoCount: 0, textLength: 5 })), false);
  assert.equal(X.isExploreEligible(exp('a', DAY, { photoCount: 0, textLength: C.minTextChars })), true);
});

test('P7 likes older than 30 days (or in the future) are not counted; each like counts at its own date', () => {
  const likes = [
    { experienceId: 'e1', createdAtMillis: NOW - 29 * DAY },
    { experienceId: 'e1', createdAtMillis: NOW - 31 * DAY },
    { experienceId: 'e2', createdAtMillis: NOW + H },
    { experienceId: 'e2', createdAtMillis: NOW - H },
  ];
  const m = X.likeCountsInWindow(likes, NOW);
  assert.equal(m.get('e1'), 1);
  assert.equal(m.get('e2'), 1);
});

test('P7 ranking: more recent likes first, ties and zero-like ones by newest, no minimum and no age limit', () => {
  const all = [exp('old_liked', 400 * DAY), exp('new_zero', 2 * DAY), exp('older_zero', 9 * DAY), exp('tie_new', 3 * DAY), exp('tie_old', 5 * DAY)];
  const out = X.rankTop(all, counts({ old_liked: 5, tie_new: 2, tie_old: 2 })).map((e) => e.id);
  assert.deepEqual(out, ['old_liked', 'tie_new', 'tie_old', 'new_zero', 'older_zero']);
});

test('P7 ineligible experiences never appear', () => {
  const out = X.rankTop([exp('ok', DAY), exp('bad', DAY, { status: 'pending' })], counts({ bad: 99 })).map((e) => e.id);
  assert.deepEqual(out, ['ok']);
});

test('P7 one slot in five is reserved for an experience of the last 48 hours', () => {
  // 12 liked old ones ranked above, 3 fresh ones with no likes.
  const old = Array.from({ length: 12 }, (_, i) => exp(`o${String(i).padStart(2, '0')}`, (10 + i) * DAY));
  const fresh = [exp('f1', 1 * H), exp('f2', 5 * H), exp('f3', 40 * H)];
  const c = counts(Object.fromEntries(old.map((e, i) => [e.id, 100 - i])));
  const ids = X.buildExploreOrder([...old, ...fresh], c, NOW);
  assert.equal(ids.length, 15);
  assert.deepEqual([ids[4], ids[9], ids[14]], ['f1', 'f2', 'f3']); // positions 5, 10, 15 (newest fresh first)
  assert.equal(new Set(ids).size, ids.length);
});

test('P7 no fresh experience means nothing is forced', () => {
  const all = [exp('a', 5 * DAY), exp('b', 6 * DAY), exp('c', 7 * DAY), exp('d', 8 * DAY), exp('e', 9 * DAY), exp('f', 10 * DAY)];
  const ids = X.buildExploreOrder(all, counts({ a: 6, b: 5, c: 4, d: 3, e: 2, f: 1 }), NOW);
  assert.deepEqual(ids, ['a', 'b', 'c', 'd', 'e', 'f']);
});

test('P7 a fresh experience that already ranks high is not shown twice', () => {
  const all = [exp('hot', 2 * H), ...Array.from({ length: 6 }, (_, i) => exp(`x${i}`, (5 + i) * DAY))];
  const c = counts({ hot: 50, x0: 5, x1: 4, x2: 3, x3: 2, x4: 1 });
  const ids = X.buildExploreOrder(all, c, NOW);
  assert.equal(new Set(ids).size, ids.length);
  assert.equal(ids[0], 'hot');
  assert.equal(ids.length, 7);
});

test('P7 few liked experiences: the list is filled with the newest, never empty', () => {
  const all = [exp('a', 3 * DAY), exp('b', 1 * DAY), exp('c', 2 * DAY)];
  assert.deepEqual(X.buildExploreOrder(all, new Map(), NOW), ['b', 'c', 'a']);
  assert.deepEqual(X.buildExploreOrder([], new Map(), NOW), []);
});

test('P7 the stored order is capped', () => {
  const all = Array.from({ length: C.maxItems + 50 }, (_, i) => exp(`e${i}`, (i + 3 * 24) * H));
  assert.equal(X.buildExploreOrder(all, new Map(), NOW).length, C.maxItems);
});
