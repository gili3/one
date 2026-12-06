import { HttpsError } from 'firebase-functions/v2/https';

/**
 * T09: user-facing callables are refused while maintenance is on (`unavailable`, details `maintenance`); staff are exempt so
 * they can verify the app. A missing flag document means maintenance is off. Same rule as `canWrite()` in the Firestore/Storage rules.
 */
export function checkMaintenance(enabled: boolean, isStaff: boolean): void {
  if (enabled && !isStaff) throw new HttpsError('unavailable', 'The app is under maintenance.', 'maintenance');
}
