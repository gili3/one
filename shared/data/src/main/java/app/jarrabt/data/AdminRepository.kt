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
    val workingHours: String = "",
    val lat: Double,
    val lng: Double,
    val status: String,
    val featured: Boolean,
    val keptPhotos: List<String>,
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

    suspend fun savePlace(uid: String, draft: PlaceDraft, newImages: List<ByteArray>) {
        val ref = if (draft.id == null) db.collection("places").document() else db.collection("places").document(draft.id)
        val uploaded = newImages.map { bytes ->
            val r = storage.reference.child("places/${ref.id}/${UUID.randomUUID()}.jpg")
            r.putBytes(bytes, StorageMetadata.Builder().setContentType("image/jpeg").build()).await()
            r.downloadUrl.await().toString()
        }
        val data = hashMapOf<String, Any>(
            "name" to draft.name.trim(),
            "nameLower" to draft.name.trim().lowercase(),
            "categoryId" to draft.categoryId,
            "cityId" to draft.cityId,
            "description" to draft.description.trim(),
            "address" to draft.address.trim(),
            "phone" to draft.phone.trim(),
            "workingHours" to draft.workingHours.trim(),
            "lat" to draft.lat,
            "lng" to draft.lng,
            "geohash" to Geohash.encode(draft.lat, draft.lng, 9),
            "photos" to (draft.keptPhotos + uploaded),
            "status" to draft.status,
            "featured" to draft.featured,
            "updatedAt" to FieldValue.serverTimestamp(),
            "lastModifiedBy" to uid,
        )
        if (draft.id == null) {
            data["ratingAvg"] = 0
            data["ratingCount"] = 0
            data["ratingDist"] = mapOf("1" to 0, "2" to 0, "3" to 0, "4" to 0, "5" to 0)
            data["createdAt"] = FieldValue.serverTimestamp()
            ref.set(data).await()
        } else {
            ref.update(data).await()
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
