// Needs `npm run build` in firebase/functions first (CI does it before the emulator step).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const { checkStaffAccess, isKnownRole } = createRequire(import.meta.url)('../functions/lib/staff.js');

const mod = { role: 'moderator', perms: ['experiences.moderate', 'reports.manage'] };
const base = { perm: 'experiences.moderate', tokenAdmin: true, tokenSuper: false, doc: mod, googleOnly: false, provider: 'password' };
const run = (over = {}) => checkStaffAccess({ ...base, ...over });
const denied = (fn, details) => assert.throws(fn, (e) => e.code === 'permission-denied' && (details === undefined || e.details === details));

test('D05 staff with the permission in the live record passes', () => { assert.doesNotThrow(() => run()); });
test('D05 removed role: token still says admin but the record is gone -> rejected at once', () => { denied(() => run({ doc: undefined }), 'role_removed'); });
test('D05 permission removed from the record while the token still lists it -> rejected', () => {
  denied(() => run({ doc: { role: 'moderator', perms: ['reports.manage'] } }), 'perm_removed');
});
test('D05 permission missing -> rejected; malformed perms in the record -> rejected, not a crash', () => {
  denied(() => run({ perm: 'users.ban' }));
  denied(() => run({ doc: { role: 'moderator', perms: 'experiences.moderate' } }));
  denied(() => run({ doc: { role: 'moderator' } }));
});
test('D05 token without admin claim is rejected even if a record exists', () => { denied(() => run({ tokenAdmin: false })); });
test('D05 super admin passes any permission; Super-Admin-only needs token AND live record', () => {
  const sup = { role: 'super_admin', perms: [] };
  assert.doesNotThrow(() => run({ doc: sup, tokenSuper: true, perm: 'settings.write' }));
  assert.doesNotThrow(() => run({ doc: sup, tokenSuper: true, perm: null }));
  denied(() => run({ doc: sup, tokenSuper: false, perm: null })); // token not super
  denied(() => run({ doc: mod, tokenSuper: true, perm: null })); // demoted in the record, stale super token
  denied(() => run({ doc: undefined, tokenSuper: true, perm: null }), 'role_removed');
});
test('D05 optional Google-only staff sign-in (interim 2-step verification control)', () => {
  denied(() => run({ googleOnly: true, provider: 'password' }), 'google_only');
  assert.doesNotThrow(() => run({ googleOnly: true, provider: 'google.com' }));
  assert.doesNotThrow(() => run({ googleOnly: false, provider: 'password' }));
});
test('D05 role names: inherited property names are not roles (P-10)', () => {
  const presets = { admin: [], moderator: [] };
  assert.equal(isKnownRole(presets, 'moderator'), true);
  for (const bad of ['constructor', 'toString', '__proto__', 'hasOwnProperty', 'valueOf', 'nope']) assert.equal(isKnownRole(presets, bad), false, bad);
});
