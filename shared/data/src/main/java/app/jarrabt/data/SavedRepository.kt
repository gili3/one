package app.jarrabt.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await

private const val SAVED_LIMIT = 300L

private fun DocumentSnapshot.toSavedPlaceRef() = SavedPlaceRef(
    placeId = id,
    savedAtMillis = getTimestamp("createdAt")?.toDate()?.time ?: 0L,
    groupIds = (get("groupIds") as? List<*>)?.filterIsInstance<String>().orEmpty(),
)

private fun DocumentSnapshot.toPlaceGroup(): PlaceGroup? {
    val name = getString("name") ?: return null
    return PlaceGroup(id, name, getTimestamp("createdAt")?.toDate()?.time ?: 0L)
}

/**
 * The signed-in user's private favourites: saved places (+ their groups), saved events and the groups themselves.
 * Everything lives under `users/{uid}/…` and is readable/writable by its owner only (rules).
 */
class SavedRepository(private val db: FirebaseFirestore) {
    constructor() : this(FirebaseFirestore.getInstance())

    private fun user(uid: String) = db.collection("users").document(uid)

    // ---------------- places ----------------

    /** Saved places, most recently saved first (index: single field createdAt). */
    suspend fun savedPlaceRefs(uid: String): List<SavedPlaceRef> =
        user(uid).collection("savedPlaces").orderBy("createdAt", Query.Direction.DESCENDING).limit(SAVED_LIMIT)
            .get().await().documents.map { it.toSavedPlaceRef() }

    /**
     * One page ([SAVED_LIMIT] refs) of saved places, newest first, after [cursor] (null = the first page). The favourites screen loads the
     * first page on every visit and the next ones only when the person taps «عرض المزيد» (same single-field index as [savedPlaceRefs]).
     */
    suspend fun savedPlaceRefsPage(uid: String, cursor: DocumentSnapshot?): SavedRefsPage {
        var q: Query = user(uid).collection("savedPlaces").orderBy("createdAt", Query.Direction.DESCENDING)
        if (cursor != null) q = q.startAfter(cursor)
        val snap = q.limit(SAVED_LIMIT).get().await()
        return SavedRefsPage(snap.documents.map { it.toSavedPlaceRef() }, snap.documents.lastOrNull(), snap.size() < SAVED_LIMIT)
    }

    /**
     * Places that are still readable (active) in `found`. Archived or deleted ones are simply absent; ones that could not be read
     * (network, timeout) are in `failedIds`, so the caller can tell «removed» from «failed» (U-06).
     */
    suspend fun placesByIds(ids: List<String>): PlaceLookup = coroutineScope {
        val results = ids.map { id ->
            async {
                try {
                    id to Result.success(db.collection("places").document(id).get().await().toPlace())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    id to Result.failure<Place?>(e)
                }
            }
        }.awaitAll()
        PlaceLookup(
            found = results.mapNotNull { it.second.getOrNull() }.filter { it.status == "active" }.associateBy { it.id },
            failedIds = results.filter { it.second.isFailure }.map { it.first }.toSet(),
        )
    }

    suspend fun unsavePlace(uid: String, placeId: String) {
        user(uid).collection("savedPlaces").document(placeId).delete().await()
    }

    /** Replaces the groups a saved place belongs to. */
    suspend fun setPlaceGroups(uid: String, placeId: String, groupIds: List<String>) {
        user(uid).collection("savedPlaces").document(placeId).update("groupIds", groupIds.distinct().take(MAX_PLACE_GROUPS)).await()
    }

    // ---------------- groups ----------------

    suspend fun groups(uid: String): List<PlaceGroup> =
        user(uid).collection("groups").orderBy("createdAt", Query.Direction.ASCENDING).limit(MAX_GROUPS.toLong() + 5)
            .get().await().documents.mapNotNull { it.toPlaceGroup() }

    /** Creates a group and returns its id. The caller has already checked the name with [groupNameIssue]. */
    suspend fun createGroup(uid: String, name: String): String {
        val ref = user(uid).collection("groups").document()
        ref.set(mapOf("name" to name.trim(), "createdAt" to FieldValue.serverTimestamp(), "updatedAt" to FieldValue.serverTimestamp())).await()
        return ref.id
    }

    suspend fun renameGroup(uid: String, groupId: String, name: String) {
        user(uid).collection("groups").document(groupId)
            .update(mapOf("name" to name.trim(), "updatedAt" to FieldValue.serverTimestamp())).await()
    }

    /** Deletes the group and takes it off every saved place that was in it (one atomic batch; the places stay saved). */
    suspend fun deleteGroup(uid: String, groupId: String, memberPlaceIds: List<String>) {
        val batch = db.batch()
        memberPlaceIds.forEach { pid ->
            batch.update(user(uid).collection("savedPlaces").document(pid), "groupIds", FieldValue.arrayRemove(groupId))
        }
        batch.delete(user(uid).collection("groups").document(groupId))
        batch.commit().await()
    }

    // ---------------- events ----------------

    suspend fun savedEventRefs(uid: String): List<SavedEventRef> =
        user(uid).collection("savedEvents").orderBy("createdAt", Query.Direction.DESCENDING).limit(SAVED_LIMIT)
            .get().await().documents.map { SavedEventRef(it.id, it.getTimestamp("createdAt")?.toDate()?.time ?: 0L) }

    suspend fun isEventSaved(uid: String, eventId: String): Boolean =
        user(uid).collection("savedEvents").document(eventId).get().await().exists()

    suspend fun setEventSaved(uid: String, eventId: String, saved: Boolean) {
        val ref = user(uid).collection("savedEvents").document(eventId)
        // Already saved (e.g. from another device): done. A second `set` would count as an update, which the rules refuse (U-06).
        if (saved) { if (!ref.get().await().exists()) ref.set(mapOf("eventId" to eventId, "createdAt" to FieldValue.serverTimestamp())).await() }
        else ref.delete().await()
    }

    // ---------------- saved experiences (edit.md §4) ----------------

    suspend fun isExperienceSaved(uid: String, experienceId: String): Boolean =
        user(uid).collection("savedExperiences").document(experienceId).get().await().exists()

    suspend fun setExperienceSaved(uid: String, experienceId: String, saved: Boolean) {
        val ref = user(uid).collection("savedExperiences").document(experienceId)
        // Already saved (e.g. from another device): done. A second `set` would count as an update, which the rules refuse.
        if (saved) { if (!ref.get().await().exists()) ref.set(mapOf("experienceId" to experienceId, "createdAt" to FieldValue.serverTimestamp())).await() }
        else ref.delete().await()
    }

    // ---------------- event interest (T28-2) ----------------

    suspend fun isEventInterested(uid: String, eventId: String): Boolean =
        user(uid).collection("interestedEvents").document(eventId).get().await().exists()

    suspend fun setEventInterested(uid: String, eventId: String, interested: Boolean) {
        val ref = user(uid).collection("interestedEvents").document(eventId)
        // Already marked (e.g. from another device): done. A second `set` would count as an update, which the rules refuse.
        if (interested) { if (!ref.get().await().exists()) ref.set(mapOf("eventId" to eventId, "createdAt" to FieldValue.serverTimestamp())).await() }
        else ref.delete().await()
    }
}
