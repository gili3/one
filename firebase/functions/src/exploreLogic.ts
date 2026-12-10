// edit.md §5: the order of the Explore feed. Pure, no Firebase imports, tested without an emulator.
// Ranking = likes of the last 30 days (each like counted at its own date, suspicious ones excluded, see likeIntegrityLogic.ts),
// ties and zero-like experiences by newest; one slot in five is reserved for an experience of the last 48 hours.

/** Constants of the plan (edit.md §5.1, §5.2, §5.5). Change here only; the tests read them from this object. */
export const EXPLORE = {
  /** Only likes younger than this count towards the ranking. */
  likeWindowMs: 30 * 24 * 60 * 60 * 1000,
  /** An experience published inside this window can take a reserved slot. */
  freshWindowMs: 48 * 60 * 60 * 1000,
  /** One position in every `reserveEvery` is reserved for a fresh experience (positions 5, 10, 15 ... counted from 1). */
  reserveEvery: 5,
  /** The ranking is recomputed this often (and stored), clients read the stored one. */
  refreshMinutes: 10,
  /** Length cap of the stored order. */
  maxItems: 400,
  /** edit.md §12-2: enough content = a photo, or a text of at least this many characters. */
  minTextChars: 20,
} as const;

export interface ExploreCandidate {
  id: string;
  status: string;
  createdAtMillis: number;
  photoCount: number;
  textLength: number;
}

/** Public-visibility rules (edit.md §5.2, §5.4): approved (not pending, rejected, hidden or deleted) and with enough content. */
export function isExploreEligible(e: ExploreCandidate): boolean {
  return e.status === 'approved' && (e.photoCount > 0 || e.textLength >= EXPLORE.minTextChars);
}

/** Newest first, ties by id descending: the one total order used everywhere here. */
function byNewest(a: ExploreCandidate, b: ExploreCandidate): number {
  return b.createdAtMillis - a.createdAtMillis || (a.id < b.id ? 1 : a.id > b.id ? -1 : 0);
}

/**
 * Likes per experience inside the window. [likes] are the likes that already passed the integrity check; a like older than the window
 * (or from the future) is not counted. Removing a like removes its document, so an unliked experience simply has one fewer.
 */
export function likeCountsInWindow(likes: { experienceId: string; createdAtMillis: number }[], now: number): Map<string, number> {
  const out = new Map<string, number>();
  for (const l of likes) {
    if (l.createdAtMillis > now || now - l.createdAtMillis > EXPLORE.likeWindowMs) continue;
    out.set(l.experienceId, (out.get(l.experienceId) ?? 0) + 1);
  }
  return out;
}

/**
 * «الأكثر إعجاباً»: eligible experiences by window likes, then newest. There is no minimum and no age limit: an old experience that is still
 * collecting likes ranks, and when few experiences have likes the rest follows newest first (so the list is never empty, edit.md §5.3).
 */
export function rankTop(all: ExploreCandidate[], counts: Map<string, number>): ExploreCandidate[] {
  return all.filter(isExploreEligible).sort((a, b) => (counts.get(b.id) ?? 0) - (counts.get(a.id) ?? 0) || byNewest(a, b));
}

/**
 * Puts the freshest experiences into the reserved positions (every [EXPLORE.reserveEvery]-th, from 1). A fresh experience is one
 * published in the last 48 hours that passes the same eligibility rules. No fresh one left = the slot goes to the next ranked item, so
 * nothing is forced. Each experience appears once.
 */
export function withReservedFresh(ranked: ExploreCandidate[], now: number): ExploreCandidate[] {
  const fresh = ranked.filter((e) => now - e.createdAtMillis <= EXPLORE.freshWindowMs && e.createdAtMillis <= now).sort(byNewest);
  const used = new Set<string>();
  const out: ExploreCandidate[] = [];
  let r = 0;
  let f = 0;
  while (out.length < ranked.length) {
    const reserved = (out.length + 1) % EXPLORE.reserveEvery === 0;
    let pick: ExploreCandidate | undefined;
    if (reserved) {
      while (f < fresh.length && used.has(fresh[f].id)) f++;
      if (f < fresh.length) pick = fresh[f];
    }
    if (!pick) {
      while (r < ranked.length && used.has(ranked[r].id)) r++;
      if (r >= ranked.length) break;
      pick = ranked[r];
    }
    used.add(pick.id);
    out.push(pick);
  }
  return out;
}

/** The stored order of the «top» feed: ranking, reserved fresh slots, capped. */
export function buildExploreOrder(all: ExploreCandidate[], counts: Map<string, number>, now: number): string[] {
  return withReservedFresh(rankTop(all, counts), now).slice(0, EXPLORE.maxItems).map((e) => e.id);
}

/** Ids of the experiences the likes point at that are not already candidates (they are read separately by id). */
export function likedIdsMissingFrom(counts: Map<string, number>, known: Set<string>): string[] {
  return [...counts.keys()].filter((id) => !known.has(id));
}
