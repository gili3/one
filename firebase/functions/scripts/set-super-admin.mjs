// Usage: GOOGLE_APPLICATION_CREDENTIALS=sa.json PROJECT_ID=... EMAIL=you@example.com node scripts/set-super-admin.mjs
import { initializeApp, applicationDefault } from 'firebase-admin/app';
import { getAuth } from 'firebase-admin/auth';
import { getFirestore, FieldValue } from 'firebase-admin/firestore';

const { PROJECT_ID, EMAIL } = process.env;
if (!PROJECT_ID || !EMAIL) { console.error('PROJECT_ID and EMAIL are required'); process.exit(1); }

initializeApp({ credential: applicationDefault(), projectId: PROJECT_ID });
const user = await getAuth().getUserByEmail(EMAIL); // the account must have signed in once
await getAuth().setCustomUserClaims(user.uid, { admin: true, superAdmin: true, role: 'super_admin', perms: [] });
await getFirestore().doc(`admin_users/${user.uid}`).set(
  { role: 'super_admin', perms: [], updatedAt: FieldValue.serverTimestamp(), updatedBy: 'bootstrap' }, { merge: true });
await getFirestore().collection('audit_logs').add(
  { actorId: 'bootstrap', action: 'bootstrap_super_admin', collection: 'admin_users', docId: user.uid, createdAt: FieldValue.serverTimestamp() });
console.log(`Super Admin set for ${user.uid}. Sign out and in again to refresh the token.`);
