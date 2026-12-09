package app.jarrabt.admin

import androidx.annotation.StringRes

@StringRes
fun priceLabelRes(level: Int): Int = when (level) {
    1 -> R.string.price_1
    2 -> R.string.price_2
    3 -> R.string.price_3
    else -> R.string.price_none
}

@StringRes
fun amenityLabelRes(key: String): Int = when (key) {
    "wifi" -> R.string.amenity_wifi
    "parking" -> R.string.amenity_parking
    "family" -> R.string.amenity_family
    "outdoor" -> R.string.amenity_outdoor
    "ac" -> R.string.amenity_ac
    "card_payment" -> R.string.amenity_card_payment
    "delivery" -> R.string.amenity_delivery
    else -> R.string.amenity_wheelchair
}
