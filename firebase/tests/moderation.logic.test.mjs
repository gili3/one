// Needs `npm run build` in firebase/functions first (CI does it before the emulator step).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const { checkModerationDecision, parseStamp } = createRequire(import.meta.url)('../functions/lib/moderation.js');

const same = { seconds: 1760000000, nanos: 123456000 };
const run = (over = {}) => checkModerationDecision({ actor: 'mod1', ownerId: 'u1', current: same, expected: same, ...over });
const fails = (fn, code, details) => assert.throws(fn, (e) => e.code === code && e.details === details);

test('D04 moderator may decide on someone else\'s unchanged experience', () => { assert.doesNotThrow(() => run()); });
test('D04 staff cannot moderate their own experience (also Super Admin: same check)', () => {
  fails(() => run({ ownerId: 'mod1' }), 'permission-denied', 'self_review');
});
test('D04 decision is refused when the author edited after the moderator opened it', () => {
  fails(() => run({ current: { seconds: same.seconds + 1, nanos: same.nanos } }), 'aborted', 'stale');
  fails(() => run({ current: { seconds: same.seconds, nanos: same.nanos + 1 } }), 'aborted', 'stale'); // sub-second edit
});
test('D04 experience with no updatedAt matches an expected {0,0} only', () => {
  const zero = { seconds: 0, nanos: 0 };
  assert.doesNotThrow(() => run({ current: zero, expected: zero }));
  fails(() => run({ current: zero }), 'aborted', 'stale');
});
test('D04 expectedUpdatedAt is required and must be two non-negative integers', () => {
  assert.deepEqual(parseStamp({ seconds: 5, nanos: 7 }), { seconds: 5, nanos: 7 });
  for (const bad of [undefined, null, 'x', {}, { seconds: 1 }, { seconds: '1', nanos: 0 }, { seconds: 1.5, nanos: 0 }, { seconds: -1, nanos: 0 }, { seconds: 1, nanos: 1e9 }]) {
    assert.throws(() => parseStamp(bad), (e) => e.code === 'invalid-argument');
  }
});
