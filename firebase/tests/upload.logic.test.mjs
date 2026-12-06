// Needs `npm run build` in firebase/functions first (CI does it before the emulator step).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { applyRateLimit } = require('../functions/lib/ratelimit.js');
const { quotaChecks, exceedsQuota, UPLOAD_LIMITS } = require('../functions/lib/quota.js');

const H = 60 * 60 * 1000;

test('D06 rate limit: first call opens a window; calls up to the max pass; the next one is refused', () => {
  let s;
  for (let i = 1; i <= 3; i++) {
    const r = applyRateLimit(s, 1000 + i, 3, H);
    assert.equal(r.allowed, true);
    assert.equal(r.next.count, i);
    assert.equal(r.next.start, s ? s.start : 1001); // the window start never moves inside a window
    s = r.next;
  }
  const refused = applyRateLimit(s, 5000, 3, H);
  assert.equal(refused.allowed, false);
  assert.deepEqual(refused.next, s); // a refused call is not counted
});
test('D06 rate limit: an expired window starts again; a state from the future or a broken state is reset, not trusted', () => {
  const full = { start: 1000, count: 3 };
  assert.deepEqual(applyRateLimit(full, 1000 + H, 3, H), { allowed: true, next: { start: 1000 + H, count: 1 } });
  assert.equal(applyRateLimit(full, 1000 + H - 1, 3, H).allowed, false); // one ms before the end of the window
  assert.equal(applyRateLimit({ start: 9e12, count: 99 }, 1000, 3, H).allowed, true);
  assert.equal(applyRateLimit({ start: NaN, count: 99 }, 1000, 3, H).allowed, true);
});

test('D06 upload quota targets: experience files count against the folder and the user; avatars against the user', () => {
  assert.deepEqual(quotaChecks('experiences/u1/p1_u1/a.jpg'), [
    { prefix: 'experiences/u1/p1_u1/', max: UPLOAD_LIMITS.perExperience },
    { prefix: 'experiences/u1/', max: UPLOAD_LIMITS.perUserExperiences },
  ]);
  assert.deepEqual(quotaChecks('avatars/u1/a.jpg'), [{ prefix: 'avatars/u1/', max: UPLOAD_LIMITS.perUserAvatars }]);
});
test('D06 upload quota: staff-managed folders and malformed paths have no user quota', () => {
  for (const n of ['places/p1/a.jpg', 'events/e1/c.jpg', 'experiences/u1/a.jpg', 'experiences/u1/p1_u1/x/a.jpg', 'avatars/u1', '', 'experiences//p1_u1/a.jpg']) {
    assert.equal(quotaChecks(n), null, n);
  }
});
test('D06 upload quota: the count includes the new file, so exactly the max is allowed and max+1 is deleted', () => {
  assert.equal(exceedsQuota(UPLOAD_LIMITS.perExperience, UPLOAD_LIMITS.perExperience), false);
  assert.equal(exceedsQuota(UPLOAD_LIMITS.perExperience + 1, UPLOAD_LIMITS.perExperience), true);
});
