import { HttpsError } from 'firebase-functions/v2/https';

export const REPORT_FINAL = ['resolved', 'rejected'] as const;

export interface ReportTransition {
  /** Status stored on the report (missing = new). */
  current: string | undefined;
  /** Who took the report (`handledBy`), set when it entered review. */
  handledBy: string | undefined;
  actor: string;
  /** Requested status: in_review | resolved | rejected. */
  next: string;
  /** A Super Admin may take over a report claimed by someone else. */
  actorIsSuper: boolean;
}

/**
 * A report is handled once (N-04): a closed report refuses any further change (`already_handled`), and a report in
 * review by another moderator refuses everyone else (`claimed`) so two moderators cannot decide the same report.
 * Taking a report you already hold again is allowed (idempotent retry).
 */
export function checkReportTransition(c: ReportTransition): void {
  const cur = c.current ?? 'new';
  if ((REPORT_FINAL as readonly string[]).includes(cur)) {
    throw new HttpsError('failed-precondition', 'Report already handled.', 'already_handled');
  }
  if (cur === 'in_review' && c.handledBy && c.handledBy !== c.actor && !c.actorIsSuper) {
    throw new HttpsError('failed-precondition', 'Report is being reviewed by another moderator.', 'claimed');
  }
}
