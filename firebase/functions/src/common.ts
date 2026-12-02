import { getApps, initializeApp } from 'firebase-admin/app';
import { getFirestore, FieldValue } from 'firebase-admin/firestore';
import { HttpsError, CallableRequest } from 'firebase-functions/v2/https';

export const REGION = 'europe-west3'; // keep in sync with the Android Functions client region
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

export function requirePerm(req: CallableRequest, perm: string): string {
  const uid = requireAuth(req);
  if (isSuper(req)) return uid;
  const t = req.auth!.token as Record<string, unknown>;
  const perms = Array.isArray(t.perms) ? (t.perms as string[]) : [];
  if (t.admin !== true || !perms.includes(perm)) throw new HttpsError('permission-denied', 'Missing permission.');
  return uid;
}

export function str(v: unknown, name: string, max = 200, required = true): string {
  if (v === undefined || v === null || v === '') {
    if (required) throw new HttpsError('invalid-argument', `${name} is required.`);
    return '';
  }
  if (typeof v !== 'string' || v.length > max) throw new HttpsError('invalid-argument', `${name} is invalid.`);
  return v;
}

export async function writeAudit(entry: {
  actorId: string; action: string; collection: string; docId: string;
  before?: unknown; after?: unknown; note?: string;
}): Promise<void> {
  await db.collection('audit_logs').add({
    ...entry,
    before: entry.before ?? null,
    after: entry.after ?? null,
    createdAt: FieldValue.serverTimestamp(),
  });
}
