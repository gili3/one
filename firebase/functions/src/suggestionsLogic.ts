/**
 * T15: pure logic of the place-suggestion callables (`suggestPlace`, `reviewPlaceSuggestion`). No Firebase imports, so it is
 * tested directly (tests/suggestions.logic.test.mjs). The callables map a failure here to `HttpsError('invalid-argument', message)`.
 */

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

export interface SuggestionInput {
  name: string; categoryId: string; cityId: string; address: string; phone: string; description: string; lat: number; lng: number;
}
export type SuggestionParse = { ok: true; value: SuggestionInput } | { ok: false; message: string };

type Field = { ok: true; value: string } | { ok: false; message: string };

/** Same rules as `str` in common.ts: empty means missing (an error only when required); a non-string or an over-long value is invalid. */
function field(v: unknown, name: string, max: number, required: boolean): Field {
  if (v === undefined || v === null || v === '') return required ? { ok: false, message: `${name} is required.` } : { ok: true, value: '' };
  if (typeof v !== 'string' || v.length > max) return { ok: false, message: `${name} is invalid.` };
  return { ok: true, value: v };
}

function coordinate(v: unknown, name: string, min: number, max: number): { ok: true; value: number } | { ok: false; message: string } {
  if (typeof v !== 'number' || !Number.isFinite(v) || v < min || v > max) return { ok: false, message: `${name} is invalid.` };
  return { ok: true, value: v };
}

/** Validates and trims the `suggestPlace` payload. The first problem found is reported, in the order the fields are checked. */
export function parseSuggestionInput(data: unknown): SuggestionParse {
  const d = (typeof data === 'object' && data !== null ? data : {}) as Record<string, unknown>;

  const name = field(d.name, 'name', 120, true);
  if (!name.ok) return name;
  const trimmedName = name.value.trim();
  if (trimmedName.length < 2) return { ok: false, message: 'name is invalid.' };

  const categoryId = field(d.categoryId, 'categoryId', 100, true);
  if (!categoryId.ok) return categoryId;
  const cityId = field(d.cityId, 'cityId', 100, true);
  if (!cityId.ok) return cityId;
  const address = field(d.address, 'address', 200, false);
  if (!address.ok) return address;
  const phone = field(d.phone, 'phone', 30, false);
  if (!phone.ok) return phone;
  const description = field(d.description, 'description', 1000, false);
  if (!description.ok) return description;

  const lat = coordinate(d.lat, 'lat', -90, 90);
  if (!lat.ok) return lat;
  const lng = coordinate(d.lng, 'lng', -180, 180);
  if (!lng.ok) return lng;
  if (lat.value === 0 && lng.value === 0) return { ok: false, message: 'A location is required.' }; // (0,0) means "unset" in the apps

  return {
    ok: true,
    value: {
      name: trimmedName, categoryId: categoryId.value, cityId: cityId.value,
      address: address.value.trim(), phone: phone.value.trim(), description: description.value.trim(),
      lat: lat.value, lng: lng.value,
    },
  };
}

/** The stored suggestion (without the server timestamp, which the callable adds). */
export function suggestionDoc(uid: string, userName: string, i: SuggestionInput): Record<string, unknown> {
  return {
    userId: uid, userName,
    name: i.name, nameLower: i.name.toLowerCase(), categoryId: i.categoryId, cityId: i.cityId,
    address: i.address, phone: i.phone, description: i.description,
    lat: i.lat, lng: i.lng, geohash: geohashEncode(i.lat, i.lng, 9),
    status: 'pending',
  };
}

export type ReviewDecision = 'approved' | 'rejected';

/** Null when the decision is neither `approved` nor `rejected`. */
export function parseReviewDecision(v: unknown): ReviewDecision | null {
  return v === 'approved' || v === 'rejected' ? v : null;
}

/** A new place is always created `active`, unfeatured and with empty media/ratings; only the data the author gave is copied (without server timestamps). */
export function placeFromSuggestion(d: Record<string, unknown>, actor: string): Record<string, unknown> {
  return {
    name: d.name, nameLower: d.nameLower, categoryId: d.categoryId, cityId: d.cityId,
    description: d.description ?? '', address: d.address ?? '', phone: d.phone ?? '', workingHours: '',
    lat: d.lat, lng: d.lng, geohash: d.geohash,
    photos: [], logoUrl: '', coverUrl: '', tags: [],
    status: 'active', featured: false,
    ratingAvg: 0, ratingCount: 0, ratingDist: { '1': 0, '2': 0, '3': 0, '4': 0, '5': 0 },
    lastModifiedBy: actor,
  };
}
