// Needs `npm run build` in firebase/functions first (CI does it before the tests).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const L = require('../functions/lib/likeIntegrityLogic.js');
const { LIKE_INTEGRITY: C } = L;

const DAY = 24 * 3600 * 1000;
const T0 = Date.UTC(2026, 11, 1);
const like = (userId, experienceId, at) => ({ userId, experienceId, createdAtMillis: at });
const ctx = (ages = {}, authors = {}) => ({
  authorOf: (e) => authors[e],
  accountCreatedAtMillis: (u) => (u in ages ? ages[u] : undefined),
});

test('P2 a normal like from an old account counts', () => {
  const likes = [like('u1', 'e1', T0)];
  assert.deepEqual(L.countedLikes(likes, ctx({ u1: T0 - 30 * DAY }, { e1: 'u9' })), likes);
});

test('P2 the author liking his own experience is never counted', () => {
  const likes = [like('u9', 'e1', T0)];
  assert.deepEqual(L.countedLikes(likes, ctx({ u9: T0 - 30 * DAY }, { e1: 'u9' })), []);
  assert.equal(L.judgeLikes(likes, ctx({}, { e1: 'u9' })).get('e1|u9'), 'own');
});

test('P2 a like from an account younger than 24h (at the time of the like) is not counted; exactly 24h is', () => {
  const young = like('u1', 'e1', T0);
  assert.equal(L.judgeLikes([young], ctx({ u1: T0 - (C.minAccountAgeMs - 1) }, { e1: 'u9' })).get('e1|u1'), 'new_account');
  assert.equal(L.judgeLikes([young], ctx({ u1: T0 - C.minAccountAgeMs }, { e1: 'u9' })).get('e1|u1'), null);
});

test('P2 an account whose age is unknown is not punished', () => {
  assert.equal(L.judgeLikes([like('u1', 'e1', T0)], ctx({}, { e1: 'u9' })).get('e1|u1'), null);
});

test('P2 a burst (more than burstMax likes inside the window by one user) counts none of its likes', () => {
  const mk = (n, step) => Array.from({ length: n }, (_, i) => like('u1', `e${i}`, T0 + i * step));
  const old = { u1: T0 - 30 * DAY };
  // exactly burstMax inside the window: fine
  assert.equal(L.countedLikes(mk(C.burstMax, 1000), ctx(old)).length, C.burstMax);
  // one more: the whole burst is dropped
  assert.equal(L.countedLikes(mk(C.burstMax + 1, 1000), ctx(old)).length, 0);
  // the same number spread over more than the window: fine
  assert.equal(L.countedLikes(mk(C.burstMax + 1, C.burstWindowMs), ctx(old)).length, C.burstMax + 1);
});

test('P2 a burst by one user does not hurt the likes of other users', () => {
  const bad = Array.from({ length: C.burstMax + 1 }, (_, i) => like('bot', `e${i}`, T0 + i));
  const good = like('u2', 'e0', T0);
  const out = L.countedLikes([...bad, good], ctx({ bot: T0 - 30 * DAY, u2: T0 - 30 * DAY }));
  assert.deepEqual(out, [good]);
});
