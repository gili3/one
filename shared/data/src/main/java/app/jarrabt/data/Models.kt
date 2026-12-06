package app.jarrabt.data

import com.google.firebase.firestore.DocumentSnapshot

/**
 * Category or city. [timeZone] is a city's IANA zone id ("Africa/Khartoum", T30); blank (always for categories, and for cities not set yet)
 * means the apps fall back to the device zone as before, see [zoneForCity].
 */
data class Taxon(val id: String, val name: String, val active: Boolean, val order: Int, val timeZone: String = "")

data class Place(
    val id: String,
    val name: String,
    val categoryId: String,
    val cityId: String,
    val description: String,
    val address: String,
    val lat: Double,
    val lng: Double,
    val geohash: String,
    /** Official gallery: uploaded by staff only. Visitors' photos live on experiences and are never mixed in here. */
    val photos: List<String>,
    /** Official logo (staff only). Empty when none. */
    val logoUrl: String = "",
    /** Official cover image (staff only). Empty when none. */
    val coverUrl: String = "",
    val phone: String,
    /** Free text, e.g. "السبت–الخميس 9ص–10م". Derived from [schedule] when staff set one; read hours through [openingHours]/[hoursText]. */
    val workingHours: String = "",
    val status: String,
    val featured: Boolean,
    val ratingAvg: Double,
    val ratingCount: Long,
    /** Star (1..5) → number of approved experiences, maintained by the `onExperienceWritten` trigger. */
    val ratingDist: Map<Int, Long> = emptyMap(),
    /** Staff hashtags without "#" (≤ [MAX_PLACE_TAGS]). */
    val tags: List<String> = emptyList(),
    /** How many users saved this place; maintained by the `onSavedPlaceWritten` Function, never by clients. */
    val saveCount: Long = 0L,
    /** Structured weekly hours set by staff (design page 5); null for older places that only have [workingHours] text. */
    val schedule: WeeklySchedule? = null,
    /** Version of the document when it was read (Firestore `updatedAt`, 0 when absent). Manage sends it back so a save over someone else's newer edit is caught. */
    val updatedAtSeconds: Long = 0L,
    val updatedAtNanos: Int = 0,
)

enum class PlaceSort { TOP, NEWEST }

data class PlacePage(val places: List<Place>, val cursor: DocumentSnapshot?, val endReached: Boolean)

fun DocumentSnapshot.toTaxon(): Taxon? {
    val name = getString("name") ?: return null
    return Taxon(id, name, getBoolean("active") ?: true, (getLong("order") ?: 0L).toInt(), getString("timeZone").orEmpty())
}

fun DocumentSnapshot.toPlace(): Place? {
    val name = getString("name") ?: return null
    return Place(
        id = id,
        name = name,
        categoryId = getString("categoryId").orEmpty(),
        cityId = getString("cityId").orEmpty(),
        description = getString("description").orEmpty(),
        address = getString("address").orEmpty(),
        lat = getDouble("lat") ?: 0.0,
        lng = getDouble("lng") ?: 0.0,
        geohash = getString("geohash").orEmpty(),
        photos = (get("photos") as? List<*>)?.filterIsInstance<String>().orEmpty(),
        logoUrl = getString("logoUrl").orEmpty(),
        coverUrl = getString("coverUrl").orEmpty(),
        phone = getString("phone").orEmpty(),
        workingHours = getString("workingHours").orEmpty(),
        status = getString("status") ?: "active",
        featured = getBoolean("featured") ?: false,
        ratingAvg = getDouble("ratingAvg") ?: 0.0,
        ratingCount = getLong("ratingCount") ?: 0L,
        ratingDist = (get("ratingDist") as? Map<*, *>)?.let { m ->
            (1..5).associateWith { star -> (m[star.toString()] as? Number)?.toLong() ?: 0L }
        }.orEmpty(),
        tags = (get("tags") as? List<*>)?.filterIsInstance<String>().orEmpty(),
        saveCount = getLong("saveCount") ?: 0L,
        schedule = parseSchedule(get("schedule")),
        updatedAtSeconds = getTimestamp("updatedAt")?.seconds ?: 0L,
        updatedAtNanos = getTimestamp("updatedAt")?.nanoseconds ?: 0,
    )
}
