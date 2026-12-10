import { Timestamp, DocumentSnapshot } from 'firebase-admin/firestore';
import { onSchedule } from 'firebase-functions/v2/scheduler';
import * as logger from 'firebase-functions/logger';
import { db, REGION } from './common';
import { countedLikes, RawLike } from './likeIntegrityLogic';
import { EXPLORE, ExploreCandidate, buildExploreOrder, likeCountsInWindow, likedIdsMissingFrom } from './exploreLogic';

/** How many of the newest approved experiences are candidates besides the liked ones (they cover the reserved fresh slots and the fill). */
const NEWEST_CANDIDATES = 300;
/** Safety cap on likes read in one run (30 days of likes; far above the expected volume). */
const MAX_LIKES = 50_000;

function ms(v: unknown): number | undefined {
  return v && typeof (v as Timestamp).toMillis === 'function' ? (v as Timestamp).toMillis() : undefined;
}

function toCandidate(d: DocumentSnapshot): ExploreCandidate | undefined {
  if (!d.exists) return undefined;
  const photos = d.get('photos');
  return {
    id: d.id,
    status: String(d.get('status') ?? ''),
    createdAtMillis: ms(d.get('createdAt')) ?? 0,
    photoCount: Array.isArray(photos) ? photos.filter((p) => typeof p === 'string' && p.trim() !== '').length : 0,
    textLength: String(d.get('text') ?? '').trim().length,
  };
}

async function getAllById(col: string, ids: string[]): Promise<DocumentSnapshot[]> {
  const out: DocumentSnapshot[] = [];
  for (let i = 0; i < ids.length; i += 300) out.push(...(await db.getAll(...ids.slice(i, i + 300).map((id) => db.collection(col).doc(id)))));
  return out;
}

/**
 * edit.md §5.5: recomputes the Explore order and stores it in `explore/top` (read by the apps; ranking is cached, not computed per request).
 * Likes are counted by their own date (`likes.createdAt`, last 30 days) and only when they pass the integrity rules of §6.
 */
export async function computeExplore(now: number): Promise<{ ids: string[]; likes: number; counted: number }> {
  const likeDocs: RawLike[] = [];
  const snap = await db.collection('likes').where('createdAt', '>=', Timestamp.fromMillis(now - EXPLORE.likeWindowMs)).limit(MAX_LIKES).get();
  for (const d of snap.docs) {
    const at = ms(d.get('createdAt'));
    const userId = d.get('userId');
    const experienceId = d.get('experienceId');
    if (at === undefined || typeof userId !== 'string' || typeof experienceId !== 'string') continue;
    likeDocs.push({ userId, experienceId, createdAtMillis: at });
  }

  const newest = await db.collection('experiences').where('status', '==', 'approved').orderBy('createdAt', 'desc').limit(NEWEST_CANDIDATES).get();
  const candidates = new Map<string, ExploreCandidate>();
  const authors = new Map<string, string>();
  for (const d of newest.docs) {
    const c = toCandidate(d);
    if (c) { candidates.set(c.id, c); authors.set(c.id, String(d.get('userId') ?? '')); }
  }
  // Liked experiences outside the newest ones (the plan has no age limit): read by id.
  const likedIds = [...new Set(likeDocs.map((l) => l.experienceId))].filter((id) => !candidates.has(id));
  for (const d of await getAllById('experiences', likedIds)) {
    const c = toCandidate(d);
    if (c) { candidates.set(c.id, c); authors.set(c.id, String(d.get('userId') ?? '')); }
  }
  const ages = new Map<string, number>();
  for (const d of await getAllById('users', [...new Set(likeDocs.map((l) => l.userId))])) {
    const t = ms(d.get('createdAt'));
    if (t !== undefined) ages.set(d.id, t);
  }
  const counted = countedLikes(likeDocs, { authorOf: (e) => authors.get(e), accountCreatedAtMillis: (u) => ages.get(u) });
  const counts = likeCountsInWindow(counted, now);
  void likedIdsMissingFrom; // exported for tests; the read above already covers the missing ids
  const ids = buildExploreOrder([...candidates.values()], counts, now);
  await db.doc('explore/top').set({ ids, computedAt: Timestamp.fromMillis(now), refreshMinutes: EXPLORE.refreshMinutes, count: ids.length });
  return { ids, likes: likeDocs.length, counted: counted.length };
}

export const refreshExplore = onSchedule(
  { schedule: `every ${EXPLORE.refreshMinutes} minutes`, region: REGION, timeoutSeconds: 300, memory: '512MiB' },
  async () => {
    const r = await computeExplore(Date.now());
    logger.info('explore refreshed', { items: r.ids.length, likes: r.likes, counted: r.counted });
  },
);
