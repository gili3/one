// Needs `npm run build` in firebase/functions first (CI does it before the tests).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const L = require('../functions/lib/suggestionsLogic.js');

const ok = (over = {}) => ({
  name: 'مقهى النيل', categoryId: 'cafe', cityId: 'khartoum', address: 'شارع الجامعة', phone: '0912345678', description: 'مقهى هادئ',
  lat: 15.5007, lng: 32.5599, ...over,
});

test('T15 geohash matches the specification example and the Kotlin implementation shape', () => {
  assert.equal(L.geohashEncode(57.64911, 10.40744, 11), 'u4pruydqqvj');
  assert.equal(L.geohashEncode(15.5, 32.5).length, 9, 'places use precision 9');
  assert.equal(L.geohashEncode(15.5007, 32.5599, 9).slice(0, 5), L.geohashEncode(15.5, 32.56, 5), 'nearby points share a prefix');
});

test('T15 a valid suggestion is accepted and trimmed', () => {
  const r = L.parseSuggestionInput(ok({ name: '  مقهى النيل  ', address: ' x ', phone: ' 09 ', description: '  d ' }));
  assert.equal(r.ok, true);
  assert.deepEqual(r.value, { ...ok(), name: 'مقهى النيل', address: 'x', phone: '09', description: 'd' });
});

test('T15 optional fields may be missing and default to empty', () => {
  const { address, phone, description, ...rest } = ok();
  const r = L.parseSuggestionInput(rest);
  assert.equal(r.ok, true);
  assert.deepEqual([r.value.address, r.value.phone, r.value.description], ['', '', '']);
});

test('T15 required fields and their limits', () => {
  const bad = (over) => L.parseSuggestionInput(ok(over));
  assert.deepEqual(bad({ name: undefined }), { ok: false, message: 'name is required.' });
  assert.deepEqual(bad({ name: '' }), { ok: false, message: 'name is required.' });
  assert.deepEqual(bad({ name: 'a' }), { ok: false, message: 'name is invalid.' }, 'shorter than 2');
  assert.deepEqual(bad({ name: '   a   ' }), { ok: false, message: 'name is invalid.' }, 'shorter than 2 after trimming');
  assert.deepEqual(bad({ name: 'x'.repeat(121) }), { ok: false, message: 'name is invalid.' });
  assert.equal(bad({ name: 'x'.repeat(120) }).ok, true);
  assert.deepEqual(bad({ name: 42 }), { ok: false, message: 'name is invalid.' });
  assert.deepEqual(bad({ categoryId: undefined }), { ok: false, message: 'categoryId is required.' });
  assert.deepEqual(bad({ cityId: null }), { ok: false, message: 'cityId is required.' });
  assert.deepEqual(bad({ cityId: 'c'.repeat(101) }), { ok: false, message: 'cityId is invalid.' });
  assert.deepEqual(bad({ address: 'a'.repeat(201) }), { ok: false, message: 'address is invalid.' });
  assert.deepEqual(bad({ phone: 'p'.repeat(31) }), { ok: false, message: 'phone is invalid.' });
  assert.deepEqual(bad({ description: 'd'.repeat(1001) }), { ok: false, message: 'description is invalid.' });
  assert.equal(bad({ description: 'd'.repeat(1000) }).ok, true);
});

test('T15 coordinates must be finite numbers in range, and (0,0) means unset', () => {
  const bad = (over) => L.parseSuggestionInput(ok(over));
  for (const lat of ['15.5', NaN, Infinity, -90.1, 90.1, undefined, null]) assert.deepEqual(bad({ lat }), { ok: false, message: 'lat is invalid.' }, String(lat));
  for (const lng of ['32', NaN, -Infinity, -180.1, 180.1, undefined]) assert.deepEqual(bad({ lng }), { ok: false, message: 'lng is invalid.' }, String(lng));
  assert.deepEqual(bad({ lat: 0, lng: 0 }), { ok: false, message: 'A location is required.' });
  assert.equal(bad({ lat: 0, lng: 32 }).ok, true, 'only the pair (0,0) is unset');
  assert.equal(bad({ lat: 90, lng: -180 }).ok, true, 'the bounds themselves are valid');
});

test('T15 malformed payloads are rejected, never thrown', () => {
  for (const data of [undefined, null, 'x', 5, [], {}]) {
    const r = L.parseSuggestionInput(data);
    assert.equal(r.ok, false, JSON.stringify(data));
  }
  assert.equal(L.parseSuggestionInput(undefined).message, 'name is required.');
});

test('T15 the first problem is reported in field order', () => {
  assert.equal(L.parseSuggestionInput({}).message, 'name is required.');
  assert.equal(L.parseSuggestionInput({ name: 'ab' }).message, 'categoryId is required.');
  assert.equal(L.parseSuggestionInput({ name: 'ab', categoryId: 'c' }).message, 'cityId is required.');
  assert.equal(L.parseSuggestionInput({ name: 'ab', categoryId: 'c', cityId: 'x' }).message, 'lat is invalid.');
});

test('T15 the stored suggestion is pending, lower-cased for the duplicate check and geohashed', () => {
  const v = L.parseSuggestionInput(ok({ name: 'Nile Cafe' })).value;
  const d = L.suggestionDoc('u1', 'سارة', v);
  assert.equal(d.status, 'pending');
  assert.equal(d.userId, 'u1');
  assert.equal(d.userName, 'سارة');
  assert.equal(d.nameLower, 'nile cafe');
  assert.equal(d.geohash, L.geohashEncode(15.5007, 32.5599, 9));
  assert.equal('createdAt' in d, false, 'the callable adds the server timestamp');
});

test('T15 review decision accepts only approved or rejected', () => {
  assert.equal(L.parseReviewDecision('approved'), 'approved');
  assert.equal(L.parseReviewDecision('rejected'), 'rejected');
  for (const v of ['hidden', 'APPROVED', '', undefined, null, 1, {}]) assert.equal(L.parseReviewDecision(v), null, String(v));
});

test('T15 an approved suggestion becomes an active, unfeatured place with empty media and ratings', () => {
  const s = { ...L.suggestionDoc('u1', 'سارة', L.parseSuggestionInput(ok()).value), moderatedBy: 'x', status: 'pending', userId: 'u1' };
  const p = L.placeFromSuggestion(s, 'staff1');
  assert.equal(p.status, 'active');
  assert.equal(p.featured, false);
  assert.equal(p.lastModifiedBy, 'staff1');
  assert.deepEqual([p.ratingAvg, p.ratingCount], [0, 0]);
  assert.deepEqual(p.ratingDist, { 1: 0, 2: 0, 3: 0, 4: 0, 5: 0 });
  assert.deepEqual([p.photos, p.tags, p.logoUrl, p.coverUrl, p.workingHours], [[], [], '', '', '']);
  for (const k of ['name', 'nameLower', 'categoryId', 'cityId', 'lat', 'lng', 'geohash', 'description', 'address', 'phone']) assert.equal(p[k], s[k], k);
  for (const k of ['userId', 'userName', 'moderatedBy', 'createdAt']) assert.equal(k in p, false, `${k} must not leak into the place`);
});

test('T15 a legacy suggestion without optional fields still yields strings, not undefined', () => {
  const p = L.placeFromSuggestion({ name: 'n', nameLower: 'n', categoryId: 'c', cityId: 'x', lat: 1, lng: 2, geohash: 'abc' }, 'a');
  assert.deepEqual([p.description, p.address, p.phone], ['', '', '']);
});

test('T15 limits stay in step with the apps', () => {
  assert.equal(L.MAX_PENDING_SUGGESTIONS, 5);
  assert.deepEqual({ ...L.SUGGESTION_RATE }, { max: 10, windowMs: 3_600_000 });
});
