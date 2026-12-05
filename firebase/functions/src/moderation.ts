import { HttpsError } from 'firebase-functions/v2/https';

/** Firestore Timestamp split in two integers (seconds + nanoseconds); a missing timestamp is {0, 0}. */
export interface Stamp { seconds: number; nanos: number }

/** Reads `{seconds, nanos}` sent by the client; anything else is rejected. */
export function parseStamp(v: unknown): Stamp {
  const o = v as Record<string, unknown> | null | undefined;
  if (!o || typeof o !== 'object'
      || !Number.isSafeInteger(o.seconds) || !Number.isSafeInteger(o.nanos)
      || (o.seconds as number) < 0 || (o.nanos as number) < 0 || (o.nanos as number) > 999_999_999) {
    throw new HttpsError('invalid-argument', 'expectedUpdatedAt is required.');
  }
  return { seconds: o.seconds as number, nanos: o.nanos as number };
}

/**
 * Pure checks for a moderation decision (no Firebase state, so they are unit-tested without the emulator):
 *  - staff can never decide on their own experience (details: 'self_review');
 *  - the decision is refused when the author edited the experience after the moderator opened it (details: 'stale'),
 *    so a moderator can never approve text they have not seen.
 */
export function checkModerationDecision(args: { actor: string; ownerId: string | undefined; current: Stamp; expected: Stamp }): void {
  if (args.ownerId !== undefined && args.ownerId === args.actor) {
    throw new HttpsError('permission-denied', 'You cannot moderate your own experience.', 'self_review');
  }
  if (args.current.seconds !== args.expected.seconds || args.current.nanos !== args.expected.nanos) {
    throw new HttpsError('aborted', 'The experience changed after you opened it; reload and review it again.', 'stale');
  }
}
