export interface AuditActor { actorId: string; mismatch: boolean }

/**
 * Who really wrote a document (S-08). For a write made by a signed-in client the trigger event carries the caller's uid
 * (`authType` api_key + `authId`): that wins, including for deletes, where the document no longer holds `lastModifiedBy`
 * for the deleter. Writes by functions / admin SDK have no end-user, so the rules-enforced `lastModifiedBy` field
 * (set by the function) is used. `mismatch` flags a client write whose field names someone else.
 */
export function resolveAuditActor(authType: string | undefined, authId: string | undefined, lastModifiedBy: unknown): AuditActor {
  const field = typeof lastModifiedBy === 'string' && lastModifiedBy ? lastModifiedBy : undefined;
  if (authType === 'api_key' && authId) return { actorId: authId, mismatch: field !== undefined && field !== authId };
  return { actorId: field ?? 'unknown', mismatch: false };
}
