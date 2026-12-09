package app.jarrabt.data

// Pure Kotlin (no Android types) so it is unit-tested on the JVM. Limits and patterns are mirrored by firestore.rules (validPlaceBody).

const val PLACE_WEBSITE_MAX = 200

/** 0 = not specified (the field is then absent from the document); 1..3 = cheap, medium, expensive. */
const val PLACE_PRICE_MAX = 3

/** Facilities staff can tick on a place. Keys are stored in Firestore; labels live in each app's strings.xml. */
val PLACE_AMENITY_KEYS = listOf("wifi", "parking", "family", "outdoor", "ac", "card_payment", "delivery", "wheelchair")

private val SCHEME_PREFIX = Regex("^[A-Za-z][A-Za-z0-9+.-]*:(?!\\d)")
private val INSTAGRAM_URL = Regex("^(https?://)?(www\\.)?instagram\\.com/", RegexOption.IGNORE_CASE)
private val FACEBOOK_URL = Regex("^(https?://)?(www\\.|m\\.)?(facebook|fb)\\.com/", RegexOption.IGNORE_CASE)
private val INSTAGRAM_HANDLE = Regex("^[A-Za-z0-9._]{1,30}$")
private val FACEBOOK_HANDLE = Regex("^[A-Za-z0-9.-]{5,50}$")
private val WEBSITE_STORED = Regex("^https?://[^ ]+$")

/**
 * Cleans the website the admin typed. "" for blank, a full `http(s)://` URL when valid, null when it is not usable
 * (other schemes such as `javascript:` or `mailto:`, spaces, no dot in the host, too long). A missing scheme becomes https.
 */
fun normalizeWebsite(input: String): String? {
    val t = input.trim()
    if (t.isEmpty()) return ""
    if (t.any { it.isWhitespace() }) return null
    val withScheme = when {
        "://" in t -> t
        SCHEME_PREFIX.containsMatchIn(t) -> return null
        else -> "https://$t"
    }
    val scheme = withScheme.substringBefore("://").lowercase()
    if (scheme != "http" && scheme != "https") return null
    val host = withScheme.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
    if ('.' !in host || host.startsWith(".") || host.endsWith(".") || host.contains('@')) return null
    val out = scheme + "://" + withScheme.substringAfter("://")
    return if (out.length <= PLACE_WEBSITE_MAX && WEBSITE_STORED.matches(out)) out else null
}

private fun stripProfile(input: String, url: Regex): String =
    input.trim().replace(url, "").trimStart('@').substringBefore('?').substringBefore('#').trimEnd('/')

/** Instagram handle without "@" from a handle or profile link; "" for blank, null when invalid. */
fun normalizeInstagram(input: String): String? {
    if (input.isBlank()) return ""
    val h = stripProfile(input, INSTAGRAM_URL)
    return if (INSTAGRAM_HANDLE.matches(h)) h else null
}

/** Facebook page name without the domain; "" for blank, null when invalid (profile.php?id= links are not supported). */
fun normalizeFacebook(input: String): String? {
    if (input.isBlank()) return ""
    val h = stripProfile(input, FACEBOOK_URL)
    return if (FACEBOOK_HANDLE.matches(h) && !h.equals("profile.php", ignoreCase = true)) h else null
}

fun instagramUrl(handle: String): String = "https://instagram.com/$handle"
fun facebookUrl(page: String): String = "https://facebook.com/$page"

/** Only known keys, no duplicates, in the canonical order. */
fun sanitizeAmenities(keys: Collection<String>): List<String> = PLACE_AMENITY_KEYS.filter { it in keys }

/** A price level outside 1..[PLACE_PRICE_MAX] means "not specified". */
fun sanitizePriceLevel(level: Int): Int = if (level in 1..PLACE_PRICE_MAX) level else 0

/** Which extra field of a place form is invalid. */
enum class PlaceExtrasError { WEBSITE, INSTAGRAM, FACEBOOK }

fun placeExtrasError(website: String, instagram: String, facebook: String): PlaceExtrasError? = when {
    normalizeWebsite(website) == null -> PlaceExtrasError.WEBSITE
    normalizeInstagram(instagram) == null -> PlaceExtrasError.INSTAGRAM
    normalizeFacebook(facebook) == null -> PlaceExtrasError.FACEBOOK
    else -> null
}
