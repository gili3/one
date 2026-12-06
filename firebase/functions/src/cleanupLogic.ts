/** Pure rules of the data-integrity cleanup (D09 / B-01..B-04). No Firebase imports, so tests can run them directly. */

/** A file that has no owning document yet may simply be mid-upload (the file is saved before the document), so only older ones are swept. */
export const ORPHAN_MIN_AGE_MS = 3 * 24 * 60 * 60 * 1000;

/** Experience files live in `experiences/{uid}/{expId}/{file}` (storage.rules). */
export function experienceFolder(userId: string, expId: string): string {
  return `experiences/${userId}/${expId}/`;
}

export function placeFolder(placeId: string): string {
  return `places/${placeId}/`;
}

export function eventFolder(eventId: string): string {
  return `events/${eventId}/`;
}

/** The experience a storage object belongs to, or null for any other object (avatars, places, events, odd depth). */
export function parseExperienceObject(name: string): { uid: string; expId: string } | null {
  const p = name.split('/');
  if (p.length !== 4 || p[0] !== 'experiences' || !p[1] || !p[2] || !p[3]) return null;
  return { uid: p[1], expId: p[2] };
}

export function isOldEnough(createdMs: number, nowMs: number, minAgeMs: number = ORPHAN_MIN_AGE_MS): boolean {
  return Number.isFinite(createdMs) && nowMs - createdMs >= minAgeMs;
}

/**
 * File name (last path segment) of a Firebase Storage download URL, e.g. `.../o/experiences%2Fu1%2Fp1_u1%2Fa.jpg?alt=media&token=t` -> `a.jpg`.
 * Null for anything that is not such a URL.
 */
export function storageFileName(url: unknown): string | null {
  if (typeof url !== 'string') return null;
  const m = /\/o\/([^?]+)/.exec(url);
  if (!m) return null;
  try {
    const last = decodeURIComponent(m[1]).split('/').pop();
    return last ? last : null;
  } catch {
    return null;
  }
}

/** Names of the files an experience document still points to (photos, videos and, T21, the video posters). */
export function referencedFileNames(photos: unknown, videos: unknown, videoThumbs?: unknown): Set<string> {
  const out = new Set<string>();
  for (const list of [photos, videos, videoThumbs]) {
    if (!Array.isArray(list)) continue;
    for (const u of list) { const n = storageFileName(u); if (n) out.add(n); }
  }
  return out;
}

/**
 * T02: a file of a LIVE experience that its document does not reference (left by an upload that failed for good or was
 * replaced by an edit) is junk once it is old enough. A younger one may belong to an upload still in flight.
 */
export function isUnreferencedUpload(fileName: string, referenced: ReadonlySet<string>, createdMs: number, nowMs: number): boolean {
  return !referenced.has(fileName) && isOldEnough(createdMs, nowMs);
}

/**
 * T04: an experience id is deterministic (`placeId_uid`), so a user can delete and re-submit within seconds, before the delete
 * trigger has run. The cleanup may only remove what existed at the moment of deletion: strictly older than [cutoffMs].
 * Unreadable creation time -> false (never delete what cannot be dated); legacy documents without `createdAt` are passed as 0.
 */
export function wasCreatedBefore(createdMs: number, cutoffMs: number): boolean {
  return Number.isFinite(createdMs) && Number.isFinite(cutoffMs) && createdMs < cutoffMs;
}

const FINAL_REPORT_STATUSES = ['resolved', 'rejected'];

/** A report with no status counts as new (legacy). Only reports still open are closed when their target disappears. */
export function isReportOpen(status: unknown): boolean {
  return typeof status !== 'string' || !FINAL_REPORT_STATUSES.includes(status);
}

/** Splits [items] into groups of at most [size] (Firestore `getAll` / batch limits). */
export function chunk<T>(items: readonly T[], size: number): T[][] {
  if (size < 1) throw new Error('size must be >= 1');
  const out: T[][] = [];
  for (let i = 0; i < items.length; i += size) out.push(items.slice(i, i + size));
  return out;
}

/**
 * A place may be deleted only when nothing public points at it: no experience of any status and no event.
 * Archiving (status = archived) is the normal way to retire a place; deletion is for mistakes.
 */
export function placeDeleteBlocker(experienceCount: number, eventCount: number): 'has_experiences' | 'has_events' | null {
  if (experienceCount > 0) return 'has_experiences';
  if (eventCount > 0) return 'has_events';
  return null;
}
