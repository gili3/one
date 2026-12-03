import { test, before, after } from 'node:test';
import { readFileSync } from 'node:fs';
import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { ref, uploadBytes } from 'firebase/storage';

let env;
before(async () => {
  env = await initializeTestEnvironment({ projectId: 'demo-jarrabt-storage', storage: { rules: readFileSync('storage.rules', 'utf8') } });
});
after(async () => { await env.cleanup(); });

const st = (uid, claims = {}) => env.authenticatedContext(uid, { email_verified: true, ...claims }).storage();
const img = new Uint8Array([1, 2, 3]);
const jpeg = { contentType: 'image/jpeg' };

test('owner uploads image to own experience folder', async () => {
  await assertSucceeds(uploadBytes(ref(st('u1'), 'experiences/u1/e1/a.jpg'), img, jpeg));
});
test("cannot upload into someone else's folder", async () => {
  await assertFails(uploadBytes(ref(st('u2'), 'experiences/u1/e1/a.jpg'), img, jpeg));
});
test('non-image content type is rejected', async () => {
  await assertFails(uploadBytes(ref(st('u1'), 'experiences/u1/e1/a.exe'), img, { contentType: 'application/octet-stream' }));
});
test('place photos need places.write', async () => {
  await assertFails(uploadBytes(ref(st('u1'), 'places/p1/a.jpg'), img, jpeg));
  await assertSucceeds(uploadBytes(ref(st('s1', { admin: true, perms: ['places.write'] }), 'places/p1/a.jpg'), img, jpeg));
});
test('owner uploads an MP4 video to own experience folder; other video types are rejected', async () => {
  await assertSucceeds(uploadBytes(ref(st('u1'), 'experiences/u1/e1/v.mp4'), img, { contentType: 'video/mp4' }));
  await assertFails(uploadBytes(ref(st('u1'), 'experiences/u1/e1/v.avi'), img, { contentType: 'video/x-msvideo' }));
});
test("cannot upload a video into someone else's folder or into official place media", async () => {
  await assertFails(uploadBytes(ref(st('u2'), 'experiences/u1/e1/v.mp4'), img, { contentType: 'video/mp4' }));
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
