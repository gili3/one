// T25: what to tell whom, as pure functions (no Firebase imports, so the node tests run them directly).
// Notices are data-only FCM messages: the app builds the visible notification from its own string resources.

export type NoticeKind = 'experience_approved' | 'experience_rejected' | 'comment_new' | 'event_new' | 'event_reminder';
/** The three switches of the user's notification settings (users/{uid}/prefs/notifications). */
export type NoticeCategory = 'experiences' | 'comments' | 'events';

export interface Notice {
  kind: NoticeKind;
  category: NoticeCategory;
  /** Direct notices go to every device of this user. */
  uid?: string;
  /** Topic notices (events) go to everyone subscribed to this FCM topic. */
  topic?: string;
  /** FCM data values must be strings. Direct notices carry the recipient's `uid` so the app can ignore one that reaches another account signed in on the same device. */
  data: Record<string, string>;
}

type Doc = Record<string, unknown> | undefined;
const str = (v: unknown, max = 100): string => (typeof v === 'string' ? v.slice(0, max) : '');
const TOPIC_PART_RE = /^[A-Za-z0-9_-]{1,100}$/;

/** FCM topic of the events of one city. The app subscribes to the same name (EVENTS_TOPIC_PREFIX in the Android code). */
export const EVENTS_TOPIC_PREFIX = 'events_';
export function eventsTopic(cityId: unknown): string | null {
  return typeof cityId === 'string' && TOPIC_PART_RE.test(cityId) ? EVENTS_TOPIC_PREFIX + cityId : null;
}

/** A pending experience that a moderator approved or rejected tells its author. Edits, hiding and republishing stay silent. */
export function experienceNotice(before: Doc, after: Doc, expId: string): Notice | null {
  if (!before || !after) return null;
  if (before.status !== 'pending' || (after.status !== 'approved' && after.status !== 'rejected')) return null;
  const uid = str(after.userId, 128);
  if (!uid) return null;
  return {
    kind: after.status === 'approved' ? 'experience_approved' : 'experience_rejected',
    category: 'experiences', uid,
    data: { type: after.status === 'approved' ? 'experience_approved' : 'experience_rejected', uid, placeId: str(after.placeId, 128), placeName: str(after.placeName), expId },
  };
}

/** A new visible comment tells the author of the experience, never about their own comment. The text is not put in the notice. */
export function commentNotice(comment: Doc, experience: Doc, commentId: string): Notice | null {
  if (!comment || !experience) return null;
  const owner = str(experience.userId, 128);
  if (!owner || owner === comment.userId || comment.status !== 'visible') return null;
  return {
    kind: 'comment_new', category: 'comments', uid: owner,
    data: { type: 'comment_new', uid: owner, expId: str(comment.experienceId, 200), placeId: str(experience.placeId, 128), placeName: str(experience.placeName), userName: str(comment.userName, 50), commentId },
  };
}

/** An event that becomes published (created published, or draft/cancelled -> published) tells its city's topic once; later edits stay silent. */
export function eventNotice(before: Doc, after: Doc, eventId: string): Notice | null {
  if (!after || after.status !== 'published' || before?.status === 'published') return null;
  const topic = eventsTopic(after.cityId);
  if (!topic) return null;
  return { kind: 'event_new', category: 'events', topic, data: { type: 'event_new', eventId, title: str(after.title, 120) } };
}

/** T28-3: a reminder goes out once, when the event is between these two distances from starting (the job runs every 15 minutes). */
export const REMINDER_MAX_LEAD_MS = 75 * 60_000;
export const REMINDER_MIN_LEAD_MS = 10 * 60_000;

/** Whether a published event that has not been reminded yet is due its reminder at [nowMs]. */
export function reminderDue(event: Doc, startsAtMs: number, nowMs: number): boolean {
  if (!event || event.status !== 'published' || event.reminderSentAt) return false;
  const lead = startsAtMs - nowMs;
  return Number.isFinite(lead) && lead >= REMINDER_MIN_LEAD_MS && lead <= REMINDER_MAX_LEAD_MS;
}

/** The reminder of one event for one user who saved it or marked interest. The recipient travels with it so the app can ignore it on another account. */
export function eventReminderNotice(event: Doc, eventId: string, uid: string): Notice | null {
  if (!event || !uid || event.status !== 'published') return null;
  return { kind: 'event_reminder', category: 'events', uid, data: { type: 'event_reminder', uid, eventId, title: str(event.title, 120) } };
}

/** T28-4: a scheduled event whose publish time has come (or passed) and that has not already started; one that already started is left for staff to handle. */
export function scheduledDue(event: Doc, publishAtMs: number, startsAtMs: number, nowMs: number): boolean {
  if (!event || event.status !== 'scheduled') return false;
  return Number.isFinite(publishAtMs) && Number.isFinite(startsAtMs) && publishAtMs <= nowMs && nowMs < startsAtMs;
}

/** Missing settings mean everything is on; only an explicit `false` switches a category off. */
export function wantsNotice(prefs: Doc, category: NoticeCategory): boolean {
  return prefs?.[category] !== false;
}
