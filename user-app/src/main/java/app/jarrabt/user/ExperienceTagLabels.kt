package app.jarrabt.user

import androidx.annotation.StringRes

/** Label of an experience quick tag (keys are in `EXPERIENCE_TAG_KEYS`); null for an unknown key so it is never shown raw. */
@StringRes
fun experienceTagLabelRes(key: String): Int? = when (key) {
    "good_service" -> R.string.tag_good_service
    "crowded" -> R.string.tag_crowded
    "great_food" -> R.string.tag_great_food
    "clean" -> R.string.tag_clean
    "good_value" -> R.string.tag_good_value
    "quiet" -> R.string.tag_quiet
    else -> null
}
