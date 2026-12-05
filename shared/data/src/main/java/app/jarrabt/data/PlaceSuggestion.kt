package app.jarrabt.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.tasks.await

const val MAX_SUGGESTION_NAME = 120
const val MAX_SUGGESTION_ADDRESS = 200
const val MAX_SUGGESTION_PHONE = 30
const val MAX_SUGGESTION_DESCRIPTION = 1000

/** Mirrors the server cap in `suggestPlace` (firebase/functions/src/suggestions.ts); the Function is the authority. */
const val MAX_PENDING_SUGGESTIONS = 5

/** Suggestion lifecycle: pending → approved (a place was created) | rejected (with a reason). Set by Functions only. */
object SuggestionStatus {
    const val PENDING = "pending"
    const val APPROVED = "approved"
    const val REJECTED = "rejected"
}

data class PlaceSuggestion(
    val id: String,
    val userId: String,
    val userName: String,
    val name: String,
    val categoryId: String,
    val cityId: String,
    val address: String,
    val phone: String,
    val description: String,
    val lat: Double,
    val lng: Double,
    val status: String,
    val rejectReason: String = "",
    /** The place created on approval; empty otherwise. */
    val placeId: String = "",
    val createdAtMillis: Long = 0L,
)

/** What the user fills in. [lat]/[lng] stay null until a spot is chosen on the map. */
data class PlaceSuggestionDraft(
    val name: String = "",
    val categoryId: String = "",
    val cityId: String = "",
    val address: String = "",
    val phone: String = "",
    val description: String = "",
    val lat: Double? = null,
    val lng: Double? = null,
) {
    /** The first thing that blocks submission, or null when the draft is ready. Order follows the form from top to bottom. */
    fun firstIssue(): SuggestionIssue? = when {
        name.trim().length < 2 || name.length > MAX_SUGGESTION_NAME -> SuggestionIssue.NAME
        categoryId.isBlank() -> SuggestionIssue.CATEGORY
        cityId.isBlank() -> SuggestionIssue.CITY
        lat == null || lng == null || (lat == 0.0 && lng == 0.0) ||
            lat !in -90.0..90.0 || lng !in -180.0..180.0 -> SuggestionIssue.LOCATION
        else -> null
    }
}

enum class SuggestionIssue { NAME, CATEGORY, CITY, LOCATION }

fun DocumentSnapshot.toPlaceSuggestion(): PlaceSuggestion? {
    val name = getString("name") ?: return null
    return PlaceSuggestion(
        id = id,
        userId = getString("userId").orEmpty(),
        userName = getString("userName").orEmpty(),
        name = name,
        categoryId = getString("categoryId").orEmpty(),
        cityId = getString("cityId").orEmpty(),
        address = getString("address").orEmpty(),
        phone = getString("phone").orEmpty(),
        description = getString("description").orEmpty(),
        lat = getDouble("lat") ?: 0.0,
        lng = getDouble("lng") ?: 0.0,
        status = getString("status") ?: SuggestionStatus.PENDING,
        rejectReason = getString("rejectReason").orEmpty(),
        placeId = getString("placeId").orEmpty(),
        createdAtMillis = getTimestamp("createdAt")?.toDate()?.time ?: 0L,
    )
}

/** Read side shared by both apps. Writes go through the `suggestPlace` / `reviewPlaceSuggestion` callables. */
class PlaceSuggestionsRepository(private val db: FirebaseFirestore) {
    constructor() : this(FirebaseFirestore.getInstance())

    private val col get() = db.collection("placeSuggestions")

    /** The user's own suggestions, newest first (index: userId + createdAt; the rules require the userId filter). */
    suspend fun mine(uid: String, limit: Long = 50): List<PlaceSuggestion> =
        col.whereEqualTo("userId", uid).orderBy("createdAt", Query.Direction.DESCENDING).limit(limit)
            .get().await().documents.mapNotNull { it.toPlaceSuggestion() }

    /**
     * Staff queue: one status. The waiting queue (pending) is oldest first, so with more than [limit] waiting nothing starves;
     * the finished lists are a log and stay newest first (index: status + createdAt, both directions).
     */
    suspend fun byStatus(status: String, limit: Long = 50): List<PlaceSuggestion> {
        val direction = if (status == SuggestionStatus.PENDING) Query.Direction.ASCENDING else Query.Direction.DESCENDING
        return col.whereEqualTo("status", status).orderBy("createdAt", direction).limit(limit)
            .get().await().documents.mapNotNull { it.toPlaceSuggestion() }
    }
}
