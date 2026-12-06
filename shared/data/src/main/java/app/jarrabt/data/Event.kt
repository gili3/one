package app.jarrabt.data

import com.google.firebase.firestore.DocumentSnapshot

const val EVENT_PUBLISHED = "published"
const val EVENT_DRAFT = "draft"
const val EVENT_CANCELLED = "cancelled"
/** T28-4: hidden from users until `publishAt`, when a function flips it to published. */
const val EVENT_SCHEDULED = "scheduled"
val EVENT_STATUSES = listOf(EVENT_PUBLISHED, EVENT_SCHEDULED, EVENT_DRAFT, EVENT_CANCELLED)

/** Limits mirrored by `firestore.rules` (validEventBody). */
const val EVENT_TITLE_MIN = 2
const val EVENT_TITLE_MAX = 120
const val EVENT_DESCRIPTION_MAX = 2000
const val EVENT_LOCATION_MAX = 200

/**
 * An event managed by staff. Users only ever see `published` ones (enforced by the rules, not by the client).
 * [placeId]/[placeName] are optional: an event may happen at a listed place, or just at a free-text [locationText].
 */
data class Event(
    val id: String,
    val title: String,
    val description: String,
    val cityId: String,
    val placeId: String,
    val placeName: String,
    val locationText: String,
    val startsAtMillis: Long,
    val endsAtMillis: Long?,
    val coverUrl: String,
    val status: String,
    /** Users who marked interest (T28-2); written by a function, 0 when absent. */
    val interestedCount: Int = 0,
    /** T28-4: staff highlighted this event; shown first and marked in the app. */
    val featured: Boolean = false,
    /** T28-4: when a [EVENT_SCHEDULED] event goes live. */
    val publishAtMillis: Long? = null,
)

fun DocumentSnapshot.toEvent(): Event? {
    val title = getString("title") ?: return null
    val startsAt = getTimestamp("startsAt") ?: return null
    return Event(
        id = id,
        title = title,
        description = getString("description").orEmpty(),
        cityId = getString("cityId").orEmpty(),
        placeId = getString("placeId").orEmpty(),
        placeName = getString("placeName").orEmpty(),
        locationText = getString("locationText").orEmpty(),
        startsAtMillis = startsAt.toDate().time,
        endsAtMillis = getTimestamp("endsAt")?.toDate()?.time,
        coverUrl = getString("coverUrl").orEmpty(),
        status = getString("status") ?: EVENT_DRAFT, // a document without status is never shown to users
        featured = getBoolean("featured") == true,
        publishAtMillis = getTimestamp("publishAt")?.toDate()?.time,
        interestedCount = (getLong("interestedCount") ?: 0L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
    )
}

/** What the admin form submits. [coverUrl] is the stored URL to keep (blank removes it); a new image replaces it. */
data class EventDraft(
    val id: String?,
    val title: String,
    val description: String,
    val cityId: String,
    val placeId: String,
    val placeName: String,
    val locationText: String,
    val startsAtMillis: Long?,
    val endsAtMillis: Long?,
    val coverUrl: String,
    val status: String,
    val featured: Boolean = false,
    val publishAtMillis: Long? = null,
)

enum class EventError { TITLE, DESCRIPTION, CITY, LOCATION, START, END_BEFORE_START, STATUS, PUBLISH_AT }

/** First problem found, or null when the draft can be saved. Same limits as the Firestore rules. */
fun EventDraft.validate(): EventError? {
    val t = title.trim()
    if (t.length < EVENT_TITLE_MIN || t.length > EVENT_TITLE_MAX) return EventError.TITLE
    if (description.trim().length > EVENT_DESCRIPTION_MAX) return EventError.DESCRIPTION
    if (cityId.isBlank()) return EventError.CITY
    val loc = locationText.trim()
    if (loc.isEmpty() || loc.length > EVENT_LOCATION_MAX) return EventError.LOCATION
    val start = startsAtMillis ?: return EventError.START
    val end = endsAtMillis
    if (end != null && end < start) return EventError.END_BEFORE_START
    if (status !in EVENT_STATUSES) return EventError.STATUS
    // A scheduled event needs a publish time that is not after its start (same as the rules); other statuses ignore it.
    if (status == EVENT_SCHEDULED && (publishAtMillis == null || publishAtMillis > start)) return EventError.PUBLISH_AT
    return null
}
