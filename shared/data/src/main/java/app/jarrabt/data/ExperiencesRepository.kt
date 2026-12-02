package app.jarrabt.data

import android.net.Uri
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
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
        val cells = Geohash.cellsAround(lat, lng, Geohash.precisionForRadius(radiusM, lat))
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

    /** The signed-in user's own experience (any status), or null. */
    suspend fun mine(placeId: String, uid: String): Experience? =
        col.document("${placeId}_$uid").get().await().takeIf { it.exists() }?.toExperience()

    /** Creates or edits the user's experience; any edit goes back to `pending`. */
    suspend fun save(
        uid: String, place: Place, input: ExperienceInput, newImages: List<ByteArray>, newVideos: List<Uri> = emptyList(),
    ) {
        val ref = col.document("${place.id}_$uid")
        val existing = ref.get().await()
        val uploaded = newImages.map { bytes ->
            val r = storage.reference.child("experiences/$uid/${ref.id}/${UUID.randomUUID()}.jpg")
            r.putBytes(bytes, StorageMetadata.Builder().setContentType("image/jpeg").build()).await()
            r.downloadUrl.await().toString()
        }
        val photos = input.keptPhotos + uploaded
        // Videos are streamed from the picked Uri (never loaded into memory). The extension follows the type the rules accept.
        val uploadedVideos = newVideos.map { uri ->
            val r = storage.reference.child("experiences/$uid/${ref.id}/${UUID.randomUUID()}.mp4")
            r.putFile(uri, StorageMetadata.Builder().setContentType("video/mp4").build()).await()
            r.downloadUrl.await().toString()
        }
        val videos = input.keptVideos + uploadedVideos
        // The rules require visitDate <= server time; stay a minute behind to tolerate clock skew.
        val visit = Timestamp(Date(minOf(input.visitDateMillis, System.currentTimeMillis() - 60_000)))
        val text = input.text.trim()
        val tags = sanitizeExperienceTags(input.tags)

        if (existing.exists()) {
            ref.update(
                mapOf(
                    "text" to text, "photos" to photos, "videos" to videos, "tags" to tags, "rating" to input.rating, "visitDate" to visit,
                    "status" to "pending", "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            // Best effort: drop photos the user removed.
            val old = (existing.get("photos") as? List<*>)?.filterIsInstance<String>().orEmpty()
            old.filter { it !in input.keptPhotos }.forEach { url ->
                runCatching { storage.getReferenceFromUrl(url).delete().await() }
            }
            val oldVideos = (existing.get("videos") as? List<*>)?.filterIsInstance<String>().orEmpty()
            oldVideos.filter { it !in input.keptVideos }.forEach { url ->
                runCatching { storage.getReferenceFromUrl(url).delete().await() }
            }
        } else {
            // userName must equal users/{uid}.displayName (rules), so read it from there.
            val userName = db.collection("users").document(uid).get().await().getString("displayName")
                ?: throw IllegalStateException("no profile")
            ref.set(
                hashMapOf(
                    "userId" to uid, "userName" to userName,
                    "placeId" to place.id, "placeName" to place.name,
                    "lat" to place.lat, "lng" to place.lng, "geohash" to place.geohash,
                    "text" to text, "photos" to photos, "videos" to videos, "tags" to tags, "rating" to input.rating, "visitDate" to visit,
                    "status" to "pending", "likeCount" to 0, "commentCount" to 0,
                    "createdAt" to FieldValue.serverTimestamp(), "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
        }
    }

    suspend fun delete(uid: String, placeId: String) {
        val ref = col.document("${placeId}_$uid")
        val snap = ref.get().await()
        val photos = (snap.get("photos") as? List<*>)?.filterIsInstance<String>().orEmpty() +
            (snap.get("videos") as? List<*>)?.filterIsInstance<String>().orEmpty()
        ref.delete().await()
        photos.forEach { url -> runCatching { storage.getReferenceFromUrl(url).delete().await() } }
    }
}
