import { getStorage } from 'firebase-admin/storage';
import { onObjectFinalized } from 'firebase-functions/v2/storage';
import * as logger from 'firebase-functions/logger';
import { REGION } from './common';
import { exceedsQuota, quotaChecks } from './quota';

/**
 * S-05: deletes an uploaded user file that pushes its folder (experience) or its owner over the upload ceilings in
 * `quota.ts`. Staff-managed folders (places/, events/) are ignored. The deletion is logged, not audited (it is automatic).
 */
export const enforceUploadQuota = onObjectFinalized({ region: REGION }, async (event) => {
  const checks = quotaChecks(event.data.name);
  if (!checks) return;
  const bucket = getStorage().bucket(event.data.bucket);
  for (const c of checks) {
    const [files] = await bucket.getFiles({ prefix: c.prefix, maxResults: c.max + 1, autoPaginate: false });
    if (exceedsQuota(files.length, c.max)) {
      await bucket.file(event.data.name).delete({ ignoreNotFound: true });
      logger.warn('upload over quota deleted', { name: event.data.name, prefix: c.prefix, max: c.max });
      return;
    }
  }
});
