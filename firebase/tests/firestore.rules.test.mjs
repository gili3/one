import { test, before, after, beforeEach } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { renderRules } from '../scripts/render-rules.mjs';
import { doc, getDoc, getDocs, writeBatch, setDoc, updateDoc, deleteDoc, collection, query, where, limit, serverTimestamp, Timestamp, deleteField, getCountFromServer } from 'firebase/firestore';

let env;
const PLACE = { name: 'مقهى النيل', categoryId: 'cafe', cityId: 'khartoum', lat: 15.5, lng: 32.5, geohash: 'sf4kz1',
  photos: [], status: 'active', ratingAvg: 0, ratingCount: 0, ratingDist: { 1: 0, 2: 0, 3: 0, 4: 0, 5: 0 } };

before(async () => {
  env = await initializeTestEnvironment({ projectId: 'demo-jarrabt', firestore: { rules: renderRules(readFileSync('firestore.rules', 'utf8'), 'demo-bucket') } });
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

const uids = new WeakMap(); // which uid a test context belongs to (put() needs it for the rate-limit counter)
const as = (uid, claims = {}) => { const f = env.authenticatedContext(uid, { email_verified: true, ...claims }).firestore(); uids.set(f, uid); return f; };
// T11: comments, likes, ratings and reports are only accepted together with a bump of the user's counter (one batch). put() does what the app does;
// anything else (seeding with rules disabled, other collections, anonymous contexts) is a plain setDoc.
async function put(db, path, data) {
  const [col, id] = path.split('/');
  const uid = uids.get(db);
  if (!['comments', 'likes', 'helpful', 'ratings', 'reports'].includes(col) || !uid) return setDoc(doc(db, path), data);
  const limitPath = `users/${uid}/limits/${col === 'helpful' ? 'likes' : col}`; // «مفيد» shares the likes counter (batch 6)
  let prev;
  await env.withSecurityRulesDisabled(async (ctx) => { const s = await getDoc(doc(ctx.firestore(), limitPath)); prev = s.exists() ? s.data() : undefined; });
  const b = writeBatch(db);
  b.set(doc(db, limitPath), { start: prev ? prev.start : serverTimestamp(), count: prev ? prev.count + 1 : 1, at: serverTimestamp(), lastId: id });
  b.set(doc(db, path), data);
  return b.commit();
}
// S5: an experience is only accepted together with the user's rating of the place (its stars must equal ratings/{id} after the commit).
// putExp() does what the app does: one batch with the rating (created or changed, with the counter bump) and the experience.
async function putExp(db, path, data) {
  const [, id] = path.split('/');
  const uid = uids.get(db);
  if (!uid || !id.endsWith(`_${uid}`) || !Number.isInteger(data.rating) || data.rating < 1 || data.rating > 5) return setDoc(doc(db, path), data);
  const placeId = id.slice(0, -(uid.length + 1));
  let prevRating, prevCounter;
  await env.withSecurityRulesDisabled(async (ctx) => {
    const r = await getDoc(doc(ctx.firestore(), `ratings/${id}`)); prevRating = r.exists() ? r.data().rating : undefined;
    const c = await getDoc(doc(ctx.firestore(), `users/${uid}/limits/ratings`)); prevCounter = c.exists() ? c.data() : undefined;
  });
  const b = writeBatch(db);
  if (prevRating !== data.rating) {
    b.set(doc(db, `users/${uid}/limits/ratings`), { start: prevCounter ? prevCounter.start : serverTimestamp(), count: prevCounter ? prevCounter.count + 1 : 1, at: serverTimestamp(), lastId: id });
    if (prevRating === undefined) b.set(doc(db, `ratings/${id}`), { userId: uid, placeId, rating: data.rating, createdAt: serverTimestamp(), updatedAt: serverTimestamp() });
    else b.update(doc(db, `ratings/${id}`), { rating: data.rating, updatedAt: serverTimestamp() });
  }
  b.set(doc(db, path), data);
  return b.commit();
}
// Seeds the rating document an already stored experience of u1 (rating 5) goes with.
const seedRating = (db, id = 'p1_u1', rating = 5) => setDoc(doc(db, `ratings/${id}`), { userId: id.split('_')[1], placeId: id.split('_')[0], rating, createdAt: Timestamp.now(), updatedAt: Timestamp.now() });
const anon = () => env.unauthenticatedContext().firestore();
const staff = (perms) => as('staff1', { admin: true, perms });
const exp = (over = {}) => ({
  userId: 'u1', userName: 'سارة', placeId: 'p1', placeName: PLACE.name, lat: 15.5, lng: 32.5, geohash: 'sf4kz1',
  text: 'تجربة رائعة', photos: [expUrl('u1', 'p1_u1', 'a.jpg')], rating: 5, visitDate: Timestamp.now(), status: 'pending',
  likeCount: 0, commentCount: 0, createdAt: serverTimestamp(), updatedAt: serverTimestamp(), ...over });

const BUCKET = 'https://firebasestorage.googleapis.com/v0/b/demo-bucket/o/';
const OTHER_BUCKET = 'https://firebasestorage.googleapis.com/v0/b/attacker-bucket/o/';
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
test('place extras (batch 7): valid values pass, malformed ones fail, absent is fine', async () => {
  const base = { ...PLACE, createdAt: serverTimestamp(), updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' };
  const db = staff(['places.write']);
  await assertSucceeds(setDoc(doc(db, 'places/x1'), {
    ...base, website: 'https://example.com/a', instagram: 'my.place_1', facebook: 'MyPlace.sd', priceLevel: 2, amenities: ['wifi', 'parking'],
  }));
  await assertFails(setDoc(doc(db, 'places/x2'), { ...base, website: 'javascript:alert(1)' }));
  await assertFails(setDoc(doc(db, 'places/x3'), { ...base, website: 'https://exa mple.com' }));
  await assertFails(setDoc(doc(db, 'places/x4'), { ...base, website: 'https://example.com/' + 'a'.repeat(200) }));
  await assertFails(setDoc(doc(db, 'places/x5'), { ...base, instagram: '@my.place' }));
  await assertFails(setDoc(doc(db, 'places/x6'), { ...base, facebook: 'abc' }));
  await assertFails(setDoc(doc(db, 'places/x7'), { ...base, priceLevel: 0 }));
  await assertFails(setDoc(doc(db, 'places/x8'), { ...base, priceLevel: 4 }));
  await assertFails(setDoc(doc(db, 'places/x9'), { ...base, priceLevel: 2.5 }));
  await assertFails(setDoc(doc(db, 'places/x10'), { ...base, amenities: ['wifi', 'pool'] }));
  await assertFails(setDoc(doc(db, 'places/x11'), { ...base, amenities: 'wifi' }));
  await assertFails(setDoc(doc(as('u1'), 'places/x12'), { ...base, lastModifiedBy: 'u1', website: 'https://example.com' }));
});
test('place extras: staff can update and clear them; users cannot', async () => {
  const meta = { updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' };
  const db = staff(['places.write']);
  await assertSucceeds(updateDoc(doc(db, 'places/p1'), { website: 'https://example.com', priceLevel: 3, amenities: ['family'], ...meta }));
  await assertSucceeds(updateDoc(doc(db, 'places/p1'), { website: deleteField(), priceLevel: deleteField(), amenities: deleteField(), ...meta }));
  await assertFails(updateDoc(doc(db, 'places/p1'), { priceLevel: 9, ...meta }));
  await assertFails(updateDoc(doc(as('u1'), 'places/p1'), { website: 'https://example.com', updatedAt: serverTimestamp(), lastModifiedBy: 'u1' }));
});
test('staff without permission cannot write places', async () => {
  const base = { ...PLACE, createdAt: serverTimestamp(), updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' };
  await assertFails(setDoc(doc(staff(['reports.manage']), 'places/x'), base));
});
test('user creates own experience with correct id', async () => {
  await assertSucceeds(putExp(as('u1'), 'experiences/p1_u1', exp()));
});
test('experience quick tags: known keys up to 4 are accepted; unknown, duplicates-over-cap and non-lists are rejected', async () => {
  await assertSucceeds(putExp(as('u1'), 'experiences/p1_u1', exp({ tags: ['good_service', 'clean'] })));
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ tags: ['bogus'] })));
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ tags: ['good_service', 'crowded', 'great_food', 'clean', 'quiet'] })));
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ tags: 'clean' })));
});
test('experience quick tags can be edited by the owner (back to pending) but not by others', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'experiences/p1_u1'), { ...exp({ createdAt: Timestamp.now(), updatedAt: Timestamp.now() }), status: 'approved' });
    await seedRating(ctx.firestore());
  });
  const patch = { tags: ['quiet'], status: 'pending', updatedAt: serverTimestamp() };
  await assertSucceeds(updateDoc(doc(as('u1'), 'experiences/p1_u1'), patch));
  await assertFails(updateDoc(doc(as('u2'), 'experiences/p1_u1'), patch));
});
test('experience: wrong id, forged status, bad rating, unverified email are rejected', async () => {
  await assertFails(putExp(as('u1'), 'experiences/p1_zzz', exp()));
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ status: 'approved' })));
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ rating: 6 })));
  await assertFails(putExp(as('u1', { email_verified: false }), 'experiences/p1_u1', exp()));
});
test('experience may carry at most one video URL; videos must be a list', async () => {
  await assertSucceeds(putExp(as('u1'), 'experiences/p1_u1', exp({ videos: [expUrl('u1', 'p1_u1', 'v.mp4')] })));
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ videos: [expUrl('u1', 'p1_u1', 'a.mp4'), expUrl('u1', 'p1_u1', 'b.mp4')] })));
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ videos: expUrl('u1', 'p1_u1', 'v.mp4') })));
});
test('T21 a video poster: one image URL from the own experience folder, optional, list only', async () => {
  const v = expUrl('u1', 'p1_u1', 'v.mp4'), t = expUrl('u1', 'p1_u1', 't.jpg');
  // Each write is a create: remove only the experience between writes (the seeded place and user must stay), because a second
  // write to the same id would be an update, which other rules judge.
  const put = async (over) => {
    await env.withSecurityRulesDisabled(async (ctx) => { await deleteDoc(doc(ctx.firestore(), 'experiences/p1_u1')); });
    return putExp(as('u1'), 'experiences/p1_u1', exp(over));
  };
  await assertSucceeds(put({ videos: [v], videoThumbs: [t] }));
  await assertSucceeds(put({ videos: [v] }), 'older videos have no poster');
  await assertFails(put({ videos: [v], videoThumbs: [t, expUrl('u1', 'p1_u1', 't2.jpg')] }), 'at most one');
  await assertFails(put({ videos: [v], videoThumbs: t }), 'must be a list');
  await assertFails(put({ videos: [v], videoThumbs: ['https://evil.example.com/t.jpg'] }));
  await assertFails(put({ videos: [v], videoThumbs: [`${OTHER_BUCKET}experiences%2Fu1%2Fp1_u1%2Ft.jpg?alt=media&token=t`] }), 'foreign bucket');
  await assertFails(put({ videos: [v], videoThumbs: [expUrl('u2', 'p1_u2', 't.jpg')] }), "someone else's folder");
});
test('T21 the owner can add or replace the poster in an edit; another user cannot', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'experiences/p1_u1'), { ...exp({ createdAt: Timestamp.now(), updatedAt: Timestamp.now() }), status: 'approved' });
    await seedRating(ctx.firestore());
  });
  const patch = { videos: [expUrl('u1', 'p1_u1', 'v.mp4')], videoThumbs: [expUrl('u1', 'p1_u1', 't.jpg')], status: 'pending', updatedAt: serverTimestamp() };
  await assertFails(updateDoc(doc(as('u2'), 'experiences/p1_u1'), patch));
  await assertSucceeds(updateDoc(doc(as('u1'), 'experiences/p1_u1'), patch));
});
test('T28-5 attendee experience: needs a started, published event of the same place with its exact title', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    const f = ctx.firestore(); const past = Timestamp.fromMillis(Date.now() - 86_400_000);
    const ev = { title: 'مهرجان', cityId: 'khartoum', locationText: 'x', createdAt: Timestamp.now(), updatedAt: Timestamp.now() };
    await setDoc(doc(f, 'events/started'), { ...ev, placeId: 'p1', startsAt: past, status: 'published' });
    await setDoc(doc(f, 'events/future'), { ...ev, placeId: 'p1', startsAt: Timestamp.fromMillis(Date.now() + 86_400_000), status: 'published' });
    await setDoc(doc(f, 'events/other'), { ...ev, placeId: 'p9', startsAt: past, status: 'published' });
    await setDoc(doc(f, 'events/hidden'), { ...ev, placeId: 'p1', startsAt: past, status: 'draft' });
  });
  const ok = exp({ eventId: 'started', eventTitle: 'مهرجان' });
  await assertSucceeds(putExp(as('u1'), 'experiences/p1_u1', ok));
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ eventId: 'started', eventTitle: 'عنوان مزوّر' })));
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ eventId: 'future', eventTitle: 'مهرجان' })));
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ eventId: 'other', eventTitle: 'مهرجان' })));
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ eventId: 'hidden', eventTitle: 'مهرجان' })));
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ eventId: 'missing', eventTitle: 'مهرجان' })));
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ eventId: 'started' })));
});
test('T28-5 an attendee experience can be edited while the event link stays as it was, but the link cannot be forged later', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    const f = ctx.firestore();
    await setDoc(doc(f, 'events/gone'), { title: 'ملغاة', cityId: 'khartoum', locationText: 'x', placeId: 'p1', startsAt: Timestamp.fromMillis(Date.now() - 86_400_000), status: 'cancelled', createdAt: Timestamp.now(), updatedAt: Timestamp.now() });
    await setDoc(doc(f, 'experiences/p1_u1'), { ...exp({ createdAt: Timestamp.now(), updatedAt: Timestamp.now() }), status: 'approved', eventId: 'gone', eventTitle: 'ملغاة' });
    await seedRating(f);
  });
  await assertSucceeds(updateDoc(doc(as('u1'), 'experiences/p1_u1'), { text: 'تعديل', status: 'pending', updatedAt: serverTimestamp() }));
  await assertFails(updateDoc(doc(as('u1'), 'experiences/p1_u1'), { eventId: 'other', eventTitle: 'x', status: 'pending', updatedAt: serverTimestamp() }));
});
test('experience on an archived place is rejected', async () => {
  await assertFails(putExp(as('u1'), 'experiences/p2_u1', exp({ placeId: 'p2' })));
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
  await env.withSecurityRulesDisabled(async (ctx) => { // u2's stored experience has a photo and its rating, as every one written after S5 does
    await updateDoc(doc(ctx.firestore(), 'experiences/p1_u2'), { photos: [expUrl('u2', 'p1_u2', 'a.jpg')] });
    await seedRating(ctx.firestore(), 'p1_u2', 4);
  });
  const db = as('u2');
  await assertSucceeds(updateDoc(doc(db, 'experiences/p1_u2'), { text: 'محدّث', updatedAt: serverTimestamp() }));
  await assertFails(updateDoc(doc(db, 'experiences/p1_u2'), { likeCount: 99, updatedAt: serverTimestamp() }));
  await assertFails(updateDoc(doc(db, 'experiences/p1_u2'), { status: 'approved', updatedAt: serverTimestamp() }));
});
test('likes: only own id', async () => {
  await assertSucceeds(put(as('u1'), 'likes/p1_u3_u1', { experienceId: 'p1_u3', userId: 'u1', createdAt: serverTimestamp() }));
  await assertFails(put(as('u1'), 'likes/p1_u3_u2', { experienceId: 'p1_u3', userId: 'u2', createdAt: serverTimestamp() }));
});
test('reports: create ok, normal users cannot list/read others', async () => {
  const r = { reporterId: 'u1', targetType: 'experience', targetId: 'p1_u3', reason: 'spam', status: 'new', createdAt: serverTimestamp() };
  await assertSucceeds(put(as('u1'), 'reports/r1', r));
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
  await assertSucceeds(put(as('u1'), 'comments/c1', comment()));
  await assertFails(put(as('u1'), 'comments/c2', comment({ experienceId: 'p1_u2' }))); // pending experience
  await assertFails(put(as('u1'), 'comments/c3', comment({ userId: 'u2' })));
  await assertFails(put(as('u1'), 'comments/c4', comment({ userName: 'منتحل' })));
  await assertFails(put(as('u1'), 'comments/c5', comment({ status: 'hidden' })));
  await assertFails(put(as('u1'), 'comments/c6', comment({ text: '' })));
  await assertFails(put(as('u1', { email_verified: false }), 'comments/c7', comment()));
});
test('comments: a reply must answer an existing comment of the same experience; the author can edit the text only', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await put(ctx.firestore(), 'comments/root', { experienceId: 'p1_u3', userId: 'u2', userName: 'أحمد', text: 'x', status: 'visible' });
    await put(ctx.firestore(), 'comments/other', { experienceId: 'p1_u4', userId: 'u2', userName: 'أحمد', text: 'x', status: 'visible' });
  });
  await assertSucceeds(put(as('u1'), 'comments/r1', comment({ parentId: 'root' })));
  await assertFails(put(as('u1'), 'comments/r2', comment({ parentId: 'missing' })));
  await assertFails(put(as('u1'), 'comments/r3', comment({ parentId: 'other' }))); // another experience
  await assertFails(put(as('u1'), 'comments/r4', comment({ parentId: 5 })));
  await assertSucceeds(updateDoc(doc(as('u1'), 'comments/r1'), { text: 'نص معدّل' }));
  await assertFails(updateDoc(doc(as('u1'), 'comments/r1'), { text: 'نص', parentId: 'other' }));
});
test('comments: hidden ones are visible only to the author and moderators; only moderators can hide', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await put(ctx.firestore(), 'comments/h1', { experienceId: 'p1_u3', userId: 'u2', userName: 'أحمد', text: 'x', status: 'hidden' });
    await put(ctx.firestore(), 'comments/v1', { experienceId: 'p1_u3', userId: 'u2', userName: 'أحمد', text: 'x', status: 'visible' });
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
    await put(ctx.firestore(), 'comments/d1', { experienceId: 'p1_u3', userId: 'u2', userName: 'أحمد', text: 'x', status: 'visible' });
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
    await put(ctx.firestore(), 'likes/p1_u3_u2', { experienceId: 'p1_u3', userId: 'u2' });
  });
  await assertFails(getDoc(doc(as('u1'), 'likes/p1_u3_u2')));
  await assertSucceeds(getDoc(doc(as('u2'), 'likes/p1_u3_u2')));
});

test('helpful (batch 6): only own id, only the three fields, readable only under your own id', async () => {
  const h = (uid, over = {}) => ({ experienceId: 'p1_u3', userId: uid, createdAt: serverTimestamp(), ...over });
  await assertSucceeds(put(as('u1'), 'helpful/p1_u3_u1', h('u1')));
  await assertFails(put(as('u1'), 'helpful/p1_u3_u2', h('u2'))); // someone else's id
  await assertFails(put(as('u2'), 'helpful/p1_u3_u2', h('u2', { extra: 1 }))); // a stray field
  await assertFails(put(as('u2'), 'helpful/other_u2', h('u2'))); // id does not match the experience
  await assertFails(getDoc(doc(as('u2'), 'helpful/p1_u3_u1')));
  await assertSucceeds(getDoc(doc(as('u1'), 'helpful/p1_u3_u1')));
  await assertSucceeds(deleteDoc(doc(as('u1'), 'helpful/p1_u3_u1')));
});
test('helpful (batch 6): a guest, a blocked pair and a write without the counter bump are refused', async () => {
  const g = env.authenticatedContext('g1', { firebase: { sign_in_provider: 'anonymous' } }).firestore();
  await assertFails(setDoc(doc(g, 'helpful/p1_u3_g1'), { experienceId: 'p1_u3', userId: 'g1', createdAt: serverTimestamp() }));
  await assertFails(setDoc(doc(as('u1'), 'helpful/p1_u3_u1'), { experienceId: 'p1_u3', userId: 'u1', createdAt: serverTimestamp() })); // no bump
  await env.withSecurityRulesDisabled(async (ctx) => { await setDoc(doc(ctx.firestore(), 'users/u3/blocked/u1'), { userId: 'u1' }); });
  await assertFails(put(as('u1'), 'helpful/p1_u3_u1', { experienceId: 'p1_u3', userId: 'u1', createdAt: serverTimestamp() }));
});

test("batch 6 author profile: anyone signed in reads another user's public profile and published experiences, never the unpublished ones", async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'users/u3'), { displayName: 'منى', status: 'active', createdAt: Timestamp.now() });
    await setDoc(doc(ctx.firestore(), 'experiences/p2_u3'), { userId: 'u3', placeId: 'p2', status: 'pending', rating: 3, text: 'قيد المراجعة', photos: [] });
  });
  await assertSucceeds(getDoc(doc(as('u1'), 'users/u3'))); // profile document
  await assertSucceeds(getDocs(query(collection(as('u1'), 'experiences'), where('userId', '==', 'u3'), where('status', '==', 'approved'))));
  await assertSucceeds(getCountFromServer(query(collection(as('u1'), 'experiences'), where('userId', '==', 'u3'), where('status', '==', 'approved'))));
  await assertFails(getDocs(query(collection(as('u1'), 'experiences'), where('userId', '==', 'u3')))); // would include the pending one
  await assertFails(getDocs(collection(as('u1'), 'users'))); // no listing of profiles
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
    await put(ctx.firestore(), 'reports/r9', { reporterId: 'u1', targetType: 'user', targetId: 'u2', reason: 'spam', status: 'new' });
  });
  await assertFails(updateDoc(doc(as('u1'), 'reports/r9'), { status: 'resolved' }));
  await assertFails(updateDoc(doc(staff(['reports.manage']), 'reports/r9'), { status: 'resolved' }));
  await assertFails(deleteDoc(doc(as('u1'), 'reports/r9')));
});
// T08: giving a report back to the queue is the `releaseReport` function only; the client cannot do it with a direct write.
test('reports: a holder cannot release their report with a direct write', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await put(ctx.firestore(), 'reports/r10', { reporterId: 'u1', targetType: 'user', targetId: 'u2', reason: 'spam', status: 'in_review', handledBy: 'staff1' });
  });
  const holder = staff(['reports.manage']); // uid staff1 holds the report
  await assertFails(updateDoc(doc(holder, 'reports/r10'), { status: 'new' }));
  await assertFails(updateDoc(doc(holder, 'reports/r10'), { status: 'new', handledBy: deleteField() }));
  await assertFails(updateDoc(doc(as('u1'), 'reports/r10'), { status: 'new', handledBy: deleteField() })); // the reporter either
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
test('events: T28-4 featured must be a boolean; a scheduled event needs publishAt not after startsAt and is hidden from users', async () => {
  const db = staff(['events.write']);
  const at = (ms) => Timestamp.fromMillis(Date.now() + ms);
  await assertSucceeds(setDoc(doc(db, 'events/f1'), EV({ featured: true })));
  await assertFails(setDoc(doc(db, 'events/f2'), EV({ featured: 'yes' })));
  await assertSucceeds(setDoc(doc(db, 'events/s1'), EV({ status: 'scheduled', publishAt: at(3_600_000) })));
  await assertFails(setDoc(doc(db, 'events/s2'), EV({ status: 'scheduled' })));
  await assertFails(setDoc(doc(db, 'events/s3'), EV({ status: 'scheduled', publishAt: at(2 * 86_400_000) })));
  await assertFails(setDoc(doc(db, 'events/s4'), EV({ publishAt: 'soon' })));
  await assertFails(getDoc(doc(as('u1'), 'events/s1')));
  await assertFails(setDoc(doc(as('u1'), 'events/s5'), EV({ featured: true, lastModifiedBy: 'u1' })));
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
  await assertSucceeds(put(as('u1'), 'reports/r1', r()));
  await assertFails(put(as('u1'), 'reports/r2', r({ reporterId: 'u2' })));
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
test('saved experiences: the owner bookmarks an approved experience and removes it; pending, forged ids and other users are refused', async () => {
  const save = (db, uid, id, over = {}) => setDoc(doc(db, `users/${uid}/savedExperiences/${id}`), { experienceId: id, createdAt: serverTimestamp(), ...over });
  await assertSucceeds(save(as('u1'), 'u1', 'p1_u3'));
  await assertSucceeds(getDoc(doc(as('u1'), 'users/u1/savedExperiences/p1_u3')));
  await assertFails(save(as('u1'), 'u1', 'p1_u2')); // pending: not public yet
  await assertFails(save(as('u1'), 'u1', 'missing')); // no such experience
  await assertFails(save(as('u1'), 'u1', 'p1_u3', { experienceId: 'p1_u2' })); // id must match the document id
  await assertFails(save(as('u2'), 'u1', 'p1_u3')); // someone else's list
  await assertFails(getDoc(doc(as('u2'), 'users/u1/savedExperiences/p1_u3')));
  await assertSucceeds(deleteDoc(doc(as('u1'), 'users/u1/savedExperiences/p1_u3')));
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

test('T28-2 interested events: the owner marks interest in a published event and clears it; drafts, forged ids, extra fields and other users are refused', async () => {
  const mark = (db, uid, id, over = {}) => setDoc(doc(db, `users/${uid}/interestedEvents/${id}`), { eventId: id, createdAt: serverTimestamp(), ...over });
  await assertSucceeds(mark(as('u1'), 'u1', 'evPub'));
  await assertSucceeds(getDoc(doc(as('u1'), 'users/u1/interestedEvents/evPub')));
  await assertFails(mark(as('u1'), 'u1', 'evDraft')); // not published
  await assertFails(mark(as('u1'), 'u1', 'missing')); // no such event
  await assertFails(mark(as('u1'), 'u1', 'evPub2', { eventId: 'evPub' })); // id must match the document id
  await assertFails(mark(as('u1'), 'u1', 'evPub', { extra: 1 })); // no extra fields
  await assertFails(mark(as('u2'), 'u1', 'evPub')); // someone else's list
  await assertFails(mark(as('u1', { email_verified: false }), 'u1', 'evPub'));
  await assertFails(getDoc(doc(as('u2'), 'users/u1/interestedEvents/evPub')));
  await assertFails(updateDoc(doc(as('u1'), 'users/u1/interestedEvents/evPub'), { createdAt: serverTimestamp() })); // no updates
  await assertSucceeds(deleteDoc(doc(as('u1'), 'users/u1/interestedEvents/evPub')));
});
test('T28-2 a user cannot write the interest counter, and staff editing an event does not need it', async () => {
  await assertFails(updateDoc(doc(as('u1'), 'events/evPub'), { interestedCount: 99 }));
  await assertFails(updateDoc(doc(staff(['events.write']), 'events/evPub'), { interestedCount: 99, updatedAt: serverTimestamp(), lastModifiedBy: 'staff1' }));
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
    await put(db, 'reports/r1', { targetType: 'comment', targetId: 'c1', reason: 'spam', status: 'new', reporterId: 'u1', createdAt: Timestamp.now() });
    await put(db, 'reports/r2', { targetType: 'comment', targetId: 'c2', reason: 'spam', status: 'resolved', reporterId: 'u1', createdAt: Timestamp.now() });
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

test('T30 city time zone: taxonomy.write sets a well-formed IANA id on a city; bad shapes and other roles are refused', async () => {
  const city = (extra = {}, uid = 'staff1') => ({ name: 'الخرطوم', active: true, order: 1, lastModifiedBy: uid, ...extra });
  const ref = (db) => doc(db, 'cities/khartoum');
  await assertSucceeds(setDoc(ref(staff(['taxonomy.write'])), city({ timeZone: 'Africa/Khartoum' })));
  await assertSucceeds(setDoc(ref(staff(['taxonomy.write'])), city({ timeZone: 'America/Argentina/Buenos_Aires' })));
  await assertSucceeds(setDoc(ref(staff(['taxonomy.write'])), city({ timeZone: 'UTC' })));
  await assertSucceeds(setDoc(ref(staff(['taxonomy.write'])), city())); // no zone: falls back to the device zone
  await assertFails(setDoc(ref(staff(['taxonomy.write'])), city({ timeZone: '' })));
  await assertFails(setDoc(ref(staff(['taxonomy.write'])), city({ timeZone: 'Khartoum' }))); // not region/city
  await assertFails(setDoc(ref(staff(['taxonomy.write'])), city({ timeZone: 'Africa/Khartoum; drop' })));
  await assertFails(setDoc(ref(staff(['taxonomy.write'])), city({ timeZone: 12 })));
  await assertFails(setDoc(ref(staff(['taxonomy.write'])), city({ timeZone: 'A/' + 'x'.repeat(70) })));
  await assertFails(setDoc(ref(staff(['audit.read'])), city({ timeZone: 'Africa/Khartoum' }))); // staff without taxonomy.write
  await assertFails(setDoc(ref(as('u1')), city({ timeZone: 'Africa/Khartoum' }, 'u1'))); // a regular user
  await assertSucceeds(getDoc(ref(as('u1')))); // every signed-in user reads it to judge "open now"
});

test('T27 minimum version: only settings.write sets a valid minUserVersionCode; unknown documents, bad shapes and deletes are refused', async () => {
  const v = (code, uid = 'staff1', extra = {}) => ({ minUserVersionCode: code, lastModifiedBy: uid, updatedAt: serverTimestamp(), ...extra });
  const ref = (db) => doc(db, 'app_settings/versions');
  await assertSucceeds(setDoc(ref(staff(['settings.write'])), v(12)));
  await assertSucceeds(setDoc(ref(staff(['settings.write'])), v(0))); // 0 = every version may run
  await assertSucceeds(setDoc(ref(staff(['settings.write'])), v(2100000000)));
  await assertSucceeds(getDoc(ref(as('u1')))); // the user app reads it to decide on the update screen
  await assertFails(getDoc(ref(anon())));
  await assertFails(setDoc(ref(as('u1')), v(99, 'u1'))); // a regular user cannot force an update on everyone
  await assertFails(setDoc(ref(staff(['audit.read'])), v(12))); // staff without settings.write cannot
  await assertFails(setDoc(ref(staff(['settings.write'])), v(12, 'someone-else'))); // lastModifiedBy must be the caller
  await assertFails(setDoc(ref(staff(['settings.write'])), v(-1)));
  await assertFails(setDoc(ref(staff(['settings.write'])), v(2100000001)));
  await assertFails(setDoc(ref(staff(['settings.write'])), v(1.5)));
  await assertFails(setDoc(ref(staff(['settings.write'])), v('12')));
  await assertFails(setDoc(ref(staff(['settings.write'])), v(12, 'staff1', { extra: true }))); // no unknown keys
  await assertFails(setDoc(ref(staff(['settings.write'])), { minUserVersionCode: 12, lastModifiedBy: 'staff1', updatedAt: Timestamp.fromMillis(1) })); // not the server time
  await assertFails(setDoc(doc(staff(['settings.write']), 'app_settings/other'), v(12))); // only the known documents
  await assertFails(setDoc(doc(staff(['settings.write']), 'app_settings/maintenance'), { enabled: 'yes', lastModifiedBy: 'staff1', updatedAt: serverTimestamp() }));
  await assertFails(deleteDoc(ref(staff(['settings.write'])))); // no client deletes (a deleted doc would silently drop the minimum)
  await assertFails(deleteDoc(ref(as('root', { admin: true, superAdmin: true }))));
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
  await assertSucceeds(putExp(as('u1'), 'experiences/p1_u1', exp({ photos: ok })));
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ photos: ['https://evil.example.com/a.jpg'] })));
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ photos: [ok[0], 'https://evil.example.com/b.jpg'] })));
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ photos: [expUrl('u2', 'p1_u2', 'a.jpg')] }))); // someone else's file
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ photos: [123] })));
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ videos: ['https://evil.example.com/v.mp4'] })));
  await assertFails(putExp(guest('g1', { email_verified: true }), 'experiences/p1_g1', exp({ userId: 'g1' }))); // guests cannot write
});
test('D03 experience update: new external link is rejected, own Storage link keeps working', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'experiences/p1_u1'), { ...exp({ createdAt: Timestamp.now(), updatedAt: Timestamp.now() }), status: 'approved' });
    await seedRating(ctx.firestore());
  });
  const patch = (photos) => ({ photos, status: 'pending', updatedAt: serverTimestamp() });
  await assertFails(updateDoc(doc(as('u1'), 'experiences/p1_u1'), patch(['https://evil.example.com/a.jpg'])));
  await assertSucceeds(updateDoc(doc(as('u1'), 'experiences/p1_u1'), patch([expUrl('u1', 'p1_u1', 'a.jpg')])));
});
test('D03 guests cannot write comments, likes or reports', async () => {
  const g = guest('g1', { email_verified: true });
  await assertFails(put(g, 'likes/p1_u3_g1', { experienceId: 'p1_u3', userId: 'g1', createdAt: serverTimestamp() }));
  await assertFails(put(g, 'reports/r1', { reporterId: 'g1', targetType: 'place', targetId: 'p1', reason: 'spam', status: 'new', createdAt: serverTimestamp() }));
});

// ---------- D05: a banned account cannot write, even with a token minted before the ban ----------
const ban = (uid, status = 'banned') => env.withSecurityRulesDisabled(async (ctx) => {
  await setDoc(doc(ctx.firestore(), `users/${uid}`), { displayName: uid === 'u1' ? 'سارة' : 'أحمد', status });
});
test('D05 banned user (valid token) cannot create experiences, comments, likes or reports', async () => {
  await ban('u1');
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp()));
  await assertFails(put(as('u1'), 'comments/c1', comment()));
  await assertFails(put(as('u1'), 'likes/p1_u3_u1', { experienceId: 'p1_u3', userId: 'u1', createdAt: serverTimestamp() }));
  await assertFails(put(as('u1'), 'reports/r1', { reporterId: 'u1', targetType: 'place', targetId: 'p1', reason: 'spam', status: 'new', createdAt: serverTimestamp() }));
});
test('D05 banned user cannot edit an existing experience or comment; other users are unaffected', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'experiences/p1_u1'), { ...exp({ createdAt: Timestamp.now(), updatedAt: Timestamp.now() }), status: 'approved' });
    await seedRating(ctx.firestore());
    await put(ctx.firestore(), 'comments/mine', { experienceId: 'p1_u3', userId: 'u1', userName: 'سارة', text: 'x', status: 'visible' });
  });
  await ban('u1');
  await assertFails(updateDoc(doc(as('u1'), 'experiences/p1_u1'), { text: 'جديد', status: 'pending', updatedAt: serverTimestamp() }));
  await assertFails(updateDoc(doc(as('u1'), 'comments/mine'), { text: 'جديد' }));
  await assertSucceeds(put(as('u2'), 'comments/c2', comment({ userId: 'u2', userName: 'أحمد' }))); // u2 is active
});
test('D05 unbanned (status active) writes again; legacy profile without status and a missing profile are not locked out', async () => {
  await ban('u1');
  await assertFails(put(as('u1'), 'comments/c1', comment()));
  await ban('u1', 'active');
  await assertSucceeds(put(as('u1'), 'comments/c1', comment()));
  await env.withSecurityRulesDisabled(async (ctx) => { await setDoc(doc(ctx.firestore(), 'users/legacy'), { displayName: 'قديم' }); });
  await assertSucceeds(put(as('legacy'), 'likes/p1_u3_legacy', { experienceId: 'p1_u3', userId: 'legacy', createdAt: serverTimestamp() }));
  await assertSucceeds(put(as('nodoc'), 'likes/p1_u3_nodoc', { experienceId: 'p1_u3', userId: 'nodoc', createdAt: serverTimestamp() }));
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

// T01: media URLs must come from this project's own bucket, not just any Firebase Storage bucket.
test('T01: avatar and experience URLs from another bucket are rejected', async () => {
  const otherAvatar = `${OTHER_BUCKET}avatars%2Fu1%2Fa.jpg?alt=media&token=t`;
  const otherExp = `${OTHER_BUCKET}experiences%2Fu1%2Fp1_u1%2Fa.jpg?alt=media&token=t`;
  await assertFails(updateDoc(doc(as('u1'), 'users/u1'), { photoUrl: otherAvatar }));
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ photos: [otherExp] })));
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ videos: [otherExp.replace('a.jpg', 'v.mp4')] })));
  await assertSucceeds(updateDoc(doc(as('u1'), 'users/u1'), { photoUrl: avatarUrl('u1', 'a.jpg') })); // own bucket still works
});
test('T01: a bucket name that only starts with ours is rejected', async () => {
  const lookalike = 'https://firebasestorage.googleapis.com/v0/b/demo-bucket.evil/o/';
  await assertFails(updateDoc(doc(as('u1'), 'users/u1'), { photoUrl: `${lookalike}avatars%2Fu1%2Fa.jpg?alt=media&token=t` }));
});

// T03: a banned account (valid, older token) cannot write its profile, saved places, groups, saved events or blocks.
test('T03 banned user cannot update profile, save places/events, edit groups or block users', async () => {
  await ban('u1');
  await assertFails(updateDoc(doc(as('u1'), 'users/u1'), { bio: 'x' }));
  await assertFails(setDoc(doc(as('u1'), 'users/u1/savedPlaces/p2'), { placeId: 'p2', createdAt: serverTimestamp() }));
  await assertFails(updateDoc(doc(as('u1'), 'users/u1/savedPlaces/p1'), { groupIds: ['g1'] }));
  await assertFails(setDoc(doc(as('u1'), 'users/u1/groups/g2'), { name: 'جديد', createdAt: serverTimestamp(), updatedAt: serverTimestamp() }));
  await assertFails(updateDoc(doc(as('u1'), 'users/u1/groups/g1'), { name: 'تعديل', updatedAt: serverTimestamp() }));
  await assertFails(setDoc(doc(as('u1'), 'users/u1/savedEvents/evPub'), { eventId: 'evPub', createdAt: serverTimestamp() }));
  await assertFails(setDoc(doc(as('u1'), 'users/u1/blocked/u2'), { userId: 'u2', createdAt: serverTimestamp() }));
});
test('T03 the same writes succeed for an active user and after unban', async () => {
  await assertSucceeds(updateDoc(doc(as('u1'), 'users/u1'), { bio: 'x' }));
  await assertSucceeds(setDoc(doc(as('u1'), 'users/u1/blocked/u2'), { userId: 'u2', createdAt: serverTimestamp() }));
  await ban('u1');
  await assertFails(updateDoc(doc(as('u1'), 'users/u1'), { bio: 'y' }));
  await ban('u1', 'active');
  await assertSucceeds(updateDoc(doc(as('u1'), 'users/u1'), { bio: 'y' }));
  await assertSucceeds(setDoc(doc(as('u1'), 'users/u1/groups/g2'), { name: 'جديد', createdAt: serverTimestamp(), updatedAt: serverTimestamp() }));
});

// T09: while maintenance is on, user writes are refused by the rules themselves; staff are exempt and reads stay open.
const setMaintenance = (enabled) => env.withSecurityRulesDisabled(async (ctx) => {
  await setDoc(doc(ctx.firestore(), 'app_settings/maintenance'), { enabled, lastModifiedBy: 'staff1' });
});
const maintReport = (uid) => ({ reporterId: uid, targetType: 'user', targetId: 'u2', reason: 'spam', status: 'new', createdAt: serverTimestamp() });
test('T09 during maintenance a regular user cannot write profile, blocks, groups or reports, but can still read', async () => {
  await setMaintenance(true);
  await assertFails(updateDoc(doc(as('u1'), 'users/u1'), { bio: 'x' }));
  await assertFails(setDoc(doc(as('u1'), 'users/u1/blocked/u2'), { userId: 'u2', createdAt: serverTimestamp() }));
  await assertFails(setDoc(doc(as('u1'), 'users/u1/groups/g2'), { name: 'جديد', createdAt: serverTimestamp(), updatedAt: serverTimestamp() }));
  await assertFails(put(as('u1'), 'reports/m1', maintReport('u1')));
  await assertSucceeds(getDoc(doc(as('u1'), 'users/u1')));
  await assertSucceeds(getDoc(doc(as('u1'), 'app_settings/maintenance'))); // the app must still read the flag to show its screen
});
test('T09 staff are exempt from maintenance', async () => {
  await setMaintenance(true);
  await assertSucceeds(put(staff(['reports.manage']), 'reports/m2', maintReport('staff1')));
});
test('T09 writes work again when maintenance is off or the flag document does not exist', async () => {
  await assertSucceeds(updateDoc(doc(as('u1'), 'users/u1'), { bio: 'a' })); // no flag document
  await setMaintenance(true);
  await assertFails(updateDoc(doc(as('u1'), 'users/u1'), { bio: 'b' }));
  await setMaintenance(false);
  await assertSucceeds(updateDoc(doc(as('u1'), 'users/u1'), { bio: 'c' }));
});
test('T09 a banned account stays refused when maintenance is off', async () => {
  await setMaintenance(false);
  await ban('u1');
  await assertFails(updateDoc(doc(as('u1'), 'users/u1'), { bio: 'x' }));
});

// edit.md §6: the author of an experience cannot like it (p1_u3 belongs to u3); everyone else still can.
test('P1 a user cannot like their own experience', async () => {
  await assertFails(put(as('u3'), 'likes/p1_u3_u3', { experienceId: 'p1_u3', userId: 'u3', createdAt: serverTimestamp() }));
  await assertSucceeds(put(as('u1'), 'likes/p1_u3_u1', { experienceId: 'p1_u3', userId: 'u1', createdAt: serverTimestamp() }));
});

// T10: a block is enforced by the rules in both directions for comments, replies and likes (the author of p1_u3 is u3).
const block = (by, other) => env.withSecurityRulesDisabled(async (ctx) => {
  await setDoc(doc(ctx.firestore(), `users/${by}/blocked/${other}`), { userId: other, createdAt: Timestamp.now() });
});
const unblock = (by, other) => env.withSecurityRulesDisabled(async (ctx) => { await deleteDoc(doc(ctx.firestore(), `users/${by}/blocked/${other}`)); });
const like = (uid) => ({ experienceId: 'p1_u3', userId: uid, createdAt: serverTimestamp() });
test('T10 a user blocked by the experience author cannot comment on it or like it; others still can', async () => {
  await block('u3', 'u1');
  await assertFails(put(as('u1'), 'comments/b1', comment()));
  await assertFails(put(as('u1'), 'likes/p1_u3_u1', like('u1')));
  await assertSucceeds(put(as('u2'), 'comments/b2', comment({ userId: 'u2', userName: 'أحمد' })));
  await assertSucceeds(put(as('u2'), 'likes/p1_u3_u2', like('u2')));
});
test('T10 the block works the other way too: a user who blocked the author cannot comment on or like their experience', async () => {
  await block('u1', 'u3');
  await assertFails(put(as('u1'), 'comments/b3', comment()));
  await assertFails(put(as('u1'), 'likes/p1_u3_u1', like('u1')));
});
test('T10 unblocking restores commenting and liking', async () => {
  await block('u3', 'u1');
  await assertFails(put(as('u1'), 'comments/b4', comment()));
  await unblock('u3', 'u1');
  await assertSucceeds(put(as('u1'), 'comments/b4', comment()));
  await assertSucceeds(put(as('u1'), 'likes/p1_u3_u1', like('u1')));
});
test('T10 a block between two other users changes nothing for a third', async () => {
  await block('u2', 'u3');
  await assertSucceeds(put(as('u1'), 'comments/b5', comment()));
  await assertSucceeds(put(as('u1'), 'likes/p1_u3_u1', like('u1')));
});
test('T10 a reply to a comment whose author blocked you is refused; to anyone else it is allowed', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await put(ctx.firestore(), 'comments/parent', { experienceId: 'p1_u3', userId: 'u2', userName: 'أحمد', text: 'x', status: 'visible' });
  });
  await assertSucceeds(put(as('u1'), 'comments/r1', comment({ parentId: 'parent' })));
  await block('u2', 'u1');
  await assertFails(put(as('u1'), 'comments/r2', comment({ parentId: 'parent' })));
  await assertSucceeds(put(as('u1'), 'comments/r3', comment())); // a top-level comment is not affected by u2's block
});
test('T10 a user cannot read who blocked them (the block list stays private)', async () => {
  await block('u3', 'u1');
  await assertFails(getDoc(doc(as('u1'), 'users/u3/blocked/u1')));
  await assertSucceeds(getDoc(doc(as('u3'), 'users/u3/blocked/u1')));
});

// T11: rate limits (comments 20 / 10 min, likes 60 / 10 min, reports 10 / hour) via the per-user counter users/{uid}/limits/{kind}.
const counter = (over = {}) => ({ start: serverTimestamp(), count: 1, at: serverTimestamp(), lastId: 'x', ...over });
const seedCounter = (uid, kind, data) => env.withSecurityRulesDisabled(async (ctx) => { await setDoc(doc(ctx.firestore(), `users/${uid}/limits/${kind}`), data); });
test('T11 a comment, like or report without a counter bump in the same batch is refused', async () => {
  await assertFails(setDoc(doc(as('u1'), 'comments/n1'), comment()));
  await assertFails(setDoc(doc(as('u1'), 'likes/p1_u3_u1'), like('u1')));
  await assertFails(setDoc(doc(as('u1'), 'reports/n3'), maintReport('u1')));
});
test('T11 a bump that names a different document does not cover the write', async () => {
  const db = as('u1');
  const b = writeBatch(db);
  b.set(doc(db, 'users/u1/limits/comments'), counter({ lastId: 'someone-else' }));
  b.set(doc(db, 'comments/n4'), comment());
  await assertFails(b.commit());
});
test('T11 one bump covers one document: a batch with two comments is refused', async () => {
  const db = as('u1');
  const b = writeBatch(db);
  b.set(doc(db, 'users/u1/limits/comments'), counter({ lastId: 'n5' }));
  b.set(doc(db, 'comments/n5'), comment());
  b.set(doc(db, 'comments/n6'), comment({ text: 'ثانٍ' }));
  await assertFails(b.commit());
});
test('T11 comments: 20 in a window pass, the 21st is refused', async () => {
  for (let i = 1; i <= 20; i++) await assertSucceeds(put(as('u1'), `comments/m${i}`, comment({ text: `تعليق ${i}` })));
  await assertFails(put(as('u1'), 'comments/m21', comment({ text: 'زيادة' })));
  await assertSucceeds(put(as('u2'), 'comments/other', comment({ userId: 'u2', userName: 'أحمد' }))); // the limit is per user
});
test('T11 reports: 10 in a window pass, the 11th is refused', async () => {
  for (let i = 1; i <= 10; i++) await assertSucceeds(put(as('u1'), `reports/q${i}`, maintReport('u1')));
  await assertFails(put(as('u1'), 'reports/q11', maintReport('u1')));
});
test('T11 likes: the limit is 60 per window', async () => {
  await seedCounter('u1', 'likes', { start: Timestamp.now(), count: 60, at: Timestamp.now(), lastId: 'old' });
  await assertFails(put(as('u1'), 'likes/p1_u3_u1', like('u1')));
  await seedCounter('u1', 'likes', { start: Timestamp.now(), count: 59, at: Timestamp.now(), lastId: 'old' });
  await assertSucceeds(put(as('u1'), 'likes/p1_u3_u1', like('u1')));
});
test('T11 the counter cannot be reset, deleted, forged or written for someone else', async () => {
  await assertSucceeds(put(as('u1'), 'comments/r1', comment()));
  const db = as('u1');
  await assertFails(setDoc(doc(db, 'users/u1/limits/comments'), counter({ lastId: 'r1' }))); // back to count 1 inside the open window
  await assertFails(deleteDoc(doc(db, 'users/u1/limits/comments')));
  await assertFails(setDoc(doc(as('u2'), 'users/u1/limits/comments'), counter({ count: 2 })));
  await assertFails(updateDoc(doc(db, 'users/u1/limits/comments'), { count: 1, at: serverTimestamp(), lastId: 'r2' })); // a step back
  await assertFails(updateDoc(doc(db, 'users/u1/limits/comments'), { count: 5, at: serverTimestamp(), lastId: 'r2' })); // a jump
  await assertFails(setDoc(doc(db, 'users/u1/limits/other'), counter())); // only the three known kinds
  await assertSucceeds(getDoc(doc(db, 'users/u1/limits/comments')));
  await assertFails(getDoc(doc(as('u2'), 'users/u1/limits/comments')));
});
test('T11 an old bump cannot be reused later (at must equal the request time)', async () => {
  await seedCounter('u1', 'comments', { start: Timestamp.now(), count: 1, at: Timestamp.now(), lastId: 'reuse1' });
  await assertFails(setDoc(doc(as('u1'), 'comments/reuse1'), comment())); // no bump in this request
});
test('T11 after the window ends the counter may start again; inside it a fresh start is refused', async () => {
  const hoursAgo = (h) => Timestamp.fromMillis(Date.now() - h * 3600 * 1000);
  await seedCounter('u1', 'reports', { start: hoursAgo(2), count: 10, at: hoursAgo(2), lastId: 'old' });
  const db = as('u1');
  const fresh = writeBatch(db);
  fresh.set(doc(db, 'users/u1/limits/reports'), counter({ lastId: 'z1' }));
  fresh.set(doc(db, 'reports/z1'), maintReport('u1'));
  await assertSucceeds(fresh.commit());
  const again = writeBatch(db); // the window just opened: starting over again is a reset, refused
  again.set(doc(db, 'users/u1/limits/reports'), counter({ lastId: 'z2' }));
  again.set(doc(db, 'reports/z2'), maintReport('u1'));
  await assertFails(again.commit());
});
test('T11 a banned user cannot write counters, and removing a like is not limited', async () => {
  await ban('u1');
  await assertFails(setDoc(doc(as('u1'), 'users/u1/limits/likes'), counter()));
  await ban('u1', 'active');
  await seedCounter('u1', 'likes', { start: Timestamp.now(), count: 60, at: Timestamp.now(), lastId: 'old' });
  await env.withSecurityRulesDisabled(async (ctx) => { await setDoc(doc(ctx.firestore(), 'likes/p1_u3_u1'), { experienceId: 'p1_u3', userId: 'u1' }); });
  await assertSucceeds(deleteDoc(doc(as('u1'), 'likes/p1_u3_u1')));
});

// ---------- T25: notification devices and switches ----------
const DEV = 'a'.repeat(64);
const device = (over = {}) => ({ token: 't'.repeat(40), updatedAt: serverTimestamp(), ...over });
const notifPrefs = (over = {}) => ({ experiences: true, comments: false, events: true, updatedAt: serverTimestamp(), ...over });

test('T25 a verified user registers, refreshes and removes their own device token', async () => {
  const db = as('u1');
  await assertSucceeds(setDoc(doc(db, `users/u1/devices/${DEV}`), device()));
  await assertSucceeds(setDoc(doc(db, `users/u1/devices/${DEV}`), device({ token: 'n'.repeat(60) })));
  await assertSucceeds(getDoc(doc(db, `users/u1/devices/${DEV}`)));
  await assertSucceeds(deleteDoc(doc(db, `users/u1/devices/${DEV}`)));
});

test('T25 nobody touches another user\'s devices or switches', async () => {
  await assertFails(setDoc(doc(as('u2'), `users/u1/devices/${DEV}`), device()));
  await assertFails(setDoc(doc(as('u2'), 'users/u1/prefs/notifications'), notifPrefs()));
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), `users/u1/devices/${DEV}`), { token: 't'.repeat(40) });
    await setDoc(doc(ctx.firestore(), 'users/u1/prefs/notifications'), { experiences: true, comments: true, events: true });
  });
  await assertFails(getDoc(doc(as('u2'), `users/u1/devices/${DEV}`)));
  await assertFails(getDoc(doc(as('u2'), 'users/u1/prefs/notifications')));
  await assertFails(deleteDoc(doc(as('u2'), `users/u1/devices/${DEV}`)));
  await assertFails(getDocs(collection(as('u2'), 'users/u1/devices')));
});

test('T25 guests, unverified and banned accounts cannot register a device', async () => {
  await assertFails(setDoc(doc(guest('u1'), `users/u1/devices/${DEV}`), device()));
  await assertFails(setDoc(doc(as('u1', { email_verified: false }), `users/u1/devices/${DEV}`), device()));
  await ban('u1');
  await assertFails(setDoc(doc(as('u1'), `users/u1/devices/${DEV}`), device()));
  await assertFails(setDoc(doc(as('u1'), 'users/u1/prefs/notifications'), notifPrefs()));
});

test('T25 a device document has the exact shape: id is a SHA-256 hex, token is a plausible string, no extra fields', async () => {
  const db = as('u1');
  await assertFails(setDoc(doc(db, 'users/u1/devices/not-a-hash'), device()));
  await assertFails(setDoc(doc(db, `users/u1/devices/${'A'.repeat(64)}`), device()));
  await assertFails(setDoc(doc(db, `users/u1/devices/${DEV}`), device({ token: 'short' })));
  await assertFails(setDoc(doc(db, `users/u1/devices/${DEV}`), device({ token: 'x'.repeat(4097) })));
  await assertFails(setDoc(doc(db, `users/u1/devices/${DEV}`), device({ token: 123 })));
  await assertFails(setDoc(doc(db, `users/u1/devices/${DEV}`), device({ extra: 1 })));
  await assertFails(setDoc(doc(db, `users/u1/devices/${DEV}`), device({ updatedAt: Timestamp.fromMillis(1000) })));
});

test('T25 switches: three booleans and a server timestamp, nothing else, only the notifications document', async () => {
  const db = as('u1');
  await assertSucceeds(setDoc(doc(db, 'users/u1/prefs/notifications'), notifPrefs()));
  await assertSucceeds(setDoc(doc(db, 'users/u1/prefs/notifications'), notifPrefs({ comments: true })));
  await assertFails(setDoc(doc(db, 'users/u1/prefs/notifications'), notifPrefs({ comments: 'yes' })));
  await assertFails(setDoc(doc(db, 'users/u1/prefs/notifications'), notifPrefs({ extra: true })));
  await assertFails(setDoc(doc(db, 'users/u1/prefs/other'), notifPrefs()));
  const { events, ...missing } = notifPrefs();
  await assertFails(setDoc(doc(db, 'users/u1/prefs/notifications'), missing));
});

// T26: review queue of comments and profile pictures. Functions write it; staff with comments.moderate read it; nobody else touches it.
const QUEUE_ITEM = { kind: 'comment', refId: 'k1', userId: 'u1', userName: 'سارة', experienceId: 'p1_u3', text: 'تعليق', queuedAt: Timestamp.now() };
const seedQueue = () => env.withSecurityRulesDisabled(async (ctx) => {
  await setDoc(doc(ctx.firestore(), 'review_queue/comment_k1'), QUEUE_ITEM);
  await setDoc(doc(ctx.firestore(), 'review_queue/avatar_u1'), { kind: 'avatar', refId: 'u1', userId: 'u1', userName: 'سارة', photoUrl: avatarUrl('u1', 'a.jpg'), queuedAt: Timestamp.now() });
  await setDoc(doc(ctx.firestore(), 'comments/k1'), { experienceId: 'p1_u3', userId: 'u1', userName: 'سارة', text: 'تعليق', status: 'visible', createdAt: Timestamp.now() });
});

test('T26 staff with comments.moderate (and a Super Admin) read and list the queue, also filtered by kind', async () => {
  await seedQueue();
  await assertSucceeds(getDoc(doc(staff(['comments.moderate']), 'review_queue/comment_k1')));
  await assertSucceeds(getDocs(query(collection(staff(['comments.moderate']), 'review_queue'))));
  await assertSucceeds(getDocs(query(collection(staff(['comments.moderate']), 'review_queue'), where('kind', '==', 'avatar'))));
  await assertSucceeds(getDoc(doc(as('root', { admin: true, superAdmin: true }), 'review_queue/avatar_u1')));
});

test('T26 staff without comments.moderate, users, guests and signed-out visitors cannot read the queue (not even their own item)', async () => {
  await seedQueue();
  await assertFails(getDoc(doc(staff(['reports.manage', 'experiences.moderate']), 'review_queue/comment_k1')));
  await assertFails(getDocs(query(collection(staff(['places.write']), 'review_queue'))));
  await assertFails(getDoc(doc(as('u1'), 'review_queue/comment_k1'))); // the author of the queued comment
  await assertFails(getDoc(doc(as('u1'), 'review_queue/avatar_u1')));
  await assertFails(getDocs(query(collection(as('u2'), 'review_queue'))));
  await assertFails(getDoc(doc(guest('g1'), 'review_queue/comment_k1')));
  await assertFails(getDoc(doc(anon(), 'review_queue/comment_k1')));
});

test('T26 nobody writes the queue from a client: not users, not moderators, not a Super Admin', async () => {
  await seedQueue();
  for (const db of [as('u1'), staff(['comments.moderate']), as('root', { admin: true, superAdmin: true })]) {
    await assertFails(setDoc(doc(db, 'review_queue/comment_new'), QUEUE_ITEM));
    await assertFails(updateDoc(doc(db, 'review_queue/comment_k1'), { text: 'x' }));
    await assertFails(deleteDoc(doc(db, 'review_queue/comment_k1')));
  }
});

test('T26 a client cannot mark its own comment as reviewed (create, owner edit, staff status change)', async () => {
  await seedQueue();
  await assertFails(put(as('u1'), 'comments/k2', comment({ reviewedText: 'تعليق جديد', text: 'تعليق جديد' })));
  await assertFails(updateDoc(doc(as('u1'), 'comments/k1'), { reviewedText: 'تعليق' }));
  await assertFails(updateDoc(doc(as('u1'), 'comments/k1'), { text: 'معدّل', reviewedText: 'معدّل' }));
  await assertFails(updateDoc(doc(staff(['comments.moderate']), 'comments/k1'), { reviewedText: 'تعليق' }));
  await assertSucceeds(updateDoc(doc(as('u1'), 'comments/k1'), { text: 'معدّل' })); // a plain edit stays allowed (it re-queues the comment on the server)
});

test('T26 a client cannot mark its own picture as reviewed (create and update)', async () => {
  await seedQueue();
  await assertFails(setDoc(doc(as('u20'), 'users/u20'), newUser({ photoUrl: avatarUrl('u20', 'a.jpg'), avatarReviewed: avatarUrl('u20', 'a.jpg') })));
  await assertFails(updateDoc(doc(as('u1'), 'users/u1'), { avatarReviewed: avatarUrl('u1', 'a.jpg') }));
  await assertFails(updateDoc(doc(as('u1'), 'users/u1'), { photoUrl: avatarUrl('u1', 'b.jpg'), avatarReviewed: avatarUrl('u1', 'b.jpg') }));
  await assertFails(updateDoc(doc(staff(['comments.moderate', 'users.ban']), 'users/u1'), { avatarReviewed: 'x' }));
  await assertSucceeds(updateDoc(doc(as('u1'), 'users/u1'), { photoUrl: avatarUrl('u1', 'b.jpg') })); // a plain picture change stays allowed
});

// ---------- ratings (S1 of RATINGS_SPLIT_PLAN) ----------
const rt = (uid, over = {}) => ({ userId: uid, placeId: 'p1', rating: 4, createdAt: serverTimestamp(), updatedAt: serverTimestamp(), ...over });

test('ratings: a verified user rates an active place under their own id; any signed-in user reads it, signed-out cannot', async () => {
  await assertSucceeds(put(as('u1'), 'ratings/p1_u1', rt('u1')));
  await assertSucceeds(getDoc(doc(as('u1'), 'ratings/p1_u1')));
  await assertSucceeds(getDoc(doc(as('u2'), 'ratings/p1_u1'))); // edit.md §8: the place feed shows everyone's ratings
  await assertFails(getDoc(doc(anon(), 'ratings/p1_u1')));
});

test('ratings: a place\'s ratings can be listed with a limit of 50 or less, not unbounded, and not signed out', async () => {
  await assertSucceeds(put(as('u1'), 'ratings/p1_u1', rt('u1')));
  const q = (db, n) => getDocs(n ? query(collection(db, 'ratings'), where('placeId', '==', 'p1'), limit(n)) : query(collection(db, 'ratings'), where('placeId', '==', 'p1')));
  await assertSucceeds(q(as('u2'), 20));
  await assertSucceeds(q(as('u2'), 50));
  await assertFails(q(as('u2'), 51));
  await assertFails(q(anon(), 20));
});

test('ratings: the owner can read a rating that does not exist yet (lookup by id)', async () => {
  await assertSucceeds(getDoc(doc(as('u1'), 'ratings/p1_u1')));
});

test('ratings: only 1..5 whole stars, only the five fields', async () => {
  for (const bad of [0, 6, -1, 3.5, '4', null]) await assertFails(put(as('u1'), 'ratings/p1_u1', rt('u1', { rating: bad })));
  // One fresh user per valid value: every write is a plain CREATE with its own counter,
  // so the test does not depend on deleting and re-creating the same document.
  for (const ok of [1, 2, 3, 4, 5]) {
    await assertSucceeds(put(as(`u${ok}`), `ratings/p1_u${ok}`, rt(`u${ok}`, { rating: ok })));
  }
  await assertFails(put(as('u9'), 'ratings/p1_u9', rt('u9', { text: 'نص' }))); // a rating carries no text
  await assertFails(put(as('u9'), 'ratings/p1_u9', rt('u9', { photos: [] })));
  await assertFails(put(as('u9'), 'ratings/p1_u9', { userId: 'u9', placeId: 'p1', rating: 4, createdAt: serverTimestamp() })); // updatedAt missing
});

test('ratings: wrong id, someone else\'s uid, archived or missing place, forged times are refused', async () => {
  await assertFails(put(as('u1'), 'ratings/p1_zzz', rt('u1')));
  await assertFails(put(as('u1'), 'ratings/p1_u2', rt('u2'))); // as u2, from u1
  await assertFails(put(as('u1'), 'ratings/p1_u1', rt('u2')));
  await assertFails(put(as('u1'), 'ratings/p2_u1', rt('u1', { placeId: 'p2' }))); // archived
  await assertFails(put(as('u1'), 'ratings/nope_u1', rt('u1', { placeId: 'nope' }))); // no such place
  await assertFails(put(as('u1'), 'ratings/p1_u1', rt('u1', { createdAt: Timestamp.fromMillis(1) })));
  await assertFails(put(as('u1'), 'ratings/p1_u1', rt('u1', { updatedAt: Timestamp.fromMillis(1) })));
});

test('ratings: an unverified account, a guest and a write without the counter bump are refused', async () => {
  await assertFails(put(as('u1', { email_verified: false }), 'ratings/p1_u1', rt('u1')));
  await assertFails(setDoc(doc(guest('g1'), 'ratings/p1_g1'), rt('g1')));
  await assertFails(setDoc(doc(as('u1'), 'ratings/p1_u1'), rt('u1'))); // no bump
  await assertFails(setDoc(doc(anon(), 'ratings/p1_u1'), rt('u1')));
});

test('ratings: a banned account and maintenance mode refuse the write', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => { await setDoc(doc(ctx.firestore(), 'users/u1'), { displayName: 'سارة', status: 'banned' }); });
  await assertFails(put(as('u1'), 'ratings/p1_u1', rt('u1')));
  await env.withSecurityRulesDisabled(async (ctx) => { await setDoc(doc(ctx.firestore(), 'app_settings/maintenance'), { enabled: true }); });
  await assertFails(put(as('u2'), 'ratings/p1_u2', rt('u2')));
});

test('ratings: the owner changes the stars (with a bump) and nothing else; others cannot', async () => {
  await assertSucceeds(put(as('u1'), 'ratings/p1_u1', rt('u1')));
  const bump = async (db, id) => { // what the app does on an edit: move the counter one step in the same batch
    let prev; await env.withSecurityRulesDisabled(async (ctx) => { prev = (await getDoc(doc(ctx.firestore(), 'users/u1/limits/ratings'))).data(); });
    const b = writeBatch(db);
    b.set(doc(db, 'users/u1/limits/ratings'), { start: prev.start, count: prev.count + 1, at: serverTimestamp(), lastId: id });
    return b;
  };
  const u1 = as('u1'); // a batch is committed by the context that built it
  let b = await bump(u1, 'p1_u1'); b.update(doc(u1, 'ratings/p1_u1'), { rating: 2, updatedAt: serverTimestamp() });
  await assertSucceeds(b.commit());
  await assertFails(updateDoc(doc(u1, 'ratings/p1_u1'), { rating: 3, updatedAt: serverTimestamp() })); // no bump
  b = await bump(u1, 'p1_u1'); b.update(doc(u1, 'ratings/p1_u1'), { rating: 3, updatedAt: serverTimestamp(), placeId: 'p2' });
  await assertFails(b.commit()); // the place cannot be changed
  b = await bump(u1, 'p1_u1'); b.update(doc(u1, 'ratings/p1_u1'), { rating: 9, updatedAt: serverTimestamp() });
  await assertFails(b.commit());
  await assertFails(updateDoc(doc(as('u2'), 'ratings/p1_u1'), { rating: 1, updatedAt: serverTimestamp() }));
});

test('ratings: only the owner deletes a rating', async () => {
  await assertSucceeds(put(as('u1'), 'ratings/p1_u1', rt('u1')));
  await assertFails(deleteDoc(doc(as('u2'), 'ratings/p1_u1')));
  await assertFails(deleteDoc(doc(staff(['places.write']), 'ratings/p1_u1')));
  await assertSucceeds(deleteDoc(doc(as('u1'), 'ratings/p1_u1')));
});

test('ratings: the rate limit (30 / 10 min) stops the 31st write and the counter cannot be forged', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'users/u1/limits/ratings'), { start: Timestamp.now(), count: 29, at: Timestamp.now(), lastId: 'x' });
  });
  await assertSucceeds(put(as('u1'), 'ratings/p1_u1', rt('u1'))); // the 30th
  await assertFails(put(as('u1'), 'ratings/p1_u1', rt('u1', { rating: 5 }))); // the 31st in the window
  const u1 = as('u1');
  const b = writeBatch(u1); // a counter that jumps back to 1 inside the open window is refused
  b.set(doc(u1, 'users/u1/limits/ratings'), { start: Timestamp.now(), count: 1, at: serverTimestamp(), lastId: 'p1_u1' });
  b.update(doc(u1, 'ratings/p1_u1'), { rating: 1, updatedAt: serverTimestamp() });
  await assertFails(b.commit());
});

test('ratings: a profile can list and count its own ratings, never someone else\'s; moderators list all', async () => {
  await assertSucceeds(put(as('u1'), 'ratings/p1_u1', rt('u1')));
  await assertSucceeds(getDocs(query(collection(as('u1'), 'ratings'), where('userId', '==', 'u1'))));
  const n = await assertSucceeds(getCountFromServer(query(collection(as('u1'), 'ratings'), where('userId', '==', 'u1'))));
  assert.equal(n.data().count, 1);
  await assertFails(getDocs(query(collection(as('u2'), 'ratings'), where('userId', '==', 'u1'))));
  await assertFails(getDocs(collection(as('u2'), 'ratings')));
  await assertSucceeds(getDoc(doc(staff(['experiences.moderate']), 'ratings/p1_u1')));
  // edit.md §8: a single rating is public to every signed-in account, staff included; only the unbounded list stays with moderators.
  await assertSucceeds(getDoc(doc(staff(['places.write']), 'ratings/p1_u1')));
  await assertSucceeds(getDocs(collection(staff(['experiences.moderate']), 'ratings')));
  await assertFails(getDocs(collection(staff(['places.write']), 'ratings')));
});

test('ratings: the place aggregates stay function-only (a rating write cannot touch them)', async () => {
  await assertSucceeds(put(as('u1'), 'ratings/p1_u1', rt('u1')));
  await assertFails(updateDoc(doc(as('u1'), 'places/p1'), { ratingAvg: 5, ratingCount: 99 }));
});

// ---------- S5: a photo is required, and the stars of an experience equal its rating document ----------
test('S5: creating an experience without a photo is refused, with one it works (rating written in the same batch)', async () => {
  await assertFails(putExp(as('u1'), 'experiences/p1_u1', exp({ photos: [] })));
  await assertSucceeds(putExp(as('u1'), 'experiences/p1_u1', exp({ photos: [expUrl('u1', 'p1_u1', 'a.jpg')] })));
});

test('S5: an experience written alone (no rating document) is refused; so is one whose stars differ from the rating', async () => {
  await assertFails(setDoc(doc(as('u1'), 'experiences/p1_u1'), exp())); // no ratings/p1_u1 after the commit
  const u1 = as('u1');
  const b = writeBatch(u1); // the rating says 3, the experience 5
  b.set(doc(u1, 'users/u1/limits/ratings'), { start: serverTimestamp(), count: 1, at: serverTimestamp(), lastId: 'p1_u1' });
  b.set(doc(u1, 'ratings/p1_u1'), { userId: 'u1', placeId: 'p1', rating: 3, createdAt: serverTimestamp(), updatedAt: serverTimestamp() });
  b.set(doc(u1, 'experiences/p1_u1'), exp({ rating: 5 }));
  await assertFails(b.commit());
});

test('S5: an experience may be written when the rating already exists with the same stars (no new rating write)', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => { await seedRating(ctx.firestore()); });
  await assertSucceeds(setDoc(doc(as('u1'), 'experiences/p1_u1'), exp({ rating: 5 })));
});

test('S5: editing an experience keeps the stars equal to the rating: a changed rating must travel in the same batch', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'experiences/p1_u1'), { ...exp({ createdAt: Timestamp.now(), updatedAt: Timestamp.now() }), status: 'approved' });
    await seedRating(ctx.firestore());
  });
  const patch = { rating: 2, status: 'pending', updatedAt: serverTimestamp() };
  await assertFails(updateDoc(doc(as('u1'), 'experiences/p1_u1'), patch)); // rating document still says 5
  const u1 = as('u1');
  const b = writeBatch(u1);
  b.set(doc(u1, 'users/u1/limits/ratings'), { start: serverTimestamp(), count: 1, at: serverTimestamp(), lastId: 'p1_u1' });
  b.update(doc(u1, 'ratings/p1_u1'), { rating: 2, updatedAt: serverTimestamp() });
  b.update(doc(u1, 'experiences/p1_u1'), patch);
  await assertSucceeds(b.commit());
});

test('S5: a legacy experience without a photo cannot be edited until a photo is added, but it can still be deleted', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'experiences/p1_u1'), { ...exp({ photos: [], createdAt: Timestamp.now(), updatedAt: Timestamp.now() }), status: 'approved' });
    await seedRating(ctx.firestore());
  });
  const edit = (over) => updateDoc(doc(as('u1'), 'experiences/p1_u1'), { text: 'تعديل', status: 'pending', updatedAt: serverTimestamp(), ...over });
  await assertFails(edit({}));
  await assertFails(edit({ photos: [] }));
  await assertSucceeds(edit({ photos: [expUrl('u1', 'p1_u1', 'a.jpg')] }));
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'experiences/p1_u1'), { ...exp({ photos: [], createdAt: Timestamp.now(), updatedAt: Timestamp.now() }), status: 'approved' });
  });
  await assertSucceeds(deleteDoc(doc(as('u1'), 'experiences/p1_u1')));
});

test('S5: the quick rating is still allowed on its own (no experience, no photo)', async () => {
  await assertSucceeds(put(as('u1'), 'ratings/p1_u1', rt('u1')));
});

// ---------- explore (edit.md §5.5) ----------
test('explore: the stored order is readable by signed-in users, never writable by clients', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => { await setDoc(doc(ctx.firestore(), 'explore/top'), { ids: ['e1'], count: 1 }); });
  await assertSucceeds(getDoc(doc(as('u1'), 'explore/top')));
  await assertFails(getDoc(doc(anon(), 'explore/top')));
  await assertFails(setDoc(doc(as('u1'), 'explore/top'), { ids: ['x'] }));
  await assertFails(setDoc(doc(as('u1', { admin: true }), 'explore/top'), { ids: ['x'] }));
});
