// Pure decisions behind the Firestore triggers in triggers.ts (T15): no Firebase imports, so they are tested without an emulator.
type Doc = Record<string, unknown> | undefined;

/**
 * Place ids whose rating aggregates may change when a rating (`ratings/{placeId}_{uid}`) is written: the old and the new place,
 * or none when nothing relevant changed (e.g. only `updatedAt`). Ratings count at once; there is no review status.
 */
export function ratingPlacesToRecompute(before: Doc, after: Doc): string[] {
  const changed = !before || !after || before.rating !== after.rating || before.placeId !== after.placeId;
  if (!changed) return [];
  const ids = new Set<string>();
  if (typeof before?.placeId === 'string' && before.placeId) ids.add(before.placeId);
  if (typeof after?.placeId === 'string' && after.placeId) ids.add(after.placeId);
  return [...ids];
}

/** Experience ids whose visible comment count may change: none for an edit or a review mark that leaves status and experience alone. */
export function commentExperiencesToRecount(before: Doc, after: Doc): string[] {
  if (before && after && before.status === after.status && before.experienceId === after.experienceId) return [];
  return experienceIdsOf(before, after);
}

/** Experience ids whose like count may change (a like is created or deleted, never edited). */
export function likeExperiencesToRecount(before: Doc, after: Doc): string[] {
  return experienceIdsOf(before, after);
}

/** Batch 6: experience ids whose «مفيد» count may change (same shape as a like: created or deleted, never edited). */
export function helpfulExperiencesToRecount(before: Doc, after: Doc): string[] {
  return experienceIdsOf(before, after);
}

function experienceIdsOf(before: Doc, after: Doc): string[] {
  const ids = new Set<string>();
  if (typeof before?.experienceId === 'string' && before.experienceId) ids.add(before.experienceId);
  if (typeof after?.experienceId === 'string' && after.experienceId) ids.add(after.experienceId);
  return [...ids];
}

/** True when a save/interest write only changed the document (e.g. group membership), so the counter it feeds cannot have changed. */
export function countUnchanged(beforeExists: boolean, afterExists: boolean): boolean {
  return beforeExists && afterExists;
}

/** Fields that functions keep up to date themselves; a change confined to them is not an admin edit and is not audited. */
export const AGGREGATE_FIELDS = ['ratingAvg', 'ratingCount', 'ratingDist', 'saveCount', 'interestedCount', 'reminderSentAt', 'updatedAt'];

export function stripAggregates(d: Doc): Record<string, unknown> | undefined {
  if (!d) return undefined;
  const o = { ...d };
  AGGREGATE_FIELDS.forEach((k) => delete o[k]);
  return o;
}

export type AuditAction = 'create' | 'delete' | 'update';
export function auditActionOf(before: Doc, after: Doc): AuditAction {
  return !before ? 'create' : !after ? 'delete' : 'update';
}

/** Whether a write to an audited collection is worth an audit entry. */
export function shouldAudit(before: Doc, after: Doc): boolean {
  if (auditActionOf(before, after) !== 'update') return true;
  return JSON.stringify(stripAggregates(before)) !== JSON.stringify(stripAggregates(after));
}

/** A hide/unhide of a comment made directly by a signed-in client, or null when it is not one (no status change, or a function/admin write). */
export function commentModerationEntry(before: Doc, after: Doc, authType: string | undefined, authId: string | undefined):
  { actorId: string; action: string; before: { status: unknown }; after: { status: unknown } } | null {
  if (!before || !after || before.status === after.status) return null;
  if (authType !== 'api_key' || !authId) return null;
  return { actorId: authId, action: `comment_${String(after.status)}`, before: { status: before.status ?? null }, after: { status: after.status ?? null } };
}
