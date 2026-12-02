package app.jarrabt.data

import com.google.firebase.firestore.DocumentSnapshot

const val MAX_EXPERIENCE_PHOTOS = 6
const val MAX_EXPERIENCE_TEXT = 2000

data class Experience(
    val id: String,
    val userId: String,
    val userName: String,
    val placeId: String,
    val placeName: String,
    val lat: Double,
    val lng: Double,
    val text: String,
    val photos: List<String>,
    val rating: Int,
    val visitDateMillis: Long,
    val status: String, // pending | approved | rejected
    val likeCount: Long,
    val commentCount: Long,
    val createdAtMillis: Long,
)

/** What the author edits; everything else is derived from the place and the signed-in user. */
data class ExperienceInput(
    val text: String,
    val rating: Int,
    val visitDateMillis: Long,
    val keptPhotos: List<String>,
)

data class ExperiencePage(val items: List<Experience>, val cursor: DocumentSnapshot?, val endReached: Boolean)

fun DocumentSnapshot.toExperience(): Experience? {
    val rating = getLong("rating")?.toInt() ?: return null
    return Experience(
        id = id,
        userId = getString("userId").orEmpty(),
        userName = getString("userName").orEmpty(),
        placeId = getString("placeId").orEmpty(),
        placeName = getString("placeName").orEmpty(),
        lat = getDouble("lat") ?: 0.0,
        lng = getDouble("lng") ?: 0.0,
        text = getString("text").orEmpty(),
        photos = (get("photos") as? List<*>)?.filterIsInstance<String>().orEmpty(),
        rating = rating,
        visitDateMillis = getTimestamp("visitDate")?.toDate()?.time ?: 0L,
        status = getString("status") ?: "pending",
        likeCount = getLong("likeCount") ?: 0L,
        commentCount = getLong("commentCount") ?: 0L,
        createdAtMillis = getTimestamp("createdAt")?.toDate()?.time ?: 0L,
    )
}
