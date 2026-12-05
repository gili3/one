import { getStorage } from 'firebase-admin/storage';
import { FieldPath, FieldValue, Query } from 'firebase-admin/firestore';
import { onDocumentDeleted } from 'firebase-functions/v2/firestore';
import { onSchedule } from 'firebase-functions/v2/scheduler';
import { onCall, HttpsError } from 'firebase-functions/v2/https';
import * as logger from 'firebase-functions/logger';
import { db, callOpts, requirePerm, str, writeAudit, REGION } from './common';
import {
  chunk, eventFolder, experienceFolder, isOldEnough, isReportOpen, parseExperienceObject, placeDeleteBlocker, placeFolder,
} from './cleanupLogic';

/** Deletes every document of [q], 400 at a time (a batch holds 500 writes). */
export async function deleteQuery(q: Query): Promise<void> {
  for (;;) {
    const snap = await q.limit(400).get();
    if (snap.empty) return;
    const batch = db.batch();
    snap.docs.forEach((d) => batch.delete(d.ref));
    await batch.commit();
  }
}

/** Removes every file under [prefix]; a missing folder is not an error. */
export async function deleteFolder(prefix: string): Promise<void> {
  await getStorage().bucket().deleteFiles({ prefix, force: true });
}

/**
 * Closes the reports still open against a target that no longer exists. They stay as history (reports are never
 * deleted by the app) but leave the moderators' queue. Written by the system, so `handledBy` is `system`.
 */
export async function closeReportsOf(targetType: 'experience' | 'comment' | 'user' | 'event' | 'place', targetId: string): Promise<void> {
  const snap = await db.collection('reports').where('targetType', '==', targetType).where('targetId', '==', targetId).get();
  const open = snap.docs.filter((d) => isReportOpen(d.get('status')));
  for (const group of chunk(open, 400)) {
    const batch = db.batch();
    group.forEach((d) => batch.update(d.ref, {
      status: 'resolved', handledBy: 'system', handledAt: FieldValue.serverTimestamp(), note: 'target_deleted',
    }));
    await batch.commit();
  }
}

/**
 * Everything that hangs off one experience (B-01): the comments and likes on it, the reports against it and its files.
 * Idempotent, so it is safe to run from the delete trigger, from account deletion and again after a retry.
 */
export async function purgeExperience(expId: string, userId: string | undefined): Promise<void> {
  const commentIds = (await db.collection('comments').where('experienceId', '==', expId).select().get()).docs.map((d) => d.id);
  for (const id of commentIds) await closeReportsOf('comment', id);
  await deleteQuery(db.collection('comments').where('experienceId', '==', expId));
  await deleteQuery(db.collection('likes').where('experienceId', '==', expId));
  await closeReportsOf('experience', expId);
  if (userId) await deleteFolder(experienceFolder(userId, expId));
}

/** B-01: an experience deleted by its author (rules allow it) or by anything else leaves nothing behind. */
export const onExperienceDeleted = onDocumentDeleted({ document: 'experiences/{id}', region: REGION }, async (event) => {
  await purgeExperience(event.params.id, event.data?.get('userId') as string | undefined);
});

/** B-03: a deleted place takes its saved-place entries and its photos with it (saves of it by users, `users/{uid}/savedPlaces/{placeId}`). */
export const onPlaceDeleted = onDocumentDeleted({ document: 'places/{id}', region: REGION }, async (event) => {
  const id = event.params.id;
  const saves = await db.collectionGroup('savedPlaces').where('placeId', '==', id).get();
  for (const group of chunk(saves.docs, 400)) {
    const batch = db.batch();
    group.forEach((d) => batch.delete(d.ref));
    await batch.commit();
  }
  await closeReportsOf('place', id);
  await deleteFolder(placeFolder(id));
});

/** B-03: same for an event: users' saved copies, reports against it and its cover. */
export const onEventDeleted = onDocumentDeleted({ document: 'events/{id}', region: REGION }, async (event) => {
  const id = event.params.id;
  const saves = await db.collectionGroup('savedEvents').where('eventId', '==', id).get();
  for (const group of chunk(saves.docs, 400)) {
    const batch = db.batch();
    group.forEach((d) => batch.delete(d.ref));
    await batch.commit();
  }
  await closeReportsOf('event', id);
  await deleteFolder(eventFolder(id));
});

/**
 * B-03: the only way to delete a place (the rules no longer allow it from a client). A place that experiences or events
 * still point to is refused: archive it instead. The audit entry is written by the places trigger (with the caller as
 * actor), so none is written here.
 */
export const deletePlace = onCall(callOpts, async (req) => {
  await requirePerm(req, 'places.delete');
  const id = str(req.data?.placeId, 'placeId');
  const ref = db.doc(`places/${id}`);
  if (!(await ref.get()).exists) throw new HttpsError('not-found', 'Place not found.');
  const [exps, evs] = await Promise.all([
    db.collection('experiences').where('placeId', '==', id).count().get(),
    db.collection('events').where('placeId', '==', id).count().get(),
  ]);
  const blocker = placeDeleteBlocker(exps.data().count, evs.data().count);
  if (blocker) throw new HttpsError('failed-precondition', 'Place is still referenced; archive it instead.', blocker);
  await ref.delete();
  return { ok: true };
});

/** How many documents of one collection a single sweep reads. The next run continues where this one stopped. */
const SWEEP_PAGE = 1000;

async function existingIds(collection: string, ids: string[]): Promise<Set<string>> {
  const found = new Set<string>();
  for (const group of chunk([...new Set(ids)], 300)) {
    const snaps = await db.getAll(...group.map((id) => db.collection(collection).doc(id)), { fieldMask: [] });
    snaps.forEach((s) => { if (s.exists) found.add(s.id); });
  }
  return found;
}

/** Deletes the comments/likes of [col] whose experience is gone, scanning one page after the stored cursor. */
async function sweepChildren(col: 'comments' | 'likes', cursor: string | undefined): Promise<{ next: string | null; removed: number }> {
  let q = db.collection(col).orderBy(FieldPath.documentId()).limit(SWEEP_PAGE);
  if (cursor) q = q.startAfter(cursor);
  const snap = await q.select('experienceId').get();
  if (snap.empty) return { next: null, removed: 0 };
  const alive = await existingIds('experiences', snap.docs.map((d) => String(d.get('experienceId') ?? '')).filter(Boolean));
  const orphans = snap.docs.filter((d) => !alive.has(String(d.get('experienceId') ?? '')));
  for (const group of chunk(orphans, 400)) {
    const batch = db.batch();
    group.forEach((d) => batch.delete(d.ref));
    await batch.commit();
  }
  return { next: snap.size < SWEEP_PAGE ? null : snap.docs[snap.size - 1].id, removed: orphans.length };
}

/**
 * B-04, safety net for what the triggers above missed (a trigger that failed after its retries, a console deletion before
 * they existed): once a week it removes experience files whose experience document is gone (only files older than
 * `ORPHAN_MIN_AGE_MS`, so an upload in flight is never touched) and comments/likes of missing experiences.
 * Progress is kept in `maintenance/sweep` (no rules match it: clients cannot read or write it).
 */
export const sweepOrphans = onSchedule({ schedule: 'every sunday 03:00', timeZone: 'Africa/Khartoum', region: REGION, timeoutSeconds: 540, memory: '512MiB' }, async () => {
  const stateRef = db.doc('maintenance/sweep');
  const state = (await stateRef.get()).data() ?? {};
  const now = Date.now();

  const [files] = await getStorage().bucket().getFiles({ prefix: 'experiences/' });
  const byExp = new Map<string, string[]>();
  for (const f of files) {
    const o = parseExperienceObject(f.name);
    if (!o || !isOldEnough(Date.parse(String(f.metadata.timeCreated)), now)) continue;
    byExp.set(o.expId, [...(byExp.get(o.expId) ?? []), f.name]);
  }
  const alive = await existingIds('experiences', [...byExp.keys()]);
  let removedFiles = 0;
  for (const [expId, names] of byExp) {
    if (alive.has(expId)) continue;
    await Promise.all(names.map((n) => getStorage().bucket().file(n).delete({ ignoreNotFound: true })));
    removedFiles += names.length;
  }

  const comments = await sweepChildren('comments', state.commentsCursor as string | undefined);
  const likes = await sweepChildren('likes', state.likesCursor as string | undefined);
  await stateRef.set({ commentsCursor: comments.next, likesCursor: likes.next, lastRunAt: FieldValue.serverTimestamp() }, { merge: true });

  logger.info('orphan sweep done', { removedFiles, removedComments: comments.removed, removedLikes: likes.removed });
  if (removedFiles + comments.removed + likes.removed > 0) {
    await writeAudit({
      actorId: 'system', action: 'sweep_orphans', collection: 'maintenance', docId: 'sweep',
      after: { removedFiles, removedComments: comments.removed, removedLikes: likes.removed },
    });
  }
});
