package app.jarrabt.data

/** What a shared link points at (T24; EXPERIENCE: edit.md §4, a deep link per experience). */
enum class ShareKind(val segment: String) { PLACE("place"), EVENT("event"), EXPERIENCE("experience") }

data class ShareTarget(val kind: ShareKind, val id: String)

/** Firestore document ids the apps create are letters, digits, `_` and `-`; anything else in a link is refused, never looked up. */
private val SHARE_ID_RE = Regex("^[A-Za-z0-9_-]{1,128}$")
private val HOST_RE = Regex("^[a-z0-9]([a-z0-9.-]{0,251}[a-z0-9])?$")

/** True when [host] can be used as the link host (lower-case DNS name, no scheme/path/port). Blank means sharing is not configured. */
fun isValidLinkHost(host: String): Boolean = HOST_RE.matches(host) && host.contains('.')

/** `https://<host>/place/<id>` or `/event/<id>`; null when sharing is not configured or the id is not a valid document id. */
fun shareLink(host: String, kind: ShareKind, id: String): String? =
    if (isValidLinkHost(host) && SHARE_ID_RE.matches(id)) "https://$host/${kind.segment}/$id" else null

/**
 * T24 (no website needed): the code a shared message carries, `jarrabt://place/<id>`, `jarrabt://event/<id>` or `jarrabt://experience/<id>`.
 * Anyone with the app opens it by tapping it (where the messenger makes it tappable) or by pasting the message into the app's search box.
 */
fun appLink(kind: ShareKind, id: String): String? = if (SHARE_ID_RE.matches(id)) "jarrabt://${kind.segment}/$id" else null

private val APP_LINK_RE = Regex("jarrabt://(place|event|experience)/([A-Za-z0-9_-]{1,128})(?![A-Za-z0-9_-])")

/**
 * Finds a shared place or event inside any text (a whole pasted message, a bare link): the first `jarrabt://` code, or, when the
 * project's website host [linkHost] is configured, the first `https://<linkHost>/place|event/<id>` link. Null when there is none.
 */
fun findShareTarget(text: String, linkHost: String = ""): ShareTarget? {
    val web = if (isValidLinkHost(linkHost)) Regex("https://${Regex.escape(linkHost)}/(place|event|experience)/([A-Za-z0-9_-]{1,128})(?![A-Za-z0-9_-])", RegexOption.IGNORE_CASE) else null
    val hits = listOfNotNull(APP_LINK_RE.find(text), web?.find(text)).minByOrNull { it.range.first } ?: return null
    val kind = ShareKind.entries.firstOrNull { it.segment == hits.groupValues[1].lowercase() } ?: return null
    return ShareTarget(kind, hits.groupValues[2])
}

/** A Google Maps link for a point, so the recipient sees the place even without the app; null for a missing (0,0) or out-of-range point. */
fun mapsLink(lat: Double, lng: Double): String? =
    if (lat.isFinite() && lng.isFinite() && (lat != 0.0 || lng != 0.0) && lat in -90.0..90.0 && lng in -180.0..180.0)
        "https://www.google.com/maps/search/?api=1&query=${"%.6f".format(java.util.Locale.US, lat)},${"%.6f".format(java.util.Locale.US, lng)}"
    else null

/** The message body: non-blank parts, one per line, in order. */
fun shareBody(vararg parts: String?): String = parts.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }.joinToString("\n")
