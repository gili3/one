import { test, before, after, beforeEach } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { doc, getDoc, getDocs, setDoc, updateDoc, deleteDoc, collection, query, where, serverTimestamp, Timestamp, deleteField, getCountFromServer } from 'firebase/firestore';

let env;
const PLACE = { name: 'مقهى النيل', categoryId: 'cafe', cityId: 'khartoum', lat: 15.5, lng: 32.5, geohash: 'sf4kz1',
  photos: [], status: 'active', ratingAvg: 0, ratingCount: 0, ratingDist: { 1: 0, 2: 0, 3: 0, 4: 0, 5: 0 } };

before(async () => {
  env = await initializeTestEnvironment({ projectId: 'demo-jarrabt', firestore: { rules: readFileSync('firestore.rules', 'utf8') } });
});
after(async () => { await env.cleanup(); });
beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, 'places/p1'), { ...PLACE, createdAt: Timestamp.now(), updatedAt: Timestamp.now(), lastModifiedBy: 'seed' });
    await setDoc(doc(db, 'places/p2'), { ...PLACE, status: 'archived' });
    await setDoc(doc(db, 'users/u1'), { displayName: 'سارة', status: 'active' });
    await setDoc(doc(db, 'users/u2'), { displayName: 'أحمد', status: 'active' });
    await setDoc(doc(db, 'experiences/p1_u2'), { userId: 'u2', placeId: 'p1', status: 'pending', rating: 4, text: 'جيد', photos: [], visitDate: Timestamp.now() });
    await setDoc(doc(db, 'placeSuggestions/s1'), { userId: 'u1', userName: 'سارة', name: 'مطعم الجزيرة', status: 'pending', createdAt: Timestamp.now() });
    await setDoc(doc(db, 'placeSuggestions/s2'), { userId: 'u2', userName: 'أحمد', name: 'مكتبة الشرق', status: 'pending', createdAt: Timestamp.now() });
    await setDoc(doc(db, 'users/u1/savedPlaces/p1'), { placeId: 'p1', createdAt: Timestamp.now() });
    await setDoc(doc(db, 'users/u1/groups/g1'), { name: 'سفر', createdAt: Timestamp.now(), updatedAt: Timestamp.now() });
    await setDoc(doc(db, 'events/evPub'), { title: 'مهرجان', cityId: 'khartoum', locationText: 'الخرطوم', startsAt: Timestamp.now(), status: 'published' });
    await setDoc(doc(db, 'events/evDraft'), { title: 'مسودة', cityId: 'khartoum', locationText: 'الخرطوم', startsAt: Timestamp.now(), status: 'draft' });
    await setDoc(doc(db, 'experiences/p1_u3'), { userId: 'u3', placeId: 'p1', status: 'approved', rating: 4, text: 'ممتاز', photos: [], visitDate: Timestamp.now() });
  });
});

const as = (uid, claims = {}) => env.authenticatedContext(uid, { email_verified: true, ...claims }).firestore();
const anon = () => env.unauthenticatedContext().firestore();
const staff = (perms) => as('staff1', { admin: true, perms });
const exp = (over = {}) => ({
  userId: 'u1', userName: 'سارة', placeId: 'p1', placeName: PLACE.name, lat: 15.5, lng: 32.5, geohash: 'sf4kz1',
  text: 'تجربة رائعة', photos: [], rating: 5, visitDate: Timestamp.now(), status: 'pending',
  likeCount: 0, commentCount: 0, createdAt: serverTimestamp(), updatedAt: serverTimestamp(), ...over });

const BUCKET = 'https://firebasestorage.googleapis.com/v0/b/demo-bucket/o/';
const expUrl = (uid, expId, name) => `${BUCKET}experiences%2F${uid}%2F${expId}%2F${name}?alt=media&token=t`;
const avatarUrl = (uid, name) => `${BUCKET}avatars%2F${uid}%2F${name}?alt=media&token=t`;
const guest = (uid, claims = {}) => env.authenticatedContext(uid, { firebase: { sign_in_provider: 'anonymous' }, ...claims }).firestore();

test('anonymous cannot read places', async () => { await assertFails(getDoc(doc(anon(), 'places/p1'))); });
test('signed-in reads active place, not archived', async () => {
  await assertSucceeds(getDoc(doc(as('u1'), 'places/p1')));
  await assertFails(getDoc(doc(as('u1'), 'places/p2')));
});
test('regular user cannot write places', async () => {
  await assertFails(setDoc(doc(as('u1'), 'places/new'), { ...PLACE, createdAt: serverTimestamp(), updatedAt: serverTimestamp(), lastModifiedBy: 'u1' }));
});
test('staff with places.write creates a place; cannot forge ratings', async () => {
  const base = { ...PLACE, createdAt: serverTimestamp(), updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' };
  await assertSucceeds(setDoc(doc(staff(['places.write']), 'places/ok'), base));
  await assertFails(setDoc(doc(staff(['places.write']), 'places/bad'), { ...base, ratingAvg: 5, ratingCount: 10 }));
});
test('staff stores official logo/cover URLs; non-string values are rejected', async () => {
  const base = { ...PLACE, createdAt: serverTimestamp(), updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' };
  await assertSucceeds(setDoc(doc(staff(['places.write']), 'places/img'), { ...base, logoUrl: 'https://x/l.jpg', coverUrl: 'https://x/c.jpg' }));
  await assertFails(setDoc(doc(staff(['places.write']), 'places/img2'), { ...base, logoUrl: 123 }));
});
test('place tags: staff may set up to 5; more, non-list and forged saveCount are rejected', async () => {
  const base = { ...PLACE, createdAt: serverTimestamp(), updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' };
  await assertSucceeds(setDoc(doc(staff(['places.write']), 'places/t1'), { ...base, tags: ['عائلي', 'هادئ'] }));
  await assertFails(setDoc(doc(staff(['places.write']), 'places/t2'), { ...base, tags: ['1', '2', '3', '4', '5', '6'] }));
  await assertFails(setDoc(doc(staff(['places.write']), 'places/t3'), { ...base, tags: 'عائلي' }));
  await assertFails(setDoc(doc(staff(['places.write']), 'places/t4'), { ...base, saveCount: 99 }));
});
test('place saveCount is function-only: staff and users cannot change it on update', async () => {
  const meta = { updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' };
  await assertSucceeds(updateDoc(doc(staff(['places.write']), 'places/p1'), { tags: ['مقهى'], ...meta }));
  await assertFails(updateDoc(doc(staff(['places.write']), 'places/p1'), { saveCount: 5, ...meta }));
  await assertFails(updateDoc(doc(as('u1'), 'places/p1'), { tags: ['x'], ...meta }));
});
const SCHEDULE = () => Object.fromEntries([1, 2, 3, 4, 5, 6, 7].map((d) => [String(d), { on: d !== 6, from: 540, to: 1380 }]));
test('place schedule: staff stores a 7-day map and the derived text; stray day keys, non-map and long text are rejected', async () => {
  const base = { ...PLACE, createdAt: serverTimestamp(), updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' };
  await assertSucceeds(setDoc(doc(staff(['places.write']), 'places/s1'), { ...base, schedule: SCHEDULE(), workingHours: 'السبت–الخميس 9 ص–11 م، الجمعة مغلق' }));
  await assertFails(setDoc(doc(staff(['places.write']), 'places/s2'), { ...base, schedule: { ...SCHEDULE(), '8': { on: true, from: 0, to: 60 } } }));
  await assertFails(setDoc(doc(staff(['places.write']), 'places/s3'), { ...base, schedule: 'always' }));
  await assertFails(setDoc(doc(staff(['places.write']), 'places/s4'), { ...base, workingHours: 'x'.repeat(401) }));
  await assertFails(setDoc(doc(as('u1'), 'places/s5'), { ...base, schedule: SCHEDULE(), lastModifiedBy: 'u1' }));
});
test('place schedule: staff can update it and delete it again; users cannot', async () => {
  const meta = { updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' };
  const db = staff(['places.write']);
  await assertSucceeds(updateDoc(doc(db, 'places/p1'), { schedule: SCHEDULE(), workingHours: 'يومياً 9 ص–11 م', ...meta }));
  await assertSucceeds(updateDoc(doc(db, 'places/p1'), { schedule: deleteField(), workingHours: '', ...meta }));
  await assertFails(updateDoc(doc(as('u1'), 'places/p1'), { schedule: SCHEDULE(), updatedAt: serverTimestamp(), lastModifiedBy: 'u1' }));
});
test('staff without permission cannot write places', async () => {
  const base = { ...PLACE, createdAt: serverTimestamp(), updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' };
  await assertFails(setDoc(doc(staff(['reports.manage']), 'places/x'), base));
});
test('user creates own experience with correct id', async () => {
  await assertSucceeds(setDoc(doc(as('u1'), 'experiences/p1_u1'), exp()));
});
test('experience quick tags: known keys up to 4 are accepted; unknown, duplicates-over-cap and non-lists are rejected', async () => {
  await assertSucceeds(setDoc(doc(as('u1'), 'experiences/p1_u1'), exp({ tags: ['good_service', 'clean'] })));
  await assertFails(setDoc(doc(as('u1'), 'experiences/p1_u1'), exp({ tags: ['bogus'] })));
  await assertFails(setDoc(doc(as('u1'), 'experiences/p1_u1'), exp({ tags: ['good_service', 'crowded', 'great_food', 'clean', 'quiet'] })));
  await assertFails(setDoc(doc(as('u1'), 'experiences/p1_u1'), exp({ tags: 'clean' })));
});
test('experience quick tags can be edited by the owner (back to pending) but not by others', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'experiences/p1_u1'), { ...exp({ createdAt: Timestamp.now(), updatedAt: Timestamp.now() }), status: 'approved' });
  });
  const patch = { tags: ['quiet'], status: 'pending', updatedAt: serverTimestamp() };
  await assertSucceeds(updateDoc(doc(as('u1'), 'experiences/p1_u1'), patch));
  await assertFails(updateDoc(doc(as('u2'), 'experiences/p1_u1'), patch));
});
test('experience: wrong id, forged status, bad rating, unverified email are rejected', async () => {
  await assertFails(setDoc(doc(as('u1'), 'experiences/p1_zzz'), exp()));
  await assertFails(setDoc(doc(as('u1'), 'experiences/p1_u1'), exp({ status: 'approved' })));
  await assertFails(setDoc(doc(as('u1'), 'experiences/p1_u1'), exp({ rating: 6 })));
  await assertFails(setDoc(doc(as('u1', { email_verified: false }), 'experiences/p1_u1'), exp()));
});
test('experience may carry at most one video URL; videos must be a list', async () => {
  await assertSucceeds(setDoc(doc(as('u1'), 'experiences/p1_u1'), exp({ videos: [expUrl('u1', 'p1_u1', 'v.mp4')] })));
  await assertFails(setDoc(doc(as('u1'), 'experiences/p1_u1'), exp({ videos: [expUrl('u1', 'p1_u1', 'a.mp4'), expUrl('u1', 'p1_u1', 'b.mp4')] })));
  await assertFails(setDoc(doc(as('u1'), 'experiences/p1_u1'), exp({ videos: expUrl('u1', 'p1_u1', 'v.mp4') })));
});
test('experience on an archived place is rejected', async () => {
  await assertFails(setDoc(doc(as('u1'), 'experiences/p2_u1'), exp({ placeId: 'p2' })));
});
test('pending experiences are private to owner/moderators; approved are visible', async () => {
  await assertFails(getDoc(doc(as('u1'), 'experiences/p1_u2')));
  await assertSucceeds(getDoc(doc(as('u2'), 'experiences/p1_u2')));
  await assertSucceeds(getDoc(doc(staff(['experiences.moderate']), 'experiences/p1_u2')));
  await assertSucceeds(getDoc(doc(as('u1'), 'experiences/p1_u3')));
});
test('owner can look up own non-existent review by id', async () => {
  await assertSucceeds(getDoc(doc(as('u1'), 'experiences/p1_u1')));
});
test('owner edit must return to pending and cannot touch counters', async () => {
  const db = as('u2');
  await assertSucceeds(updateDoc(doc(db, 'experiences/p1_u2'), { text: 'محدّث', updatedAt: serverTimestamp() }));
  await assertFails(updateDoc(doc(db, 'experiences/p1_u2'), { likeCount: 99, updatedAt: serverTimestamp() }));
  await assertFails(updateDoc(doc(db, 'experiences/p1_u2'), { status: 'approved', updatedAt: serverTimestamp() }));
});
test('likes: only own id', async () => {
  await assertSucceeds(setDoc(doc(as('u1'), 'likes/p1_u3_u1'), { experienceId: 'p1_u3', userId: 'u1', createdAt: serverTimestamp() }));
  await assertFails(setDoc(doc(as('u1'), 'likes/p1_u3_u2'), { experienceId: 'p1_u3', userId: 'u2', createdAt: serverTimestamp() }));
});
test('reports: create ok, normal users cannot list/read others', async () => {
  const r = { reporterId: 'u1', targetType: 'experience', targetId: 'p1_u3', reason: 'spam', status: 'new', createdAt: serverTimestamp() };
  await assertSucceeds(setDoc(doc(as('u1'), 'reports/r1'), r));
  await assertFails(getDoc(doc(as('u2'), 'reports/r1')));
  await assertSucceeds(getDoc(doc(staff(['reports.manage']), 'reports/r1')));
});
test('no self-promotion: users cannot write admin_users, roles, or status', async () => {
  await assertFails(setDoc(doc(as('u1'), 'admin_users/u1'), { role: 'admin' }));
  await assertFails(updateDoc(doc(as('u1'), 'users/u1'), { role: 'admin' }));
  await assertFails(updateDoc(doc(as('u1'), 'users/u1'), { status: 'banned' }));
  await assertSucceeds(updateDoc(doc(as('u1'), 'users/u1'), { bio: 'مرحباً' }));
  await assertSucceeds(updateDoc(doc(as('u1'), 'users/u1'), { photoUrl: avatarUrl('u1', 'a.jpg') })); // avatar change
  await assertFails(updateDoc(doc(as('u2'), 'users/u1'), { photoUrl: avatarUrl('u1', 'b.jpg') }));
});
test('audit_logs: not writable, readable only with audit.read', async () => {
  await assertFails(setDoc(doc(as('u1'), 'audit_logs/a'), { x: 1 }));
  await assertFails(setDoc(doc(staff(['audit.read']), 'audit_logs/a'), { x: 1 }));
});
test('blocking: users manage only their own block list', async () => {
  await assertSucceeds(setDoc(doc(as('u1'), 'users/u1/blocked/u2'), { userId: 'u2', createdAt: serverTimestamp() }));
  await assertFails(setDoc(doc(as('u2'), 'users/u1/blocked/u3'), { userId: 'u3', createdAt: serverTimestamp() }));
});

// ---------- comments ----------
const comment = (over = {}) => ({ experienceId: 'p1_u3', userId: 'u1', userName: 'سارة', text: 'جميل', status: 'visible', createdAt: serverTimestamp(), ...over });
test('comments: allowed only on approved experiences, as yourself, visible, verified', async () => {
  await assertSucceeds(setDoc(doc(as('u1'), 'comments/c1'), comment()));
  await assertFails(setDoc(doc(as('u1'), 'comments/c2'), comment({ experienceId: 'p1_u2' }))); // pending experience
  await assertFails(setDoc(doc(as('u1'), 'comments/c3'), comment({ userId: 'u2' })));
  await assertFails(setDoc(doc(as('u1'), 'comments/c4'), comment({ userName: 'منتحل' })));
  await assertFails(setDoc(doc(as('u1'), 'comments/c5'), comment({ status: 'hidden' })));
  await assertFails(setDoc(doc(as('u1'), 'comments/c6'), comment({ text: '' })));
  await assertFails(setDoc(doc(as('u1', { email_verified: false }), 'comments/c7'), comment()));
});
test('comments: hidden ones are visible only to the author and moderators; only moderators can hide', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'comments/h1'), { experienceId: 'p1_u3', userId: 'u2', userName: 'أحمد', text: 'x', status: 'hidden' });
    await setDoc(doc(ctx.firestore(), 'comments/v1'), { experienceId: 'p1_u3', userId: 'u2', userName: 'أحمد', text: 'x', status: 'visible' });
  });
  await assertFails(getDoc(doc(as('u1'), 'comments/h1')));
  await assertSucceeds(getDoc(doc(as('u2'), 'comments/h1')));
  await assertSucceeds(getDoc(doc(staff(['comments.moderate']), 'comments/h1')));
  await assertFails(updateDoc(doc(as('u2'), 'comments/v1'), { status: 'hidden' })); // authors edit text only
  await assertSucceeds(updateDoc(doc(staff(['comments.moderate']), 'comments/v1'), { status: 'hidden' }));
  await assertFails(updateDoc(doc(as('u1'), 'comments/v1'), { text: 'تعديل غيري' }));
});
test('comments: author or moderator can delete, others cannot', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'comments/d1'), { experienceId: 'p1_u3', userId: 'u2', userName: 'أحمد', text: 'x', status: 'visible' });
  });
  await assertFails(deleteDoc(doc(as('u1'), 'comments/d1')));
  await assertSucceeds(deleteDoc(doc(as('u2'), 'comments/d1')));
});

// ---------- experiences: moderation and visibility ----------
test('moderators cannot change experience status from the client (callable only)', async () => {
  await assertFails(updateDoc(doc(staff(['experiences.moderate']), 'experiences/p1_u2'), { status: 'approved' }));
});
test('hidden experiences are not readable by other users, but stay readable to their author and moderators', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'experiences/p1_u4'), { userId: 'u4', placeId: 'p1', status: 'hidden', rating: 1 });
  });
  await assertFails(getDoc(doc(as('u1'), 'experiences/p1_u4')));
  await assertSucceeds(getDoc(doc(as('u4'), 'experiences/p1_u4')));
  await assertSucceeds(getDoc(doc(staff(['experiences.moderate']), 'experiences/p1_u4')));
});
test('experience queries must be constrained: approved list ok, unconstrained list denied', async () => {
  const approved = query(collection(as('u1'), 'experiences'), where('status', '==', 'approved'));
  await assertSucceeds(getDocs(approved));
  await assertFails(getDocs(collection(as('u1'), 'experiences')));
  const pending = query(collection(staff(['experiences.moderate']), 'experiences'), where('status', '==', 'pending'));
  await assertSucceeds(getDocs(pending));
});
test('only the author can delete an experience', async () => {
  await assertFails(deleteDoc(doc(as('u1'), 'experiences/p1_u2')));
  await assertFails(deleteDoc(doc(staff(['experiences.moderate']), 'experiences/p1_u2')));
  await assertSucceeds(deleteDoc(doc(as('u2'), 'experiences/p1_u2')));
});

// ---------- saved places, blocks, likes ----------
test('saved places: private to the owner, owner must be verified to add', async () => {
  const data = () => ({ placeId: 'p1', createdAt: serverTimestamp() });
  // The seed already holds users/u1/savedPlaces/p1, so a client setDoc would be an *update* (only groupIds may change). Remove it to test creation.
  await env.withSecurityRulesDisabled(async (ctx) => { await deleteDoc(doc(ctx.firestore(), 'users/u1/savedPlaces/p1')); });
  await assertSucceeds(setDoc(doc(as('u1'), 'users/u1/savedPlaces/p1'), data()));
  await assertFails(setDoc(doc(as('u1', { email_verified: false }), 'users/u1/savedPlaces/p1'), data()));
  await assertFails(setDoc(doc(as('u2'), 'users/u1/savedPlaces/p1'), data()));
  await assertFails(getDoc(doc(as('u2'), 'users/u1/savedPlaces/p1')));
  await assertSucceeds(getDoc(doc(as('u1'), 'users/u1/savedPlaces/p1')));
});
test('block list is private; you cannot block yourself', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'users/u1/blocked/u2'), { userId: 'u2' });
  });
  await assertFails(getDoc(doc(as('u2'), 'users/u1/blocked/u2')));
  await assertSucceeds(getDoc(doc(as('u1'), 'users/u1/blocked/u2')));
  await assertFails(setDoc(doc(as('u1'), 'users/u1/blocked/u1'), { userId: 'u1', createdAt: serverTimestamp() }));
});
test('likes are readable only under your own id', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'likes/p1_u3_u2'), { experienceId: 'p1_u3', userId: 'u2' });
  });
  await assertFails(getDoc(doc(as('u1'), 'likes/p1_u3_u2')));
  await assertSucceeds(getDoc(doc(as('u2'), 'likes/p1_u3_u2')));
});

// ---------- privilege escalation ----------
test('admin_users: owner reads own, Super Admin reads all, other staff cannot', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'admin_users/staff1'), { role: 'moderator', perms: ['reports.manage'] });
  });
  await assertSucceeds(getDoc(doc(staff(['reports.manage']), 'admin_users/staff1')));
  await assertFails(getDoc(doc(staff(['reports.manage']), 'admin_users/other')));
  await assertSucceeds(getDocs(collection(as('boss', { admin: true, superAdmin: true }), 'admin_users')));
  await assertFails(getDocs(collection(staff(['places.write']), 'admin_users')));
  await assertFails(setDoc(doc(as('boss', { admin: true, superAdmin: true }), 'admin_users/x'), { role: 'admin' })); // functions only
});
test('claims cannot be self-granted through a malformed token shape', async () => {
  // perms present but admin flag missing: not staff.
  await assertFails(setDoc(doc(as('u1', { perms: ['places.write'] }), 'places/z'),
    { ...PLACE, createdAt: serverTimestamp(), updatedAt: serverTimestamp(), lastModifiedBy: 'u1' }));
  // admin flag with a non-list perms value: no permission.
  await assertFails(getDoc(doc(as('u1', { admin: true, perms: 'audit.read' }), 'audit_logs/a')));
});
test('audit_logs: readable only with audit.read (or Super Admin)', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => { await setDoc(doc(ctx.firestore(), 'audit_logs/a'), { action: 'x' }); });
  await assertFails(getDoc(doc(as('u1'), 'audit_logs/a')));
  await assertFails(getDoc(doc(staff(['reports.manage']), 'audit_logs/a')));
  await assertSucceeds(getDoc(doc(staff(['audit.read']), 'audit_logs/a')));
  await assertSucceeds(getDoc(doc(as('boss', { admin: true, superAdmin: true }), 'audit_logs/a')));
});
test('reports: nobody can edit or delete a report from the client', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'reports/r9'), { reporterId: 'u1', targetType: 'user', targetId: 'u2', reason: 'spam', status: 'new' });
  });
  await assertFails(updateDoc(doc(as('u1'), 'reports/r9'), { status: 'resolved' }));
  await assertFails(updateDoc(doc(staff(['reports.manage']), 'reports/r9'), { status: 'resolved' }));
  await assertFails(deleteDoc(doc(as('u1'), 'reports/r9')));
});
test('staff cannot forge place ratings on update either', async () => {
  const db = staff(['places.write']);
  await assertSucceeds(updateDoc(doc(db, 'places/p1'), { description: 'وصف', updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' }));
  await assertFails(updateDoc(doc(db, 'places/p1'), { ratingAvg: 5, updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' }));
  await assertFails(updateDoc(doc(db, 'places/p1'), { ratingDist: { 1: 0, 2: 0, 3: 0, 4: 0, 5: 99 }, updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' }));
});

test('staff can edit an older place that has legacy/extra fields; clients still cannot touch createdAt or ratings', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'places/legacy'), { ...PLACE, createdAt: Timestamp.now(), updatedAt: Timestamp.now(), lastModifiedBy: 'seed', legacyField: 'x' });
  });
  const db = staff(['places.write']);
  await assertSucceeds(updateDoc(doc(db, 'places/legacy'), { logoUrl: 'https://x/l.jpg', coverUrl: 'https://x/c.jpg', updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' }));
  await assertFails(updateDoc(doc(db, 'places/legacy'), { createdAt: serverTimestamp(), updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' }));
  await assertFails(updateDoc(doc(db, 'places/legacy'), { someNewField: 1, updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' }));
});

test('users: any signed-in account can read one profile but cannot list all profiles', async () => {
  await assertSucceeds(getDoc(doc(as('u1'), 'users/u2')));
  await assertFails(getDocs(collection(as('u1'), 'users')));
  await assertSucceeds(getDocs(collection(staff([]), 'users')));
});

// ---------------------------------------------------------------- events
const EV = (over = {}) => ({
  title: 'أمسية شعرية', description: 'وصف', cityId: 'khartoum', placeId: 'p1', placeName: PLACE.name, locationText: 'الخرطوم · المقرن',
  startsAt: Timestamp.fromMillis(Date.now() + 86_400_000), status: 'published',
  createdAt: serverTimestamp(), updatedAt: serverTimestamp(), lastModifiedBy: 'staff1', ...over });
const seedEvent = async (id, over = {}) => env.withSecurityRulesDisabled(async (ctx) => {
  await setDoc(doc(ctx.firestore(), `events/${id}`), { ...EV(), createdAt: Timestamp.now(), updatedAt: Timestamp.now(), ...over });
});

test('events: anonymous cannot read; signed-in reads published but not draft/cancelled', async () => {
  await seedEvent('pub'); await seedEvent('dr', { status: 'draft' }); await seedEvent('can', { status: 'cancelled' });
  await assertFails(getDoc(doc(anon(), 'events/pub')));
  await assertSucceeds(getDoc(doc(as('u1'), 'events/pub')));
  await assertFails(getDoc(doc(as('u1'), 'events/dr')));
  await assertFails(getDoc(doc(as('u1'), 'events/can')));
});
test('events: a user query must be limited to published; the home query shape is allowed; staff may list everything', async () => {
  await seedEvent('pub'); await seedEvent('dr', { status: 'draft' });
  const home = query(collection(as('u1'), 'events'), where('cityId', '==', 'khartoum'), where('status', '==', 'published'), where('startsAt', '>=', Timestamp.now()));
  await assertSucceeds(getDocs(home));
  await assertFails(getDocs(collection(as('u1'), 'events')));
  await assertSucceeds(getDocs(collection(staff(['events.write']), 'events')));
});
test('events: the place-page query (placeId + published + upcoming) is allowed and returns only published events of that place', async () => {
  await seedEvent('pub'); await seedEvent('dr', { status: 'draft' }); await seedEvent('other', { placeId: 'p9' });
  const q = query(collection(as('u1'), 'events'), where('placeId', '==', 'p1'), where('status', '==', 'published'), where('startsAt', '>=', Timestamp.now()));
  const snap = await assertSucceeds(getDocs(q));
  assert.deepEqual(snap.docs.map((d) => d.id), ['pub']);
  await assertFails(getDocs(query(collection(as('u1'), 'events'), where('placeId', '==', 'p1'))));
});
test('events: regular users and other staff cannot write', async () => {
  await assertFails(setDoc(doc(as('u1'), 'events/x'), EV({ lastModifiedBy: 'u1' })));
  await assertFails(setDoc(doc(staff(['places.write']), 'events/x'), EV()));
});
test('events: staff with events.write creates; bad title/status/time order/extra fields/forged createdAt are rejected', async () => {
  const db = staff(['events.write']);
  await assertSucceeds(setDoc(doc(db, 'events/ok'), EV()));
  const noPlace = EV({ endsAt: Timestamp.fromMillis(Date.now() + 90_000_000) }); delete noPlace.placeId; delete noPlace.placeName; // undefined values are rejected by the web SDK
  await assertSucceeds(setDoc(doc(db, 'events/ok2'), noPlace));
  await assertFails(setDoc(doc(db, 'events/b1'), EV({ title: 'x' })));
  await assertFails(setDoc(doc(db, 'events/b2'), EV({ status: 'live' })));
  await assertFails(setDoc(doc(db, 'events/b3'), EV({ endsAt: Timestamp.fromMillis(Date.now() - 86_400_000) })));
  await assertFails(setDoc(doc(db, 'events/b4'), EV({ interestedCount: 5 })));
  await assertFails(setDoc(doc(db, 'events/b5'), EV({ createdAt: Timestamp.fromMillis(1) })));
  await assertFails(setDoc(doc(db, 'events/b6'), EV({ lastModifiedBy: 'someone-else' })));
  await assertFails(setDoc(doc(db, 'events/b7'), EV({ locationText: '' })));
  await assertFails(setDoc(doc(db, 'events/b8'), EV({ startsAt: 'tomorrow' })));
});
test('events: super admin writes without listing perms', async () => {
  await assertSucceeds(setDoc(doc(as('boss', { admin: true, superAdmin: true }), 'events/s1'), EV({ lastModifiedBy: 'boss' })));
});
test('events: staff update touches only allowed fields; createdAt is immutable; delete needs events.write', async () => {
  await seedEvent('e1');
  const db = staff(['events.write']);
  await assertSucceeds(updateDoc(doc(db, 'events/e1'), { title: 'عنوان جديد', status: 'cancelled', updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' }));
  await assertFails(updateDoc(doc(db, 'events/e1'), { createdAt: serverTimestamp(), updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' }));
  await assertFails(updateDoc(doc(db, 'events/e1'), { interestedCount: 1, updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' }));
  await assertFails(updateDoc(doc(as('u1'), 'events/e1'), { title: 'اختراق', updatedAt: serverTimestamp(), lastModifiedBy: 'u1' }));
  await assertFails(deleteDoc(doc(as('u1'), 'events/e1')));
  await assertFails(deleteDoc(doc(staff(['places.write']), 'events/e1')));
  await assertSucceeds(deleteDoc(doc(db, 'events/e1')));
});
test('events: a verified user can report an event (fake_event); the report cannot be forged by someone else', async () => {
  const r = (over = {}) => ({ reporterId: 'u1', targetType: 'event', targetId: 'e1', reason: 'fake_event', status: 'new', createdAt: serverTimestamp(), ...over });
  await assertSucceeds(setDoc(doc(as('u1'), 'reports/r1'), r()));
  await assertFails(setDoc(doc(as('u1'), 'reports/r2'), r({ reporterId: 'u2' })));
});

// ---------- place suggestions: created/decided only by Functions; readable by the author and by staff with places.write ----------
test('place suggestions: anonymous cannot read', async () => {
  await assertFails(getDoc(doc(anon(), 'placeSuggestions/s1')));
});
test('place suggestions: the author reads own (get and filtered list), not someone else\'s', async () => {
  await assertSucceeds(getDoc(doc(as('u1'), 'placeSuggestions/s1')));
  await assertFails(getDoc(doc(as('u1'), 'placeSuggestions/s2')));
  const own = await assertSucceeds(getDocs(query(collection(as('u1'), 'placeSuggestions'), where('userId', '==', 'u1'))));
  assert.deepEqual(own.docs.map((d) => d.id), ['s1']);
});
test('place suggestions: an unfiltered list or another user\'s filter is refused for regular users', async () => {
  await assertFails(getDocs(collection(as('u1'), 'placeSuggestions')));
  await assertFails(getDocs(query(collection(as('u1'), 'placeSuggestions'), where('userId', '==', 'u2'))));
});
test('place suggestions: staff with places.write list the review queue; other staff cannot', async () => {
  const q = (db) => getDocs(query(collection(db, 'placeSuggestions'), where('status', '==', 'pending')));
  const all = await assertSucceeds(q(staff(['places.write'])));
  assert.equal(all.size, 2);
  await assertFails(q(staff(['experiences.moderate'])));
  await assertSucceeds(q(as('super1', { admin: true, superAdmin: true })));
});
test('place suggestions: clients cannot create, edit, approve or delete (Functions only)', async () => {
  const forged = { userId: 'u1', userName: 'سارة', name: 'مكان مزوّر', status: 'approved', createdAt: serverTimestamp() };
  await assertFails(setDoc(doc(as('u1'), 'placeSuggestions/forged'), forged));
  await assertFails(setDoc(doc(staff(['places.write']), 'placeSuggestions/forged'), forged));
  await assertFails(updateDoc(doc(as('u1'), 'placeSuggestions/s1'), { status: 'approved' }));
  await assertFails(updateDoc(doc(staff(['places.write']), 'placeSuggestions/s1'), { status: 'approved' }));
  await assertFails(deleteDoc(doc(as('u1'), 'placeSuggestions/s1')));
});

// ---------- favourites (design page 6): groups, group membership, saved events — all private to the owner ----------
const grp = (over = {}) => ({ name: 'أصدقاء', createdAt: serverTimestamp(), updatedAt: serverTimestamp(), ...over });
test('groups: only the owner reads; nobody else, not even staff', async () => {
  await assertSucceeds(getDoc(doc(as('u1'), 'users/u1/groups/g1')));
  await assertFails(getDoc(doc(as('u2'), 'users/u1/groups/g1')));
  await assertFails(getDoc(doc(staff(['places.write']), 'users/u1/groups/g1')));
  await assertSucceeds(getDocs(collection(as('u1'), 'users/u1/groups')));
  await assertFails(getDocs(collection(as('u2'), 'users/u1/groups')));
});
test('groups: a verified owner creates; bad names, extra fields, forged times and other people are rejected', async () => {
  await assertSucceeds(setDoc(doc(as('u1'), 'users/u1/groups/new'), grp()));
  await assertFails(setDoc(doc(as('u1'), 'users/u1/groups/e1'), grp({ name: '' })));
  await assertFails(setDoc(doc(as('u1'), 'users/u1/groups/e2'), grp({ name: 'م'.repeat(41) })));
  await assertFails(setDoc(doc(as('u1'), 'users/u1/groups/e3'), grp({ name: 5 })));
  await assertFails(setDoc(doc(as('u1'), 'users/u1/groups/e4'), grp({ extra: 1 })));
  await assertFails(setDoc(doc(as('u1'), 'users/u1/groups/e5'), grp({ createdAt: Timestamp.fromMillis(1) })));
  await assertFails(setDoc(doc(as('u2'), 'users/u1/groups/e6'), grp()));
  await assertFails(setDoc(doc(as('u1', { email_verified: false }), 'users/u1/groups/e7'), grp()));
});
test('groups: rename touches only name/updatedAt; delete is the owner\'s', async () => {
  await assertSucceeds(updateDoc(doc(as('u1'), 'users/u1/groups/g1'), { name: 'رحلات', updatedAt: serverTimestamp() }));
  await assertFails(updateDoc(doc(as('u1'), 'users/u1/groups/g1'), { name: '', updatedAt: serverTimestamp() }));
  await assertFails(updateDoc(doc(as('u1'), 'users/u1/groups/g1'), { createdAt: serverTimestamp(), updatedAt: serverTimestamp() }));
  await assertFails(updateDoc(doc(as('u2'), 'users/u1/groups/g1'), { name: 'س', updatedAt: serverTimestamp() }));
  await assertFails(deleteDoc(doc(as('u2'), 'users/u1/groups/g1')));
  await assertSucceeds(deleteDoc(doc(as('u1'), 'users/u1/groups/g1')));
});
test('saved places: the owner can set groupIds (and remove one), but nothing else changes after creation', async () => {
  const ref = doc(as('u1'), 'users/u1/savedPlaces/p1');
  await assertSucceeds(updateDoc(ref, { groupIds: ['g1'] }));
  await assertSucceeds(updateDoc(ref, { groupIds: [] }));
  await assertFails(updateDoc(ref, { groupIds: 'g1' }));
  await assertFails(updateDoc(ref, { groupIds: Array.from({ length: 21 }, (_, i) => 'g' + i) }));
  await assertFails(updateDoc(ref, { createdAt: serverTimestamp() }));
  await assertFails(updateDoc(ref, { placeId: 'p2' }));
  await assertFails(updateDoc(doc(as('u2'), 'users/u1/savedPlaces/p1'), { groupIds: ['g1'] }));
});
test('saved events: the owner saves a published event and removes it; drafts, forged ids and other users are refused', async () => {
  const save = (db, uid, id, over = {}) => setDoc(doc(db, `users/${uid}/savedEvents/${id}`), { eventId: id, createdAt: serverTimestamp(), ...over });
  await assertSucceeds(save(as('u1'), 'u1', 'evPub'));
  await assertSucceeds(getDoc(doc(as('u1'), 'users/u1/savedEvents/evPub')));
  await assertSucceeds(getDocs(collection(as('u1'), 'users/u1/savedEvents')));
  await assertFails(save(as('u1'), 'u1', 'evDraft')); // not published
  await assertFails(save(as('u1'), 'u1', 'missing')); // no such event
  await assertFails(save(as('u1'), 'u1', 'evPub2', { eventId: 'evPub' })); // id must match the document id
  await assertFails(save(as('u2'), 'u1', 'evPub')); // someone else's list
  await assertFails(save(as('u1', { email_verified: false }), 'u1', 'evPub'));
  await assertFails(getDoc(doc(as('u2'), 'users/u1/savedEvents/evPub')));
  await assertSucceeds(deleteDoc(doc(as('u1'), 'users/u1/savedEvents/evPub')));
});

// Profile page (design page 7): the user's own numbers and photos come from queries filtered by userId / their own subcollection.
test('profile: a user lists and counts their own experiences (any status), never someone else\'s pending ones', async () => {
  const mine = (db, uid) => query(collection(db, 'experiences'), where('userId', '==', uid));
  const own = await assertSucceeds(getDocs(mine(as('u2'), 'u2')));
  assert.equal(own.size, 1); // the pending one is visible to its author
  const n = await assertSucceeds(getCountFromServer(mine(as('u2'), 'u2')));
  assert.equal(n.data().count, 1);
  const nApproved = await assertSucceeds(getCountFromServer(query(mine(as('u2'), 'u2'), where('status', '==', 'approved'))));
  assert.equal(nApproved.data().count, 0);
  await assertFails(getDocs(mine(as('u1'), 'u2'))); // u1 cannot list u2's pending review by userId
  await assertFails(getCountFromServer(mine(as('u1'), 'u2')));
});

test('profile: saved-places count is readable by the owner only', async () => {
  const n = await assertSucceeds(getCountFromServer(collection(as('u1'), 'users/u1/savedPlaces')));
  assert.equal(n.data().count, 1);
  await assertFails(getCountFromServer(collection(as('u2'), 'users/u1/savedPlaces')));
});


test('admin home counters: each staff role counts only what its permissions allow', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, 'reports/r1'), { targetType: 'comment', targetId: 'c1', reason: 'spam', status: 'new', reporterId: 'u1', createdAt: Timestamp.now() });
    await setDoc(doc(db, 'reports/r2'), { targetType: 'comment', targetId: 'c2', reason: 'spam', status: 'resolved', reporterId: 'u1', createdAt: Timestamp.now() });
    await setDoc(doc(db, 'events/evFuture'), { title: 'قادمة', cityId: 'khartoum', locationText: 'الخرطوم', startsAt: Timestamp.fromMillis(Date.now() + 86400000), status: 'published' });
    await setDoc(doc(db, 'events/evDraftFuture'), { title: 'مسودة قادمة', cityId: 'khartoum', locationText: 'الخرطوم', startsAt: Timestamp.fromMillis(Date.now() + 86400000), status: 'draft' });
    await setDoc(doc(db, 'events/evCancelledFuture'), { title: 'ملغاة', cityId: 'khartoum', locationText: 'الخرطوم', startsAt: Timestamp.fromMillis(Date.now() + 86400000), status: 'cancelled' });
    await setDoc(doc(db, 'events/evPast'), { title: 'منتهية', cityId: 'khartoum', locationText: 'الخرطوم', startsAt: Timestamp.fromMillis(Date.now() - 86400000), status: 'published' });
  });
  const pending = (db) => getCountFromServer(query(collection(db, 'experiences'), where('status', '==', 'pending')));
  const openReports = (db) => getCountFromServer(query(collection(db, 'reports'), where('status', 'in', ['new', 'in_review'])));
  const upcoming = (db) => getCountFromServer(query(collection(db, 'events'), where('status', '==', 'published'), where('startsAt', '>=', Timestamp.now())));

  const mod = staff(['experiences.moderate']);
  assert.equal((await assertSucceeds(pending(mod))).data().count, 1);
  await assertFails(openReports(mod)); // moderators have no reports.manage
  assert.equal((await assertSucceeds(openReports(staff(['reports.manage'])))).data().count, 1);
  await assertFails(pending(staff([]))); // staff without the permission cannot count pending reviews
  assert.equal((await assertSucceeds(upcoming(staff([])))).data().count, 1); // only the published event that has not started: drafts, cancelled and past ones are excluded
  assert.equal((await assertSucceeds(getCountFromServer(collection(staff([]), 'users')))).data().count, 2);
  await assertFails(getCountFromServer(collection(as('u1'), 'users'))); // regular users cannot count profiles
  await assertFails(pending(as('u1')));
});

test('admin home: recent activity needs audit.read', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'audit_logs/a1'), { actorId: 's', action: 'create', collection: 'places', docId: 'p1', note: '', createdAt: Timestamp.now() });
  });
  const latest = (db) => getDocs(query(collection(db, 'audit_logs')));
  assert.equal((await assertSucceeds(latest(staff(['audit.read'])))).size, 1);
  await assertFails(latest(staff(['experiences.moderate'])));
});

test('maintenance mode: any signed-in user reads the flag; only staff with settings.write set it, stamping lastModifiedBy', async () => {
  const flag = (uid) => ({ enabled: true, lastModifiedBy: uid, updatedAt: serverTimestamp() });
  await assertSucceeds(setDoc(doc(staff(['settings.write']), 'app_settings/maintenance'), flag('staff1')));
  await assertSucceeds(getDoc(doc(as('u1'), 'app_settings/maintenance')));
  await assertFails(getDoc(doc(anon(), 'app_settings/maintenance')));
  await assertFails(setDoc(doc(as('u1'), 'app_settings/maintenance'), flag('u1'))); // a regular user cannot switch it
  await assertFails(setDoc(doc(staff(['audit.read']), 'app_settings/maintenance'), flag('staff1'))); // staff without settings.write cannot
  await assertFails(setDoc(doc(staff(['settings.write']), 'app_settings/maintenance'), flag('someone-else'))); // lastModifiedBy must be the caller
  await assertSucceeds(setDoc(doc(as('root', { admin: true, superAdmin: true }), 'app_settings/maintenance'), flag('root')));
});


// ---------- D03: content rules (no external links, no guest writes) ----------
const newUser = (over = {}) => ({ displayName: 'ليلى', status: 'active', createdAt: serverTimestamp(), ...over });
test('D03 users create: verified non-guest only; guests and unverified accounts are rejected', async () => {
  await assertSucceeds(setDoc(doc(as('u9'), 'users/u9'), newUser()));
  await assertFails(setDoc(doc(guest('g1', { email_verified: true }), 'users/g1'), newUser())); // even with a forged verified flag
  await assertFails(setDoc(doc(guest('g2'), 'users/g2'), newUser()));
  await assertFails(setDoc(doc(as('u8', { email_verified: false }), 'users/u8'), newUser()));
  await assertFails(setDoc(doc(as('u7'), 'users/other'), newUser())); // someone else's document
});
test('D03 users photoUrl: only own Storage avatar folder or a Google account photo; external or foreign links are rejected', async () => {
  await assertSucceeds(setDoc(doc(as('u9'), 'users/u9'), newUser({ photoUrl: avatarUrl('u9', 'a.jpg') })));
  await assertSucceeds(setDoc(doc(as('u10'), 'users/u10'), newUser({ photoUrl: 'https://lh3.googleusercontent.com/a/abc=s96-c' })));
  await assertFails(setDoc(doc(as('u11'), 'users/u11'), newUser({ photoUrl: 'https://evil.example.com/a.jpg' })));
  await assertFails(setDoc(doc(as('u12'), 'users/u12'), newUser({ photoUrl: avatarUrl('someone-else', 'a.jpg') }))); // another user's folder
  await assertFails(setDoc(doc(as('u13'), 'users/u13'), newUser({ photoUrl: 123 })));
  await assertFails(updateDoc(doc(as('u1'), 'users/u1'), { photoUrl: 'https://evil.example.com/a.jpg' }));
  await assertFails(updateDoc(doc(as('u1'), 'users/u1'), { photoUrl: 'http://lh3.googleusercontent.com/a' })); // http, not https
  await assertSucceeds(updateDoc(doc(as('u1'), 'users/u1'), { photoUrl: avatarUrl('u1', 'new.jpg') }));
  await assertSucceeds(updateDoc(doc(as('u1'), 'users/u1'), { photoUrl: deleteField() })); // removing the photo stays allowed
});
test('D03 experience media: only the author\'s own experience folder in Storage; external links and foreign folders are rejected', async () => {
  const ok = [expUrl('u1', 'p1_u1', 'a.jpg'), expUrl('u1', 'p1_u1', 'b.jpg')];
  await assertSucceeds(setDoc(doc(as('u1'), 'experiences/p1_u1'), exp({ photos: ok })));
  await assertFails(setDoc(doc(as('u1'), 'experiences/p1_u1'), exp({ photos: ['https://evil.example.com/a.jpg'] })));
  await assertFails(setDoc(doc(as('u1'), 'experiences/p1_u1'), exp({ photos: [ok[0], 'https://evil.example.com/b.jpg'] })));
  await assertFails(setDoc(doc(as('u1'), 'experiences/p1_u1'), exp({ photos: [expUrl('u2', 'p1_u2', 'a.jpg')] }))); // someone else's file
  await assertFails(setDoc(doc(as('u1'), 'experiences/p1_u1'), exp({ photos: [123] })));
  await assertFails(setDoc(doc(as('u1'), 'experiences/p1_u1'), exp({ videos: ['https://evil.example.com/v.mp4'] })));
  await assertFails(setDoc(doc(guest('g1', { email_verified: true }), 'experiences/p1_g1'), exp({ userId: 'g1' }))); // guests cannot write
});
test('D03 experience update: new external link is rejected, own Storage link keeps working', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'experiences/p1_u1'), { ...exp({ createdAt: Timestamp.now(), updatedAt: Timestamp.now() }), status: 'approved' });
  });
  const patch = (photos) => ({ photos, status: 'pending', updatedAt: serverTimestamp() });
  await assertFails(updateDoc(doc(as('u1'), 'experiences/p1_u1'), patch(['https://evil.example.com/a.jpg'])));
  await assertSucceeds(updateDoc(doc(as('u1'), 'experiences/p1_u1'), patch([expUrl('u1', 'p1_u1', 'a.jpg')])));
});
test('D03 guests cannot write comments, likes or reports', async () => {
  const g = guest('g1', { email_verified: true });
  await assertFails(setDoc(doc(g, 'likes/p1_u3_g1'), { experienceId: 'p1_u3', userId: 'g1', createdAt: serverTimestamp() }));
  await assertFails(setDoc(doc(g, 'reports/r1'), { reporterId: 'g1', targetType: 'place', targetId: 'p1', reason: 'spam', status: 'new', createdAt: serverTimestamp() }));
});

// ---------- D05: a banned account cannot write, even with a token minted before the ban ----------
const ban = (uid, status = 'banned') => env.withSecurityRulesDisabled(async (ctx) => {
  await setDoc(doc(ctx.firestore(), `users/${uid}`), { displayName: uid === 'u1' ? 'سارة' : 'أحمد', status });
});
test('D05 banned user (valid token) cannot create experiences, comments, likes or reports', async () => {
  await ban('u1');
  await assertFails(setDoc(doc(as('u1'), 'experiences/p1_u1'), exp()));
  await assertFails(setDoc(doc(as('u1'), 'comments/c1'), comment()));
  await assertFails(setDoc(doc(as('u1'), 'likes/p1_u3_u1'), { experienceId: 'p1_u3', userId: 'u1', createdAt: serverTimestamp() }));
  await assertFails(setDoc(doc(as('u1'), 'reports/r1'), { reporterId: 'u1', targetType: 'place', targetId: 'p1', reason: 'spam', status: 'new', createdAt: serverTimestamp() }));
});
test('D05 banned user cannot edit an existing experience or comment; other users are unaffected', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'experiences/p1_u1'), { ...exp({ createdAt: Timestamp.now(), updatedAt: Timestamp.now() }), status: 'approved' });
    await setDoc(doc(ctx.firestore(), 'comments/mine'), { experienceId: 'p1_u3', userId: 'u1', userName: 'سارة', text: 'x', status: 'visible' });
  });
  await ban('u1');
  await assertFails(updateDoc(doc(as('u1'), 'experiences/p1_u1'), { text: 'جديد', status: 'pending', updatedAt: serverTimestamp() }));
  await assertFails(updateDoc(doc(as('u1'), 'comments/mine'), { text: 'جديد' }));
  await assertSucceeds(setDoc(doc(as('u2'), 'comments/c2'), comment({ userId: 'u2', userName: 'أحمد' }))); // u2 is active
});
test('D05 unbanned (status active) writes again; legacy profile without status and a missing profile are not locked out', async () => {
  await ban('u1');
  await assertFails(setDoc(doc(as('u1'), 'comments/c1'), comment()));
  await ban('u1', 'active');
  await assertSucceeds(setDoc(doc(as('u1'), 'comments/c1'), comment()));
  await env.withSecurityRulesDisabled(async (ctx) => { await setDoc(doc(ctx.firestore(), 'users/legacy'), { displayName: 'قديم' }); });
  await assertSucceeds(setDoc(doc(as('legacy'), 'likes/p1_u3_legacy'), { experienceId: 'p1_u3', userId: 'legacy', createdAt: serverTimestamp() }));
  await assertSucceeds(setDoc(doc(as('nodoc'), 'likes/p1_u3_nodoc'), { experienceId: 'p1_u3', userId: 'nodoc', createdAt: serverTimestamp() }));
});

test('D06 rate_limits (server-side counters) are closed to every client, including staff', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => { await setDoc(doc(ctx.firestore(), 'rate_limits/suggestPlace_u1'), { uid: 'u1', key: 'suggestPlace', start: 1, count: 1 }); });
  await assertFails(getDoc(doc(as('u1'), 'rate_limits/suggestPlace_u1')));
  await assertFails(setDoc(doc(as('u1'), 'rate_limits/suggestPlace_u1'), { uid: 'u1', key: 'suggestPlace', start: 1, count: 0 }));
  await assertFails(deleteDoc(doc(as('u1'), 'rate_limits/suggestPlace_u1')));
  await assertFails(getDoc(doc(staff(['settings.write', 'audit.read']), 'rate_limits/suggestPlace_u1')));
});

test('D09 no client can delete a place, whatever the permission (deletePlace function only)', async () => {
  await assertFails(deleteDoc(doc(as('u1'), 'places/p1')));
  await assertFails(deleteDoc(doc(staff(['places.write']), 'places/p1')));
  await assertFails(deleteDoc(doc(staff(['places.delete']), 'places/p1')));
  await assertFails(deleteDoc(doc(as('root', { admin: true, superAdmin: true }), 'places/p1')));
});

test('D09 maintenance/sweep (sweep progress) is closed to every client, including staff', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => { await setDoc(doc(ctx.firestore(), 'maintenance/sweep'), { commentsCursor: null }); });
  await assertFails(getDoc(doc(as('u1'), 'maintenance/sweep')));
  await assertFails(setDoc(doc(as('u1'), 'maintenance/sweep'), { commentsCursor: 'x' }));
  await assertFails(getDoc(doc(staff(['audit.read', 'settings.write']), 'maintenance/sweep')));
});
