package app.jarrabt.data

object Geohash {
    private const val BASE32 = "0123456789bcdefghjkmnpqrstuvwxyz"

    fun encode(lat: Double, lng: Double, precision: Int = 9): String {
        var latLo = -90.0; var latHi = 90.0
        var lngLo = -180.0; var lngHi = 180.0
        val sb = StringBuilder()
        var even = true
        var bit = 0
        var ch = 0
        while (sb.length < precision) {
            if (even) {
                val mid = (lngLo + lngHi) / 2
                if (lng >= mid) { ch = (ch shl 1) or 1; lngLo = mid } else { ch = ch shl 1; lngHi = mid }
            } else {
                val mid = (latLo + latHi) / 2
                if (lat >= mid) { ch = (ch shl 1) or 1; latLo = mid } else { ch = ch shl 1; latHi = mid }
            }
            even = !even
            if (++bit == 5) { sb.append(BASE32[ch]); bit = 0; ch = 0 }
        }
        return sb.toString()
    }

    /** Cell height/width in degrees for a precision (lat bits = floor(5p/2), lng bits = ceil(5p/2)). */
    fun cellSizeDeg(precision: Int): Pair<Double, Double> {
        val bits = precision * 5
        val lngBits = (bits + 1) / 2
        val latBits = bits / 2
        return 180.0 / (1L shl latBits) to 360.0 / (1L shl lngBits)
    }

    /** Smallest precision whose cell is still at least [radiusM] tall (so center cell + 8 neighbours cover the circle). */
    fun precisionForRadius(radiusM: Double, latDeg0: Double = 0.0): Int {
        for (p in 8 downTo 1) {
            val (latDeg, lngDeg) = cellSizeDeg(p)
            val heightM = latDeg * 111_320.0
            val widthM = lngDeg * 111_320.0 * Math.cos(Math.toRadians(latDeg0)).coerceAtLeast(0.01)
            if (minOf(heightM, widthM) >= radiusM) return p
        }
        return 1
    }

    /**
     * Cells that actually touch the circle (U-04). Takes the finest precision whose cover needs at most [maxCells]
     * queries, so a 10 km radius reads ~5 km cells around the point instead of nine ~20–40 km cells. Cells whose
     * rectangle lies outside the circle are skipped. (No antimeridian handling beyond wrapping the index.)
     */
    fun coverCells(lat: Double, lng: Double, radiusM: Double, maxCells: Int = 40): List<String> {
        val dLatR = Math.toDegrees(radiusM / 6_371_000.0)
        val cosLat = Math.cos(Math.toRadians(lat.coerceIn(-85.0, 85.0))).coerceAtLeast(0.01)
        val dLngR = dLatR / cosLat
        var best: List<String>? = null
        for (p in 8 downTo 1) {
            val (dLat, dLng) = cellSizeDeg(p)
            val rows = Math.floor((lat + dLatR + 90.0) / dLat).toLong() - Math.floor((lat - dLatR + 90.0) / dLat).toLong() + 1
            val cols = Math.floor((lng + dLngR + 180.0) / dLng).toLong() - Math.floor((lng - dLngR + 180.0) / dLng).toLong() + 1
            if (rows * cols > maxCells && p > 1) continue
            val out = LinkedHashSet<String>()
            val r0 = Math.floor((lat - dLatR + 90.0) / dLat).toLong()
            val c0 = Math.floor((lng - dLngR + 180.0) / dLng).toLong()
            val colCount = Math.round(360.0 / dLng)
            val rowCount = Math.round(180.0 / dLat)
            for (r in r0 until r0 + rows) {
                if (r < 0 || r >= rowCount) continue
                val latLo = -90.0 + r * dLat
                val latHi = latLo + dLat
                for (c in c0 until c0 + cols) {
                    val cw = ((c % colCount) + colCount) % colCount
                    val lngLo = -180.0 + cw * dLng
                    val lngHi = lngLo + dLng
                    val nearLat = lat.coerceIn(latLo, latHi)
                    val nearLng = lng.coerceIn(lngLo, lngHi)
                    if (distanceMeters(lat, lng, nearLat, nearLng) > radiusM) continue
                    out += encode((latLo + latHi) / 2, (lngLo + lngHi) / 2, p)
                }
            }
            best = out.toList()
            break
        }
        return best.orEmpty()
    }

    /** Center cell plus its 8 neighbours (distinct), by re-encoding points one cell away. */
    fun cellsAround(lat: Double, lng: Double, precision: Int): List<String> {
        val (dLat, dLng) = cellSizeDeg(precision)
        val out = LinkedHashSet<String>()
        for (i in -1..1) for (j in -1..1) {
            val la = (lat + i * dLat).coerceIn(-89.999999, 89.999999)
            var ln = lng + j * dLng
            if (ln > 180.0) ln -= 360.0
            if (ln < -180.0) ln += 360.0
            out += encode(la, ln, precision)
        }
        return out.toList()
    }

    fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = Math.sin(dLat / 2).let { it * it } +
            Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLng / 2).let { it * it }
        return 2 * r * Math.asin(Math.sqrt(a))
    }
}
