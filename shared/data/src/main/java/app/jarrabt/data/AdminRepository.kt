package app.jarrabt.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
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
    /** Raw form text; cleaned with [normalizeWebsite] / [normalizeInstagram] / [normalizeFacebook] at save time. Blank removes the field. */
    val website: String = "",
    val instagram: String = "",
    val facebook: String = "",
    /** 0 = not specified (field removed), 1..[PLACE_PRICE_MAX]. */
    val priceLevel: Int = 0,
    val amenities: List<String> = emptyList(),
    /** Version of the place when the form was opened (edits only); the save is refused if someone saved it since. */
    val expectedUpdatedAtSeconds: Long = 0L,
    val expectedUpdatedAtNanos: Int = 0,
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

    /** One page of places, most recently edited first; pass the previous page's cursor for the next one. */
    suspend fun placesPage(after: DocumentSnapshot? = null, pageSize: Long = QUEUE_PAGE_SIZE): PlacePage {
        var q = db.collection("places").orderBy("updatedAt", Query.Direction.DESCENDING).limit(pageSize)
        if (after != null) q = q.startAfter(after)
        val snap = q.get().await()
        return PlacePage(snap.documents.mapNotNull { it.toPlace() }, snap.documents.lastOrNull() ?: after, isLastPage(snap.size(), pageSize))
    }

    /** One place by id (null when it no longer exists), e.g. to reopen a form whose place is not on the loaded page. */
    suspend fun place(id: String): Place? = db.collection("places").document(id).get().await().takeIf { it.exists() }?.toPlace()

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

    /**
     * Creates or updates a place. Everything this call uploaded is removed again if the save does not complete (refused, conflict,
     * network or cancellation), so a failed save leaves no orphan files. An edit is a transaction that refuses to overwrite a newer
     * version ([PlaceConflictException]): the form's [PlaceDraft.expectedUpdatedAtSeconds]/[PlaceDraft.expectedUpdatedAtNanos] must still match.
     */
    suspend fun savePlace(uid: String, draft: PlaceDraft, images: PlaceImages) {
        val ref = if (draft.id == null) db.collection("places").document() else db.collection("places").document(draft.id)
        val fresh = mutableListOf<String>() // download URLs uploaded by this save
        var committed = false
        try {
            val uploaded = images.gallery.map { upload(ref.id, it).also(fresh::add) }
            val logoUrl = images.logo?.let { upload(ref.id, it).also(fresh::add) } ?: draft.logoUrl
            val coverUrl = images.cover?.let { upload(ref.id, it).also(fresh::add) } ?: draft.coverUrl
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
            // Optional extras: written when set; on an edit a cleared one is deleted (a new document simply omits it).
            fun optional(key: String, value: Any?) {
                if (value != null) data[key] = value else if (draft.id != null) data[key] = FieldValue.delete()
            }
            optional("website", normalizeWebsite(draft.website)?.ifEmpty { null })
            optional("instagram", normalizeInstagram(draft.instagram)?.ifEmpty { null })
            optional("facebook", normalizeFacebook(draft.facebook)?.ifEmpty { null })
            optional("priceLevel", sanitizePriceLevel(draft.priceLevel).takeIf { it > 0 })
            optional("amenities", sanitizeAmenities(draft.amenities).ifEmpty { null })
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
                committed = true
                return
            }
            // Read, compare versions and write in one transaction: a concurrent edit is refused instead of overwritten.
            // The refusal is a null result (not an exception thrown inside the transaction, which the SDK may wrap).
            val old = db.runTransaction { tx ->
                val snap = tx.get(ref)
                val stamp = snap.getTimestamp("updatedAt")
                val stale = !snap.exists() ||
                    isStaleEdit(draft.expectedUpdatedAtSeconds, draft.expectedUpdatedAtNanos, stamp?.seconds ?: 0L, stamp?.nanoseconds ?: 0)
                if (stale) null else { tx.update(ref, data); snap }
            }.await() ?: throw PlaceConflictException()
            committed = true
            // Best effort: drop official images that were removed or replaced.
            val oldPhotos = (old.get("photos") as? List<*>)?.filterIsInstance<String>().orEmpty()
            (oldPhotos - draft.keptPhotos.toSet()).forEach { deleteQuietly(it) }
            old.getString("logoUrl")?.takeIf { it != logoUrl }?.let { deleteQuietly(it) }
            old.getString("coverUrl")?.takeIf { it != coverUrl }?.let { deleteQuietly(it) }
        } catch (e: Throwable) {
            if (!committed) withContext(NonCancellable) { fresh.forEach { deleteQuietly(it) } }
            throw e
        }
    }

    /**
     * collection is "categories" or "cities". [timeZone] is for cities only: null leaves the field alone (categories), blank removes it
     * (the city falls back to the device zone), anything else is stored as given (the caller validated it with [parseTimeZoneId]).
     */
    suspend fun saveTaxon(collection: String, uid: String, id: String?, name: String, active: Boolean, order: Int, timeZone: String? = null) {
        val ref = if (id == null) db.collection(collection).document() else db.collection(collection).document(id)
        val fields = mutableMapOf<String, Any>("name" to name.trim(), "active" to active, "order" to order, "lastModifiedBy" to uid)
        if (timeZone != null) fields["timeZone"] = if (timeZone.isBlank()) FieldValue.delete() else timeZone
        ref.set(fields, SetOptions.merge()).await()
    }
}
