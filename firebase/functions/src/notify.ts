import { onDocumentCreated, onDocumentUpdated, onDocumentWritten } from 'firebase-functions/v2/firestore';
import { getMessaging } from 'firebase-admin/messaging';
import { FieldValue, Timestamp } from 'firebase-admin/firestore';
import { onSchedule } from 'firebase-functions/v2/scheduler';
import { logger } from 'firebase-functions/v2';
import { db, REGION } from './common';
import { Notice, REMINDER_MAX_LEAD_MS, commentNotice, eventNotice, eventReminderNotice, experienceNotice, reminderDue, scheduledDue, wantsNotice } from './notifyLogic';

const MAX_DEVICES = 20; // a user never needs more; extra stale tokens are ignored (and removed when FCM reports them dead)
const DEAD = new Set(['messaging/registration-token-not-registered', 'messaging/invalid-registration-token']);

/** Sends [n] to every device of its user (when the user did not switch the category off) or to its topic. Never throws: a failed push must not fail or retry the trigger. */
async function deliver(n: Notice | null): Promise<void> {
  if (!n) return;
  try {
    const android = { priority: 'high' as const };
    if (n.topic) {
      await getMessaging().send({ topic: n.topic, data: n.data, android });
      return;
    }
    if (!n.uid) return;
    const prefs = await db.doc(`users/${n.uid}/prefs/notifications`).get();
    if (!wantsNotice(prefs.data(), n.category)) return;
    const devices = await db.collection(`users/${n.uid}/devices`).limit(MAX_DEVICES).get();
    if (devices.empty) return;
    const tokens = devices.docs.map((d) => d.get('token') as string);
    const res = await getMessaging().sendEachForMulticast({ tokens, data: n.data, android });
    await Promise.all(res.responses.map(async (r, i) => {
      if (!r.success && r.error && DEAD.has(r.error.code)) await devices.docs[i].ref.delete();
    }));
  } catch (e) {
    logger.error('notification failed', { kind: n.kind, error: String(e) });
  }
}

export const onExperienceReviewed = onDocumentUpdated({ document: 'experiences/{id}', region: REGION }, async (event) =>
  deliver(experienceNotice(event.data?.before.data(), event.data?.after.data(), event.params.id)));

export const onCommentNotify = onDocumentCreated({ document: 'comments/{id}', region: REGION }, async (event) => {
  const comment = event.data?.data();
  const expId = comment?.experienceId as string | undefined;
  if (!comment || !expId) return;
  const exp = await db.doc(`experiences/${expId}`).get();
  await deliver(commentNotice(comment, exp.data(), event.params.id));
});

export const onEventNotify = onDocumentWritten({ document: 'events/{id}', region: REGION }, async (event) =>
  deliver(eventNotice(event.data?.before.data(), event.data?.after.data(), event.params.id)));

const REMINDER_BATCH = 20; // recipients notified in parallel
const REMINDER_MAX_RECIPIENTS = 5000; // one event never fans out further than this in one run

/**
 * T28-3: every 15 minutes, tells the users who saved an event or marked interest in it that it starts within the hour.
 * The event is claimed in a transaction (`reminderSentAt`) before anything is sent, so a retry or an overlapping run cannot remind twice;
 * the cost is that a failed send is not repeated. Respects each user's «events» switch (`deliver`). An event moved to a later time after
 * its reminder keeps that single reminder. Reads only by the automatic `startsAt` index and filters the rest here.
 */
export const sendEventReminders = onSchedule({ schedule: 'every 15 minutes', region: REGION, timeoutSeconds: 300 }, async () => {
  const now = Date.now();
  const soon = await db.collection('events')
    .where('startsAt', '>=', Timestamp.fromMillis(now))
    .where('startsAt', '<=', Timestamp.fromMillis(now + REMINDER_MAX_LEAD_MS))
    .get();
  for (const doc of soon.docs) {
    const startsAt = (doc.get('startsAt') as Timestamp).toMillis();
    if (!reminderDue(doc.data(), startsAt, now)) continue;
    const claimed = await db.runTransaction(async (t) => {
      const fresh = await t.get(doc.ref);
      if (!fresh.exists || !reminderDue(fresh.data(), startsAt, now)) return false;
      t.update(doc.ref, { reminderSentAt: FieldValue.serverTimestamp() });
      return true;
    });
    if (!claimed) continue;
    const [saved, interested] = await Promise.all([
      db.collectionGroup('savedEvents').where('eventId', '==', doc.id).limit(REMINDER_MAX_RECIPIENTS).get(),
      db.collectionGroup('interestedEvents').where('eventId', '==', doc.id).limit(REMINDER_MAX_RECIPIENTS).get(),
    ]);
    const uids = new Set<string>();
    for (const d of [...saved.docs, ...interested.docs]) { const uid = d.ref.parent.parent?.id; if (uid) uids.add(uid); }
    const list = [...uids].slice(0, REMINDER_MAX_RECIPIENTS);
    for (let i = 0; i < list.length; i += REMINDER_BATCH) {
      await Promise.all(list.slice(i, i + REMINDER_BATCH).map((uid) => deliver(eventReminderNotice(doc.data(), doc.id, uid))));
    }
    logger.info('event reminder sent', { eventId: doc.id, recipients: list.length });
  }
});

/**
 * T28-4: every 5 minutes publishes the scheduled events whose `publishAt` has come. The flip happens in a transaction that re-checks the status,
 * so two overlapping runs cannot both publish; `onEventNotify` then announces the new event to its city (status changed to published).
 * The query filters `status == 'scheduled'` (composite index `events(status, publishAt)`): without it, events that were already published keep
 * their old `publishAt` and, after 100 of them, filled the whole page so no new scheduled event was ever reached.
 */
export const publishScheduledEvents = onSchedule({ schedule: 'every 5 minutes', region: REGION, timeoutSeconds: 120 }, async () => {
  const now = Date.now();
  const due = await db.collection('events').where('status', '==', 'scheduled').where('publishAt', '<=', Timestamp.fromMillis(now)).orderBy('publishAt').limit(100).get();
  for (const doc of due.docs) {
    const publishAt = (doc.get('publishAt') as Timestamp | undefined)?.toMillis() ?? NaN;
    const startsAt = (doc.get('startsAt') as Timestamp | undefined)?.toMillis() ?? NaN;
    if (!scheduledDue(doc.data(), publishAt, startsAt, now)) continue;
    const flipped = await db.runTransaction(async (t) => {
      const fresh = await t.get(doc.ref);
      if (!scheduledDue(fresh.data(), publishAt, startsAt, now)) return false;
      t.update(doc.ref, { status: 'published', updatedAt: FieldValue.serverTimestamp() });
      return true;
    });
    if (flipped) logger.info('scheduled event published', { eventId: doc.id });
  }
});
