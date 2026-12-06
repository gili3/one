// Needs `npm run build` in firebase/functions first (CI does it before the emulator step).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const {
  commentItemId, avatarItemId, parseItemId, parseDecision, commentNeedsReview, avatarNeedsReview,
  commentQueueChanged, avatarQueueChanged, checkQueueDecision, avatarObjectPath,
} = createRequire(import.meta.url)('../functions/lib/reviewQueueLogic.js');

const URL = (path) => `https://firebasestorage.googleapis.com/v0/b/b/o/${encodeURIComponent(path)}?alt=media&token=t`;

test('T26 item ids are deterministic and parse back; anything else is refused', () => {
  assert.equal(commentItemId('c1'), 'comment_c1');
  assert.equal(avatarItemId('u1'), 'avatar_u1');
  assert.deepEqual(parseItemId('comment_c1'), { kind: 'comment', refId: 'c1' });
  assert.deepEqual(parseItemId('avatar_u_1-x'), { kind: 'avatar', refId: 'u_1-x' });
  for (const bad of [undefined, null, 1, '', 'comment_', 'photo_u1', 'comment_a/b', 'comment_a b', 'avatar_' + 'x'.repeat(151), 'comment_c1\n']) {
    assert.equal(parseItemId(bad), null, String(bad));
  }
});

test('T26 decisions are keep or remove only', () => {
  assert.equal(parseDecision('keep'), 'keep');
  assert.equal(parseDecision('remove'), 'remove');
  for (const bad of [undefined, null, '', 'approve', 'hidden', 'KEEP', 1]) assert.equal(parseDecision(bad), null);
});

test('T26 a visible comment waits until its current text is kept; hidden, empty or kept ones do not', () => {
  assert.equal(commentNeedsReview({ status: 'visible', text: 'مرحبا' }), true);
  assert.equal(commentNeedsReview({ status: 'visible', text: 'مرحبا', reviewedText: 'مرحبا' }), false);
  assert.equal(commentNeedsReview({ status: 'visible', text: 'معدّل', reviewedText: 'مرحبا' }), true); // an edit after the review comes back
  assert.equal(commentNeedsReview({ status: 'hidden', text: 'مرحبا' }), false);
  assert.equal(commentNeedsReview({ status: 'visible', text: '' }), false);
  assert.equal(commentNeedsReview({ status: 'visible' }), false);
  assert.equal(commentNeedsReview(undefined), false);
});

test('T26 a picture waits until that exact URL is kept; no picture means nothing to review', () => {
  assert.equal(avatarNeedsReview({ photoUrl: 'https://x/a.jpg' }), true);
  assert.equal(avatarNeedsReview({ photoUrl: 'https://x/a.jpg', avatarReviewed: 'https://x/a.jpg' }), false);
  assert.equal(avatarNeedsReview({ photoUrl: 'https://x/b.jpg', avatarReviewed: 'https://x/a.jpg' }), true);
  assert.equal(avatarNeedsReview({ photoUrl: '' }), false);
  assert.equal(avatarNeedsReview({ displayName: 'x' }), false);
  assert.equal(avatarNeedsReview(undefined), false);
});

test('T26 triggers run only when something that decides the queue changed (creates and deletes always)', () => {
  const c = { status: 'visible', text: 'a', userName: 'x' };
  assert.equal(commentQueueChanged(undefined, c), true);
  assert.equal(commentQueueChanged(c, undefined), true);
  assert.equal(commentQueueChanged(c, { ...c, userName: 'y' }), false);
  assert.equal(commentQueueChanged(c, { ...c, text: 'b' }), true);
  assert.equal(commentQueueChanged(c, { ...c, status: 'hidden' }), true);
  assert.equal(commentQueueChanged(c, { ...c, reviewedText: 'a' }), true);
  const u = { displayName: 'x', photoUrl: 'p' };
  assert.equal(avatarQueueChanged(undefined, u), true);
  assert.equal(avatarQueueChanged(u, undefined), true);
  assert.equal(avatarQueueChanged(u, { ...u, displayName: 'y', bio: 'z' }), false);
  assert.equal(avatarQueueChanged(u, { ...u, photoUrl: 'q' }), true);
  assert.equal(avatarQueueChanged(u, { displayName: 'x' }), true); // picture removed
  assert.equal(avatarQueueChanged(u, { ...u, avatarReviewed: 'p' }), true);
});

const T = { seconds: 1760000000, nanos: 5000 };
const commentCheck = (over = {}) => checkQueueDecision({
  actor: 'mod1', kind: 'comment', expected: T,
  item: { userId: 'u1', text: 'مرحبا', queuedAt: T }, current: { status: 'visible', text: 'مرحبا' }, ...over,
});
const avatarCheck = (over = {}) => checkQueueDecision({
  actor: 'mod1', kind: 'avatar', expected: T,
  item: { userId: 'u1', photoUrl: 'p1', queuedAt: T }, current: { photoUrl: 'p1' }, ...over,
});

test('T26 a moderator may decide on someone else\'s unchanged item', () => {
  assert.equal(commentCheck(), null);
  assert.equal(avatarCheck(), null);
});

test('T26 a missing item or a missing document is already_reviewed (not-found)', () => {
  assert.deepEqual(commentCheck({ item: undefined }), { code: 'not-found', details: 'already_reviewed' });
  assert.deepEqual(commentCheck({ current: undefined }), { code: 'not-found', details: 'already_reviewed' });
  assert.deepEqual(avatarCheck({ item: undefined }), { code: 'not-found', details: 'already_reviewed' });
  assert.deepEqual(avatarCheck({ current: undefined }), { code: 'not-found', details: 'already_reviewed' });
});

test('T26 staff never review their own content (also a Super Admin: same check)', () => {
  assert.deepEqual(commentCheck({ actor: 'u1' }), { code: 'permission-denied', details: 'self_review' });
  assert.deepEqual(avatarCheck({ actor: 'u1' }), { code: 'permission-denied', details: 'self_review' });
});

test('T26 a decision on an older version of the item is stale, down to the nanosecond', () => {
  assert.deepEqual(commentCheck({ expected: { ...T, seconds: T.seconds - 1 } }), { code: 'aborted', details: 'stale' });
  assert.deepEqual(commentCheck({ expected: { ...T, nanos: T.nanos + 1 } }), { code: 'aborted', details: 'stale' });
  assert.deepEqual(avatarCheck({ item: { userId: 'u1', photoUrl: 'p1', queuedAt: undefined } }), { code: 'aborted', details: 'stale' });
});

test('T26 content that changed after the item was written is stale (comment edited or hidden, picture replaced)', () => {
  assert.deepEqual(commentCheck({ current: { status: 'visible', text: 'معدّل' } }), { code: 'aborted', details: 'stale' });
  assert.deepEqual(commentCheck({ current: { status: 'hidden', text: 'مرحبا' } }), { code: 'aborted', details: 'stale' });
  assert.deepEqual(avatarCheck({ current: { photoUrl: 'p2' } }), { code: 'aborted', details: 'stale' });
  assert.deepEqual(avatarCheck({ current: { displayName: 'x' } }), { code: 'aborted', details: 'stale' }); // picture already removed
});

test('T26 the order of the checks: gone, then self review, then stale', () => {
  assert.equal(commentCheck({ item: undefined, actor: 'u1' }).details, 'already_reviewed');
  assert.equal(commentCheck({ actor: 'u1', expected: { seconds: 1, nanos: 1 } }).details, 'self_review');
});

test('T26 only a file inside the user\'s own avatar folder can be deleted with the picture', () => {
  assert.equal(avatarObjectPath(URL('avatars/u1/a.jpg'), 'u1'), 'avatars/u1/a.jpg');
  assert.equal(avatarObjectPath(URL('avatars/u2/a.jpg'), 'u1'), null); // another user's folder
  assert.equal(avatarObjectPath(URL('experiences/u1/p/a.jpg'), 'u1'), null);
  assert.equal(avatarObjectPath(URL('avatars/u1/sub/a.jpg'), 'u1'), null);
  assert.equal(avatarObjectPath(URL('avatars/u1/'), 'u1'), null);
  assert.equal(avatarObjectPath('https://firebasestorage.googleapis.com/v0/b/b/o/avatars%2Fu1%2F..%2Fx.jpg?alt=media', 'u1'), null);
  assert.equal(avatarObjectPath('https://lh3.googleusercontent.com/a/abc=s96-c', 'u1'), null); // a Google account photo has no file
  assert.equal(avatarObjectPath('https://firebasestorage.googleapis.com/v0/b/b/o/avatars%2Fu1%2F%E0%A4%A.jpg?alt=media', 'u1'), null); // broken escape
  assert.equal(avatarObjectPath(undefined, 'u1'), null);
  assert.equal(avatarObjectPath(URL('avatars/u1/a.jpg'), ''), null);
});
