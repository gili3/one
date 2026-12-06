import { FieldValue } from 'firebase-admin/firestore';
import { onCall, HttpsError } from 'firebase-functions/v2/https';
import { db, callOpts, enforceRateLimit, requireAuth, requirePerm, str, writeAudit } from './common';
import { checkMaintenance } from './maintenance';

const opts = callOpts;

/** Per-user rate limit of suggestions (P-06), on top of the pending cap. */
export const SUGGESTION_RATE = { max: 10, windowMs: 60 * 60 * 1000 } as const;

/** A user may have at most this many suggestions waiting for review at the same time. */
export const MAX_PENDING_SUGGESTIONS = 5;

const BASE32 = '0123456789bcdefghjkmnpqrstuvwxyz';

/** Standard geohash; must produce the same string as `Geohash.encode` in shared/data (precision 9 for places). */
export function geohashEncode(lat: number, lng: number, precision = 9): string {
  let latMin = -90, latMax = 90, lngMin = -180, lngMax = 180;
  let hash = '', bits = 0, ch = 0, even = true;
  while (hash.length < precision) {
    if (even) {
      const mid = (lngMin + lngMax) / 2;
      if (lng >= mid) { ch = (ch << 1) | 1; lngMin = mid; } else { ch <<= 1; lngMax = mid; }
    } else {
      const mid = (latMin + latMax) / 2;
      if (lat >= mid) { ch = (ch << 1) | 1; latMin = mid; } else { ch <<= 1; latMax = mid; }
    }
    even = !even;
    if (++bits === 5) { hash += BASE32[ch]; bits = 0; ch = 0; }
  }
  return hash;
}

function num(v: unknown, name: string, min: number, max: number): number {
  if (typeof v !== 'number' || !Number.isFinite(v) || v < min || v > max) throw new HttpsError('invalid-argument', `${name} is invalid.`);
  return v;
}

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

  const name = str(req.data?.name, 'name', 120).trim();
  if (name.length < 2) throw new HttpsError('invalid-argument', 'name is invalid.');
  const categoryId = str(req.data?.categoryId, 'categoryId', 100);
  const cityId = str(req.data?.cityId, 'cityId', 100);
  const address = str(req.data?.address, 'address', 200, false).trim();
  const phone = str(req.data?.phone, 'phone', 30, false).trim();
  const description = str(req.data?.description, 'description', 1000, false).trim();
  const lat = num(req.data?.lat, 'lat', -90, 90);
  const lng = num(req.data?.lng, 'lng', -180, 180);
  if (lat === 0 && lng === 0) throw new HttpsError('invalid-argument', 'A location is required.'); // (0,0) means "unset" in the apps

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
  await ref.set({
    userId: uid, userName,
    name, nameLower: name.toLowerCase(), categoryId, cityId, address, phone, description,
    lat, lng, geohash: geohashEncode(lat, lng, 9),
    status: 'pending',
    createdAt: FieldValue.serverTimestamp(),
  });
  return { id: ref.id };
});

/**
 * Staff decision on a suggestion (permission `places.write`, because approving creates a place).
 * Approve → an `active` place is created from the suggestion; reject → a reason is required and shown to the author.
 */
export const reviewPlaceSuggestion = onCall(opts, async (req) => {
  const actor = await requirePerm(req, 'places.write');
  const id = str(req.data?.suggestionId, 'suggestionId', 100);
  const decision = str(req.data?.decision, 'decision', 20);
  if (decision !== 'approved' && decision !== 'rejected') throw new HttpsError('invalid-argument', 'Bad decision.');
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
    tx.set(placeRef, {
      name: d.name, nameLower: d.nameLower, categoryId: d.categoryId, cityId: d.cityId,
      description: d.description ?? '', address: d.address ?? '', phone: d.phone ?? '', workingHours: '',
      lat: d.lat, lng: d.lng, geohash: d.geohash,
      photos: [], logoUrl: '', coverUrl: '', tags: [],
      status: 'active', featured: false,
      ratingAvg: 0, ratingCount: 0, ratingDist: { '1': 0, '2': 0, '3': 0, '4': 0, '5': 0 },
      createdAt: FieldValue.serverTimestamp(), updatedAt: FieldValue.serverTimestamp(), lastModifiedBy: actor,
    });
    tx.update(ref, { ...decided, placeId: placeRef.id });
    return placeRef.id;
  });

  await writeAudit({ actorId: actor, action: `place_suggestion_${decision}`, collection: 'placeSuggestions', docId: id, after: { placeId }, note: reason });
  return { ok: true, placeId };
});
