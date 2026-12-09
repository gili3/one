package app.jarrabt.data

/** Photos shown in the profile grid (design page 7): 3 columns × 3 rows. */
const val PROFILE_GRID_MAX = 9

/**
 * The numbers on the profile: everything the user wrote, how many of those are published, saved places, and [ratings] = the places
 * the user rated (S3: counted from `ratings`, no longer from published experiences, so the «تقييمات» label is true).
 */
data class ProfileStats(val experiences: Int, val published: Int, val saved: Int, val ratings: Int = 0)

/** One tile of the profile photo grid; tapping it opens [placeId]. */
data class ProfilePhoto(val url: String, val placeId: String, val experienceId: String)

/**
 * The user's own experience photos, newest experience first (input order), at most [max].
 * An experience shows its first photo only, so one busy review cannot fill the whole grid.
 * Rejected experiences are left out: their photos were not accepted by moderation.
 */
fun profilePhotos(experiences: List<Experience>, max: Int = PROFILE_GRID_MAX): List<ProfilePhoto> =
    experiences.asSequence()
        .filter { it.status != "rejected" }
        .mapNotNull { e -> e.photos.firstOrNull { it.isNotBlank() }?.let { ProfilePhoto(it, e.placeId, e.id) } }
        .take(max)
        .toList()

/** Letter shown in the avatar when there is no photo: the first visible character of the name, or «؟» for a blank name. */
fun avatarInitial(name: String): String = name.trim().firstOrNull { !it.isWhitespace() }?.toString() ?: "؟"
