// Needs `npm run build` in firebase/functions first (CI does it before the tests).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const L = require('../functions/lib/adminLogic.js');

const ALL = ['places.write', 'places.delete', 'taxonomy.write', 'experiences.moderate', 'comments.moderate', 'reports.manage', 'users.ban', 'settings.write', 'audit.read', 'admins.manage', 'events.write'];
const PRESETS = { moderator: ['experiences.moderate', 'comments.moderate', 'reports.manage'], event_manager: ['events.write'] };

test('T15 a known role without explicit permissions gets its preset', () => {
  assert.deepEqual(L.resolveRolePerms(PRESETS, ALL, 'moderator', undefined), { ok: true, perms: PRESETS.moderator });
  assert.deepEqual(L.resolveRolePerms(PRESETS, ALL, 'moderator', 'x'), { ok: true, perms: PRESETS.moderator }, 'a non-array is ignored');
});

test('T15 explicit permissions replace the preset when every one is valid', () => {
  assert.deepEqual(L.resolveRolePerms(PRESETS, ALL, 'moderator', ['users.ban']), { ok: true, perms: ['users.ban'] });
  assert.deepEqual(L.resolveRolePerms(PRESETS, ALL, 'moderator', []), { ok: true, perms: [] }, 'an empty list is allowed');
});

test('T15 an unknown role is refused, including inherited object names', () => {
  for (const r of ['nope', 'constructor', 'toString', '__proto__', 'hasOwnProperty', '']) {
    assert.deepEqual(L.resolveRolePerms(PRESETS, ALL, r, undefined), { ok: false, message: 'Unknown role.' }, r);
  }
});

test('T15 admins.manage, unknown and non-string permissions are refused', () => {
  const bad = (p) => L.resolveRolePerms(PRESETS, ALL, 'moderator', p);
  assert.deepEqual(bad(['admins.manage']), { ok: false, message: 'Invalid permission.' });
  assert.deepEqual(bad(['reports.manage', 'admins.manage']), { ok: false, message: 'Invalid permission.' });
  assert.deepEqual(bad(['made.up']), { ok: false, message: 'Invalid permission.' });
  assert.deepEqual(bad([1]), { ok: false, message: 'Invalid permission.' });
  assert.deepEqual(bad([null]), { ok: false, message: 'Invalid permission.' });
  assert.deepEqual(bad([['users.ban']]), { ok: false, message: 'Invalid permission.' });
});

test('T15 a preset that contains admins.manage is refused too (nobody gets it from the app)', () => {
  assert.equal(L.resolveRolePerms({ x: ['admins.manage'] }, ALL, 'x', undefined).ok, false);
});

test('T15 a Super Admin cannot be modified; staff cannot be banned; others can', () => {
  assert.equal(L.superAdminTargetError({ superAdmin: true, admin: true }), 'Cannot modify a Super Admin.');
  assert.equal(L.superAdminTargetError({ admin: true, superAdmin: false }), null);
  assert.equal(L.superAdminTargetError(undefined), null);
  assert.equal(L.superAdminTargetError({ superAdmin: 'true' }), null, 'only the boolean true counts');
  assert.equal(L.banTargetError({ admin: true }), 'Cannot ban staff; remove the role first.');
  assert.equal(L.banTargetError({ admin: true, superAdmin: true }), 'Cannot ban staff; remove the role first.');
  assert.equal(L.banTargetError({ admin: false }), null);
  assert.equal(L.banTargetError(undefined), null);
});

test('T15 experience decisions and when a reason is needed', () => {
  for (const d of ['approved', 'rejected', 'hidden']) assert.equal(L.parseExperienceDecision(d), d);
  for (const d of ['pending', 'APPROVED', '', undefined, null, 3, ['approved']]) assert.equal(L.parseExperienceDecision(d), null, String(d));
  assert.equal(L.experienceReasonRequired('approved'), false);
  assert.equal(L.experienceReasonRequired('rejected'), true);
  assert.equal(L.experienceReasonRequired('hidden'), true);
});

test('T15 a moderator can set only in_review, resolved or rejected on a report', () => {
  for (const s of ['in_review', 'resolved', 'rejected']) assert.equal(L.parseReportStatus(s), s);
  for (const s of ['new', 'open', '', undefined, null, 1]) assert.equal(L.parseReportStatus(s), null, String(s));
});

test('T15 banning with hidden content skips what is already hidden', () => {
  assert.equal(L.needsHiding('hidden'), false);
  for (const s of ['approved', 'pending', 'rejected', 'visible', undefined]) assert.equal(L.needsHiding(s), true, String(s));
});

test('T15 ban status and the explicit hide-content choice', () => {
  assert.equal(L.accountStatusOf(true), 'banned');
  assert.equal(L.accountStatusOf(false), 'active');
  assert.equal(L.shouldHideContent(true, true), true);
  assert.equal(L.shouldHideContent(true, false), false, 'banning alone keeps content visible');
  assert.equal(L.shouldHideContent(true, 'true'), false, 'only the boolean true counts');
  assert.equal(L.shouldHideContent(false, true), false, 'unbanning never touches content');
});
