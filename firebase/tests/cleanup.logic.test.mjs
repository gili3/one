// Needs `npm run build` in firebase/functions first (CI does it before the emulator step).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const {
  ORPHAN_MIN_AGE_MS, experienceFolder, placeFolder, eventFolder, parseExperienceObject, isOldEnough, isReportOpen, chunk, placeDeleteBlocker,
} = require('../functions/lib/cleanupLogic.js');

test('D09 folders match the storage.rules paths', () => {
  assert.equal(experienceFolder('u1', 'p1_u1'), 'experiences/u1/p1_u1/');
  assert.equal(placeFolder('p1'), 'places/p1/');
  assert.equal(eventFolder('e1'), 'events/e1/');
});

test('D09 only experience files map to an experience; other objects and odd depths do not', () => {
  assert.deepEqual(parseExperienceObject('experiences/u1/p1_u1/a.jpg'), { uid: 'u1', expId: 'p1_u1' });
  for (const n of ['avatars/u1/a.jpg', 'places/p1/a.jpg', 'experiences/u1/a.jpg', 'experiences/u1/p1_u1/x/a.jpg', 'experiences//p1_u1/a.jpg', 'experiences/u1/p1_u1/', '']) {
    assert.equal(parseExperienceObject(n), null, n);
  }
});

test('D09 a file is swept only after the minimum age (an upload in flight is safe)', () => {
  const now = 1_000_000_000_000;
  assert.equal(isOldEnough(now - 1000, now), false);
  assert.equal(isOldEnough(now - ORPHAN_MIN_AGE_MS + 1, now), false);
  assert.equal(isOldEnough(now - ORPHAN_MIN_AGE_MS, now), true);
  assert.equal(isOldEnough(NaN, now), false); // unreadable creation time: never delete
});

test('D09 reports without a status count as open; resolved and rejected are closed', () => {
  assert.equal(isReportOpen(undefined), true);
  assert.equal(isReportOpen('new'), true);
  assert.equal(isReportOpen('in_review'), true);
  assert.equal(isReportOpen('resolved'), false);
  assert.equal(isReportOpen('rejected'), false);
});

test('D09 chunk keeps order, sizes and rejects a bad size', () => {
  assert.deepEqual(chunk([1, 2, 3, 4, 5], 2), [[1, 2], [3, 4], [5]]);
  assert.deepEqual(chunk([], 3), []);
  assert.throws(() => chunk([1], 0));
});

test('D09 a place with experiences or events cannot be deleted; experiences are reported first', () => {
  assert.equal(placeDeleteBlocker(0, 0), null);
  assert.equal(placeDeleteBlocker(1, 0), 'has_experiences');
  assert.equal(placeDeleteBlocker(0, 2), 'has_events');
  assert.equal(placeDeleteBlocker(3, 2), 'has_experiences');
});
