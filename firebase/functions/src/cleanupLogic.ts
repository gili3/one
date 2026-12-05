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
