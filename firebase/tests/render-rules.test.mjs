import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { renderRules, BUCKET_TOKEN } from '../scripts/render-rules.mjs';

const template = readFileSync('firestore.rules', 'utf8');

test('T01: the committed rules carry the bucket token and no concrete bucket', () => {
  assert.ok(template.includes(BUCKET_TOKEN));
  assert.ok(!/v0\/b\/(?!__STORAGE_BUCKET__)[a-z0-9]/.test(template.replace(/\[\^\/\]\+/g, '')), 'no hard-coded bucket in firestore.rules');
});
test('T01: render escapes the dots and leaves no token behind', () => {
  const out = renderRules(template, 'my-app.firebasestorage.app');
  assert.ok(!out.includes(BUCKET_TOKEN));
  assert.ok(out.includes('v0/b/my-app\\\\.firebasestorage\\\\.app/o/'));
});
test('T01: invalid or missing bucket names are refused', () => {
  for (const bad of [undefined, '', 'A_B', 'a/b', "x'); allow write: if true; //", 'a'.repeat(300)]) {
    assert.throws(() => renderRules(template, bad), /Invalid or missing STORAGE_BUCKET/);
  }
  assert.throws(() => renderRules('no token here', 'ok-bucket'), /not found/);
});
