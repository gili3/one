// Pins the Firebase Storage bucket inside firestore.rules (T01).
// Firestore rules cannot read the project's bucket name, so the committed file carries the token below and each
// environment is rendered with its own bucket right before deploy:  STORAGE_BUCKET=<bucket> node scripts/render-rules.mjs
import { readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

export const BUCKET_TOKEN = '__STORAGE_BUCKET__';
const BUCKET_RE = /^[a-z0-9][a-z0-9._-]{1,220}[a-z0-9]$/;

// The bucket becomes part of a regex inside a rules string literal: validate it, then escape the dots (`\\.` in the file).
export function renderRules(template, bucket) {
  if (typeof bucket !== 'string' || !BUCKET_RE.test(bucket)) {
    throw new Error(`Invalid or missing STORAGE_BUCKET: ${JSON.stringify(bucket)}`);
  }
  if (!template.includes(BUCKET_TOKEN)) throw new Error(`${BUCKET_TOKEN} not found in the rules template`);
  return template.split(BUCKET_TOKEN).join(bucket.replace(/\./g, '\\\\.'));
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const file = process.argv[2] ?? 'firestore.rules';
  try {
    writeFileSync(file, renderRules(readFileSync(file, 'utf8'), process.env.STORAGE_BUCKET));
    console.log(`${file}: storage bucket pinned to ${process.env.STORAGE_BUCKET}`);
  } catch (e) {
    console.error(`::error::${e.message}`);
    process.exit(1);
  }
}
