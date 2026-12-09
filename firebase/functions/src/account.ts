import { getAuth } from 'firebase-admin/auth';
import { getStorage } from 'firebase-admin/storage';
import { onCall, HttpsError } from 'firebase-functions/v2/https';
import { db, callOpts, requireAuth, writeAudit } from './common';
import { closeReportsOf, deleteQuery, purgeExperience } from './cleanup';
import { chunk } from './cleanupLogic';

/** In-app account deletion (Google Play requirement): removes the user's content, files and auth record. Safe to run again after a failure. */
export const deleteMyAccount = onCall({ ...callOpts, timeoutSeconds: 300, memory: '512MiB' }, async (req) => {
  const uid = requireAuth(req);
  if (req.auth?.token?.admin === true) {
    throw new HttpsError('failed-precondition', 'Staff accounts must be demoted before deletion.');
  }
  // Others' comments/likes on this user's experiences (and the reports against them) would be orphaned once the experiences are gone.
  const own = await db.collection('experiences').where('userId', '==', uid).select().get();
  for (const e of own.docs) await purgeExperience(e.id, uid);
  await deleteQuery(db.collection('experiences').where('userId', '==', uid));

  // Reports against this user's comments elsewhere, and against the user, leave the moderators' queue with their target (B-02).
  const comments = await db.collection('comments').where('userId', '==', uid).select().get();
  for (const c of comments.docs) await closeReportsOf('comment', c.id);
  await closeReportsOf('user', uid);
  await deleteQuery(db.collection('comments').where('userId', '==', uid));
  await deleteQuery(db.collection('likes').where('userId', '==', uid));
  await deleteQuery(db.collection('helpful').where('userId', '==', uid));
  await deleteQuery(db.collection('ratings').where('userId', '==', uid)); // onRatingWritten recomputes the places they rated
  await deleteQuery(db.collection('reports').where('reporterId', '==', uid));
  await deleteQuery(db.collection('placeSuggestions').where('userId', '==', uid)); // approved places stay: they are platform content now
  await deleteQuery(db.collection('rate_limits').where('uid', '==', uid));

  // Other users' block lists keep an entry for this uid; it would stay forever (B-02). Needs the collection-group override on blocked.userId.
  const blockedBy = await db.collectionGroup('blocked').where('userId', '==', uid).get();
  for (const group of chunk(blockedBy.docs, 400)) {
    const batch = db.batch();
    group.forEach((d) => batch.delete(d.ref));
    await batch.commit();
  }

  await db.recursiveDelete(db.doc(`users/${uid}`)); // includes savedPlaces/, savedEvents/, groups/ and blocked/
  const bucket = getStorage().bucket();
  await bucket.deleteFiles({ prefix: `experiences/${uid}/` });
  await bucket.deleteFiles({ prefix: `avatars/${uid}/` });
  await writeAudit({ actorId: uid, action: 'delete_account', collection: 'users', docId: uid });
  await getAuth().deleteUser(uid);
  return { ok: true };
});
