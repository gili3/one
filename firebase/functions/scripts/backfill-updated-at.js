// Usage: node scripts/backfill-updated-at.js [--apply]
// Manage lists places ordered by `updatedAt`, so a place without that field (seeded by hand or created before the field existed)
// never appears there. This finds them and, with --apply, sets updatedAt (from createdAt when present, otherwise now).
// Default is a dry run that only prints. Needs GOOGLE_APPLICATION_CREDENTIALS and PROJECT_ID env vars.
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');

(async () => {
  const apply = process.argv.includes('--apply');
  initializeApp({ projectId: process.env.PROJECT_ID });
  const db = getFirestore();
  const snap = await db.collection('places').get();
  const missing = snap.docs.filter((d) => d.get('updatedAt') == null);
  console.log(`${snap.size} places, ${missing.length} without updatedAt.`);
  for (const d of missing) console.log(`- ${d.id} (${d.get('name') ?? 'no name'})`);
  if (!apply || missing.length === 0) {
    if (missing.length > 0) console.log('Dry run: nothing written. Re-run with --apply to fix them.');
    return;
  }
  for (let i = 0; i < missing.length; i += 400) {
    const batch = db.batch();
    for (const d of missing.slice(i, i + 400)) batch.update(d.ref, { updatedAt: d.get('createdAt') ?? FieldValue.serverTimestamp() });
    await batch.commit();
  }
  console.log(`OK: updatedAt set on ${missing.length} places.`);
})().catch((e) => { console.error(e.message || e); process.exit(1); });
