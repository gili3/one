package app.jarrabt.data

/** A new experience left half written (batch 4). Photos are not part of it: a picker Uri loses its permission once the form is gone. */
data class ExperienceDraft(
    val rating: Int,
    val text: String,
    val tags: List<String>,
    val visitDateMillis: Long,
    val savedAtMillis: Long,
)

/** A draft is dropped after this long untouched. */
const val DRAFT_MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000

/** Only something the person actually wrote is worth keeping: a rating, some text or a tag. The visit date alone is not. */
fun isDraftWorthSaving(rating: Int, text: String, tags: List<String>): Boolean =
    rating in 1..5 || text.isNotBlank() || tags.isNotEmpty()

fun isDraftExpired(savedAtMillis: Long, nowMillis: Long): Boolean = savedAtMillis <= 0L || nowMillis - savedAtMillis > DRAFT_MAX_AGE_MS

/** Preference-key prefix of one draft: per account and place, so another account on the device never sees it. */
fun draftKey(uid: String, placeId: String): String = "draft_${uid}_$placeId"

/** What a draft may put into the form: rating kept within 1..5 (0 = unset), text cut to the limit, tags cleaned like on read. */
fun sanitizeDraft(d: ExperienceDraft): ExperienceDraft = d.copy(
    rating = d.rating.takeIf { it in 1..5 } ?: 0,
    text = d.text.take(MAX_EXPERIENCE_TEXT),
    tags = sanitizeExperienceTags(d.tags),
)
