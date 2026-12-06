import { test, before, after } from 'node:test';
import { readFileSync } from 'node:fs';
import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { ref, uploadBytes, getMetadata, listAll } from 'firebase/storage';
import { doc, setDoc } from 'firebase/firestore';

let env;
before(async () => {
  // Firestore rules are loaded too: the experience-media read rule looks at experiences/{id}.status (cross-service rules).
  // The project id must be the one the emulators were started with (`emulators:exec --project demo-test` sets GCLOUD_PROJECT):
  // the Storage emulator resolves firestore.get() against that project, so data seeded under any other id is invisible to the rules.
  env = await initializeTestEnvironment({
    projectId: process.env.GCLOUD_PROJECT || 'demo-test',
    storage: { rules: readFileSync('storage.rules', 'utf8') },
    firestore: { rules: readFileSync('firestore.rules', 'utf8') },
  });
});
after(async () => { await env.cleanup(); });

const st = (uid, claims = {}) => env.authenticatedContext(uid, { email_verified: true, ...claims }).storage();
const img = new Uint8Array([1, 2, 3]);
const jpeg = { contentType: 'image/jpeg' };

test('owner uploads image to own experience folder', async () => {
  await assertSucceeds(uploadBytes(ref(st('u1'), 'experiences/u1/p1_u1/a.jpg'), img, jpeg));
});
test("cannot upload into someone else's folder", async () => {
  await assertFails(uploadBytes(ref(st('u2'), 'experiences/u1/p1_u1/a.jpg'), img, jpeg));
});
test('non-image content type is rejected', async () => {
  await assertFails(uploadBytes(ref(st('u1'), 'experiences/u1/p1_u1/a.exe'), img, { contentType: 'application/octet-stream' }));
});
test('place photos need places.write', async () => {
  await assertFails(uploadBytes(ref(st('u1'), 'places/p1/a.jpg'), img, jpeg));
  await assertSucceeds(uploadBytes(ref(st('s1', { admin: true, perms: ['places.write'] }), 'places/p1/a.jpg'), img, jpeg));
});
test('owner uploads an MP4 video to own experience folder; other video types are rejected', async () => {
  await assertSucceeds(uploadBytes(ref(st('u1'), 'experiences/u1/p1_u1/v.mp4'), img, { contentType: 'video/mp4' }));
  await assertFails(uploadBytes(ref(st('u1'), 'experiences/u1/p1_u1/v.avi'), img, { contentType: 'video/x-msvideo' }));
});
test("cannot upload a video into someone else's folder or into official place media", async () => {
  await assertFails(uploadBytes(ref(st('u2'), 'experiences/u1/p1_u1/v.mp4'), img, { contentType: 'video/mp4' }));
  await assertFails(uploadBytes(ref(st('u1'), 'places/p1/v.mp4'), img, { contentType: 'video/mp4' }));
});
test('event cover images need events.write; non-images are rejected', async () => {
  await assertFails(uploadBytes(ref(st('u1'), 'events/e1/c.jpg'), img, jpeg));
  await assertFails(uploadBytes(ref(st('s1', { admin: true, perms: ['places.write'] }), 'events/e1/c.jpg'), img, jpeg));
  await assertSucceeds(uploadBytes(ref(st('s1', { admin: true, perms: ['events.write'] }), 'events/e1/c.jpg'), img, jpeg));
  await assertFails(uploadBytes(ref(st('s1', { admin: true, perms: ['events.write'] }), 'events/e1/v.mp4'), img, { contentType: 'video/mp4' }));
});
test('avatar: owner with verified email uploads a small image; others, unverified users and non-images are rejected', async () => {
  await assertSucceeds(uploadBytes(ref(st('u1'), 'avatars/u1/a.jpg'), img, jpeg));
  await assertFails(uploadBytes(ref(st('u2'), 'avatars/u1/a.jpg'), img, jpeg));
  await assertFails(uploadBytes(ref(st('u1', { email_verified: false }), 'avatars/u1/b.jpg'), img, jpeg));
  await assertFails(uploadBytes(ref(st('u1'), 'avatars/u1/c.mp4'), img, { contentType: 'video/mp4' }));
  await assertFails(uploadBytes(ref(st('u1'), 'avatars/u1/big.jpg'), new Uint8Array(2 * 1024 * 1024), jpeg)); // limit is < 2 MB
});

// ---------- D03: no in-place replacement, no guest writes ----------
const guestSt = (uid) => env.authenticatedContext(uid, { firebase: { sign_in_provider: 'anonymous' }, email_verified: true }).storage();
test('D03 experience files cannot be overwritten once uploaded (a new file name is used for edits)', async () => {
  await assertSucceeds(uploadBytes(ref(st('u1'), 'experiences/u1/p9_u1/first.jpg'), img, jpeg));
  await assertFails(uploadBytes(ref(st('u1'), 'experiences/u1/p9_u1/first.jpg'), new Uint8Array([9, 9, 9]), jpeg)); // replace
  await assertSucceeds(uploadBytes(ref(st('u1'), 'experiences/u1/p9_u1/second.jpg'), img, jpeg)); // new name is fine
});
test('D03 avatars cannot be overwritten in place', async () => {
  await assertSucceeds(uploadBytes(ref(st('u1'), 'avatars/u1/first.jpg'), img, jpeg));
  await assertFails(uploadBytes(ref(st('u1'), 'avatars/u1/first.jpg'), new Uint8Array([9, 9, 9]), jpeg));
});
test('D03 guests (anonymous sessions) cannot upload, even with a forged verified flag', async () => {
  await assertFails(uploadBytes(ref(guestSt('g1'), 'experiences/g1/p1_g1/a.jpg'), img, jpeg));
  await assertFails(uploadBytes(ref(guestSt('g1'), 'avatars/g1/a.jpg'), img, jpeg));
});

// ---------- D06: pending media is private, folder/file names are constrained ----------
const seed = (path, status) => env.withSecurityRulesDisabled(async (ctx) => {
  await uploadBytes(ref(ctx.storage(), path), img, jpeg);
  if (status) await setDoc(doc(ctx.firestore(), 'experiences/' + path.split('/')[2]), { userId: path.split('/')[1], placeId: 'p1', status });
});
test('D06 pending experience media: author and moderators read it; other signed-in users cannot read or list it', async () => {
  await seed('experiences/u1/p5_u1/a.jpg', 'pending');
  await assertSucceeds(getMetadata(ref(st('u1'), 'experiences/u1/p5_u1/a.jpg')));
  await assertSucceeds(getMetadata(ref(st('m1', { admin: true, perms: ['experiences.moderate'] }), 'experiences/u1/p5_u1/a.jpg')));
  await assertFails(getMetadata(ref(st('u2'), 'experiences/u1/p5_u1/a.jpg')));
  await assertFails(listAll(ref(st('u2'), 'experiences/u1/p5_u1')));
  await assertFails(getMetadata(ref(st('s1', { admin: true, perms: ['places.write'] }), 'experiences/u1/p5_u1/a.jpg'))); // staff without the permission
});
test('D06 rejected and hidden experience media stay private; approved media is readable by any signed-in user', async () => {
  await seed('experiences/u1/p6_u1/a.jpg', 'rejected');
  await seed('experiences/u1/p7_u1/a.jpg', 'hidden');
  await seed('experiences/u1/p8_u1/a.jpg', 'approved');
  await assertFails(getMetadata(ref(st('u2'), 'experiences/u1/p6_u1/a.jpg')));
  await assertFails(getMetadata(ref(st('u2'), 'experiences/u1/p7_u1/a.jpg')));
  await assertSucceeds(getMetadata(ref(st('u2'), 'experiences/u1/p8_u1/a.jpg')));
  await assertSucceeds(listAll(ref(st('u2'), 'experiences/u1/p8_u1')));
});
test('D06 media of an experience that does not exist (orphan) is private to its author and moderators', async () => {
  await seed('experiences/u1/p4_u1/a.jpg', null);
  await assertFails(getMetadata(ref(st('u2'), 'experiences/u1/p4_u1/a.jpg')));
  await assertSucceeds(getMetadata(ref(st('u1'), 'experiences/u1/p4_u1/a.jpg')));
});
test('D06 an unauthenticated session cannot read approved media either', async () => {
  await seed('experiences/u1/p3_u1/a.jpg', 'approved');
  await assertFails(getMetadata(ref(env.unauthenticatedContext().storage(), 'experiences/u1/p3_u1/a.jpg')));
});
test('D06 upload folder must be the author\'s own experience id (placeId_uid)', async () => {
  await assertFails(uploadBytes(ref(st('u1'), 'experiences/u1/random-folder/a.jpg'), img, jpeg));
  await assertFails(uploadBytes(ref(st('u1'), 'experiences/u1/p1_u2/a.jpg'), img, jpeg)); // someone else's experience id
  await assertSucceeds(uploadBytes(ref(st('u1'), 'experiences/u1/p2_u1/ok.jpg'), img, jpeg));
});
test('D06 upload file names: plain names with a media extension only', async () => {
  await assertFails(uploadBytes(ref(st('u1'), 'experiences/u1/p2_u1/..hidden'), img, jpeg));
  await assertFails(uploadBytes(ref(st('u1'), 'experiences/u1/p2_u1/shell.php'), img, jpeg));
  await assertFails(uploadBytes(ref(st('u1'), 'experiences/u1/p2_u1/' + 'x'.repeat(70) + '.jpg'), img, jpeg));
  await assertSucceeds(uploadBytes(ref(st('u1'), 'experiences/u1/p2_u1/3f2a-9c1e_UUID.webp'), img, { contentType: 'image/webp' }));
});

// T03: the Storage rules also check users/{uid}.status, so a banned account with an older token cannot upload.
test('T03 banned user cannot upload an avatar or experience media; unbanned can; other users are unaffected', async () => {
  const setStatus = (uid, status) => env.withSecurityRulesDisabled(async (ctx) => { await setDoc(doc(ctx.firestore(), `users/${uid}`), { displayName: uid, status }); });
  await setStatus('ban1', 'banned');
  await assertFails(uploadBytes(ref(st('ban1'), 'avatars/ban1/a.jpg'), img, jpeg));
  await assertFails(uploadBytes(ref(st('ban1'), 'experiences/ban1/p1_ban1/a.jpg'), img, jpeg));
  await assertSucceeds(uploadBytes(ref(st('okuser'), 'avatars/okuser/a.jpg'), img, jpeg)); // no profile doc yet: not locked out
  await setStatus('ban1', 'active');
  await assertSucceeds(uploadBytes(ref(st('ban1'), 'avatars/ban1/b.jpg'), img, jpeg));
});

// T09: the Storage rules read the same maintenance flag; staff are exempt, a missing flag document means maintenance is off.
test('T09 during maintenance users cannot upload; staff can; uploads work again afterwards', async () => {
  const setFlag = (enabled) => env.withSecurityRulesDisabled(async (ctx) => { await setDoc(doc(ctx.firestore(), 'app_settings/maintenance'), { enabled, lastModifiedBy: 's1' }); });
  await setFlag(true);
  await assertFails(uploadBytes(ref(st('mu1'), 'avatars/mu1/a.jpg'), img, jpeg));
  await assertFails(uploadBytes(ref(st('mu1'), 'experiences/mu1/p1_mu1/a.jpg'), img, jpeg));
  await assertSucceeds(uploadBytes(ref(st('mstaff', { admin: true, perms: [] }), 'avatars/mstaff/a.jpg'), img, jpeg));
  await setFlag(false);
  await assertSucceeds(uploadBytes(ref(st('mu1'), 'avatars/mu1/b.jpg'), img, jpeg));
});
