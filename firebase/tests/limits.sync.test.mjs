// T11: the limits written in firestore.rules and the ones the apps follow (shared/data RateLimitLogic.kt) must be the same numbers.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const rules = readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8');
const kotlin = readFileSync(new URL('../../shared/data/src/main/java/app/jarrabt/data/RateLimitLogic.kt', import.meta.url), 'utf8');

function fromRules() {
  const m = rules.match(/function limitMax\(kind\) \{ return kind == 'comments' \? (\d+) : \(kind == 'likes' \? (\d+) : \(kind == 'ratings' \? (\d+) : (\d+)\)\); \}/);
  const w = rules.match(/function limitWindow\(kind\) \{ return duration\.value\(kind == 'reports' \? (\d+) : (\d+), 's'\); \}/);
  assert.ok(m && w, 'limitMax / limitWindow not found in firestore.rules');
  return { comments: [+m[1], +w[2]], likes: [+m[2], +w[2]], ratings: [+m[3], +w[2]], reports: [+m[4], +w[1]] };
}
function fromKotlin() {
  const out = {};
  for (const m of kotlin.matchAll(/LimitSpec\("(\w+)", max = (\d+), windowSeconds = (\d+)\)/g)) out[m[1]] = [+m[2], +m[3]];
  return out;
}

test('T11 rate limits in firestore.rules equal the ones in RateLimitLogic.kt', () => {
  assert.deepEqual(fromKotlin(), fromRules());
});
