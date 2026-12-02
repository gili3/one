import { getAuth, UserRecord } from 'firebase-admin/auth';
import { FieldValue } from 'firebase-admin/firestore';
import { onCall, HttpsError } from 'firebase-functions/v2/https';
import { ALL_PERMS, ROLE_PRESETS, db, isSuper, REGION, requirePerm, str, writeAudit } from './common';

const opts = { region: REGION };

/** Super Admin only: grant/modify a staff role. Super Admin itself is only created by the bootstrap script. */
export const setAdminRole = onCall(opts, async (req) => {
  if (!isSuper(req)) throw new HttpsError('permission-denied', 'Super Admin only.');
  const actor = req.auth!.uid;
  const uid = str(req.data?.uid, 'uid');
  const role = str(req.data?.role, 'role', 40);
  if (!(role in ROLE_PRESETS)) throw new HttpsError('invalid-argument', 'Unknown role.');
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
  await writeAudit({ actorId: actor, action: 'set_admin_role', collection: 'admin_users', docId: uid, after: { role, perms } });
  return { ok: true };
});

/** Super Admin only: find an account by e-mail so a role can be granted to it from the app (uid is what setAdminRole needs). */
export const lookupUserByEmail = onCall(opts, async (req) => {
  if (!isSuper(req)) throw new HttpsError('permission-denied', 'Super Admin only.');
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

export const removeAdminRole = onCall(opts, async (req) => {
  if (!isSuper(req)) throw new HttpsError('permission-denied', 'Super Admin only.');
  const uid = str(req.data?.uid, 'uid');
  const auth = getAuth();
  const target = await auth.getUser(uid);
  if (target.customClaims?.superAdmin === true) throw new HttpsError('failed-precondition', 'Cannot modify a Super Admin.');
  await auth.setCustomUserClaims(uid, { admin: false, superAdmin: false, role: null, perms: [] });
  await db.doc(`admin_users/${uid}`).delete();
  await writeAudit({ actorId: req.auth!.uid, action: 'remove_admin_role', collection: 'admin_users', docId: uid });
  return { ok: true };
});

export const banUser = onCall(opts, async (req) => {
  const actor = requirePerm(req, 'users.ban');
  const uid = str(req.data?.uid, 'uid');
  const banned = req.data?.banned === true;
  const reason = str(req.data?.reason, 'reason', 300, false);
  const auth = getAuth();
  const target = await auth.getUser(uid);
  if (target.customClaims?.admin === true) throw new HttpsError('failed-precondition', 'Cannot ban staff; remove the role first.');
  await auth.updateUser(uid, { disabled: banned });
  if (banned) await auth.revokeRefreshTokens(uid);
  await db.doc(`users/${uid}`).set({ status: banned ? 'banned' : 'active' }, { merge: true });
  await writeAudit({ actorId: actor, action: banned ? 'ban_user' : 'unban_user', collection: 'users', docId: uid, note: reason });
  return { ok: true };
});

export const moderateExperience = onCall(opts, async (req) => {
  const actor = requirePerm(req, 'experiences.moderate');
  const id = str(req.data?.experienceId, 'experienceId');
  const decision = str(req.data?.decision, 'decision', 20);
  if (!['approved', 'rejected', 'hidden'].includes(decision)) throw new HttpsError('invalid-argument', 'Bad decision.');
  const reason = str(req.data?.reason, 'reason', 300, decision !== 'approved');
  const ref = db.doc(`experiences/${id}`);
  const snap = await ref.get();
  if (!snap.exists) throw new HttpsError('not-found', 'Experience not found.');
  await ref.update({
    status: decision, rejectReason: decision === 'approved' ? FieldValue.delete() : reason,
    moderatedBy: actor, moderatedAt: FieldValue.serverTimestamp(),
  });
  await writeAudit({ actorId: actor, action: `experience_${decision}`, collection: 'experiences', docId: id, note: reason });
  return { ok: true };
});

export const resolveReport = onCall(opts, async (req) => {
  const actor = requirePerm(req, 'reports.manage');
  const id = str(req.data?.reportId, 'reportId');
  const status = str(req.data?.status, 'status', 20);
  if (!['in_review', 'resolved', 'rejected'].includes(status)) throw new HttpsError('invalid-argument', 'Bad status.');
  const note = str(req.data?.note, 'note', 500, false);
  const ref = db.doc(`reports/${id}`);
  if (!(await ref.get()).exists) throw new HttpsError('not-found', 'Report not found.');
  await ref.update({ status, note, handledBy: actor, handledAt: FieldValue.serverTimestamp() });
  await writeAudit({ actorId: actor, action: `report_${status}`, collection: 'reports', docId: id, note });
  return { ok: true };
});
