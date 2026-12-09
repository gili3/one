package app.jarrabt.data

import com.google.firebase.firestore.DocumentSnapshot

const val MAX_EXPERIENCE_PHOTOS = 6

/** S5: an experience needs at least one photo (mirrored by `validExpBody` in firestore.rules). */
const val MIN_EXPERIENCE_PHOTOS = 1

/** [photoCount] = photos kept from the stored experience + newly picked ones. */
fun hasRequiredPhotos(photoCount: Int): Boolean = photoCount >= MIN_EXPERIENCE_PHOTOS
const val MAX_EXPERIENCE_TEXT = 2000
const val MAX_EXPERIENCE_VIDEOS = 1

/**
 * Master switch for video in the user app (paused by decision, 2026-12-07): `false` hides picking, previewing and playing videos
 * everywhere in that app. Nothing is deleted: videos already stored stay on their experiences (an edit keeps them), and the
 * rules, functions and the moderation screen are unchanged. Set to `true` to bring video back; no data migration is needed.
 */
const val VIDEO_ENABLED = false

/** Client-side cap, mirrored by storage.rules (50 MB). Keeps upload time and Storage/egress cost bounded. */
const val MAX_EXPERIENCE_VIDEO_BYTES = 50L * 1024 * 1024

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
    val videos: List<String>,
    val rating: Int,
    val visitDateMillis: Long,
    val status: String, // pending | approved | rejected
    val likeCount: Long,
    val commentCount: Long,
    val createdAtMillis: Long,
    /** Quick tags (keys of [EXPERIENCE_TAG_KEYS]); unknown keys are dropped when read. */
    val tags: List<String> = emptyList(),
    /** Moderator's reason for a rejected/hidden review (written by the `moderateExperience` function). */
    val rejectReason: String = "",
    /** Version the moderator reviewed (Firestore `updatedAt`: seconds + nanoseconds, 0 when absent). The server refuses a decision if the author edited since. */
    val updatedAtSeconds: Long = 0L,
    val updatedAtNanos: Int = 0,
    /** T28-5: the event this experience is about (attendee experience); blank for an ordinary place review. */
    val eventId: String = "",
    val eventTitle: String = "",
    /** T21: poster image of the video (at most one); empty for videos uploaded before posters existed. */
    val videoThumbs: List<String> = emptyList(),
    /** Batch 6: how many readers marked it «مفيد» (maintained by the `onHelpfulWritten` function; absent on older documents = 0). */
    val helpfulCount: Long = 0L,
)

/** What the author edits; everything else is derived from the place and the signed-in user. */
data class ExperienceInput(
    val text: String,
    val rating: Int,
    val visitDateMillis: Long,
    val keptPhotos: List<String>,
    val keptVideos: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    /** T28-5: set only when the review is written from an event; blank leaves an existing link untouched. */
    val eventId: String = "",
    val eventTitle: String = "",
    /** T21: the poster of [keptVideos] (kept together with the video; a removed video drops it). */
    val keptVideoThumbs: List<String> = emptyList(),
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
        videos = (get("videos") as? List<*>)?.filterIsInstance<String>().orEmpty(),
        rating = rating,
        visitDateMillis = getTimestamp("visitDate")?.toDate()?.time ?: 0L,
        status = getString("status") ?: "pending",
        likeCount = getLong("likeCount") ?: 0L,
        commentCount = getLong("commentCount") ?: 0L,
        createdAtMillis = getTimestamp("createdAt")?.toDate()?.time ?: 0L,
        tags = sanitizeExperienceTags((get("tags") as? List<*>)?.filterIsInstance<String>().orEmpty()),
        rejectReason = getString("rejectReason").orEmpty(),
        updatedAtSeconds = getTimestamp("updatedAt")?.seconds ?: 0L,
        updatedAtNanos = getTimestamp("updatedAt")?.nanoseconds ?: 0,
        eventId = getString("eventId").orEmpty(),
        eventTitle = getString("eventTitle").orEmpty(),
        videoThumbs = (get("videoThumbs") as? List<*>)?.filterIsInstance<String>().orEmpty(),
        helpfulCount = getLong("helpfulCount") ?: 0L,
    )
}
