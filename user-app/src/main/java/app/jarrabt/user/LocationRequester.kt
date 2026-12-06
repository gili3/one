package app.jarrabt.user

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

/** Handles for one screen's location access. Nothing here prompts on its own except [ask]. */
class LocationRequester internal constructor(
    /** Fetches the position only when the permission was already granted; never shows a prompt. */
    val locateIfAllowed: () -> Unit,
    /** Fetches the position, asking for the permission first when needed. */
    val ask: () -> Unit,
)

/**
 * Shared by Home and Search. [onLocation] receives a balanced-power fix; [onFailed] fires when the user declines,
 * the device has no fix, or the request errors (so a caller can stop a spinner).
 */
@Composable
fun rememberLocationRequester(onLocation: (Double, Double) -> Unit, onFailed: () -> Unit = {}): LocationRequester {
    val context = LocalContext.current
    val client = remember(context) { LocationServices.getFusedLocationProviderClient(context) }
    val latestOnLocation: State<(Double, Double) -> Unit> = rememberUpdatedState(onLocation)
    val latestOnFailed: State<() -> Unit> = rememberUpdatedState(onFailed)

    val hasPermission: () -> Boolean = {
        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    }
    val locate: () -> Unit = {
        try {
            client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
                .addOnSuccessListener { loc ->
                    if (loc != null) latestOnLocation.value(loc.latitude, loc.longitude) else latestOnFailed.value()
                }
                .addOnFailureListener { latestOnFailed.value() }
        } catch (_: SecurityException) { // permission revoked meanwhile
            latestOnFailed.value()
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) locate() else latestOnFailed.value()
    }
    return remember(context, launcher) {
        LocationRequester(
            locateIfAllowed = { if (hasPermission()) locate() },
            ask = {
                if (hasPermission()) locate()
                else launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            },
        )
    }
}
