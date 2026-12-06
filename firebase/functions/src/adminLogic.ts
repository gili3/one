/**
 * T15: pure decisions of the staff callables in admin.ts (roles, bans, moderation and report statuses). No Firebase imports,
 * so they are tested directly (tests/admin.logic.test.mjs). Each function returns a message (or null) that the callable turns
 * into an `HttpsError`, so the refusal rules live in one tested place.
 */

export type RolePermsResult = { ok: true; perms: string[] } | { ok: false; message: string };

/**
 * Permissions to store for a staff role. `requested` (when it is an array) replaces the preset of the role, but every entry must
 * be a known permission and never `admins.manage`, which only the bootstrap script gives to a Super Admin.
 */
export function resolveRolePerms(presets: Record<string, string[]>, allPerms: readonly string[], role: string, requested: unknown): RolePermsResult {
  if (!Object.hasOwn(presets, role)) return { ok: false, message: 'Unknown role.' };
  const perms = Array.isArray(requested) ? requested : presets[role];
  const valid = perms.every((p) => typeof p === 'string' && allPerms.includes(p) && p !== 'admins.manage');
  return valid ? { ok: true, perms: perms as string[] } : { ok: false, message: 'Invalid permission.' };
}

/** Refusal message when a role change or removal targets a Super Admin, otherwise null. */
export function superAdminTargetError(targetClaims: Record<string, unknown> | undefined): string | null {
  return targetClaims?.superAdmin === true ? 'Cannot modify a Super Admin.' : null;
}

/** Refusal message when a ban targets a staff account (their role must be removed first), otherwise null. */
export function banTargetError(targetClaims: Record<string, unknown> | undefined): string | null {
  return targetClaims?.admin === true ? 'Cannot ban staff; remove the role first.' : null;
}

export type ExperienceDecision = 'approved' | 'rejected' | 'hidden';

/** Null when the decision is not one of the three allowed values. */
export function parseExperienceDecision(v: unknown): ExperienceDecision | null {
  return v === 'approved' || v === 'rejected' || v === 'hidden' ? v : null;
}

/** Every decision except approving needs a reason (it is shown to the author or kept in the audit). */
export function experienceReasonRequired(decision: ExperienceDecision): boolean {
  return decision !== 'approved';
}

export type ReportStatus = 'in_review' | 'resolved' | 'rejected';

/** Null when the status is not one a moderator may set (`new` is only reached through release). */
export function parseReportStatus(v: unknown): ReportStatus | null {
  return v === 'in_review' || v === 'resolved' || v === 'rejected' ? v : null;
}

/** Whether a user's document is changed by a ban with hidden content: documents already hidden are left alone (and not counted). */
export function needsHiding(status: unknown): boolean {
  return status !== 'hidden';
}

/** What banning or unbanning writes to `users/{uid}`; the rules refuse every write from an account that is not `active`. */
export function accountStatusOf(banned: boolean): 'banned' | 'active' {
  return banned ? 'banned' : 'active';
}

/** Hiding the content is an explicit choice made while banning; unbanning never touches content. */
export function shouldHideContent(banned: boolean, hideContent: unknown): boolean {
  return banned && hideContent === true;
}
