import { FieldValue } from 'firebase-admin/firestore';
import { onCall, HttpsError } from 'firebase-functions/v2/https';
import { db, callOpts, enforceRateLimit, requireAuth, requirePerm, str, writeAudit } from './common';
import { checkMaintenance } from './maintenance';
import {
  MAX_PENDING_SUGGESTIONS, SUGGESTION_RATE, geohashEncode, parseReviewDecision, parseSuggestionInput, placeFromSuggestion, suggestionDoc,
} from './suggestionsLogic';

const opts = callOpts;

// Re-exported so existing imports keep working; the logic lives in suggestionsLogic.ts (tested without Firebase).
export { SUGGESTION_RATE, MAX_PENDING_SUGGESTIONS, geohashEncode };

async function requireActiveTaxon(collection: 'categories' | 'cities', id: string): Promise<void> {
  const snap = await db.doc(`${collection}/${id}`).get();
  if (!snap.exists || snap.get('active') === false) throw new HttpsError('invalid-argument', `${collection} entry is invalid.`);
}

/**
 * A signed-in, verified (non-guest) user proposes a new place. The suggestion waits in `placeSuggestions` with
 * status `pending`; nothing is public until staff approve it (`reviewPlaceSuggestion`).
 */
export const suggestPlace = onCall(opts, async (req) => {
  const uid = requireAuth(req);
  const token = req.auth!.token;
  if (token.firebase?.sign_in_provider === 'anonymous') throw new HttpsError('permission-denied', 'Guests cannot suggest places.');
  if (token.email_verified !== true) throw new HttpsError('failed-precondition', 'Verify your e-mail first.');

  // T09: refused during maintenance (before the rate limit, so a refused call does not use up the user's quota).
  checkMaintenance((await db.doc('app_settings/maintenance').get()).get('enabled') === true, token.admin === true);
  await enforceRateLimit(uid, 'suggestPlace', SUGGESTION_RATE.max, SUGGESTION_RATE.windowMs);

  const parsed = parseSuggestionInput(req.data);
  if (!parsed.ok) throw new HttpsError('invalid-argument', parsed.message);
  const input = parsed.value;
  const { name, categoryId, cityId } = input;

  await Promise.all([requireActiveTaxon('categories', categoryId), requireActiveTaxon('cities', cityId)]);

  const profile = await db.doc(`users/${uid}`).get();
  const userName = profile.get('displayName') as string | undefined;
  if (!userName) throw new HttpsError('failed-precondition', 'Profile is missing.');

  const mine = db.collection('placeSuggestions').where('userId', '==', uid).where('status', '==', 'pending');
  const pending = await mine.count().get();
  if (pending.data().count >= MAX_PENDING_SUGGESTIONS) throw new HttpsError('resource-exhausted', 'Too many pending suggestions.');
  const same = await mine.where('nameLower', '==', name.toLowerCase()).limit(1).get();
  if (!same.empty) throw new HttpsError('already-exists', 'You already suggested this place.');

  const ref = db.collection('placeSuggestions').doc();
  await ref.set({ ...suggestionDoc(uid, userName, input), createdAt: FieldValue.serverTimestamp() });
  return { id: ref.id };
});

/**
 * Staff decision on a suggestion (permission `places.write`, because approving creates a place).
 * Approve → an `active` place is created from the suggestion; reject → a reason is required and shown to the author.
 */
export const reviewPlaceSuggestion = onCall(opts, async (req) => {
  const actor = await requirePerm(req, 'places.write');
  const id = str(req.data?.suggestionId, 'suggestionId', 100);
  const decision = parseReviewDecision(req.data?.decision);
  if (decision === null) throw new HttpsError('invalid-argument', 'Bad decision.');
  const reason = str(req.data?.reason, 'reason', 300, decision === 'rejected');

  const ref = db.doc(`placeSuggestions/${id}`);
  const placeId = await db.runTransaction(async (tx) => {
    const snap = await tx.get(ref);
    if (!snap.exists) throw new HttpsError('not-found', 'Suggestion not found.');
    if (snap.get('status') !== 'pending') throw new HttpsError('failed-precondition', 'Already reviewed.');
    const decided = { status: decision, moderatedBy: actor, moderatedAt: FieldValue.serverTimestamp() };

    if (decision === 'rejected') {
      tx.update(ref, { ...decided, rejectReason: reason });
      return null;
    }

    const d = snap.data()!;
    const [cat, city] = await Promise.all([tx.get(db.doc(`categories/${d.categoryId}`)), tx.get(db.doc(`cities/${d.cityId}`))]);
    if (!cat.exists || !city.exists) throw new HttpsError('failed-precondition', 'Category or city no longer exists; reject or fix the taxonomy first.');

    const placeRef = db.collection('places').doc();
    tx.set(placeRef, { ...placeFromSuggestion(d, actor), createdAt: FieldValue.serverTimestamp(), updatedAt: FieldValue.serverTimestamp() });
    tx.update(ref, { ...decided, placeId: placeRef.id });
    return placeRef.id;
  });

  await writeAudit({ actorId: actor, action: `place_suggestion_${decision}`, collection: 'placeSuggestions', docId: id, after: { placeId }, note: reason });
  return { ok: true, placeId };
});
