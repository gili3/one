// Needs `npm run build` in firebase/functions first (CI does it before the emulator step).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const {
  ORPHAN_MIN_AGE_MS, experienceFolder, placeFolder, eventFolder, parseExperienceObject, isOldEnough, isReportOpen, chunk, placeDeleteBlocker,
  storageFileName, referencedFileNames, isUnreferencedUpload, wasCreatedBefore,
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

const U = (name) => `https://firebasestorage.googleapis.com/v0/b/b/o/experiences%2Fu1%2Fp1_u1%2F${name}?alt=media&token=t`;
test('T02 file names are read from download URLs; anything else is null', () => {
  assert.equal(storageFileName(U('abc_p0.jpg')), 'abc_p0.jpg');
  for (const bad of [undefined, 42, 'https://example.com/x.jpg', '', 'https://x/o/?alt=media']) assert.equal(storageFileName(bad), null, String(bad));
});
test('T02 an experience references its photos and videos; junk values are ignored', () => {
  const r = referencedFileNames([U('a.jpg'), 'junk', 7], [U('v.mp4')]);
  assert.deepEqual([...r].sort(), ['a.jpg', 'v.mp4']);
  assert.equal(referencedFileNames(undefined, 'x').size, 0);
});
test('T21 the poster of a video counts as referenced, so the cleanup never deletes it', () => {
  const r = referencedFileNames([U('a.jpg')], [U('v.mp4')], [U('t.jpg')]);
  assert.deepEqual([...r].sort(), ['a.jpg', 't.jpg', 'v.mp4']);
  assert.deepEqual([...referencedFileNames([], [], 'junk')], [], 'a malformed field is ignored');
  assert.deepEqual([...referencedFileNames([U('a.jpg')], [U('v.mp4')])].sort(), ['a.jpg', 'v.mp4'], 'older documents have no poster');
});
test('T02 an unreferenced file is junk only when old enough; a referenced one never is', () => {
  const now = 1_000_000_000_000, old = now - ORPHAN_MIN_AGE_MS, young = now - 1000;
  const refs = new Set(['keep.jpg']);
  assert.equal(isUnreferencedUpload('left.jpg', refs, old, now), true);
  assert.equal(isUnreferencedUpload('left.jpg', refs, young, now), false); // upload may still be in flight
  assert.equal(isUnreferencedUpload('keep.jpg', refs, old, now), false);
  assert.equal(isUnreferencedUpload('left.jpg', refs, NaN, now), false);
});

test('T04 cleanup after a deletion removes only what was created before it', () => {
  const deletedAt = 1_000_000_000_000;
  assert.equal(wasCreatedBefore(deletedAt - 1, deletedAt), true);   // existed when the experience was deleted
  assert.equal(wasCreatedBefore(deletedAt, deletedAt), false);      // same instant: keep
  assert.equal(wasCreatedBefore(deletedAt + 5000, deletedAt), false); // re-submitted afterwards: untouched
  assert.equal(wasCreatedBefore(0, deletedAt), true);               // legacy document without createdAt
  assert.equal(wasCreatedBefore(NaN, deletedAt), false);            // cannot be dated: never deleted
  assert.equal(wasCreatedBefore(1, NaN), false);
});
