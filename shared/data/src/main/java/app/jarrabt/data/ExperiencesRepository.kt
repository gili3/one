package app.jarrabt.data

import android.net.Uri
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.StorageMetadata
import com.google.firebase.storage.StorageReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import java.util.Date
import java.util.UUID

/** One experience per user per place; document id = `{placeId}_{uid}` (enforced by the rules). */
class ExperiencesRepository(
    private val db: FirebaseFirestore,
    private val storage: FirebaseStorage,
) {
    constructor() : this(FirebaseFirestore.getInstance(), FirebaseStorage.getInstance())

    private val col get() = db.collection("experiences")

    /** Approved experiences of a place, newest first (index: placeId + status + createdAt). */
    suspend fun forPlace(placeId: String, cursor: DocumentSnapshot?): ExperiencePage {
        var q: Query = col.whereEqualTo("placeId", placeId).whereEqualTo("status", "approved")
            .orderBy("createdAt", Query.Direction.DESCENDING)
        if (cursor != null) q = q.startAfter(cursor)
        val snap = q.limit(PAGE_SIZE).get().await()
        return ExperiencePage(snap.documents.mapNotNull { it.toExperience() }, snap.documents.lastOrNull(), snap.size() < PAGE_SIZE)
    }

    /** T28-5: approved attendee experiences of an event, newest first (index: eventId + status + createdAt). */
    suspend fun forEvent(eventId: String, limit: Long = 20): List<Experience> =
        col.whereEqualTo("eventId", eventId).whereEqualTo("status", "approved")
            .orderBy("createdAt", Query.Direction.DESCENDING).limit(limit)
            .get().await().documents.mapNotNull { it.toExperience() }

    /** The newest [limit] approved experiences of a place (same index as [forPlace]). */
    suspend fun latestForPlace(placeId: String, limit: Long = 2): List<Experience> =
        col.whereEqualTo("placeId", placeId).whereEqualTo("status", "approved")
            .orderBy("createdAt", Query.Direction.DESCENDING).limit(limit)
            .get().await().documents.mapNotNull { it.toExperience() }

    /**
     * Ratings screen: approved experiences of a place, optionally of one star level, newest first or best first.
     * Indexes: placeId+status+createdAt, placeId+status+rating(+createdAt). Best-first only applies to the unfiltered list.
     */
    suspend fun forPlaceRated(placeId: String, star: Int?, topFirst: Boolean, cursor: DocumentSnapshot?): ExperiencePage {
        var q: Query = col.whereEqualTo("placeId", placeId).whereEqualTo("status", "approved")
        if (star != null) q = q.whereEqualTo("rating", star)
        q = if (star == null && topFirst) q.orderBy("rating", Query.Direction.DESCENDING).orderBy("createdAt", Query.Direction.DESCENDING)
        else q.orderBy("createdAt", Query.Direction.DESCENDING)
        if (cursor != null) q = q.startAfter(cursor)
        val snap = q.limit(PAGE_SIZE).get().await()
        return ExperiencePage(snap.documents.mapNotNull { it.toExperience() }, snap.documents.lastOrNull(), snap.size() < PAGE_SIZE)
    }

    /** Global feed of approved experiences: newest (index status+createdAt) or top rated (status+rating+createdAt). */
    suspend fun feed(top: Boolean, cursor: DocumentSnapshot?): ExperiencePage {
        var q: Query = col.whereEqualTo("status", "approved")
        q = if (top) q.orderBy("rating", Query.Direction.DESCENDING).orderBy("createdAt", Query.Direction.DESCENDING)
        else q.orderBy("createdAt", Query.Direction.DESCENDING)
        if (cursor != null) q = q.startAfter(cursor)
        val snap = q.limit(PAGE_SIZE).get().await()
        return ExperiencePage(snap.documents.mapNotNull { it.toExperience() }, snap.documents.lastOrNull(), snap.size() < PAGE_SIZE)
    }

    /** Approved experiences within [radiusM] (geohash cells, index status+geohash+createdAt), newest first. */
    suspend fun nearby(lat: Double, lng: Double, radiusM: Double): List<Experience> {
        val cells = Geohash.coverCells(lat, lng, radiusM)
        val all = coroutineScope {
            cells.map { cell ->
                async {
                    col.whereEqualTo("status", "approved").orderBy("geohash").orderBy("createdAt", Query.Direction.DESCENDING)
                        .startAt(cell).endAt(cell + "\uf8ff").limit(50)
                        .get().await().documents.mapNotNull { it.toExperience() }
                }
            }.awaitAll()
        }
        return all.flatten().distinctBy { it.id }
            .filter { Geohash.distanceMeters(lat, lng, it.lat, it.lng) <= radiusM }
            .sortedByDescending { it.createdAtMillis }
    }

    /** One experience by id (the detail screen and deep links); null when it does not exist. The rules refuse another user's unapproved one. */
    suspend fun get(experienceId: String): Experience? =
        col.document(experienceId).get().await().takeIf { it.exists() }?.toExperience()

    /** The signed-in user's own experience (any status), or null. */
    suspend fun mine(placeId: String, uid: String): Experience? =
        col.document("${placeId}_$uid").get().await().takeIf { it.exists() }?.toExperience()

    /**
     * Creates or edits the user's experience; any edit goes back to `pending`.
     *
     * [uploadKey] (T02) makes the remote file names stable for one background job: a retry finds the files an earlier attempt
     * already uploaded and reuses them. Without a key (direct call) names are random, as before.
     */
    suspend fun save(
        uid: String, place: Place, input: ExperienceInput, newImages: List<ByteArray>, newVideos: List<Uri> = emptyList(),
        newVideoThumbs: List<ByteArray?> = emptyList(),
        uploadKey: String = UUID.randomUUID().toString().replace("-", ""),
        sessions: UploadSessions? = null,
        /** Batch 4: called with (bytes confirmed, bytes in total) of the new photos as they upload; a photo an earlier attempt already uploaded counts as done. */
        onProgress: ((done: Long, total: Long) -> Unit)? = null,
    ) {
        val ref = col.document("${place.id}_$uid")
        val existing = ref.get().await()
        val progress = onProgress?.let { UploadProgress(newImages.sumOf { it.size.toLong() }, it) }
        val uploaded = newImages.mapIndexed { i, bytes ->
            val size = bytes.size.toLong()
            uploadOnce(uploadRef(uid, ref.id, uploadFileName(uploadKey, 'p', i)), onSkipped = { progress?.set("p$i", size) }) { r ->
                val task = r.putBytes(bytes, StorageMetadata.Builder().setContentType("image/jpeg").build())
                task.addOnProgressListener { t -> progress?.set("p$i", t.bytesTransferred) }
                task.await()
                progress?.set("p$i", size)
            }
        }
        val photos = input.keptPhotos + uploaded
        // Videos are streamed from the picked Uri (never loaded into memory). The extension follows the type the rules accept.
        val uploadedVideos = newVideos.mapIndexed { i, uri ->
            val name = uploadFileName(uploadKey, 'v', i)
            uploadOnce(uploadRef(uid, ref.id, name)) { r -> putVideo(r, uri, name, sessions) }
        }
        val videos = input.keptVideos + uploadedVideos
        // T21: the poster of a new video is uploaded after it; a missing frame (null) just means no poster.
        val uploadedThumbs = newVideoThumbs.mapIndexedNotNull { i, bytes ->
            bytes?.let { b ->
                uploadOnce(uploadRef(uid, ref.id, uploadFileName(uploadKey, 't', i))) { r ->
                    r.putBytes(b, StorageMetadata.Builder().setContentType("image/jpeg").build()).await()
                }
            }
        }
        val videoThumbs = videoThumbsFor(input.keptVideos, input.keptVideoThumbs, uploadedVideos, uploadedThumbs)
        // The rules require visitDate <= server time; stay a minute behind to tolerate clock skew.
        val visit = Timestamp(Date(minOf(input.visitDateMillis, System.currentTimeMillis() - 60_000)))
        val text = input.text.trim()
        val tags = sanitizeExperienceTags(input.tags)

        // T28-5: the title comes from the stored event name (the rules compare it with the event), and only an explicit event link is written.
        val eventFields: Map<String, Any> = if (input.eventId.isNotBlank()) mapOf("eventId" to input.eventId, "eventTitle" to input.eventTitle) else emptyMap()

        // S3 / D2: the experience and the user's rating of the place are committed together (one batch), with the rating's limit bump.
        val batch = db.batch()
        db.stageRating(batch, uid, place.id, input.rating)
        if (existing.exists()) {
            batch.update(
                ref,
                mapOf(
                    "text" to text, "photos" to photos, "videos" to videos, "videoThumbs" to videoThumbs, "tags" to tags, "rating" to input.rating, "visitDate" to visit,
                    "status" to "pending", "updatedAt" to FieldValue.serverTimestamp(),
                ) + eventFields,
            )
            batch.commit().await()
            // Best effort: drop photos the user removed.
            val old = (existing.get("photos") as? List<*>)?.filterIsInstance<String>().orEmpty()
            old.filter { it !in input.keptPhotos }.forEach { url ->
                runCatching { storage.getReferenceFromUrl(url).delete().await() }
            }
            val oldVideos = (existing.get("videos") as? List<*>)?.filterIsInstance<String>().orEmpty()
            oldVideos.filter { it !in input.keptVideos }.forEach { url ->
                runCatching { storage.getReferenceFromUrl(url).delete().await() }
            }
            val oldThumbs = (existing.get("videoThumbs") as? List<*>)?.filterIsInstance<String>().orEmpty()
            staleVideoThumbs(oldThumbs, videoThumbs).forEach { url ->
                runCatching { storage.getReferenceFromUrl(url).delete().await() }
            }
        } else {
            // userName must equal users/{uid}.displayName (rules), so read it from there.
            val userName = db.collection("users").document(uid).get().await().getString("displayName")
                ?: throw IllegalStateException("no profile")
            batch.set(
                ref,
                hashMapOf(
                    "userId" to uid, "userName" to userName,
                    "placeId" to place.id, "placeName" to place.name,
                    "lat" to place.lat, "lng" to place.lng, "geohash" to place.geohash,
                    "text" to text, "photos" to photos, "videos" to videos, "videoThumbs" to videoThumbs, "tags" to tags, "rating" to input.rating, "visitDate" to visit,
                    "status" to "pending", "likeCount" to 0, "commentCount" to 0,
                    "createdAt" to FieldValue.serverTimestamp(), "updatedAt" to FieldValue.serverTimestamp(),
                ) + eventFields,
            )
            batch.commit().await()
        }
    }

    private fun uploadRef(uid: String, expId: String, fileName: String): StorageReference =
        storage.reference.child("experiences/$uid/$expId/$fileName")

    /**
     * T05: streams a video as a resumable upload and keeps its session URI in [sessions], so after a dropped connection, a
     * stopped worker or a process restart the next attempt continues from the last confirmed byte. A saved session the server no
     * longer accepts (expired) is discarded and the upload starts again from the beginning.
     */
    private suspend fun putVideo(r: StorageReference, uri: Uri, name: String, sessions: UploadSessions?) {
        val meta = StorageMetadata.Builder().setContentType("video/mp4").build()
        suspend fun run(session: String?) {
            val task = if (session != null) r.putFile(uri, meta, Uri.parse(session)) else r.putFile(uri, meta)
            var saved = false
            task.addOnProgressListener { t ->
                if (!saved) t.uploadSessionUri?.let { sessions?.put(name, it.toString()); saved = true }
            }
            try {
                task.await()
            } catch (e: CancellationException) {
                task.pause() // keeps the session (cancel() would end it on the server); the next attempt resumes it
                throw e
            }
        }
        val previous = sessions?.get(name)
        try {
            run(previous)
        } catch (e: StorageException) {
            if (previous == null || isTransientUploadError(e)) throw e
            sessions?.clear(name)
            run(null)
        }
    }

    /** Uploads with [put] unless the object already exists (storage.rules refuse overwriting), then returns its download URL. */
    private suspend fun uploadOnce(r: StorageReference, onSkipped: () -> Unit = {}, put: suspend (StorageReference) -> Unit): String {
        val exists = try {
            r.metadata.await(); true
        } catch (e: StorageException) {
            if (e.errorCode == StorageException.ERROR_OBJECT_NOT_FOUND) false else throw e
        }
        if (!exists) put(r) else onSkipped()
        return r.downloadUrl.await().toString()
    }

    /** T02: after a final failure, removes whatever the attempts of job [uploadKey] already uploaded. Best effort: leftovers are swept after 3 days. */
    suspend fun discardUploads(uid: String, placeId: String, uploadKey: String, photos: Int, videos: Int) {
        val expId = "${placeId}_$uid"
        val names = (0 until photos).map { uploadFileName(uploadKey, 'p', it) } + (0 until videos).map { uploadFileName(uploadKey, 'v', it) } +
            (0 until videos).map { uploadFileName(uploadKey, 't', it) }
        names.forEach { n -> runCatching { uploadRef(uid, expId, n).delete().await() } }
    }

    suspend fun delete(uid: String, placeId: String) {
        val ref = col.document("${placeId}_$uid")
        val snap = ref.get().await()
        val photos = (snap.get("photos") as? List<*>)?.filterIsInstance<String>().orEmpty() +
            (snap.get("videos") as? List<*>)?.filterIsInstance<String>().orEmpty() +
            (snap.get("videoThumbs") as? List<*>)?.filterIsInstance<String>().orEmpty()
        ref.delete().await()
        photos.forEach { url -> runCatching { storage.getReferenceFromUrl(url).delete().await() } }
    }
}
