// T24: App Links need `/.well-known/assetlinks.json` (package + signing-certificate fingerprints) on the Hosting domain, and the share
// landing page links to the Play listing of the same package. Both depend on the environment, so they are rendered right before
// `deploy hosting`:  ANDROID_PACKAGE=<id> ANDROID_CERT_SHA256=<AA:BB:...[,...]> node scripts/render-hosting.mjs
// With neither variable set nothing is generated (links then open the website, not the app) and the Play button is left out.
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

export const PLAY_MARKER = '<!--PLAY_BUTTON-->';
const PACKAGE_RE = /^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$/;
const SHA256_RE = /^([0-9A-F]{2}:){31}[0-9A-F]{2}$/;

export function parsePackage(pkg) {
  if (typeof pkg !== 'string' || !PACKAGE_RE.test(pkg)) throw new Error(`Invalid or missing ANDROID_PACKAGE: ${JSON.stringify(pkg)}`);
  return pkg;
}

/** Comma-separated SHA-256 certificate fingerprints, upper-cased; every one must be a full 32-byte colon-separated value. */
export function parseFingerprints(list) {
  const items = String(list ?? '').split(',').map((s) => s.trim().toUpperCase()).filter(Boolean);
  if (items.length === 0) throw new Error('ANDROID_CERT_SHA256 is empty');
  for (const f of items) if (!SHA256_RE.test(f)) throw new Error(`Invalid SHA-256 fingerprint: ${JSON.stringify(f)}`);
  return [...new Set(items)];
}

export function renderAssetLinks(pkg, fingerprints) {
  return JSON.stringify([{
    relation: ['delegate_permission/common.handle_all_urls'],
    target: { namespace: 'android_app', package_name: parsePackage(pkg), sha256_cert_fingerprints: parseFingerprints(fingerprints) },
  }], null, 2) + '\n';
}

export function renderShare(template, pkg) {
  if (!template.includes(PLAY_MARKER)) throw new Error(`${PLAY_MARKER} not found in share.html`);
  const button = pkg
    ? `<p><a class="btn" href="https://play.google.com/store/apps/details?id=${parsePackage(pkg)}">حمّل التطبيق من Google Play</a></p>`
    : '';
  return template.replace(PLAY_MARKER, button);
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const dir = process.argv[2] ?? 'hosting/public';
  const pkg = process.env.ANDROID_PACKAGE?.trim() || '';
  const sha = process.env.ANDROID_CERT_SHA256?.trim() || '';
  try {
    if (Boolean(pkg) !== Boolean(sha)) throw new Error('Set both ANDROID_PACKAGE and ANDROID_CERT_SHA256, or neither.');
    writeFileSync(`${dir}/share.html`, renderShare(readFileSync(`${dir}/share.html`, 'utf8'), pkg));
    if (pkg) {
      mkdirSync(`${dir}/.well-known`, { recursive: true });
      writeFileSync(`${dir}/.well-known/assetlinks.json`, renderAssetLinks(pkg, sha));
      console.log(`${dir}/.well-known/assetlinks.json written for ${pkg}`);
    } else {
      console.log('::warning::ANDROID_PACKAGE / ANDROID_CERT_SHA256 not set: shared links will open the website, not the app.');
    }
  } catch (e) {
    console.error(`::error::${e.message}`);
    process.exit(1);
  }
}
