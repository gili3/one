import { getAuth } from 'firebase-admin/auth';
import { getStorage } from 'firebase-admin/storage';
import { Query } from 'firebase-admin/firestore';
import { onCall, HttpsError } from 'firebase-functions/v2/https';
import { db, REGION, requireAuth, writeAudit } from './common';

async function deleteQuery(q: Query): Promise<void> {
  for (;;) {
    const snap = await q.limit(400).get();
    if (snap.empty) return;
    const batch = db.batch();
    snap.docs.forEach((d) => batch.delete(d.ref));
    await batch.commit();
  }
}

/** In-app account deletion (Google Play requirement): removes the user's content, files and auth record. */
export const deleteMyAccount = onCall({ region: REGION, timeoutSeconds: 300, memory: '512MiB' }, async (req) => {
  const uid = requireAuth(req);
  if (req.auth?.token?.admin === true) {
    throw new HttpsError('failed-precondition', 'Staff accounts must be demoted before deletion.');
  }
  // Others' comments/likes on this user's experiences would be orphaned once the experiences are gone.
  const own = await db.collection('experiences').where('userId', '==', uid).select().get();
  for (const e of own.docs) {
    await deleteQuery(db.collection('comments').where('experienceId', '==', e.id));
    await deleteQuery(db.collection('likes').where('experienceId', '==', e.id));
  }
  await deleteQuery(db.collection('experiences').where('userId', '==', uid));
  await deleteQuery(db.collection('comments').where('userId', '==', uid));
  await deleteQuery(db.collection('likes').where('userId', '==', uid));
  await deleteQuery(db.collection('reports').where('reporterId', '==', uid));
  await deleteQuery(db.collection('placeSuggestions').where('userId', '==', uid)); // approved places stay: they are platform content now
  await db.recursiveDelete(db.doc(`users/${uid}`)); // includes savedPlaces/ and blocked/
  const bucket = getStorage().bucket();
  await bucket.deleteFiles({ prefix: `experiences/${uid}/` });
  await bucket.deleteFiles({ prefix: `avatars/${uid}/` });
  await writeAudit({ actorId: uid, action: 'delete_account', collection: 'users', docId: uid });
  await getAuth().deleteUser(uid);
  return { ok: true };
});
