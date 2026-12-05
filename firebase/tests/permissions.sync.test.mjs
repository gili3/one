// P-09: the permission list and role presets live in several places; this test fails when they drift apart.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const read = (p) => readFileSync(new URL(p, import.meta.url), 'utf8');
const quoted = (block) => [...block.matchAll(/'([a-z_.]+)'/g)].map((m) => m[1]);
const common = read('../functions/src/common.ts');
const script = read('../functions/scripts/set-super-admin.js');
const staffRepo = read('../../admin-app/src/main/java/app/jarrabt/admin/StaffRepository.kt');

const ALL_PERMS = quoted(common.match(/ALL_PERMS = \[([\s\S]*?)\] as const/)[1]);
const PRESETS = Object.fromEntries([...common.match(/ROLE_PRESETS[^=]*= \{([\s\S]*?)\n\};/)[1].matchAll(/(\w+): \[([^\]]*)\]/g)].map((m) => [m[1], quoted(m[2])]));

test('P-09 set-super-admin.js grants exactly ALL_PERMS', () => {
  const scriptPerms = quoted(script.match(/const PERMS = \[([\s\S]*?)\];/)[1]);
  assert.deepEqual([...scriptPerms].sort(), [...ALL_PERMS].sort());
});
test('P-09 every preset permission is a known permission; admins.manage is never assignable', () => {
  assert.ok(Object.keys(PRESETS).length >= 4);
  for (const [role, perms] of Object.entries(PRESETS)) {
    for (const p of perms) assert.ok(ALL_PERMS.includes(p), `${role}: ${p}`);
    assert.ok(!perms.includes('admins.manage'), `${role} must not hold admins.manage`);
  }
});
test('P-09 roles offered by the Manage app equal the server presets', () => {
  const kt = quoted(staffRepo.match(/ASSIGNABLE_ROLES = listOf\(([^)]*)\)/)[1].replace(/"/g, "'"));
  assert.deepEqual([...kt].sort(), Object.keys(PRESETS).sort());
});
test('P-09 rules reference only known permissions', () => {
  const rules = read('../firestore.rules') + read('../storage.rules');
  for (const m of rules.matchAll(/hasPerm\('([a-z_.]+)'\)/g)) assert.ok(ALL_PERMS.includes(m[1]), m[1]);
});
test('P-11 permissions offered per account equal ALL_PERMS minus admins.manage', () => {
  const kt = quoted(staffRepo.match(/ASSIGNABLE_PERMS = listOf\(([^)]*)\)/)[1].replace(/"/g, "'"));
  assert.deepEqual([...kt].sort(), ALL_PERMS.filter((p) => p !== 'admins.manage').sort());
});
test('P-12 the presets shown in the grant confirmation equal the server presets', () => {
  const block = staffRepo.match(/ROLE_PRESETS: Map<String, List<String>> = mapOf\(([\s\S]*?)\n\)/)[1];
  const kt = Object.fromEntries([...block.matchAll(/"(\w+)" to listOf\(([^)]*)\)/g)].map((m) => [m[1], quoted(m[2].replace(/"/g, "'"))]));
  assert.deepEqual(Object.keys(kt).sort(), Object.keys(PRESETS).sort());
  for (const role of Object.keys(PRESETS)) assert.deepEqual([...kt[role]].sort(), [...PRESETS[role]].sort(), role);
});
