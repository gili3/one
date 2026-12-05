/** Upload ceilings (S-05). Storage rules cannot count files, so `enforceUploadQuota` checks after each upload. */
export const UPLOAD_LIMITS = {
  /** Files in one experience folder: up to 6 photos + 1 video, with room for edits whose old files are not yet cleaned up. */
  perExperience: 20,
  /** All experience files of one user. */
  perUserExperiences: 200,
  /** Avatar files of one user (each change uploads a new file). */
  perUserAvatars: 10,
} as const;

export interface QuotaCheck { prefix: string; max: number }

/** Which folders an uploaded object counts against; null for objects that have no user quota (staff-managed places/events). */
export function quotaChecks(name: string): QuotaCheck[] | null {
  const parts = name.split('/');
  if (parts[0] === 'experiences' && parts.length === 4 && parts[1] && parts[2] && parts[3]) {
    return [
      { prefix: `experiences/${parts[1]}/${parts[2]}/`, max: UPLOAD_LIMITS.perExperience },
      { prefix: `experiences/${parts[1]}/`, max: UPLOAD_LIMITS.perUserExperiences },
    ];
  }
  if (parts[0] === 'avatars' && parts.length === 3 && parts[1] && parts[2]) {
    return [{ prefix: `avatars/${parts[1]}/`, max: UPLOAD_LIMITS.perUserAvatars }];
  }
  return null;
}

/** [count] already includes the file that was just uploaded. */
export function exceedsQuota(count: number, max: number): boolean {
  return count > max;
}
