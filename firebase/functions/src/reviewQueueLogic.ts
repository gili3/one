/**
 * T26: pure rules of the content review queue (comments and profile pictures). No Firebase imports, so tests run them directly.
 *
 * The queue is a POST-publication review: a comment or an avatar stays visible while it waits; a moderator either keeps it
 * (marks that exact content as reviewed) or removes it. The queue holds only what still needs a look: the item is deleted
 * when the content is decided, edited (it comes back as a new item), hidden or deleted. Decisions are kept in `audit_logs`.
 *
 * State lives on the reviewed document itself, written only by functions (clients cannot: the rules' allowed-key lists
 * do not contain these fields):
 *  - `comments/{id}.reviewedText`: the comment text a moderator kept;
 *  - `users/{uid}.avatarReviewed`: the picture URL a moderator kept.
 * The queue is then a pure function of the documents (see [commentNeedsReview] / [avatarNeedsReview]), so a late or repeated
 * trigger delivery cannot re-queue something already reviewed.
 */

export type QueueKind = 'comment' | 'avatar';
export type QueueDecision = 'keep' | 'remove';

export const QUEUE_COLLECTION = 'review_queue';

export const commentItemId = (commentId: string): string => `comment_${commentId}`;
export const avatarItemId = (uid: string): string => `avatar_${uid}`;

/** Item ids are `comment_<id>` or `avatar_<uid>`; anything else is refused before any read. */
export function parseItemId(v: unknown): { kind: QueueKind; refId: string } | null {
  if (typeof v !== 'string' || v.length > 200) return null;
  const m = /^(comment|avatar)_([A-Za-z0-9_-]{1,150})$/.exec(v);
  return m ? { kind: m[1] as QueueKind, refId: m[2] } : null;
}

export function parseDecision(v: unknown): QueueDecision | null {
  return v === 'keep' || v === 'remove' ? v : null;
}

interface CommentLike { status?: unknown; text?: unknown; reviewedText?: unknown }
interface UserLike { photoUrl?: unknown; avatarReviewed?: unknown }

/** A visible comment whose current text no moderator kept yet. Hidden or missing comments never wait. */
export function commentNeedsReview(c: CommentLike | undefined): boolean {
  return !!c && c.status === 'visible' && typeof c.text === 'string' && c.text.length > 0 && c.text !== c.reviewedText;
}

/** A profile picture that no moderator kept yet. No picture, nothing to review. */
export function avatarNeedsReview(u: UserLike | undefined): boolean {
  return !!u && typeof u.photoUrl === 'string' && u.photoUrl.length > 0 && u.photoUrl !== u.avatarReviewed;
}

/** Triggers only need to run when something that decides the queue changed (a create or delete always matters). */
export function commentQueueChanged(before: CommentLike | undefined, after: CommentLike | undefined): boolean {
  if (!before || !after) return true;
  return before.status !== after.status || before.text !== after.text || before.reviewedText !== after.reviewedText;
}

export function avatarQueueChanged(before: UserLike | undefined, after: UserLike | undefined): boolean {
  if (!before || !after) return true;
  return before.photoUrl !== after.photoUrl || before.avatarReviewed !== after.avatarReviewed;
}

export interface Refusal { code: 'not-found' | 'permission-denied' | 'aborted'; details: string }

export interface DecisionCheck {
  actor: string;
  /** The queue item as stored; undefined when it no longer exists (decided by someone else, edited, hidden or deleted). */
  item: { userId?: unknown; queuedAt?: { seconds: number; nanos: number }; text?: unknown; photoUrl?: unknown } | undefined;
  kind: QueueKind;
  /** The version of the item the moderator saw (`queuedAt`). */
  expected: { seconds: number; nanos: number };
  /** The reviewed document now (the comment, or the user document); undefined when it is gone. */
  current: CommentLike & UserLike | undefined;
}

/**
 * The checks of a decision, in this order:
 *  1. the item is gone -> `not-found` (`already_reviewed`): someone decided it, or the content changed or disappeared;
 *  2. staff never review their own content -> `permission-denied` (`self_review`), as for experiences;
 *  3. the moderator saw an older version of the item, or the content changed after the item was written -> `aborted` (`stale`),
 *     so a moderator can never keep or remove content they have not seen.
 * Returns null when the decision may go ahead.
 */
export function checkQueueDecision(c: DecisionCheck): Refusal | null {
  if (!c.item || !c.current) return { code: 'not-found', details: 'already_reviewed' };
  if (typeof c.item.userId === 'string' && c.item.userId === c.actor) return { code: 'permission-denied', details: 'self_review' };
  const q = c.item.queuedAt;
  if (!q || q.seconds !== c.expected.seconds || q.nanos !== c.expected.nanos) return { code: 'aborted', details: 'stale' };
  const unchanged = c.kind === 'comment'
    ? c.current.status === 'visible' && c.current.text === c.item.text
    : c.current.photoUrl === c.item.photoUrl;
  return unchanged ? null : { code: 'aborted', details: 'stale' };
}

/**
 * Object path of a Firebase Storage download URL, only when it is a file inside `avatars/<uid>/` (a user's own avatar folder).
 * `https://firebasestorage.googleapis.com/v0/b/b/o/avatars%2Fu1%2Fa.jpg?alt=media` -> `avatars/u1/a.jpg`. Null for anything else
 * (a Google account photo, another folder, a malformed URL), so removing an avatar can never delete a file outside the folder.
 */
export function avatarObjectPath(url: unknown, uid: string): string | null {
  if (typeof url !== 'string' || !uid) return null;
  const m = /\/o\/([^?]+)/.exec(url);
  if (!m) return null;
  let path: string;
  try { path = decodeURIComponent(m[1]); } catch { return null; }
  const prefix = `avatars/${uid}/`;
  if (!path.startsWith(prefix)) return null;
  const rest = path.slice(prefix.length);
  return rest.length > 0 && !rest.includes('/') && !rest.includes('..') ? path : null;
}
