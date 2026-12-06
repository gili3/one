import { FieldValue } from 'firebase-admin/firestore';
import { getStorage } from 'firebase-admin/storage';
import { onCall, HttpsError } from 'firebase-functions/v2/https';
import { onDocumentWritten } from 'firebase-functions/v2/firestore';
import { logger } from 'firebase-functions/v2';
import { db, REGION, callOpts, requirePerm, str, writeAuditTx } from './common';
import { parseStamp } from './moderation';
import {
  QUEUE_COLLECTION, avatarItemId, avatarNeedsReview, avatarObjectPath, avatarQueueChanged, checkQueueDecision,
  commentItemId, commentNeedsReview, commentQueueChanged, parseDecision, parseItemId,
} from './reviewQueueLogic';

/**
 * T26: review queue of comments and profile pictures (post-publication: the content stays visible while it waits).
 * Permission: `comments.moderate` for both kinds. Reading is allowed to the same permission by firestore.rules; writing never.
 */

/**
 * Brings the queue item of one comment in line with the comment (idempotent, safe for at-least-once delivery): the item exists
 * exactly when the comment is visible and its current text was not kept yet. An existing item for the same text keeps its place
 * in the line (its `queuedAt`); an edited text is a new item.
 */
async function syncCommentItem(commentId: string): Promise<void> {
  const commentRef = db.doc(`comments/${commentId}`);
  const itemRef = db.doc(`${QUEUE_COLLECTION}/${commentItemId(commentId)}`);
  await db.runTransaction(async (t) => {
    const [comment, item] = await Promise.all([t.get(commentRef), t.get(itemRef)]);
    const c = comment.exists ? comment.data() : undefined;
    if (!commentNeedsReview(c)) {
      if (item.exists) t.delete(itemRef);
      return;
    }
    if (item.exists && item.get('text') === c!.text) return;
    t.set(itemRef, {
      kind: 'comment', refId: commentId, userId: c!.userId ?? '', userName: c!.userName ?? '',
      experienceId: c!.experienceId ?? '', text: c!.text, queuedAt: FieldValue.serverTimestamp(),
    });
  });
}

/** Same for a profile picture: the item exists exactly when the user has a picture that was not kept yet. */
async function syncAvatarItem(uid: string): Promise<void> {
  const userRef = db.doc(`users/${uid}`);
  const itemRef = db.doc(`${QUEUE_COLLECTION}/${avatarItemId(uid)}`);
  await db.runTransaction(async (t) => {
    const [user, item] = await Promise.all([t.get(userRef), t.get(itemRef)]);
    const u = user.exists ? user.data() : undefined;
    if (!avatarNeedsReview(u)) {
      if (item.exists) t.delete(itemRef);
      return;
    }
    if (item.exists && item.get('photoUrl') === u!.photoUrl) return;
    t.set(itemRef, {
      kind: 'avatar', refId: uid, userId: uid, userName: u!.displayName ?? '',
      photoUrl: u!.photoUrl, queuedAt: FieldValue.serverTimestamp(),
    });
  });
}

export const onCommentReviewQueue = onDocumentWritten({ document: 'comments/{id}', region: REGION }, async (event) => {
  if (!commentQueueChanged(event.data?.before.data(), event.data?.after.data())) return;
  await syncCommentItem(event.params.id);
});

export const onAvatarReviewQueue = onDocumentWritten({ document: 'users/{uid}', region: REGION }, async (event) => {
  if (!avatarQueueChanged(event.data?.before.data(), event.data?.after.data())) return;
  await syncAvatarItem(event.params.uid);
});

/**
 * A moderator decides one queue item: `keep` marks exactly what they saw as reviewed; `remove` hides the comment or takes the
 * picture off the profile (and deletes its file from the user's avatar folder). One transaction holds the checks, the change,
 * the removal of the item and the audit record. The moderator sends the item's `queuedAt` (the version they saw): if the content
 * changed meanwhile the decision is refused (`stale`), if the item is gone it is `not-found` (`already_reviewed`).
 */
export const reviewQueueItem = onCall(callOpts, async (req) => {
  const actor = await requirePerm(req, 'comments.moderate');
  const parsed = parseItemId(req.data?.itemId);
  if (!parsed) throw new HttpsError('invalid-argument', 'itemId is invalid.');
  const decision = parseDecision(req.data?.decision);
  if (!decision) throw new HttpsError('invalid-argument', 'decision is invalid.');
  const reason = str(req.data?.reason, 'reason', 300, decision === 'remove');
  const expected = parseStamp(req.data?.expectedQueuedAt);

  const itemId = `${parsed.kind}_${parsed.refId}`;
  const itemRef = db.doc(`${QUEUE_COLLECTION}/${itemId}`);
  const targetRef = db.doc(parsed.kind === 'comment' ? `comments/${parsed.refId}` : `users/${parsed.refId}`);
  let removedPhotoUrl: string | undefined;

  await db.runTransaction(async (t) => {
    const [itemSnap, targetSnap] = await Promise.all([t.get(itemRef), t.get(targetRef)]);
    const stamp = itemSnap.get('queuedAt') as { seconds: number; nanoseconds: number } | undefined;
    const refusal = checkQueueDecision({
      actor, kind: parsed.kind, expected,
      item: itemSnap.exists
        ? { userId: itemSnap.get('userId'), text: itemSnap.get('text'), photoUrl: itemSnap.get('photoUrl'), queuedAt: stamp ? { seconds: stamp.seconds, nanos: stamp.nanoseconds } : undefined }
        : undefined,
      current: targetSnap.exists ? targetSnap.data() : undefined,
    });
    if (refusal) throw new HttpsError(refusal.code, `Cannot ${decision} this item (${refusal.details}).`, refusal.details);

    const text = itemSnap.get('text') as string | undefined;
    const photoUrl = itemSnap.get('photoUrl') as string | undefined;
    if (parsed.kind === 'comment') {
      t.update(targetRef, decision === 'keep' ? { reviewedText: text } : { status: 'hidden' });
    } else if (decision === 'keep') {
      t.update(targetRef, { avatarReviewed: photoUrl });
    } else {
      t.update(targetRef, { photoUrl: FieldValue.delete(), avatarReviewed: FieldValue.delete() });
      removedPhotoUrl = photoUrl;
    }
    t.delete(itemRef);
    writeAuditTx(t, {
      actorId: actor, action: `review_${decision}_${parsed.kind}`, collection: parsed.kind === 'comment' ? 'comments' : 'users', docId: parsed.refId,
      note: reason, before: { authorId: itemSnap.get('userId') ?? null }, after: { decision },
    });
  });

  // The file is deleted only after the decision committed, and only inside the user's own avatar folder; a failure leaves
  // an unreachable file (the profile no longer points to it), never a failed decision.
  const path = avatarObjectPath(removedPhotoUrl, parsed.refId);
  if (path) {
    try { await getStorage().bucket().file(path).delete({ ignoreNotFound: true }); } catch (e) {
      logger.error('avatar file not deleted', { path, error: String(e) });
    }
  }
  return { ok: true };
});
