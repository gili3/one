/**
 * T27: pure logic of the staff «المستخدمون» callables (`listUsers`, `getUserDetail`). No Firebase imports, so it is tested
 * directly (tests/users.logic.test.mjs).
 */

export const USERS_PAGE_SIZE = 30;
export const USER_HISTORY_LIMIT = 10;

export type UserFilter = 'all' | 'banned';

/** Exact position in the list (Firestore timestamp + document id), so users created in the same millisecond are never skipped. */
export interface UsersCursor { seconds: number; nanos: number; uid: string }

export interface UsersQuery {
  filter: UserFilter;
  /** Lower-cased e-mail to look up one account (the cursor is ignored then). */
  email: string | null;
  cursor: UsersCursor | null;
}

const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

/** A Firebase Auth uid: 1-128 characters, no path separator. Used before it is put in a document path. */
export function parseUid(v: unknown): string | null {
  return typeof v === 'string' && v.length >= 1 && v.length <= 128 && !/[/\s]/.test(v) ? v : null;
}

function parseCursor(v: unknown): UsersCursor | null {
  if (typeof v !== 'object' || v === null) return null;
  const c = v as Record<string, unknown>;
  const uid = parseUid(c.uid);
  if (uid === null) return null;
  if (typeof c.seconds !== 'number' || !Number.isSafeInteger(c.seconds) || c.seconds < 0) return null;
  if (typeof c.nanos !== 'number' || !Number.isInteger(c.nanos) || c.nanos < 0 || c.nanos > 999_999_999) return null;
  return { seconds: c.seconds, nanos: c.nanos, uid };
}

/** Null when the request is malformed (the callable answers `invalid-argument`). Missing fields mean: everyone, first page. */
export function parseUsersQuery(data: unknown): UsersQuery | null {
  const d = (typeof data === 'object' && data !== null ? data : {}) as Record<string, unknown>;
  const filter = d.filter === undefined || d.filter === null ? 'all' : d.filter;
  if (filter !== 'all' && filter !== 'banned') return null;
  let email: string | null = null;
  if (d.email !== undefined && d.email !== null && d.email !== '') {
    if (typeof d.email !== 'string' || d.email.length > 200) return null;
    const e = d.email.trim().toLowerCase();
    if (!EMAIL.test(e)) return null;
    email = e;
  }
  let cursor: UsersCursor | null = null;
  if (d.cursor !== undefined && d.cursor !== null) {
    cursor = parseCursor(d.cursor);
    if (cursor === null) return null;
  }
  return { filter, email, cursor: email ? null : cursor };
}

/** The Firestore `users/{uid}.status` and the Auth `disabled` flag should agree; a ban writes both. */
export function effectiveBanned(docStatus: unknown, authDisabled: boolean): { banned: boolean; inconsistent: boolean } {
  const docBanned = docStatus === 'banned';
  return { banned: docBanned || authDisabled, inconsistent: docBanned !== authDisabled };
}

export interface UserRow {
  uid: string;
  displayName: string;
  photoUrl: string;
  email: string | null;
  banned: boolean;
  /** Auth and Firestore disagree about the ban (a half-finished ban); banning or unbanning again fixes it. */
  inconsistent: boolean;
  staff: boolean;
  createdAtMillis: number | null;
}

export interface UserProfileLike { displayName?: unknown; photoUrl?: unknown; status?: unknown; createdAt?: unknown }
export interface AuthLike { email?: string | null; disabled?: boolean; customClaims?: Record<string, unknown> | null }

/** A Firestore Timestamp (or anything with `toMillis`) as epoch milliseconds. */
export function millisOf(v: unknown): number | null {
  if (typeof v !== 'object' || v === null) return null;
  const t = v as { toMillis?: () => number };
  if (typeof t.toMillis !== 'function') return null;
  const ms = t.toMillis();
  return Number.isFinite(ms) ? ms : null;
}

function text(v: unknown, max: number): string {
  return typeof v === 'string' ? v.slice(0, max) : '';
}

export function userRow(uid: string, profile: UserProfileLike | undefined, auth: AuthLike | undefined): UserRow {
  const { banned, inconsistent } = effectiveBanned(profile?.status, auth?.disabled === true);
  return {
    uid,
    displayName: text(profile?.displayName, 100),
    photoUrl: text(profile?.photoUrl, 2000),
    email: auth?.email ?? null,
    banned,
    inconsistent,
    staff: auth?.customClaims?.admin === true,
    createdAtMillis: millisOf(profile?.createdAt),
  };
}

export interface HistoryEntry { action: string; actorId: string; note: string; atMillis: number | null }

/** One `audit_logs` record as the detail screen shows it. Unknown shapes become empty strings, never errors. */
export function historyEntry(raw: Record<string, unknown>): HistoryEntry {
  return {
    action: text(raw.action, 60),
    actorId: text(raw.actorId, 128),
    note: text(raw.note, 300),
    atMillis: millisOf(raw.createdAt),
  };
}

export interface UserCounts { experiences: number; hiddenExperiences: number; comments: number; hiddenComments: number }

/** Counts come from aggregation queries; a missing or non-numeric value is 0 rather than a broken screen. */
export function userCounts(c: Partial<Record<keyof UserCounts, unknown>>): UserCounts {
  const n = (v: unknown) => (typeof v === 'number' && Number.isFinite(v) && v >= 0 ? Math.floor(v) : 0);
  return { experiences: n(c.experiences), hiddenExperiences: n(c.hiddenExperiences), comments: n(c.comments), hiddenComments: n(c.hiddenComments) };
}

/** Cursor for the next page, or null when this page was the last (it came back shorter than asked). */
export function nextCursor(fetched: { seconds: number; nanos: number; uid: string }[], pageSize: number): UsersCursor | null {
  if (fetched.length < pageSize || fetched.length === 0) return null;
  const last = fetched[fetched.length - 1];
  return { seconds: last.seconds, nanos: last.nanos, uid: last.uid };
}
