// Usage: node scripts/set-super-admin.js user@example.com user@example.com
// The second argument must repeat the e-mail (typed confirmation). Needs GOOGLE_APPLICATION_CREDENTIALS and PROJECT_ID env vars.
// Optional env: GRANTED_BY (who triggered it, e.g. the GitHub actor) and RUN_URL (link to the workflow run) go into the audit entry.
const { initializeApp } = require('firebase-admin/app');
const { getAuth } = require('firebase-admin/auth');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');

// Keep in sync with ALL_PERMS in src/common.ts (firebase/tests/permissions.sync.test.mjs fails when they differ).
const PERMS = [
  'places.write', 'places.delete', 'taxonomy.write',
  'experiences.moderate', 'comments.moderate', 'reports.manage',
  'users.ban', 'settings.write', 'audit.read', 'admins.manage', 'events.write',
];

(async () => {
  const email = (process.argv[2] || '').trim().toLowerCase();
  const confirm = (process.argv[3] || '').trim().toLowerCase();
  if (!email) throw new Error('Email argument is required.');
  if (confirm !== email) throw new Error('Confirmation does not match: type the same e-mail again to grant Super Admin.');
  initializeApp({ projectId: process.env.PROJECT_ID });
  const auth = getAuth();
  const db = getFirestore();
  const user = await auth.getUserByEmail(email);
  const before = user.customClaims ? { admin: user.customClaims.admin === true, superAdmin: user.customClaims.superAdmin === true, role: user.customClaims.role ?? null } : null;
  await auth.setCustomUserClaims(user.uid, { admin: true, superAdmin: true, role: 'super_admin', perms: PERMS });
  await db.doc(`admin_users/${user.uid}`).set(
    { role: 'super_admin', perms: PERMS, updatedAt: FieldValue.serverTimestamp(), updatedBy: 'bootstrap' },
    { merge: true },
  );
  await auth.revokeRefreshTokens(user.uid); // old sessions must sign in again to get the new claims
  // A Super Admin grant always leaves a trace, written by the same script that grants it.
  await db.collection('audit_logs').add({
    actorId: 'bootstrap', action: 'grant_super_admin', collection: 'admin_users', docId: user.uid,
    before, after: { admin: true, superAdmin: true, role: 'super_admin' },
    note: `by ${process.env.GRANTED_BY || 'unknown'}${process.env.RUN_URL ? ` · ${process.env.RUN_URL}` : ''}`,
    createdAt: FieldValue.serverTimestamp(),
  });
  console.log(`OK: ${email} (${user.uid}) is now Super Admin. Sign out and sign in again in the app.`);
})().catch((e) => { console.error(e.message || e); process.exit(1); });
