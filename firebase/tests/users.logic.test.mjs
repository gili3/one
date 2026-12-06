// Needs `npm run build` in firebase/functions first (CI does it before the emulator step).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const {
  USERS_PAGE_SIZE, parseUid, parseUsersQuery, effectiveBanned, userRow, millisOf, historyEntry, userCounts, nextCursor,
} = createRequire(import.meta.url)('../functions/lib/usersLogic.js');

const ts = (ms) => ({ toMillis: () => ms });

test('T27 uids are used in document paths, so anything with a separator, space or bad length is refused', () => {
  assert.equal(parseUid('abc_DEF-123'), 'abc_DEF-123');
  assert.equal(parseUid('x'.repeat(128)), 'x'.repeat(128));
  for (const bad of [undefined, null, 5, '', 'x'.repeat(129), 'a/b', 'a b', 'a\n', '../users/x']) assert.equal(parseUid(bad), null, String(bad));
});

test('T27 an empty request means everyone, first page', () => {
  for (const d of [undefined, null, {}, { filter: null, email: '', cursor: null }]) {
    assert.deepEqual(parseUsersQuery(d), { filter: 'all', email: null, cursor: null });
  }
});

test('T27 only known filters pass', () => {
  assert.equal(parseUsersQuery({ filter: 'banned' }).filter, 'banned');
  for (const bad of ['active', 'BANNED', 1, {}]) assert.equal(parseUsersQuery({ filter: bad }), null, String(bad));
});

test('T27 an e-mail is trimmed, lower-cased and must look like one', () => {
  assert.equal(parseUsersQuery({ email: '  Ali@Example.COM ' }).email, 'ali@example.com');
  for (const bad of ['ali', 'a@b', '@x.com', 'a b@x.com', 'a@@x.com', 5, 'a@' + 'x'.repeat(200) + '.com']) {
    assert.equal(parseUsersQuery({ email: bad }), null, String(bad));
  }
});

test('T27 the cursor must be an exact position; a malformed one refuses the request', () => {
  const good = { seconds: 1700000000, nanos: 123456000, uid: 'u1' };
  assert.deepEqual(parseUsersQuery({ cursor: good }).cursor, good);
  for (const bad of [
    { seconds: -1, nanos: 0, uid: 'u' }, { seconds: 1.5, nanos: 0, uid: 'u' }, { seconds: 1, nanos: 1e9, uid: 'u' },
    { seconds: 1, nanos: -1, uid: 'u' }, { seconds: '1', nanos: 0, uid: 'u' }, { seconds: 1, nanos: 0, uid: 'a/b' },
    { seconds: 1, nanos: 0 }, 'x', 5,
  ]) assert.equal(parseUsersQuery({ cursor: bad }), null, JSON.stringify(bad));
});

test('T27 an e-mail lookup ignores the cursor (it returns one account)', () => {
  const q = parseUsersQuery({ email: 'a@b.co', cursor: { seconds: 1, nanos: 0, uid: 'u' } });
  assert.equal(q.cursor, null);
});

test('T27 a ban shows when either Auth or Firestore says so; a disagreement is flagged', () => {
  assert.deepEqual(effectiveBanned('active', false), { banned: false, inconsistent: false });
  assert.deepEqual(effectiveBanned('banned', true), { banned: true, inconsistent: false });
  assert.deepEqual(effectiveBanned('banned', false), { banned: true, inconsistent: true });
  assert.deepEqual(effectiveBanned('active', true), { banned: true, inconsistent: true });
  assert.deepEqual(effectiveBanned(undefined, false), { banned: false, inconsistent: false });
});

test('T27 a row combines the profile and the Auth record; the e-mail comes from Auth only', () => {
  const row = userRow('u1', { displayName: 'علي', photoUrl: 'https://x/p.jpg', status: 'active', createdAt: ts(1000) },
    { email: 'a@b.co', disabled: false, customClaims: { admin: true } });
  assert.deepEqual(row, {
    uid: 'u1', displayName: 'علي', photoUrl: 'https://x/p.jpg', email: 'a@b.co', banned: false, inconsistent: false,
    staff: true, createdAtMillis: 1000,
  });
});

test('T27 a user missing from Auth or without a profile still gets a safe row', () => {
  const noAuth = userRow('u2', { displayName: 'س', status: 'banned' }, undefined);
  assert.equal(noAuth.email, null);
  assert.equal(noAuth.banned, true);
  assert.equal(noAuth.staff, false);
  const noProfile = userRow('u3', undefined, { email: 'x@y.zz', disabled: true });
  assert.equal(noProfile.displayName, '');
  assert.equal(noProfile.createdAtMillis, null);
  assert.equal(noProfile.banned, true);
});

test('T27 odd field types never leak into a row', () => {
  const row = userRow('u', { displayName: 5, photoUrl: { a: 1 }, status: 'active', createdAt: 'yesterday' }, { customClaims: { admin: 'true' } });
  assert.equal(row.displayName, '');
  assert.equal(row.photoUrl, '');
  assert.equal(row.createdAtMillis, null);
  assert.equal(row.staff, false); // only `admin === true` counts
  assert.equal(userRow('u', { displayName: 'x'.repeat(500) }, undefined).displayName.length, 100);
});

test('T27 millisOf accepts timestamps only', () => {
  assert.equal(millisOf(ts(5)), 5);
  for (const bad of [undefined, null, 5, 'x', {}, { toMillis: () => NaN }]) assert.equal(millisOf(bad), null, String(bad));
});

test('T27 history entries are trimmed and never throw', () => {
  assert.deepEqual(historyEntry({ action: 'ban_user', actorId: 'm1', note: 'spam', createdAt: ts(9), before: { x: 1 } }),
    { action: 'ban_user', actorId: 'm1', note: 'spam', atMillis: 9 });
  assert.deepEqual(historyEntry({}), { action: '', actorId: '', note: '', atMillis: null });
  assert.equal(historyEntry({ note: 'n'.repeat(1000) }).note.length, 300);
});

test('T27 counts default to 0 for anything that is not a non-negative number', () => {
  assert.deepEqual(userCounts({ experiences: 4, hiddenExperiences: 1.9, comments: -2, hiddenComments: '3' }),
    { experiences: 4, hiddenExperiences: 1, comments: 0, hiddenComments: 0 });
  assert.deepEqual(userCounts({}), { experiences: 0, hiddenExperiences: 0, comments: 0, hiddenComments: 0 });
});

test('T27 the next cursor exists only after a full page', () => {
  const page = Array.from({ length: USERS_PAGE_SIZE }, (_, i) => ({ seconds: 100 - i, nanos: i, uid: `u${i}` }));
  assert.deepEqual(nextCursor(page, USERS_PAGE_SIZE), { seconds: 100 - (USERS_PAGE_SIZE - 1), nanos: USERS_PAGE_SIZE - 1, uid: `u${USERS_PAGE_SIZE - 1}` });
  assert.equal(nextCursor(page.slice(0, USERS_PAGE_SIZE - 1), USERS_PAGE_SIZE), null);
  assert.equal(nextCursor([], USERS_PAGE_SIZE), null);
});
