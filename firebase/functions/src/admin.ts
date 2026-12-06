import { getAuth, UserRecord } from 'firebase-admin/auth';
import { FieldValue } from 'firebase-admin/firestore';
import { onCall, HttpsError } from 'firebase-functions/v2/https';
import { FieldPath, QueryDocumentSnapshot } from 'firebase-admin/firestore';
import { ALL_PERMS, ROLE_PRESETS, db, callOpts, isSuper, requirePerm, requireSuper, str, writeAudit, writeAuditTx } from './common';
import { isKnownRole, staffSignInRow, summarizeStaffSignIn } from './staff';
import { checkModerationDecision, parseStamp } from './moderation';
import { checkReportRelease, checkReportTransition } from './reports';

const opts = callOpts;

/** Super Admin only: grant/modify a staff role. Super Admin itself is only created by the bootstrap script. */
export const setAdminRole = onCall(opts, async (req) => {
  const actor = await requireSuper(req);
  const uid = str(req.data?.uid, 'uid');
  const role = str(req.data?.role, 'role', 40);
  if (!isKnownRole(ROLE_PRESETS, role)) throw new HttpsError('invalid-argument', 'Unknown role.');
  const requested: unknown = req.data?.perms;
  const perms = Array.isArray(requested) ? (requested as string[]) : ROLE_PRESETS[role];
  if (!perms.every((p) => (ALL_PERMS as readonly string[]).includes(p) && p !== 'admins.manage')) {
    throw new HttpsError('invalid-argument', 'Invalid permission.');
  }
  const auth = getAuth();
  const target = await auth.getUser(uid);
  if (target.customClaims?.superAdmin === true) throw new HttpsError('failed-precondition', 'Cannot modify a Super Admin.');
  await auth.setCustomUserClaims(uid, { admin: true, superAdmin: false, role, perms });
  await db.doc(`admin_users/${uid}`).set({ role, perms, updatedAt: FieldValue.serverTimestamp(), updatedBy: actor }, { merge: true });
  await auth.revokeRefreshTokens(uid); // the person signs in again and gets the new claims; the live record already applies on the server
  await writeAudit({ actorId: actor, action: 'set_admin_role', collection: 'admin_users', docId: uid, after: { role, perms } });
  return { ok: true };
});

/** Super Admin only: find an account by e-mail so a role can be granted to it from the app (uid is what setAdminRole needs). */
export const lookupUserByEmail = onCall(opts, async (req) => {
  await requireSuper(req);
  const email = str(req.data?.email, 'email', 200).trim().toLowerCase();
  let user: UserRecord;
  try {
    user = await getAuth().getUserByEmail(email);
  } catch {
    throw new HttpsError('not-found', 'No account with this e-mail.');
  }
  const profile = await db.doc(`users/${user.uid}`).get();
  return {
    uid: user.uid,
    email: user.email ?? email,
    displayName: (profile.get('displayName') as string | undefined) ?? '',
    admin: user.customClaims?.admin === true,
    superAdmin: user.customClaims?.superAdmin === true,
    role: (user.customClaims?.role as string | undefined) ?? null,
  };
});

/**
 * T12, Super Admin only: which staff accounts can sign in with Google. Run it before turning `STAFF_GOOGLE_ONLY` on
 * (a staff account without Google linked would be locked out of every staff callable, Super Admin included).
 * Read-only; costs one Firestore read per staff record and one Auth lookup per 100 accounts.
 */
export const auditStaffSignIn = onCall(opts, async (req) => {
  await requireSuper(req);
  const snap = await db.collection('admin_users').limit(500).get();
  const auth = getAuth();
  const users = new Map<string, UserRecord>();
  const ids = snap.docs.map((d) => d.id);
  for (let i = 0; i < ids.length; i += 100) {
    const res = await auth.getUsers(ids.slice(i, i + 100).map((uid) => ({ uid })));
    res.users.forEach((u) => users.set(u.uid, u));
  }
  const rows = snap.docs.map((d) => staffSignInRow(d.id, d.get('role'), users.get(d.id)));
  return summarizeStaffSignIn(rows, process.env.STAFF_GOOGLE_ONLY === 'true');
});

export const removeAdminRole = onCall(opts, async (req) => {
  const actor = await requireSuper(req);
  const uid = str(req.data?.uid, 'uid');
  const auth = getAuth();
  const target = await auth.getUser(uid);
  if (target.customClaims?.superAdmin === true) throw new HttpsError('failed-precondition', 'Cannot modify a Super Admin.');
  await auth.setCustomUserClaims(uid, { admin: false, superAdmin: false, role: null, perms: [] });
  await db.doc(`admin_users/${uid}`).delete(); // from here every staff callable rejects this account immediately (live check)
  await auth.revokeRefreshTokens(uid); // and no new token can be minted; the existing one only lives out its hour for direct reads
  await writeAudit({ actorId: actor, action: 'remove_admin_role', collection: 'admin_users', docId: uid });
  return { ok: true };
});

/** Hides every document of [col] written by [uid] (batched, paginated); returns how many were changed. */
async function hideUserDocs(col: string, uid: string, patch: Record<string, unknown>): Promise<number> {
  let last: QueryDocumentSnapshot | undefined;
  let changed = 0;
  for (;;) {
    let q = db.collection(col).where('userId', '==', uid).orderBy(FieldPath.documentId()).limit(400);
    if (last) q = q.startAfter(last);
    const snap = await q.get();
    if (snap.empty) return changed;
    const batch = db.batch();
    for (const d of snap.docs) {
      if (d.get('status') === 'hidden') continue;
      batch.update(d.ref, patch);
      changed++;
    }
    await batch.commit();
    last = snap.docs[snap.docs.length - 1];
  }
}

export const banUser = onCall(opts, async (req) => {
  const actor = await requirePerm(req, 'users.ban');
  const uid = str(req.data?.uid, 'uid');
  const banned = req.data?.banned === true;
  const hideContent = banned && req.data?.hideContent === true; // explicit choice: banning alone keeps published content visible
  const reason = str(req.data?.reason, 'reason', 300, false);
  const auth = getAuth();
  const target = await auth.getUser(uid);
  if (target.customClaims?.admin === true) throw new HttpsError('failed-precondition', 'Cannot ban staff; remove the role first.');
  await auth.updateUser(uid, { disabled: banned });
  if (banned) await auth.revokeRefreshTokens(uid);
  // The rules refuse every write from an account whose users/{uid}.status is not 'active', even with a token minted before the ban.
  await db.doc(`users/${uid}`).set({ status: banned ? 'banned' : 'active' }, { merge: true });
  let hidden: { experiences: number; comments: number } | null = null;
  if (hideContent) {
    const experiences = await hideUserDocs('experiences', uid, {
      status: 'hidden', rejectReason: 'user_banned', moderatedBy: actor, moderatedAt: FieldValue.serverTimestamp(),
    });
    const comments = await hideUserDocs('comments', uid, { status: 'hidden' });
    hidden = { experiences, comments };
  }
  await writeAudit({
    actorId: actor, action: banned ? 'ban_user' : 'unban_user', collection: 'users', docId: uid, note: reason,
    after: { status: banned ? 'banned' : 'active', hiddenContent: hidden },
  });
  return { ok: true };
});

export const moderateExperience = onCall(opts, async (req) => {
  const actor = await requirePerm(req, 'experiences.moderate');
  const id = str(req.data?.experienceId, 'experienceId');
  const decision = str(req.data?.decision, 'decision', 20);
  if (!['approved', 'rejected', 'hidden'].includes(decision)) throw new HttpsError('invalid-argument', 'Bad decision.');
  const reason = str(req.data?.reason, 'reason', 300, decision !== 'approved');
  // The version (updatedAt) the moderator was looking at; only the author's edits change it.
  const expected = parseStamp(req.data?.expectedUpdatedAt);
  const ref = db.doc(`experiences/${id}`);
  // One transaction: the checks, the status change and the audit record commit together or not at all.
  await db.runTransaction(async (t) => {
    const snap = await t.get(ref);
    if (!snap.exists) throw new HttpsError('not-found', 'Experience not found.');
    const stamp = snap.get('updatedAt') as { seconds: number; nanoseconds: number } | undefined;
    checkModerationDecision({
      actor,
      ownerId: snap.get('userId') as string | undefined,
      current: { seconds: stamp?.seconds ?? 0, nanos: stamp?.nanoseconds ?? 0 },
      expected,
    });
    t.update(ref, {
      status: decision, rejectReason: decision === 'approved' ? FieldValue.delete() : reason,
      moderatedBy: actor, moderatedAt: FieldValue.serverTimestamp(),
    });
    writeAuditTx(t, {
      actorId: actor, action: `experience_${decision}`, collection: 'experiences', docId: id, note: reason,
      before: { status: snap.get('status') ?? null }, after: { status: decision },
    });
  });
  return { ok: true };
});

export const resolveReport = onCall(opts, async (req) => {
  const actor = await requirePerm(req, 'reports.manage');
  const id = str(req.data?.reportId, 'reportId');
  const status = str(req.data?.status, 'status', 20);
  if (!['in_review', 'resolved', 'rejected'].includes(status)) throw new HttpsError('invalid-argument', 'Bad status.');
  const note = str(req.data?.note, 'note', 500, false);
  const ref = db.doc(`reports/${id}`);
  // One transaction (N-04): the report is handled once; a report in review by another moderator is refused; the audit
  // record commits with the decision.
  await db.runTransaction(async (t) => {
    const snap = await t.get(ref);
    if (!snap.exists) throw new HttpsError('not-found', 'Report not found.');
    checkReportTransition({
      current: snap.get('status') as string | undefined,
      handledBy: snap.get('handledBy') as string | undefined,
      actor, next: status, actorIsSuper: isSuper(req),
    });
    t.update(ref, {
      status, handledBy: actor, handledAt: FieldValue.serverTimestamp(),
      ...(status === 'in_review' ? {} : { note }),
    });
    writeAuditTx(t, {
      actorId: actor, action: `report_${status}`, collection: 'reports', docId: id, note,
      before: { status: snap.get('status') ?? null, handledBy: snap.get('handledBy') ?? null }, after: { status, handledBy: actor },
    });
  });
  return { ok: true };
});

/**
 * T08: «إلغاء الاستلام». The holder of a report in review (or a Super Admin) gives it back to the queue: the status
 * returns to `new` and `handledBy`/`handledAt` are cleared so any moderator can take it. The audit record commits
 * with the change and keeps who held it before.
 */
export const releaseReport = onCall(opts, async (req) => {
  const actor = await requirePerm(req, 'reports.manage');
  const id = str(req.data?.reportId, 'reportId');
  const ref = db.doc(`reports/${id}`);
  await db.runTransaction(async (t) => {
    const snap = await t.get(ref);
    if (!snap.exists) throw new HttpsError('not-found', 'Report not found.');
    checkReportRelease({
      current: snap.get('status') as string | undefined,
      handledBy: snap.get('handledBy') as string | undefined,
      actor, actorIsSuper: isSuper(req),
    });
    t.update(ref, { status: 'new', handledBy: FieldValue.delete(), handledAt: FieldValue.delete() });
    writeAuditTx(t, {
      actorId: actor, action: 'report_released', collection: 'reports', docId: id,
      before: { status: snap.get('status') ?? null, handledBy: snap.get('handledBy') ?? null }, after: { status: 'new', handledBy: null },
    });
  });
  return { ok: true };
});
