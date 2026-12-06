package app.jarrabt.data

/** One row of the stars histogram: [fraction] is the share of all ratings (0..1). */
data class StarBar(val star: Int, val count: Long, val fraction: Float)

/** Builds the 5→1 histogram from [Place.ratingDist]. Missing stars count as zero; an empty distribution yields zero fractions. */
fun ratingBars(dist: Map<Int, Long>): List<StarBar> {
    val total = (1..5).sumOf { dist[it] ?: 0L }
    return (5 downTo 1).map { star ->
        val n = dist[star] ?: 0L
        StarBar(star, n, if (total == 0L) 0f else n.toFloat() / total)
    }
}
