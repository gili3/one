import { AggregateField } from 'firebase-admin/firestore';
import { onDocumentWritten, onDocumentWrittenWithAuthContext } from 'firebase-functions/v2/firestore';
import { db, writeAudit, REGION } from './common';
import { resolveAuditActor } from './audit';

/** Recompute place aggregates from approved experiences (idempotent, safe for at-least-once delivery). */
async function recomputePlace(placeId: string): Promise<void> {
  const placeRef = db.collection('places').doc(placeId);
  if (!(await placeRef.get()).exists) return;
  const base = db.collection('experiences').where('placeId', '==', placeId).where('status', '==', 'approved');
  const main = await base.aggregate({ n: AggregateField.count(), avg: AggregateField.average('rating') }).get();
  const dist: Record<string, number> = {};
  await Promise.all([1, 2, 3, 4, 5].map(async (star) => {
    const s = await base.where('rating', '==', star).count().get();
    dist[String(star)] = s.data().count;
  }));
  const avg = main.data().avg ?? 0;
  await placeRef.update({
    ratingAvg: Math.round(avg * 100) / 100,
    ratingCount: main.data().n,
    ratingDist: dist,
  });
}

export const onExperienceWritten = onDocumentWritten({ document: 'experiences/{id}', region: REGION }, async (event) => {
  const before = event.data?.before.data();
  const after = event.data?.after.data();
  const ids = new Set<string>();
  if (before?.placeId) ids.add(before.placeId as string);
  if (after?.placeId) ids.add(after.placeId as string);
  const changed =
    !before || !after ||
    before.status !== after.status || before.rating !== after.rating || before.placeId !== after.placeId;
  if (!changed) return;
  await Promise.all([...ids].map(recomputePlace));
});

/**
 * Keeps `places.saveCount` equal to the number of users who saved the place (idempotent recount, like recomputePlace).
 * Needs the collection-group index override on savedPlaces.placeId (firestore.indexes.json).
 */
export const onSavedPlaceWritten = onDocumentWritten({ document: 'users/{uid}/savedPlaces/{placeId}', region: REGION }, async (event) => {
  // A save that already existed and still exists only changed its group membership: the count cannot have changed.
  if (event.data?.before.exists && event.data?.after.exists) return;
  const placeId = event.params.placeId;
  const placeRef = db.collection('places').doc(placeId);
  if (!(await placeRef.get()).exists) return;
  const n = await db.collectionGroup('savedPlaces').where('placeId', '==', placeId).count().get();
  await placeRef.update({ saveCount: n.data().count });
});

/**
 * T28-2: keeps `events.interestedCount` equal to the number of users interested in the event (idempotent recount, like onSavedPlaceWritten).
 * Needs the collection-group index override on interestedEvents.eventId (firestore.indexes.json).
 */
export const onEventInterestWritten = onDocumentWritten({ document: 'users/{uid}/interestedEvents/{eventId}', region: REGION }, async (event) => {
  if (event.data?.before.exists && event.data?.after.exists) return; // an unchanged mark cannot change the count
  const eventRef = db.collection('events').doc(event.params.eventId);
  if (!(await eventRef.get()).exists) return;
  const n = await db.collectionGroup('interestedEvents').where('eventId', '==', event.params.eventId).count().get();
  await eventRef.update({ interestedCount: n.data().count });
});

export const onCommentWritten = onDocumentWritten({ document: 'comments/{id}', region: REGION }, async (event) => {
  const ids = new Set<string>();
  const b = event.data?.before.data(); const a = event.data?.after.data();
  // The visible count only depends on status and experience: an edit or a review mark (T26: `reviewedText`) cannot change it.
  if (b && a && b.status === a.status && b.experienceId === a.experienceId) return;
  if (b?.experienceId) ids.add(b.experienceId as string);
  if (a?.experienceId) ids.add(a.experienceId as string);
  for (const id of ids) {
    const ref = db.collection('experiences').doc(id);
    if (!(await ref.get()).exists) continue;
    const n = await db.collection('comments').where('experienceId', '==', id).where('status', '==', 'visible').count().get();
    await ref.update({ commentCount: n.data().count });
  }
});

export const onLikeWritten = onDocumentWritten({ document: 'likes/{id}', region: REGION }, async (event) => {
  const ids = new Set<string>();
  const b = event.data?.before.data(); const a = event.data?.after.data();
  if (b?.experienceId) ids.add(b.experienceId as string);
  if (a?.experienceId) ids.add(a.experienceId as string);
  for (const id of ids) {
    const ref = db.collection('experiences').doc(id);
    if (!(await ref.get()).exists) continue;
    const n = await db.collection('likes').where('experienceId', '==', id).count().get();
    await ref.update({ likeCount: n.data().count });
  }
});

// ---- audit trail for admin-managed collections (actor comes from the rules-enforced lastModifiedBy) ----
const AGGREGATE_FIELDS = ['ratingAvg', 'ratingCount', 'ratingDist', 'saveCount', 'updatedAt'];
function strip(d: Record<string, unknown> | undefined): Record<string, unknown> | undefined {
  if (!d) return undefined;
  const o = { ...d }; AGGREGATE_FIELDS.forEach((k) => delete o[k]); return o;
}
function auditTrigger(collection: string) {
  return onDocumentWrittenWithAuthContext({ document: `${collection}/{id}`, region: REGION }, async (event) => {
    const before = event.data?.before.data(); const after = event.data?.after.data();
    const action = !before ? 'create' : !after ? 'delete' : 'update';
    if (action === 'update' && JSON.stringify(strip(before)) === JSON.stringify(strip(after))) return; // function-written aggregates
    // The caller's uid comes from the event itself, so a delete is attributed to who deleted, not to the last editor.
    const who = resolveAuditActor(event.authType, event.authId, after?.lastModifiedBy ?? before?.lastModifiedBy);
    await writeAudit({
      actorId: who.actorId,
      action, collection, docId: event.params.id,
      before: strip(before), after: strip(after),
      ...(who.mismatch ? { note: 'actor_mismatch' } : {}),
    });
  });
}
export const auditPlaces = auditTrigger('places');
export const auditCategories = auditTrigger('categories');
export const auditCities = auditTrigger('cities');
export const auditAreas = auditTrigger('areas');
export const auditEvents = auditTrigger('events');
export const auditSettings = auditTrigger('app_settings');


/**
 * Comment moderation (hide / unhide) is written directly by staff with `comments.moderate`, so nothing else records it.
 * Only writes made by a signed-in client count; the ban function hides comments itself and audits that in its own entry.
 */
export const auditCommentModeration = onDocumentWrittenWithAuthContext({ document: 'comments/{id}', region: REGION }, async (event) => {
  const before = event.data?.before.data(); const after = event.data?.after.data();
  if (!before || !after || before.status === after.status) return;
  if (event.authType !== 'api_key' || !event.authId) return;
  await writeAudit({
    actorId: event.authId, action: `comment_${String(after.status)}`, collection: 'comments', docId: event.params.id,
    before: { status: before.status ?? null }, after: { status: after.status ?? null },
  });
});
