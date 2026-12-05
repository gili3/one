import { HttpsError } from 'firebase-functions/v2/https';

/** The live record in `admin_users/{uid}` (written only by setAdminRole / the bootstrap script). */
export interface StaffDoc { role?: unknown; perms?: unknown }

export interface StaffCheck {
  /** Permission needed, or null for Super-Admin-only operations. */
  perm: string | null;
  tokenAdmin: boolean;
  tokenSuper: boolean;
  /** undefined = the record does not exist (role removed). */
  doc: StaffDoc | undefined;
  /** Interim 2-step-verification control (P-08): staff must have signed in with Google (their Google account enforces 2SV). */
  googleOnly: boolean;
  provider?: string;
}

/**
 * Authorization for staff callables. The ID token alone is NOT enough: a token minted before a role was removed or
 * changed stays valid for up to an hour, so the live `admin_users` record decides (details tell the client why).
 */
export function checkStaffAccess(c: StaffCheck): void {
  if (!c.tokenAdmin) throw new HttpsError('permission-denied', 'Missing permission.');
  if (c.googleOnly && c.provider !== 'google.com') {
    throw new HttpsError('permission-denied', 'Staff must sign in with Google.', 'google_only');
  }
  if (!c.doc) throw new HttpsError('permission-denied', 'Your staff role was removed.', 'role_removed');
  const liveSuper = c.doc.role === 'super_admin';
  if (c.perm === null) {
    if (!(c.tokenSuper && liveSuper)) throw new HttpsError('permission-denied', 'Super Admin only.');
    return;
  }
  const perms = Array.isArray(c.doc.perms) ? (c.doc.perms as unknown[]) : [];
  if (!liveSuper && !perms.includes(c.perm)) throw new HttpsError('permission-denied', 'Missing permission.', 'perm_removed');
}

/** `role in obj` also accepts inherited names such as "constructor" or "toString" (P-10); own keys only. */
export function isKnownRole(presets: Record<string, unknown>, role: string): boolean {
  return Object.hasOwn(presets, role);
}
