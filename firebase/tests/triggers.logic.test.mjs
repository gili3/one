// Needs `npm run build` in firebase/functions first (CI does it before the tests).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const L = require('../functions/lib/triggersLogic.js');

test('T15 an experience write recomputes the places only when status, rating or place changed', () => {
  const e = (over = {}) => ({ placeId: 'p1', status: 'approved', rating: 4, text: 'a', ...over });
  assert.deepEqual(L.experiencePlacesToRecompute(e(), e({ text: 'b' })), [], 'a text edit changes no aggregate');
  assert.deepEqual(L.experiencePlacesToRecompute(e(), e({ status: 'hidden' })), ['p1']);
  assert.deepEqual(L.experiencePlacesToRecompute(e(), e({ rating: 5 })), ['p1']);
  assert.deepEqual(L.experiencePlacesToRecompute(undefined, e()), ['p1'], 'create');
  assert.deepEqual(L.experiencePlacesToRecompute(e(), undefined), ['p1'], 'delete');
  assert.deepEqual(L.experiencePlacesToRecompute(e(), e({ placeId: 'p2' })).sort(), ['p1', 'p2'], 'moved: both places');
  assert.deepEqual(L.experiencePlacesToRecompute(undefined, undefined), []);
  assert.deepEqual(L.experiencePlacesToRecompute(e({ placeId: '' }), e({ placeId: '', status: 'hidden' })), [], 'no place id, nothing to recompute');
});

test('T15 T28-5 linking an experience to an event does not touch the place aggregates', () => {
  const e = { placeId: 'p1', status: 'pending', rating: 4 };
  assert.deepEqual(L.experiencePlacesToRecompute(e, { ...e, eventId: 'ev1', eventTitle: 'x' }), []);
});

test('T15 a comment edit or review mark does not recount; a status or experience change does', () => {
  const c = (over = {}) => ({ experienceId: 'x1', status: 'visible', text: 'a', ...over });
  assert.deepEqual(L.commentExperiencesToRecount(c(), c({ text: 'b' })), []);
  assert.deepEqual(L.commentExperiencesToRecount(c(), c({ reviewedText: 'a' })), []);
  assert.deepEqual(L.commentExperiencesToRecount(c(), c({ status: 'hidden' })), ['x1']);
  assert.deepEqual(L.commentExperiencesToRecount(undefined, c()), ['x1']);
  assert.deepEqual(L.commentExperiencesToRecount(c(), undefined), ['x1']);
  assert.deepEqual(L.commentExperiencesToRecount(c(), c({ experienceId: 'x2' })).sort(), ['x1', 'x2']);
});

test('T15 likes recount the experience of the like that was created or deleted', () => {
  assert.deepEqual(L.likeExperiencesToRecount(undefined, { experienceId: 'x1' }), ['x1']);
  assert.deepEqual(L.likeExperiencesToRecount({ experienceId: 'x1' }, undefined), ['x1']);
  assert.deepEqual(L.likeExperiencesToRecount(undefined, undefined), []);
  assert.deepEqual(L.helpfulExperiencesToRecount(undefined, { experienceId: 'x1' }), ['x1'], 'batch 6: «مفيد» recounts like a like');
  assert.deepEqual(L.helpfulExperiencesToRecount({ experienceId: 'x1' }, undefined), ['x1']);
  assert.deepEqual(L.helpfulExperiencesToRecount(undefined, undefined), []);
});

test('T15 a save or interest that existed before and after only changed fields: the counter is untouched', () => {
  assert.equal(L.countUnchanged(true, true), true);
  assert.equal(L.countUnchanged(false, true), false);
  assert.equal(L.countUnchanged(true, false), false);
});

test('T15 audit: creates and deletes always log; an update logs only when more than function-kept fields changed', () => {
  assert.equal(L.auditActionOf(undefined, { a: 1 }), 'create');
  assert.equal(L.auditActionOf({ a: 1 }, undefined), 'delete');
  assert.equal(L.auditActionOf({ a: 1 }, { a: 2 }), 'update');
  assert.equal(L.shouldAudit(undefined, { a: 1 }), true);
  assert.equal(L.shouldAudit({ a: 1 }, undefined), true);
  assert.equal(L.shouldAudit({ name: 'x', ratingAvg: 4, ratingCount: 2 }, { name: 'x', ratingAvg: 5, ratingCount: 3 }), false);
  assert.equal(L.shouldAudit({ title: 'x', interestedCount: 1 }, { title: 'x', interestedCount: 2 }), false, 'T28-2 counter');
  assert.equal(L.shouldAudit({ title: 'x' }, { title: 'x', reminderSentAt: 1 }), false, 'T28-3 reminder mark');
  assert.equal(L.shouldAudit({ status: 'scheduled' }, { status: 'published' }), true, 'T28-4 publish is a real change');
  assert.equal(L.shouldAudit({ name: 'x' }, { name: 'y' }), true);
});

test('T15 audit entries do not carry the function-kept fields', () => {
  assert.deepEqual(L.stripAggregates({ name: 'x', ratingAvg: 4, saveCount: 2, updatedAt: 1, interestedCount: 3 }), { name: 'x' });
  assert.equal(L.stripAggregates(undefined), undefined);
});

test('T15 only a status change made by a signed-in client is logged as comment moderation', () => {
  const b = { status: 'visible' }; const a = { status: 'hidden' };
  assert.deepEqual(L.commentModerationEntry(b, a, 'api_key', 'staff1'), { actorId: 'staff1', action: 'comment_hidden', before: { status: 'visible' }, after: { status: 'hidden' } });
  assert.equal(L.commentModerationEntry(b, a, 'unknown', undefined), null, 'a function/admin write');
  assert.equal(L.commentModerationEntry(b, a, 'api_key', ''), null);
  assert.equal(L.commentModerationEntry(b, b, 'api_key', 'staff1'), null, 'no status change');
  assert.equal(L.commentModerationEntry(undefined, a, 'api_key', 'staff1'), null);
  assert.equal(L.commentModerationEntry(b, undefined, 'api_key', 'staff1'), null);
});
