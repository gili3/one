package app.jarrabt.data

/** S3 of RATINGS_SPLIT_PLAN: pure rules for the star rating of a place (`ratings/{placeId}_{uid}`), apart from the experience. */

const val MIN_STARS = 1
const val MAX_STARS = 5

fun isValidStars(stars: Int): Boolean = stars in MIN_STARS..MAX_STARS

/** The rating document id: the same `placeId_uid` shape as the experience (enforced by the rules). */
fun ratingDocId(placeId: String, uid: String): String = "${placeId}_$uid"

/** What saving [stars] must do to the user's rating of a place. */
enum class RatingWrite {
    /** The stored rating already has these stars: write nothing, so no rate-limit step is spent. */
    None,
    /** The user has no rating of this place yet. */
    Create,
    /** The user changes an existing rating (only `rating` and `updatedAt` may change, see the rules). */
    Update,
}

/** [existing] is the stored stars (null when the user never rated this place). Throws for stars outside 1..5, which the rules would refuse. */
fun ratingWriteFor(existing: Int?, stars: Int): RatingWrite {
    require(isValidStars(stars)) { "stars must be in $MIN_STARS..$MAX_STARS" }
    return when (existing) {
        null -> RatingWrite.Create
        stars -> RatingWrite.None
        else -> RatingWrite.Update
    }
}
