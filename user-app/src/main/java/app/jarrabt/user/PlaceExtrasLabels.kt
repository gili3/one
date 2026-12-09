package app.jarrabt.user

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.annotation.StringRes

/** Label of a price level 1..3; null for "not specified" (nothing is shown then). */
@StringRes
fun placePriceLabelRes(level: Int): Int? = when (level) {
    1 -> R.string.place_price_1
    2 -> R.string.place_price_2
    3 -> R.string.place_price_3
    else -> null
}

/** Label of an amenity key; null for a key this app version does not know, so it is simply not shown. */
@StringRes
fun placeAmenityLabelRes(key: String): Int? = when (key) {
    "wifi" -> R.string.amenity_wifi
    "parking" -> R.string.amenity_parking
    "family" -> R.string.amenity_family
    "outdoor" -> R.string.amenity_outdoor
    "ac" -> R.string.amenity_ac
    "card_payment" -> R.string.amenity_card_payment
    "delivery" -> R.string.amenity_delivery
    "wheelchair" -> R.string.amenity_wheelchair
    else -> null
}

/** Opens [url] (always an http(s) link built from validated staff input) in the browser or the matching app. */
fun openWebLink(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.err_no_browser, Toast.LENGTH_SHORT).show()
    }
}
