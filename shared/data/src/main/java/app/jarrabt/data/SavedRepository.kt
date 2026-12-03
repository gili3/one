package app.jarrabt.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await

private const val SAVED_LIMIT = 100L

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

    /** Places that are still readable (active). Others (archived/deleted) are simply absent from the result. */
    suspend fun placesByIds(ids: List<String>): Map<String, Place> = coroutineScope {
        ids.map { id ->
            async { runCatching { db.collection("places").document(id).get().await().toPlace() }.getOrNull() }
        }.awaitAll()
    }.filterNotNull().filter { it.status == "active" }.associateBy { it.id }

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
        if (saved) ref.set(mapOf("eventId" to eventId, "createdAt" to FieldValue.serverTimestamp())).await()
        else ref.delete().await()
    }
}
