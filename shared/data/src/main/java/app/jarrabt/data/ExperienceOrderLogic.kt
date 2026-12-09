package app.jarrabt.data

/** Batch 6: how the experiences of a place are ordered on screen. */
enum class ExperienceSort { NEWEST, TOP_RATED, HELPFUL }

/**
 * Orders the experiences already loaded; ties always fall back to the newest first, then to the id so the order is stable.
 * It sorts what the screen holds (the page(s) read so far), it does not ask the server for a different order.
 */
fun sortExperiences(list: List<Experience>, sort: ExperienceSort): List<Experience> {
    val newest = compareByDescending<Experience> { it.createdAtMillis }.thenBy { it.id }
    return when (sort) {
        ExperienceSort.NEWEST -> list.sortedWith(newest)
        ExperienceSort.TOP_RATED -> list.sortedWith(compareByDescending<Experience> { it.rating }.then(newest))
        ExperienceSort.HELPFUL -> list.sortedWith(compareByDescending<Experience> { it.helpfulCount }.then(newest))
    }
}
