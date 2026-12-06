// T15: the fixed-window decision behind `rateLimit` in common.ts. Needs `npm run build` in firebase/functions first.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { applyRateLimit } = require('../functions/lib/ratelimit.js');

const MIN = 60_000;

test('T15 the first call opens a window and is allowed', () => {
  assert.deepEqual(applyRateLimit(undefined, 1000, 3, MIN), { allowed: true, next: { start: 1000, count: 1 } });
});
test('T15 calls inside the window count up to the maximum, then are refused without changing the state', () => {
  let s = undefined;
  for (let i = 1; i <= 3; i++) {
    const r = applyRateLimit(s, 1000 + i, 3, MIN);
    assert.equal(r.allowed, true);
    assert.equal(r.next.count, i);
    assert.equal(r.next.start, s?.start ?? 1001);
    s = r.next;
  }
  const over = applyRateLimit(s, 5000, 3, MIN);
  assert.equal(over.allowed, false);
  assert.deepEqual(over.next, s);
});
test('T15 an expired window starts again', () => {
  const full = { start: 0, count: 3 };
  assert.deepEqual(applyRateLimit(full, MIN, 3, MIN), { allowed: true, next: { start: MIN, count: 1 } }); // exactly at the end
  assert.equal(applyRateLimit(full, MIN - 1, 3, MIN).allowed, false); // one ms before the end
});
test('T15 a window that starts in the future (clock moved back) is reset, not trusted', () => {
  assert.deepEqual(applyRateLimit({ start: 9000, count: 3 }, 1000, 3, MIN), { allowed: true, next: { start: 1000, count: 1 } });
});
test('T15 corrupt stored state is replaced instead of blocking the user', () => {
  for (const bad of [{ start: NaN, count: 1 }, { start: 0, count: Infinity }, { start: undefined, count: 1 }]) {
    assert.equal(applyRateLimit(bad, 5, 3, MIN).allowed, true);
  }
});
