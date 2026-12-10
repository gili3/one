import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const indexes = JSON.parse(readFileSync(new URL('../firestore.indexes.json', import.meta.url), 'utf8')).indexes;
const fieldsOf = (i) => i.fields.map((f) => `${f.fieldPath}:${f.order ?? f.arrayConfig}`).join(',');

test('T28-4 publishScheduledEvents has the composite index events(status, publishAt) its query needs', () => {
  const found = indexes.some((i) => i.collectionGroup === 'events' && i.queryScope === 'COLLECTION' && fieldsOf(i) === 'status:ASCENDING,publishAt:ASCENDING');
  assert.equal(found, true);
});

test('T28-4 the scheduled-events query in notify.ts is the one that index serves', () => {
  const src = readFileSync(new URL('../functions/src/notify.ts', import.meta.url), 'utf8');
  assert.match(src, /where\('status', '==', 'scheduled'\)\.where\('publishAt', '<=', /);
  assert.match(src, /orderBy\('publishAt'\)/);
});

test('P1 likes(experienceId, createdAt) index exists (edit.md §7: basis of the 30-day like count)', () => {
  const found = indexes.some((i) => i.collectionGroup === 'likes' && i.queryScope === 'COLLECTION' && fieldsOf(i) === 'experienceId:ASCENDING,createdAt:DESCENDING');
  assert.equal(found, true);
});

test('P5 ratings(placeId, createdAt) index exists (edit.md §8: the place feed reads ratings newest first)', () => {
  const found = indexes.some((i) => i.collectionGroup === 'ratings' && i.queryScope === 'COLLECTION' && fieldsOf(i) === 'placeId:ASCENDING,createdAt:DESCENDING');
  assert.equal(found, true);
});

test('no index is declared twice', () => {
  const keys = indexes.map((i) => `${i.collectionGroup}|${i.queryScope}|${fieldsOf(i)}`);
  assert.equal(new Set(keys).size, keys.length);
});
