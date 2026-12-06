import { getApps, initializeApp } from 'firebase-admin/app';
import { getFirestore, FieldValue, Transaction } from 'firebase-admin/firestore';
import { setGlobalOptions } from 'firebase-functions/v2';
import { HttpsError, CallableRequest } from 'firebase-functions/v2/https';
import { checkStaffAccess } from './staff';
import { applyRateLimit, RateState } from './ratelimit';

// Only the environment is used here; declared locally so the build does not depend on @types/node being installed.
declare const process: { env: Record<string, string | undefined> };

export const REGION = 'europe-west3'; // keep in sync with the Android Functions client region

// P-06: a hard ceiling on instances for every function (cost / abuse). Imported first by every function module, so it
// is set before any function is defined. Raise it only on purpose.
setGlobalOptions({ maxInstances: 10 });

/**
 * Options of every callable. App Check is verified on every call only when the environment variable ENFORCE_APP_CHECK=true
 * is set (firebase/functions/.env). Leave it off until the App Check metrics in the Firebase console show that nearly all
 * requests from released apps carry a valid token; turning it on earlier rejects real users.
 */
export const callOpts = { region: REGION, enforceAppCheck: process.env.ENFORCE_APP_CHECK === 'true' };
if (getApps().length === 0) initializeApp();
export const db = getFirestore();

export const ALL_PERMS = [
  'places.write', 'places.delete', 'taxonomy.write',
  'experiences.moderate', 'comments.moderate', 'reports.manage',
  'users.ban', 'settings.write', 'audit.read', 'admins.manage', 'events.write',
] as const;

export const ROLE_PRESETS: Record<string, string[]> = {
  admin: ['places.write', 'taxonomy.write', 'experiences.moderate', 'comments.moderate', 'reports.manage', 'users.ban', 'audit.read', 'events.write'],
  moderator: ['experiences.moderate', 'comments.moderate', 'reports.manage'],
  place_manager: ['places.write', 'taxonomy.write'],
  event_manager: ['events.write'],
};

export function requireAuth(req: CallableRequest): string {
  if (!req.auth) throw new HttpsError('unauthenticated', 'Sign in required.');
  return req.auth.uid;
}

export function isSuper(req: CallableRequest): boolean {
  return req.auth?.token?.admin === true && req.auth?.token?.superAdmin === true;
}

async function checkLive(req: CallableRequest, perm: string | null): Promise<string> {
  const uid = requireAuth(req);
  const snap = await db.doc(`admin_users/${uid}`).get();
  const token = req.auth!.token as unknown as Record<string, unknown>;
  const fb = token.firebase as { sign_in_provider?: string } | undefined;
  checkStaffAccess({
    perm,
    tokenAdmin: token.admin === true,
    tokenSuper: isSuper(req),
    doc: snap.exists ? snap.data() : undefined,
    googleOnly: process.env.STAFF_GOOGLE_ONLY === 'true',
    provider: fb?.sign_in_provider,
  });
  return uid;
}

/** Staff permission, checked against the live `admin_users` record (not only the token). Returns the caller's uid. */
export function requirePerm(req: CallableRequest, perm: string): Promise<string> {
  return checkLive(req, perm);
}

/** Super Admin only, same live check. */
export function requireSuper(req: CallableRequest): Promise<string> {
  return checkLive(req, null);
}

export function str(v: unknown, name: string, max = 200, required = true): string {
  if (v === undefined || v === null || v === '') {
    if (required) throw new HttpsError('invalid-argument', `${name} is required.`);
    return '';
  }
  if (typeof v !== 'string' || v.length > max) throw new HttpsError('invalid-argument', `${name} is invalid.`);
  return v;
}

export interface AuditEntry {
  actorId: string; action: string; collection: string; docId: string;
  before?: unknown; after?: unknown; note?: string;
}

function auditDoc(entry: AuditEntry) {
  return { ...entry, before: entry.before ?? null, after: entry.after ?? null, createdAt: FieldValue.serverTimestamp() };
}

export async function writeAudit(entry: AuditEntry): Promise<void> {
  await db.collection('audit_logs').add(auditDoc(entry));
}

/** Same entry, written inside the caller's transaction so the decision and its audit record commit (or fail) together. */
export function writeAuditTx(t: Transaction, entry: AuditEntry): void {
  t.create(db.collection('audit_logs').doc(), auditDoc(entry));
}

/**
 * Per-user rate limit (P-06): at most [max] calls of [key] per [windowMs]. Throws `resource-exhausted` over the limit.
 * State lives in `rate_limits/{key}_{uid}` (no client access: no rules match it) and is updated in a transaction.
 */
export async function enforceRateLimit(uid: string, key: string, max: number, windowMs: number): Promise<void> {
  const ref = db.doc(`rate_limits/${key}_${uid}`);
  const allowed = await db.runTransaction(async (t) => {
    const snap = await t.get(ref);
    const state = snap.exists ? ({ start: snap.get('start') as number, count: snap.get('count') as number } as RateState) : undefined;
    const r = applyRateLimit(state, Date.now(), max, windowMs);
    if (r.allowed) t.set(ref, { uid, key, start: r.next.start, count: r.next.count });
    return r.allowed;
  });
  if (!allowed) throw new HttpsError('resource-exhausted', 'Too many requests; try again later.');
}
