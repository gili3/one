import { getStorage } from 'firebase-admin/storage';
import { FieldPath, FieldValue, Query, QueryDocumentSnapshot } from 'firebase-admin/firestore';
import { onDocumentDeleted } from 'firebase-functions/v2/firestore';
import { onSchedule } from 'firebase-functions/v2/scheduler';
import { onCall, HttpsError } from 'firebase-functions/v2/https';
import * as logger from 'firebase-functions/logger';
import { db, callOpts, requirePerm, str, writeAudit, REGION } from './common';
import {
  chunk, eventFolder, experienceFolder, isOldEnough, isReportOpen, isUnreferencedUpload, parseExperienceObject, placeDeleteBlocker, placeFolder,
  referencedFileNames, wasCreatedBefore,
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

/** Removes every file under [prefix]; a missing folder is not an error. With [beforeMs] only files created strictly before it (T04). */
export async function deleteFolder(prefix: string, beforeMs?: number): Promise<void> {
  if (beforeMs === undefined) {
    await getStorage().bucket().deleteFiles({ prefix, force: true });
    return;
  }
  const [files] = await getStorage().bucket().getFiles({ prefix });
  const old = files.filter((f) => wasCreatedBefore(Date.parse(String(f.metadata.timeCreated)), beforeMs));
  await Promise.all(old.map((f) => f.delete({ ignoreNotFound: true })));
}

/** Creation time of a document in ms; a legacy document without `createdAt` counts as 0 (oldest). */
function createdMsOf(d: QueryDocumentSnapshot): number {
  const t = d.get('createdAt');
  return t && typeof t.toMillis === 'function' ? t.toMillis() : 0;
}

/** T04: deletes the documents of [q] created strictly before [beforeMs] (filtered in memory: no composite index needed). */
async function deleteCreatedBefore(q: Query, beforeMs: number): Promise<void> {
  const snap = await q.get();
  const old = snap.docs.filter((d) => wasCreatedBefore(createdMsOf(d), beforeMs));
  for (const group of chunk(old, 400)) {
    const batch = db.batch();
    group.forEach((d) => batch.delete(d.ref));
    await batch.commit();
  }
}

/**
 * Closes the reports still open against a target that no longer exists. They stay as history (reports are never
 * deleted by the app) but leave the moderators' queue. Written by the system, so `handledBy` is `system`.
 */
export async function closeReportsOf(
  targetType: 'experience' | 'comment' | 'user' | 'event' | 'place', targetId: string, beforeMs?: number,
): Promise<void> {
  const snap = await db.collection('reports').where('targetType', '==', targetType).where('targetId', '==', targetId).get();
  // T04: with [beforeMs], reports filed after the deletion belong to a newer target with the same id and stay open.
  const open = snap.docs.filter((d) => isReportOpen(d.get('status')) && (beforeMs === undefined || wasCreatedBefore(createdMsOf(d), beforeMs)));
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
export async function purgeExperience(expId: string, userId: string | undefined, deletedAtMs?: number): Promise<void> {
  // T04: when [deletedAtMs] is given, only what was created before that moment is removed, so a re-submission made right after
  // the deletion (same id `placeId_uid`) keeps its files, comments, likes and reports. Without it everything goes (account deletion).
  const comments = db.collection('comments').where('experienceId', '==', expId);
  const likes = db.collection('likes').where('experienceId', '==', expId);
  const helpful = db.collection('helpful').where('experienceId', '==', expId);
  const commentDocs = (await comments.get()).docs
    .filter((d) => deletedAtMs === undefined || wasCreatedBefore(createdMsOf(d), deletedAtMs));
  for (const d of commentDocs) await closeReportsOf('comment', d.id, deletedAtMs);
  if (deletedAtMs === undefined) {
    await deleteQuery(comments);
    await deleteQuery(likes);
    await deleteQuery(helpful);
  } else {
    await deleteCreatedBefore(comments, deletedAtMs);
    await deleteCreatedBefore(likes, deletedAtMs);
    await deleteCreatedBefore(helpful, deletedAtMs);
  }
  await closeReportsOf('experience', expId, deletedAtMs);
  if (userId) await deleteFolder(experienceFolder(userId, expId), deletedAtMs);
}

/** B-01: an experience deleted by its author (rules allow it) or by anything else leaves nothing behind. */
export const onExperienceDeleted = onDocumentDeleted({ document: 'experiences/{id}', region: REGION }, async (event) => {
  // event.time is when the document was deleted (CloudEvent time); everything created before it is cleaned up, nothing after.
  const deletedAtMs = Date.parse(event.time);
  await purgeExperience(event.params.id, event.data?.get('userId') as string | undefined, Number.isFinite(deletedAtMs) ? deletedAtMs : Date.now());
});

/** B-03: a deleted place takes its saved-place entries, its ratings and its photos with it (saves of it by users, `users/{uid}/savedPlaces/{placeId}`). */
export const onPlaceDeleted = onDocumentDeleted({ document: 'places/{id}', region: REGION }, async (event) => {
  const id = event.params.id;
  const saves = await db.collectionGroup('savedPlaces').where('placeId', '==', id).get();
  for (const group of chunk(saves.docs, 400)) {
    const batch = db.batch();
    group.forEach((d) => batch.delete(d.ref));
    await batch.commit();
  }
  await deleteQuery(db.collection('ratings').where('placeId', '==', id)); // ratings of a deleted place (onRatingWritten skips a missing place)
  await closeReportsOf('place', id);
  await deleteFolder(placeFolder(id));
});

/** B-03: same for an event: users' saved copies, reports against it and its cover. */
export const onEventDeleted = onDocumentDeleted({ document: 'events/{id}', region: REGION }, async (event) => {
  const id = event.params.id;
  const saves = await db.collectionGroup('savedEvents').where('eventId', '==', id).get();
  const interests = await db.collectionGroup('interestedEvents').where('eventId', '==', id).get(); // T28-2
  for (const group of chunk([...saves.docs, ...interests.docs], 400)) {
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

/** For each existing experience in [ids]: the file names its document still references (T02). Missing experiences are absent from the map. */
async function referencedFiles(ids: string[]): Promise<Map<string, Set<string>>> {
  const out = new Map<string, Set<string>>();
  for (const group of chunk([...new Set(ids)], 300)) {
    const snaps = await db.getAll(...group.map((id) => db.collection('experiences').doc(id)), { fieldMask: ['photos', 'videos', 'videoThumbs'] });
    snaps.forEach((s) => { if (s.exists) out.set(s.id, referencedFileNames(s.get('photos'), s.get('videos'), s.get('videoThumbs'))); });
  }
  return out;
}

/** Deletes the comments/likes of [col] whose experience is gone, scanning one page after the stored cursor. */
async function sweepChildren(col: 'comments' | 'likes' | 'helpful', cursor: string | undefined): Promise<{ next: string | null; removed: number }> {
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
 * they existed): once a week it removes experience files whose experience document is gone, or that a live document no longer
 * references (T02: leftovers of failed uploads) - only files older than `ORPHAN_MIN_AGE_MS`, so an upload in flight is never touched - and comments/likes of missing experiences.
 * Progress is kept in `maintenance/sweep` (no rules match it: clients cannot read or write it).
 */
export const sweepOrphans = onSchedule({ schedule: 'every sunday 03:00', timeZone: 'Africa/Khartoum', region: REGION, timeoutSeconds: 540, memory: '512MiB' }, async () => {
  const stateRef = db.doc('maintenance/sweep');
  const state = (await stateRef.get()).data() ?? {};
  const now = Date.now();

  const [files] = await getStorage().bucket().getFiles({ prefix: 'experiences/' });
  const byExp = new Map<string, { name: string; createdMs: number }[]>();
  for (const f of files) {
    const o = parseExperienceObject(f.name);
    const createdMs = Date.parse(String(f.metadata.timeCreated));
    if (!o || !isOldEnough(createdMs, now)) continue;
    byExp.set(o.expId, [...(byExp.get(o.expId) ?? []), { name: f.name, createdMs }]);
  }
  const live = await referencedFiles([...byExp.keys()]);
  let removedFiles = 0;
  for (const [expId, items] of byExp) {
    const referenced = live.get(expId);
    // No document: every old file is an orphan. Document present: only the files it does not reference (T02).
    const doomed = items.filter((i) => !referenced || isUnreferencedUpload(i.name.split('/').pop() ?? '', referenced, i.createdMs, now));
    await Promise.all(doomed.map((i) => getStorage().bucket().file(i.name).delete({ ignoreNotFound: true })));
    removedFiles += doomed.length;
  }

  const comments = await sweepChildren('comments', state.commentsCursor as string | undefined);
  const likes = await sweepChildren('likes', state.likesCursor as string | undefined);
  const helpful = await sweepChildren('helpful', state.helpfulCursor as string | undefined);
  await stateRef.set({ commentsCursor: comments.next, likesCursor: likes.next, helpfulCursor: helpful.next, lastRunAt: FieldValue.serverTimestamp() }, { merge: true });

  logger.info('orphan sweep done', { removedFiles, removedComments: comments.removed, removedLikes: likes.removed, removedHelpful: helpful.removed });
  if (removedFiles + comments.removed + likes.removed + helpful.removed > 0) {
    await writeAudit({
      actorId: 'system', action: 'sweep_orphans', collection: 'maintenance', docId: 'sweep',
      after: { removedFiles, removedComments: comments.removed, removedLikes: likes.removed, removedHelpful: helpful.removed },
    });
  }
});
