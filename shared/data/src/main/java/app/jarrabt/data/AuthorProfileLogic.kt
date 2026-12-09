package app.jarrabt.data

/**
 * What anybody signed in may see of an experience's author (batch 6). It is built only from public fields of `users/{uid}`
 * (name, bio, picture, join date): never the email, the city or the account status.
 */
data class AuthorProfile(
    val uid: String,
    val displayName: String,
    val bio: String,
    /** Only a picture a moderator kept; null shows the initial instead. */
    val avatarUrl: String?,
    val memberSinceMillis: Long,
)

/** The picture is public only after a moderator kept exactly this URL (`avatarReviewed`); a new or unreviewed one is not shown to others. */
fun reviewedAvatarUrl(photoUrl: String, avatarReviewed: String): String? =
    photoUrl.takeIf { it.isNotBlank() && it == avatarReviewed }

/** Display name as shown to others: trimmed, and a neutral fallback marker (null) when the account has none. */
fun authorDisplayName(raw: String): String? = raw.trim().takeIf { it.isNotEmpty() }

/** First letter shown in the avatar circle. */
fun authorInitial(name: String): String = name.trim().firstOrNull()?.toString().orEmpty()
