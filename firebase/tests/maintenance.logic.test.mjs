// Needs `npm run build` in firebase/functions first (CI does it before the emulator step).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { checkMaintenance } = require('../functions/lib/maintenance.js');

const refused = (fn) => assert.throws(fn, (e) => e.code === 'unavailable' && e.details === 'maintenance');

test('T09 a regular user is refused while maintenance is on', () => {
  refused(() => checkMaintenance(true, false));
});
test('T09 staff are exempt while maintenance is on', () => {
  assert.doesNotThrow(() => checkMaintenance(true, true));
});
test('T09 nobody is refused when maintenance is off or the flag is missing', () => {
  assert.doesNotThrow(() => checkMaintenance(false, false));
  assert.doesNotThrow(() => checkMaintenance(false, true));
});
