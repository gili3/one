package app.jarrabt.data

import java.net.URLEncoder
import java.util.Locale

/** Places that can be drawn on a map: (0,0) is how an unset location is stored, so those are left out. */
fun List<Place>.withCoordinates(): List<Place> = filter { it.hasCoordinates() }

private fun Double.coord(): String = String.format(Locale.US, "%.6f", this)

/** Turn-by-turn navigation to the place (Google Maps and compatible apps). */
fun Place.navigationUri(): String = "google.navigation:q=${lat.coord()},${lng.coord()}"

/** Generic "show this place" URI for any map app; the fallback when no navigation app answers [navigationUri]. */
fun Place.geoUri(): String {
    val label = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
    return "geo:${lat.coord()},${lng.coord()}?q=${lat.coord()},${lng.coord()}($label)"
}
