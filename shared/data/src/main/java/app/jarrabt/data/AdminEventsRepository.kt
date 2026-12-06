package app.jarrabt.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import kotlinx.coroutines.tasks.await
import java.util.Date
import java.util.UUID

/** What the events screens need from the data layer; the seam that lets tests use a fake instead of Firebase (D14). */
interface EventsSource {
    suspend fun events(): List<Event>
    suspend fun cities(): List<Taxon>
    suspend fun places(): List<Place>
    suspend fun save(uid: String, draft: EventDraft, newCover: ByteArray?)
    suspend fun delete(event: Event)
}

/** Staff side of events (needs the `events.write` permission; enforced by the rules). */
class AdminEventsRepository(
    private val db: FirebaseFirestore,
    private val storage: FirebaseStorage,
) : EventsSource {
    constructor() : this(FirebaseFirestore.getInstance(), FirebaseStorage.getInstance())

    /** Every event whatever its status, latest start first. */
    override suspend fun events(): List<Event> =
        db.collection("events").orderBy("startsAt", Query.Direction.DESCENDING).limit(100)
            .get().await().documents.mapNotNull { it.toEvent() }

    override suspend fun cities(): List<Taxon> =
        db.collection("cities").get().await().documents.mapNotNull { it.toTaxon() }
            .filter { it.active }.sortedWith(compareBy({ it.order }, { it.name }))

    /** Active places an event can be linked to (index: status + nameLower). Readable by any role. */
    override suspend fun places(): List<Place> =
        db.collection("places").whereEqualTo("status", "active").orderBy("nameLower").limit(200)
            .get().await().documents.mapNotNull { it.toPlace() }

    private suspend fun upload(eventId: String, bytes: ByteArray): String {
        val r = storage.reference.child("events/$eventId/${UUID.randomUUID()}.jpg")
        r.putBytes(bytes, StorageMetadata.Builder().setContentType("image/jpeg").build()).await()
        return r.downloadUrl.await().toString()
    }

    private suspend fun deleteQuietly(url: String) {
        if (url.isNotBlank()) runCatching { storage.getReferenceFromUrl(url).delete().await() }
    }

    override suspend fun save(uid: String, draft: EventDraft, newCover: ByteArray?) {
        val problem = draft.validate()
        require(problem == null) { "invalid event: $problem" }
        val startMillis = requireNotNull(draft.startsAtMillis)
        val isNew = draft.id == null
        val ref = if (draft.id == null) db.collection("events").document() else db.collection("events").document(draft.id)
        val oldCover = if (isNew) "" else ref.get().await().getString("coverUrl").orEmpty()
        val coverUrl = newCover?.let { upload(ref.id, it) } ?: draft.coverUrl.trim()

        val data = hashMapOf<String, Any>(
            "title" to draft.title.trim(),
            "description" to draft.description.trim(),
            "cityId" to draft.cityId,
            "locationText" to draft.locationText.trim(),
            "startsAt" to Timestamp(Date(startMillis)),
            "status" to draft.status,
            "featured" to draft.featured,
            "updatedAt" to FieldValue.serverTimestamp(),
            "lastModifiedBy" to uid,
        )
        // Optional fields: omitted on create, removed (FieldValue.delete) on update when blank.
        fun optional(key: String, value: Any?) {
            if (value != null) data[key] = value else if (!isNew) data[key] = FieldValue.delete()
        }
        optional("endsAt", draft.endsAtMillis?.let { Timestamp(Date(it)) })
        optional("placeId", draft.placeId.trim().ifEmpty { null })
        optional("placeName", draft.placeName.trim().ifEmpty { null })
        optional("coverUrl", coverUrl.ifEmpty { null })
        // Kept only while scheduled: leaving it behind on a published event would let a later status change re-trigger nothing, but stale data confuses staff.
        optional("publishAt", if (draft.status == EVENT_SCHEDULED) draft.publishAtMillis?.let { Timestamp(Date(it)) } else null)

        if (isNew) {
            data["createdAt"] = FieldValue.serverTimestamp()
            ref.set(data).await()
        } else {
            ref.update(data).await()
            if (oldCover.isNotBlank() && oldCover != coverUrl) deleteQuietly(oldCover)
        }
    }

    override suspend fun delete(event: Event) {
        db.collection("events").document(event.id).delete().await()
        deleteQuietly(event.coverUrl)
    }
}
