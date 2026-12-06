// Needs `npm run build` in firebase/functions first (CI does it before the emulator step).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { checkReportTransition, checkReportRelease } = require('../functions/lib/reports.js');
const { resolveAuditActor } = require('../functions/lib/audit.js');

const base = { current: 'new', handledBy: undefined, actor: 'm1', next: 'resolved', actorIsSuper: false };
const run = (over = {}) => checkReportTransition({ ...base, ...over });
const refused = (fn, details) => assert.throws(fn, (e) => e.code === 'failed-precondition' && e.details === details);

test('D07 a new report can be taken, resolved or rejected directly', () => {
  for (const next of ['in_review', 'resolved', 'rejected']) assert.doesNotThrow(() => run({ next }));
  assert.doesNotThrow(() => run({ current: undefined })); // legacy report without a status counts as new
});
test('D07 a closed report is never handled twice', () => {
  for (const current of ['resolved', 'rejected']) for (const next of ['in_review', 'resolved', 'rejected']) {
    refused(() => run({ current, next, handledBy: 'm1' }), 'already_handled');
  }
});
test('D07 a report in review by another moderator is refused to everyone else', () => {
  for (const next of ['in_review', 'resolved', 'rejected']) refused(() => run({ current: 'in_review', handledBy: 'm2', next }), 'claimed');
});
test('D07 the holder can retry taking it or close it; a Super Admin can take over', () => {
  assert.doesNotThrow(() => run({ current: 'in_review', handledBy: 'm1', next: 'in_review' }));
  assert.doesNotThrow(() => run({ current: 'in_review', handledBy: 'm1', next: 'resolved' }));
  assert.doesNotThrow(() => run({ current: 'in_review', handledBy: 'm2', next: 'resolved', actorIsSuper: true }));
  assert.doesNotThrow(() => run({ current: 'in_review', handledBy: undefined, next: 'resolved' })); // in review but nobody recorded: not locked
});

test('D07 audit actor: a signed-in client write is attributed to the caller (also for deletes)', () => {
  assert.deepEqual(resolveAuditActor('api_key', 'staff1', undefined), { actorId: 'staff1', mismatch: false }); // delete: no lastModifiedBy left
  assert.deepEqual(resolveAuditActor('api_key', 'staff1', 'staff1'), { actorId: 'staff1', mismatch: false });
  assert.deepEqual(resolveAuditActor('api_key', 'staff2', 'staff1'), { actorId: 'staff2', mismatch: true }); // field names someone else
});
test('D07 audit actor: function / admin writes use the lastModifiedBy field; nothing known -> unknown', () => {
  assert.deepEqual(resolveAuditActor('service_account', undefined, 'staff1'), { actorId: 'staff1', mismatch: false });
  assert.deepEqual(resolveAuditActor('unauthenticated', undefined, 'staff1'), { actorId: 'staff1', mismatch: false });
  assert.deepEqual(resolveAuditActor(undefined, undefined, undefined), { actorId: 'unknown', mismatch: false });
  assert.deepEqual(resolveAuditActor('api_key', undefined, 42), { actorId: 'unknown', mismatch: false }); // no uid, bad field
});

// T08: «إلغاء الاستلام» — a report in review goes back to the queue.
const rel = { current: 'in_review', handledBy: 'm1', actor: 'm1', actorIsSuper: false };
const release = (over = {}) => checkReportRelease({ ...rel, ...over });

test('T08 the holder can give a report in review back to the queue', () => {
  assert.doesNotThrow(() => release());
});
test('T08 a Super Admin can release a report held by someone else', () => {
  assert.doesNotThrow(() => release({ handledBy: 'm2', actorIsSuper: true }));
});
test('T08 another moderator cannot release a report they do not hold (claimed)', () => {
  refused(() => release({ handledBy: 'm2' }), 'claimed');
});
test('T08 a report in review with nobody recorded is not locked', () => {
  assert.doesNotThrow(() => release({ handledBy: undefined }));
});
test('T08 only a report in review can be released', () => {
  for (const current of ['new', undefined]) refused(() => release({ current, handledBy: undefined }), 'not_in_review');
});
test('T08 a closed report is never released, not even by a Super Admin', () => {
  for (const current of ['resolved', 'rejected']) {
    refused(() => release({ current }), 'already_handled');
    refused(() => release({ current, actorIsSuper: true }), 'already_handled');
  }
});
