package app.jarrabt.data

/**
 * edit.md §2.2 / §2.3: what the home sections «الأعلى تقييماً» and «أماكن جديدة» show. Pure rules, so they are unit-tested.
 *
 * Decision (edit.md §12-1): the top-rated order is a Bayesian average, not a bare average. A place with one 5-star rating must not
 * beat a place with fifty 4.8 ratings, so every place is pulled toward the mean of all rated places with the weight of
 * [TOP_RATED_PRIOR_WEIGHT] imaginary ratings. This single constant is also the "minimum ratings" knob the plan asks for.
 */
const val TOP_RATED_PRIOR_WEIGHT = 3

/** How many places each home strip shows; the «عرض الكل» list shows [HOME_LIST_CAP]. */
const val HOME_STRIP_SIZE = 10
const val HOME_LIST_CAP = 100L

/** A place only counts as rated when it has real ratings (never the 0 average of an unrated place). */
fun Place.hasRatings(): Boolean = ratingCount > 0

/** Bayesian average of one place: (v / (v + m)) * R + (m / (v + m)) * C, with v = ratings, R = place average, C = [globalMean], m = [priorWeight]. */
fun bayesianScore(avg: Double, count: Long, globalMean: Double, priorWeight: Int = TOP_RATED_PRIOR_WEIGHT): Double {
    val v = count.coerceAtLeast(0L).toDouble()
    val m = priorWeight.coerceAtLeast(0).toDouble()
    if (v + m == 0.0) return 0.0
    return (v / (v + m)) * avg + (m / (v + m)) * globalMean
}

/** Mean rating of the given places weighted by their rating counts (0 when nothing is rated). */
fun weightedMeanRating(places: List<Place>): Double {
    val rated = places.filter { it.hasRatings() }
    val total = rated.sumOf { it.ratingCount }
    return if (total == 0L) 0.0 else rated.sumOf { it.ratingAvg * it.ratingCount } / total
}

/**
 * Rated places, best first by Bayesian score; ties go to the place with more ratings, then by id (stable). Unrated places never
 * appear, so there is no fake order and no invented stars.
 */
fun rankTopRated(places: List<Place>, priorWeight: Int = TOP_RATED_PRIOR_WEIGHT): List<Place> {
    val rated = places.filter { it.hasRatings() }
    val mean = weightedMeanRating(rated)
    return rated.sortedWith(
        compareByDescending<Place> { bayesianScore(it.ratingAvg, it.ratingCount, mean, priorWeight) }
            .thenByDescending { it.ratingCount }
            .thenBy { it.id },
    )
}

/** Places that have no ratings yet, newest first (by the date they were added); nothing else is implied by the order. */
fun selectNewPlaces(places: List<Place>): List<Place> =
    places.filter { !it.hasRatings() }.sortedWith(compareByDescending<Place> { it.createdAtMillis }.thenBy { it.id })
