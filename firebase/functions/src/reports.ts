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

export interface ReportRelease {
  /** Status stored on the report (missing = new). */
  current: string | undefined;
  /** Who took the report (`handledBy`). */
  handledBy: string | undefined;
  actor: string;
  actorIsSuper: boolean;
}

/**
 * T08: giving a report back to the queue. Only a report in review can be released (`not_in_review`; a closed one
 * is `already_handled`), and only by the moderator who holds it or by a Super Admin (`claimed` for anyone else).
 * A report in review with nobody recorded is not locked, so any moderator may release it.
 */
export function checkReportRelease(c: ReportRelease): void {
  const cur = c.current ?? 'new';
  if ((REPORT_FINAL as readonly string[]).includes(cur)) {
    throw new HttpsError('failed-precondition', 'Report already handled.', 'already_handled');
  }
  if (cur !== 'in_review') {
    throw new HttpsError('failed-precondition', 'Report is not in review.', 'not_in_review');
  }
  if (c.handledBy && c.handledBy !== c.actor && !c.actorIsSuper) {
    throw new HttpsError('failed-precondition', 'Report is being reviewed by another moderator.', 'claimed');
  }
}
