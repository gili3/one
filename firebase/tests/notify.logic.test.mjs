// Needs `npm run build` in firebase/functions first (CI does it before the tests).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { experienceNotice, commentNotice, eventNotice, wantsNotice, eventsTopic, reminderDue, eventReminderNotice, scheduledDue } = require('../functions/lib/notifyLogic.js');

const exp = (over = {}) => ({ userId: 'u1', placeId: 'p1', placeName: 'مقهى النيل', status: 'pending', ...over });

test('T25 approving or rejecting a pending experience tells its author', () => {
  const ok = experienceNotice(exp(), exp({ status: 'approved' }), 'p1_u1');
  assert.deepEqual([ok.kind, ok.uid, ok.category, ok.data.placeName, ok.data.expId], ['experience_approved', 'u1', 'experiences', 'مقهى النيل', 'p1_u1']);
  assert.equal(experienceNotice(exp(), exp({ status: 'rejected' }), 'p1_u1').kind, 'experience_rejected');
  assert.equal(ok.data.uid, 'u1', 'the recipient travels with the notice so the app can ignore it on another account');
});

test('T25 every other experience change stays silent', () => {
  for (const [b, a] of [['approved', 'pending'], ['approved', 'hidden'], ['hidden', 'approved'], ['rejected', 'approved'], ['pending', 'pending'], ['pending', 'hidden']]) {
    assert.equal(experienceNotice(exp({ status: b }), exp({ status: a }), 'x'), null, `${b} -> ${a}`);
  }
  assert.equal(experienceNotice(undefined, exp({ status: 'approved' }), 'x'), null);
  assert.equal(experienceNotice(exp(), undefined, 'x'), null);
  assert.equal(experienceNotice(exp(), exp({ status: 'approved', userId: '' }), 'x'), null);
});

test('T25 a comment tells the experience author, but not about their own comment, hidden comments or text', () => {
  const c = { experienceId: 'p1_u1', userId: 'u2', userName: 'أحمد', text: 'سر', status: 'visible' };
  const n = commentNotice(c, exp({ status: 'approved' }), 'c1');
  assert.deepEqual([n.kind, n.uid, n.category, n.data.userName], ['comment_new', 'u1', 'comments', 'أحمد']);
  assert.ok(!JSON.stringify(n).includes('سر'), 'the comment text never leaves in the notice');
  assert.equal(n.data.uid, 'u1');
  assert.equal(commentNotice({ ...c, userId: 'u1' }, exp(), 'c1'), null);
  assert.equal(commentNotice({ ...c, status: 'hidden' }, exp(), 'c1'), null);
  assert.equal(commentNotice(c, undefined, 'c1'), null);
});

test('T25 an event notifies its city topic once, when it becomes published', () => {
  const ev = (status) => ({ title: 'مهرجان', cityId: 'khartoum', status });
  assert.equal(eventNotice(undefined, ev('published'), 'e1').topic, 'events_khartoum');
  assert.equal(eventNotice(undefined, ev('published'), 'e1').data.uid, undefined, 'a topic notice has no single recipient');
  assert.equal(eventNotice(ev('draft'), ev('published'), 'e1').data.title, 'مهرجان');
  assert.equal(eventNotice(ev('cancelled'), ev('published'), 'e1').kind, 'event_new');
  assert.equal(eventNotice(ev('published'), ev('published'), 'e1'), null);
  assert.equal(eventNotice(ev('published'), ev('cancelled'), 'e1'), null);
  assert.equal(eventNotice(undefined, ev('draft'), 'e1'), null);
  assert.equal(eventNotice(ev('published'), undefined, 'e1'), null);
});

test('T25 only well-formed city ids make a topic', () => {
  assert.equal(eventsTopic('khartoum'), 'events_khartoum');
  for (const bad of ['', 'a b', 'a/b', "x'", undefined, 5, 'x'.repeat(101)]) assert.equal(eventsTopic(bad), null);
  assert.equal(eventNotice(undefined, { status: 'published', cityId: 'a b' }, 'e1'), null);
});

test('T25 a missing or partial switch document means on; only false turns a category off', () => {
  assert.equal(wantsNotice(undefined, 'comments'), true);
  assert.equal(wantsNotice({}, 'events'), true);
  assert.equal(wantsNotice({ comments: false }, 'comments'), false);
  assert.equal(wantsNotice({ comments: false }, 'events'), true);
});

const MIN = 60_000;
test('T28-3 a published event is due its reminder between 10 and 75 minutes before it starts, and only once', () => {
  const ev = { status: 'published' };
  const now = 1_000_000_000;
  for (const [lead, due] of [[5, false], [10, true], [45, true], [75, true], [76, false], [-5, false]]) {
    assert.equal(reminderDue(ev, now + lead * MIN, now), due, `${lead} min before`);
  }
  assert.equal(reminderDue({ ...ev, reminderSentAt: {} }, now + 30 * MIN, now), false, 'already reminded');
  assert.equal(reminderDue({ status: 'draft' }, now + 30 * MIN, now), false);
  assert.equal(reminderDue({ status: 'cancelled' }, now + 30 * MIN, now), false);
  assert.equal(reminderDue(undefined, now + 30 * MIN, now), false);
  assert.equal(reminderDue(ev, NaN, now), false);
});

test('T28-3 the reminder goes to one user under the events switch and carries the recipient and the title', () => {
  const n = eventReminderNotice({ status: 'published', title: 'مهرجان النيل' }, 'e1', 'u1');
  assert.deepEqual([n.kind, n.category, n.uid, n.data.type, n.data.eventId, n.data.title, n.data.uid], ['event_reminder', 'events', 'u1', 'event_reminder', 'e1', 'مهرجان النيل', 'u1']);
  assert.equal(n.topic, undefined, 'a reminder is direct, never a topic broadcast');
  assert.equal(eventReminderNotice({ status: 'draft', title: 'x' }, 'e1', 'u1'), null);
  assert.equal(eventReminderNotice({ status: 'published', title: 'x' }, 'e1', ''), null);
  assert.equal(eventReminderNotice(undefined, 'e1', 'u1'), null);
});

test('T28-4 a scheduled event is published once its time has come and before it starts, and nothing else is touched', () => {
  const now = 1_000_000_000; const hour = 3_600_000;
  const ev = (status) => ({ status });
  assert.equal(scheduledDue(ev('scheduled'), now - 1, now + hour, now), true);
  assert.equal(scheduledDue(ev('scheduled'), now, now + hour, now), true, 'exactly on time');
  assert.equal(scheduledDue(ev('scheduled'), now + 1, now + hour, now), false, 'not yet');
  assert.equal(scheduledDue(ev('scheduled'), now - hour, now - 1, now), false, 'already started: left to staff');
  for (const st of ['published', 'draft', 'cancelled', undefined]) assert.equal(scheduledDue(ev(st), now - 1, now + hour, now), false, String(st));
  assert.equal(scheduledDue(undefined, now - 1, now + hour, now), false);
  assert.equal(scheduledDue(ev('scheduled'), NaN, now + hour, now), false);
  assert.equal(scheduledDue(ev('scheduled'), now - 1, NaN, now), false);
});
test('T28-4 publishing a scheduled event announces it to its city like a direct publish', () => {
  const n = eventNotice({ status: 'scheduled', cityId: 'khartoum', title: 'x' }, { status: 'published', cityId: 'khartoum', title: 'x' }, 'e1');
  assert.equal(n.kind, 'event_new');
  assert.equal(eventNotice(undefined, { status: 'scheduled', cityId: 'khartoum', title: 'x' }, 'e1'), null);
});
