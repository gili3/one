import { AggregateField } from 'firebase-admin/firestore';
import { onDocumentWritten, onDocumentWrittenWithAuthContext } from 'firebase-functions/v2/firestore';
import { db, writeAudit, REGION } from './common';
import { resolveAuditActor } from './audit';
import { auditActionOf, commentExperiencesToRecount, commentModerationEntry, countUnchanged, helpfulExperiencesToRecount, likeExperiencesToRecount, ratingPlacesToRecompute, shouldAudit, stripAggregates } from './triggersLogic';

/**
 * Recompute place aggregates from the `ratings` collection (idempotent, safe for at-least-once delivery).
 * Ratings are separate from experiences (RATINGS_SPLIT_PLAN): an experience's review status no longer matters here.
 * Equality filters on placeId / rating only: served by the automatic single-field indexes, no composite index needed.
 */
async function recomputePlace(placeId: string): Promise<void> {
  const placeRef = db.collection('places').doc(placeId);
  if (!(await placeRef.get()).exists) return;
  const base = db.collection('ratings').where('placeId', '==', placeId);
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

/** A rating was created, changed (stars) or deleted: recount the place(s) it touches. */
export const onRatingWritten = onDocumentWritten({ document: 'ratings/{id}', region: REGION }, async (event) => {
  const ids = ratingPlacesToRecompute(event.data?.before.data(), event.data?.after.data());
  await Promise.all(ids.map(recomputePlace));
});

/**
 * Keeps `places.saveCount` equal to the number of users who saved the place (idempotent recount, like recomputePlace).
 * Needs the collection-group index override on savedPlaces.placeId (firestore.indexes.json).
 */
export const onSavedPlaceWritten = onDocumentWritten({ document: 'users/{uid}/savedPlaces/{placeId}', region: REGION }, async (event) => {
  // A save that already existed and still exists only changed its group membership: the count cannot have changed.
  if (countUnchanged(!!event.data?.before.exists, !!event.data?.after.exists)) return;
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
  if (countUnchanged(!!event.data?.before.exists, !!event.data?.after.exists)) return; // an unchanged mark cannot change the count
  const eventRef = db.collection('events').doc(event.params.eventId);
  if (!(await eventRef.get()).exists) return;
  const n = await db.collectionGroup('interestedEvents').where('eventId', '==', event.params.eventId).count().get();
  await eventRef.update({ interestedCount: n.data().count });
});

export const onCommentWritten = onDocumentWritten({ document: 'comments/{id}', region: REGION }, async (event) => {
  // The visible count only depends on status and experience: an edit or a review mark (T26: `reviewedText`) cannot change it.
  for (const id of commentExperiencesToRecount(event.data?.before.data(), event.data?.after.data())) {
    const ref = db.collection('experiences').doc(id);
    if (!(await ref.get()).exists) continue;
    const n = await db.collection('comments').where('experienceId', '==', id).where('status', '==', 'visible').count().get();
    await ref.update({ commentCount: n.data().count });
  }
});

export const onLikeWritten = onDocumentWritten({ document: 'likes/{id}', region: REGION }, async (event) => {
  for (const id of likeExperiencesToRecount(event.data?.before.data(), event.data?.after.data())) {
    const ref = db.collection('experiences').doc(id);
    if (!(await ref.get()).exists) continue;
    const n = await db.collection('likes').where('experienceId', '==', id).count().get();
    await ref.update({ likeCount: n.data().count });
  }
});

/** Batch 6: keeps `experiences.helpfulCount` equal to the number of «مفيد» documents (idempotent recount, like likes). */
export const onHelpfulWritten = onDocumentWritten({ document: 'helpful/{id}', region: REGION }, async (event) => {
  for (const id of helpfulExperiencesToRecount(event.data?.before.data(), event.data?.after.data())) {
    const ref = db.collection('experiences').doc(id);
    if (!(await ref.get()).exists) continue;
    const n = await db.collection('helpful').where('experienceId', '==', id).count().get();
    await ref.update({ helpfulCount: n.data().count });
  }
});

// ---- audit trail for admin-managed collections (actor comes from the rules-enforced lastModifiedBy) ----
function auditTrigger(collection: string) {
  return onDocumentWrittenWithAuthContext({ document: `${collection}/{id}`, region: REGION }, async (event) => {
    const before = event.data?.before.data(); const after = event.data?.after.data();
    if (!shouldAudit(before, after)) return; // function-written aggregates
    // The caller's uid comes from the event itself, so a delete is attributed to who deleted, not to the last editor.
    const who = resolveAuditActor(event.authType, event.authId, after?.lastModifiedBy ?? before?.lastModifiedBy);
    await writeAudit({
      actorId: who.actorId,
      action: auditActionOf(before, after), collection, docId: event.params.id,
      before: stripAggregates(before), after: stripAggregates(after),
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
  const entry = commentModerationEntry(event.data?.before.data(), event.data?.after.data(), event.authType, event.authId);
  if (!entry) return;
  await writeAudit({ ...entry, collection: 'comments', docId: event.params.id });
});
