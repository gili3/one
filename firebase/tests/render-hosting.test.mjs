import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { renderAssetLinks, renderShare, parseFingerprints, parsePackage, PLAY_MARKER } from '../scripts/render-hosting.mjs';

const FP = Array.from({ length: 32 }, (_, i) => i.toString(16).padStart(2, '0').toUpperCase()).join(':');

test('T24: assetlinks carries the package and the fingerprints, upper-cased and de-duplicated', () => {
  const out = JSON.parse(renderAssetLinks('app.jarrabt.user', `${FP.toLowerCase()}, ${FP}`));
  assert.equal(out.length, 1);
  assert.deepEqual(out[0].relation, ['delegate_permission/common.handle_all_urls']);
  assert.equal(out[0].target.package_name, 'app.jarrabt.user');
  assert.deepEqual(out[0].target.sha256_cert_fingerprints, [FP]);
});

test('T24: invalid packages and fingerprints are refused', () => {
  for (const bad of [undefined, '', 'nodots', 'a.b"c', '1a.b', 'a..b']) assert.throws(() => parsePackage(bad), /ANDROID_PACKAGE/);
  for (const bad of ['', 'AA:BB', FP.replace(/:/g, ''), `${FP}:00`, 'zz'.repeat(32)]) assert.throws(() => parseFingerprints(bad));
});

test('T24: the share page gets a Play button only when a package is set', () => {
  const t = readFileSync('hosting/public/share.html', 'utf8');
  assert.ok(t.includes(PLAY_MARKER));
  assert.ok(renderShare(t, 'app.jarrabt.user').includes('play.google.com/store/apps/details?id=app.jarrabt.user'));
  const none = renderShare(t, '');
  assert.ok(!none.includes(PLAY_MARKER) && !none.includes('play.google.com'));
  assert.throws(() => renderShare('<html></html>', ''), /not found/);
});

test('T24: firebase.json serves .well-known and rewrites shared links to the landing page', () => {
  const cfg = JSON.parse(readFileSync('firebase.json', 'utf8')).hosting;
  assert.ok(!cfg.ignore.includes('**/.*'), 'the default dot-file ignore would drop .well-known');
  const sources = cfg.rewrites.map((r) => r.source);
  assert.ok(sources.includes('/place/**') && sources.includes('/event/**') && sources.includes('/experience/**'));
  for (const r of cfg.rewrites) assert.equal(r.destination, '/share.html');
});
