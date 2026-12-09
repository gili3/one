package app.jarrabt.data

/** S6 of RATINGS_SPLIT_PLAN: an experience is shown in the feeds (home strip, newest experiences) only when it has a photo. */
fun Experience.hasPhoto(): Boolean = photos.any { it.isNotBlank() }

/**
 * Feed filter, applied when displaying: legacy experiences written before the photo became required stay on the place page and in
 * «تجاربي» (they are not hidden or deleted), they just do not take a card in the feeds. Order is kept.
 */
fun List<Experience>.forPhotoFeed(): List<Experience> = filter { it.hasPhoto() }
