package app.jarrabt.data

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import kotlinx.coroutines.tasks.await
import java.util.UUID

data class PlaceDraft(
    val id: String?,
    val name: String,
    val categoryId: String,
    val cityId: String,
    val description: String,
    val address: String,
    val phone: String,
    /** Free-text hours, kept only for places without a structured [schedule] (legacy). */
    val workingHours: String = "",
    /** Structured weekly hours; when set, `workingHours` is derived from it at save time. null = not specified. */
    val schedule: WeeklySchedule? = null,
    val lat: Double,
    val lng: Double,
    val status: String,
    val featured: Boolean,
    val keptPhotos: List<String>,
    /** Current official logo / cover URL; empty string removes it. A new upload replaces it. */
    val logoUrl: String = "",
    val coverUrl: String = "",
    /** Hashtags shown on the place page; use [parsePlaceTags] to build from the form text. */
    val tags: List<String> = emptyList(),
)

/** Freshly picked, already compressed official images for one save. */
class PlaceImages(
    val gallery: List<ByteArray> = emptyList(),
    val logo: ByteArray? = null,
    val cover: ByteArray? = null,
)

class AdminRepository(
    private val db: FirebaseFirestore,
    private val storage: FirebaseStorage,
) {
    constructor() : this(FirebaseFirestore.getInstance(), FirebaseStorage.getInstance())

    suspend fun allPlaces(): List<Place> =
        db.collection("places").orderBy("updatedAt", Query.Direction.DESCENDING).limit(100)
            .get().await().documents.mapNotNull { it.toPlace() }

    suspend fun allTaxa(collection: String): List<Taxon> =
        db.collection(collection).get().await().documents.mapNotNull { it.toTaxon() }
            .sortedWith(compareBy({ it.order }, { it.name }))

    private suspend fun upload(placeId: String, bytes: ByteArray): String {
        val r = storage.reference.child("places/$placeId/${UUID.randomUUID()}.jpg")
        r.putBytes(bytes, StorageMetadata.Builder().setContentType("image/jpeg").build()).await()
        return r.downloadUrl.await().toString()
    }

    private suspend fun deleteQuietly(url: String) {
        if (url.isNotBlank()) runCatching { storage.getReferenceFromUrl(url).delete().await() }
    }

    suspend fun savePlace(uid: String, draft: PlaceDraft, images: PlaceImages) {
        val ref = if (draft.id == null) db.collection("places").document() else db.collection("places").document(draft.id)
        val uploaded = images.gallery.map { upload(ref.id, it) }
        val logoUrl = images.logo?.let { upload(ref.id, it) } ?: draft.logoUrl
        val coverUrl = images.cover?.let { upload(ref.id, it) } ?: draft.coverUrl
        val data = hashMapOf<String, Any>(
            "name" to draft.name.trim(),
            "nameLower" to draft.name.trim().lowercase(),
            "categoryId" to draft.categoryId,
            "cityId" to draft.cityId,
            "description" to draft.description.trim(),
            "address" to draft.address.trim(),
            "phone" to draft.phone.trim(),
            "workingHours" to (draft.schedule?.toText() ?: draft.workingHours.trim()),
            "tags" to parsePlaceTags(formatPlaceTags(draft.tags)),
            "lat" to draft.lat,
            "lng" to draft.lng,
            "geohash" to Geohash.encode(draft.lat, draft.lng, 9),
            "photos" to (draft.keptPhotos + uploaded),
            "logoUrl" to logoUrl,
            "coverUrl" to coverUrl,
            "status" to draft.status,
            "featured" to draft.featured,
            "updatedAt" to FieldValue.serverTimestamp(),
            "lastModifiedBy" to uid,
        )
        if (draft.schedule != null) {
            data["schedule"] = draft.schedule.toFirestore()
        } else if (draft.id != null) {
            data["schedule"] = FieldValue.delete() // staff turned structured hours off
        }
        if (draft.id == null) {
            data["ratingAvg"] = 0
            data["ratingCount"] = 0
            data["ratingDist"] = mapOf("1" to 0, "2" to 0, "3" to 0, "4" to 0, "5" to 0)
            data["createdAt"] = FieldValue.serverTimestamp()
            ref.set(data).await()
        } else {
            val old = ref.get().await()
            ref.update(data).await()
            // Best effort: drop official images that were removed or replaced.
            val oldPhotos = (old.get("photos") as? List<*>)?.filterIsInstance<String>().orEmpty()
            (oldPhotos - draft.keptPhotos.toSet()).forEach { deleteQuietly(it) }
            old.getString("logoUrl")?.takeIf { it != logoUrl }?.let { deleteQuietly(it) }
            old.getString("coverUrl")?.takeIf { it != coverUrl }?.let { deleteQuietly(it) }
        }
    }

    /** collection is "categories" or "cities". */
    suspend fun saveTaxon(collection: String, uid: String, id: String?, name: String, active: Boolean, order: Int) {
        val ref = if (id == null) db.collection(collection).document() else db.collection(collection).document(id)
        ref.set(
            mapOf("name" to name.trim(), "active" to active, "order" to order, "lastModifiedBy" to uid),
            SetOptions.merge(),
        ).await()
    }
}
