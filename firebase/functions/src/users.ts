import { getAuth, UserRecord } from 'firebase-admin/auth';
import { FieldPath, Query, Timestamp } from 'firebase-admin/firestore';
import { onCall, HttpsError } from 'firebase-functions/v2/https';
import { callOpts, db, requirePerm } from './common';
import {
  USERS_PAGE_SIZE, USER_HISTORY_LIMIT, historyEntry, nextCursor, parseUid, parseUsersQuery, userCounts, userRow, UserRow,
} from './usersLogic';

const opts = callOpts;

/** Auth records of [uids] (100 per lookup); a uid without an Auth account is simply absent from the map. */
async function authOf(uids: string[]): Promise<Map<string, UserRecord>> {
  const out = new Map<string, UserRecord>();
  const auth = getAuth();
  for (let i = 0; i < uids.length; i += 100) {
    const res = await auth.getUsers(uids.slice(i, i + 100).map((uid) => ({ uid })));
    res.users.forEach((u) => out.set(u.uid, u));
  }
  return out;
}

/**
 * T27, staff with `users.ban`: the people of the app, newest first (30 per page, cursor = exact position), optionally only the
 * banned ones, or one account by e-mail. E-mail addresses live in Auth only, so they are added here and never stored in Firestore.
 * Cost: one Firestore read per user listed (+ one Auth lookup per 100); the banned filter uses the index status + createdAt.
 */
export const listUsers = onCall(opts, async (req) => {
  await requirePerm(req, 'users.ban');
  const q = parseUsersQuery(req.data);
  if (q === null) throw new HttpsError('invalid-argument', 'Bad request.');

  if (q.email !== null) {
    let user: UserRecord;
    try {
      user = await getAuth().getUserByEmail(q.email);
    } catch {
      return { rows: [] as UserRow[], cursor: null }; // no such account: an empty result, not an error
    }
    const profile = await db.doc(`users/${user.uid}`).get();
    return { rows: [userRow(user.uid, profile.data(), user)], cursor: null };
  }

  let query: Query = db.collection('users');
  if (q.filter === 'banned') query = query.where('status', '==', 'banned');
  query = query.orderBy('createdAt', 'desc').orderBy(FieldPath.documentId(), 'desc');
  if (q.cursor) query = query.startAfter(new Timestamp(q.cursor.seconds, q.cursor.nanos), q.cursor.uid);
  const snap = await query.limit(USERS_PAGE_SIZE).get();

  const accounts = await authOf(snap.docs.map((d) => d.id));
  const rows = snap.docs.map((d) => userRow(d.id, d.data(), accounts.get(d.id)));
  const positions = snap.docs.map((d) => {
    const t = d.get('createdAt') as Timestamp;
    return { seconds: t.seconds, nanos: t.nanoseconds, uid: d.id };
  });
  return { rows, cursor: nextCursor(positions, USERS_PAGE_SIZE) };
});

/**
 * T27, staff with `users.ban`: one account in detail: the row, what they wrote (experiences, comments; hidden ones counted
 * apart) and the last staff actions on the account (bans and role changes) from the audit log (index collection + docId + createdAt).
 */
export const getUserDetail = onCall(opts, async (req) => {
  await requirePerm(req, 'users.ban');
  const uid = parseUid(req.data?.uid);
  if (uid === null) throw new HttpsError('invalid-argument', 'uid is invalid.');

  const [profile, accounts] = await Promise.all([db.doc(`users/${uid}`).get(), authOf([uid])]);
  const account = accounts.get(uid);
  if (!profile.exists && !account) throw new HttpsError('not-found', 'User not found.');

  const count = async (col: string, hidden: boolean): Promise<number> => {
    let q: Query = db.collection(col).where('userId', '==', uid);
    if (hidden) q = q.where('status', '==', 'hidden');
    return (await q.count().get()).data().count;
  };
  const [experiences, hiddenExperiences, comments, hiddenComments, audit] = await Promise.all([
    count('experiences', false), count('experiences', true), count('comments', false), count('comments', true),
    db.collection('audit_logs').where('collection', '==', 'users').where('docId', '==', uid)
      .orderBy('createdAt', 'desc').limit(USER_HISTORY_LIMIT).get(),
  ]);

  return {
    user: userRow(uid, profile.data(), account),
    counts: userCounts({ experiences, hiddenExperiences, comments, hiddenComments }),
    history: audit.docs.map((d) => historyEntry(d.data())),
  };
});
