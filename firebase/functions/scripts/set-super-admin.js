// Usage: node scripts/set-super-admin.js user@example.com
// Needs GOOGLE_APPLICATION_CREDENTIALS and PROJECT_ID env vars.
const { initializeApp } = require('firebase-admin/app');
const { getAuth } = require('firebase-admin/auth');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');

const PERMS = [
  'places.write', 'places.delete', 'taxonomy.write',
  'experiences.moderate', 'comments.moderate', 'reports.manage',
  'users.ban', 'settings.write', 'audit.read', 'admins.manage', 'events.write',
];

(async () => {
  const email = (process.argv[2] || '').trim().toLowerCase();
  if (!email) throw new Error('Email argument is required.');
  initializeApp({ projectId: process.env.PROJECT_ID });
  const auth = getAuth();
  const user = await auth.getUserByEmail(email);
  await auth.setCustomUserClaims(user.uid, { admin: true, superAdmin: true, role: 'super_admin', perms: PERMS });
  await getFirestore().doc(`admin_users/${user.uid}`).set(
    { role: 'super_admin', perms: PERMS, updatedAt: FieldValue.serverTimestamp(), updatedBy: 'bootstrap' },
    { merge: true },
  );
  console.log(`OK: ${email} (${user.uid}) is now Super Admin. Sign out and sign in again in the app.`);
})().catch((e) => { console.error(e.message || e); process.exit(1); });
