package app.jarrabt.user

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import app.jarrabt.data.Place
import app.jarrabt.data.geoUri
import app.jarrabt.data.hasCoordinates
import app.jarrabt.data.navigationUri

/** Opens turn-by-turn directions to [place], falling back to showing it on any map app. Shared by the map card and the place page. */
fun openDirections(context: Context, place: Place) {
    if (!place.hasCoordinates()) {
        Toast.makeText(context, R.string.err_no_location, Toast.LENGTH_SHORT).show()
        return
    }
    fun view(uri: String) = context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    try {
        view(place.navigationUri())
    } catch (_: ActivityNotFoundException) {
        try {
            view(place.geoUri())
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.err_no_map_app, Toast.LENGTH_SHORT).show()
        }
    }
}
