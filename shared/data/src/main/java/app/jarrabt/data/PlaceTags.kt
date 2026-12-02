package app.jarrabt.data

// Pure Kotlin (no Android types) so it is unit-tested on the JVM. Limits are mirrored by firestore.rules.

/** Staff-written hashtags shown on the place page (e.g. "#عائلي"). Stored without the leading "#". */
const val MAX_PLACE_TAGS = 5
const val MAX_PLACE_TAG_LENGTH = 24

/**
 * Parses the admin's free text ("عائلي، #هادئ, wifi") into clean tags: split on commas / Arabic commas / semicolons /
 * new lines / spaces-before-hash, drop a leading "#", trim, drop blanks and duplicates (case-insensitive), cap length and count.
 */
fun parsePlaceTags(input: String): List<String> {
    val seen = HashSet<String>()
    val out = ArrayList<String>()
    for (raw in input.split(Regex("[,،;؛\\n]+|\\s+(?=#)"))) {
        val tag = raw.trim().trimStart('#').trim().take(MAX_PLACE_TAG_LENGTH).trim()
        if (tag.isEmpty() || !seen.add(tag.lowercase())) continue
        out += tag
        if (out.size == MAX_PLACE_TAGS) break
    }
    return out
}

/** Inverse of [parsePlaceTags] for the admin form: "عائلي، هادئ". */
fun formatPlaceTags(tags: List<String>): String = tags.joinToString("، ")

/** Quick tags a visitor can attach to an experience. Keys are stored in Firestore; labels live in strings.xml (user-app). */
val EXPERIENCE_TAG_KEYS = listOf("good_service", "crowded", "great_food", "clean", "good_value", "quiet")
const val MAX_EXPERIENCE_TAGS = 4

/** Keeps only known keys, without duplicates, in the order given, capped at [MAX_EXPERIENCE_TAGS]. */
fun sanitizeExperienceTags(raw: List<String>): List<String> =
    raw.filter { it in EXPERIENCE_TAG_KEYS }.distinct().take(MAX_EXPERIENCE_TAGS)

/** Adds the tag if absent (and there is room), removes it if present. */
fun toggleExperienceTag(current: List<String>, key: String): List<String> = when {
    key !in EXPERIENCE_TAG_KEYS -> current
    key in current -> current - key
    current.size >= MAX_EXPERIENCE_TAGS -> current
    else -> current + key
}
