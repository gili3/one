// edit.md §6 (anti-manipulation): which likes count towards the Explore ranking. Pure, no Firebase imports, so it is tested without an emulator.
// Uniqueness (one like per user per experience), the 60 / 10 min rate limit and the ban on liking your own experience are enforced by
// firestore.rules; this file adds the part rules cannot judge: suspicious likes are KEPT (the card counter still moves) but not COUNTED for ranking.

/** Thresholds of «suspicious» (edit.md §12-3). Change here only; the tests read them from this object. */
export const LIKE_INTEGRITY = {
  /** A like from an account younger than this at the moment of the like is not counted. */
  minAccountAgeMs: 24 * 60 * 60 * 1000,
  /** More than `burstMax` likes by one user inside `burstWindowMs` are a burst: none of the burst's likes is counted. */
  burstWindowMs: 60 * 1000,
  burstMax: 10,
} as const;

export interface RawLike { userId: string; experienceId: string; createdAtMillis: number }

export interface IntegrityContext {
  /** Author (userId) of each experience; a like by the author himself never counts. */
  authorOf: (experienceId: string) => string | undefined;
  /** Account creation time of a liker, or undefined when unknown (an unknown age is treated as old enough: never punish missing data). */
  accountCreatedAtMillis: (userId: string) => number | undefined;
}

/** Why a like does not count, or null when it counts. */
export type LikeVerdict = 'own' | 'new_account' | 'burst' | null;

/** Ids (`experienceId|userId`) of likes that belong to a burst: a sliding window over each user's likes, ordered by time. */
export function burstLikeKeys(likes: RawLike[], cfg = LIKE_INTEGRITY): Set<string> {
  const byUser = new Map<string, RawLike[]>();
  for (const l of likes) {
    const list = byUser.get(l.userId);
    if (list) list.push(l); else byUser.set(l.userId, [l]);
  }
  const out = new Set<string>();
  for (const list of byUser.values()) {
    list.sort((a, b) => a.createdAtMillis - b.createdAtMillis);
    let start = 0;
    for (let end = 0; end < list.length; end++) {
      while (list[end].createdAtMillis - list[start].createdAtMillis > cfg.burstWindowMs) start++;
      if (end - start + 1 > cfg.burstMax) for (let i = start; i <= end; i++) out.add(likeKey(list[i]));
    }
  }
  return out;
}

export const likeKey = (l: { experienceId: string; userId: string }): string => `${l.experienceId}|${l.userId}`;

/** Splits likes into the verdict of each one; `counted(...)` below is the convenient filter. */
export function judgeLikes(likes: RawLike[], ctx: IntegrityContext, cfg = LIKE_INTEGRITY): Map<string, LikeVerdict> {
  const bursts = burstLikeKeys(likes, cfg);
  const out = new Map<string, LikeVerdict>();
  for (const l of likes) {
    const key = likeKey(l);
    const created = ctx.accountCreatedAtMillis(l.userId);
    let v: LikeVerdict = null;
    if (ctx.authorOf(l.experienceId) === l.userId) v = 'own';
    else if (created !== undefined && l.createdAtMillis - created < cfg.minAccountAgeMs) v = 'new_account';
    else if (bursts.has(key)) v = 'burst';
    out.set(key, v);
  }
  return out;
}

/** The likes that count towards ranking. */
export function countedLikes(likes: RawLike[], ctx: IntegrityContext, cfg = LIKE_INTEGRITY): RawLike[] {
  const verdicts = judgeLikes(likes, ctx, cfg);
  return likes.filter((l) => verdicts.get(likeKey(l)) === null);
}
