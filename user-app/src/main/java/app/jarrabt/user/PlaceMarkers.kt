package app.jarrabt.user

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.jarrabt.core.designsystem.JarrabtColors
import app.jarrabt.data.Place
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Size (px) the marker image is decoded at; small on purpose, a marker is ~48dp. */
private const val MARKER_PX = 144

/** Max time to wait for ONE marker image. Each image has its own limit, so one slow image cannot hide the others (U-08). */
private const val MARKER_LOAD_TIMEOUT_MS = 5_000L

/**
 * The official image a place shows on the map: its logo, then its cover, then the first official gallery photo.
 * Visitors' photos are never used here. Empty when the place has no official image.
 */
fun Place.markerImageUrl(): String = logoUrl.ifBlank { coverUrl.ifBlank { photos.firstOrNull().orEmpty() } }

/** The image shown at the top of the map card: cover first, then logo, then the first official photo. */
fun Place.cardImageUrl(): String = coverUrl.ifBlank { logoUrl.ifBlank { photos.firstOrNull().orEmpty() } }

/**
 * Loads (and caches through Coil) the marker image of every place, each with its own time limit, and hands every image over as soon
 * as it is ready via [onLoaded]; failures and slow images are simply left out.
 */
private suspend fun loadMarkerBitmaps(context: Context, places: List<Place>, onLoaded: (String, ImageBitmap) -> Unit) {
    val loader = SingletonImageLoader.get(context)
    coroutineScope {
        places.filter { it.markerImageUrl().isNotBlank() }.forEach { place ->
            launch {
                val request = ImageRequest.Builder(context)
                    .data(place.markerImageUrl())
                    .size(MARKER_PX)
                    .allowHardware(false) // the map renders the marker to a software bitmap
                    .build()
                val result = withTimeoutOrNull(MARKER_LOAD_TIMEOUT_MS) { runCatching { loader.execute(request) }.getOrNull() } as? SuccessResult
                result?.let { onLoaded(place.id, it.image.toBitmap().asImageBitmap()) }
            }
        }
    }
}

/**
 * Marker images for [places], loaded once per distinct set of places; the map fills in as images arrive.
 * Returns the loaded map (empty until the first image); the map screen rebuilds its items when it changes.
 */
@Composable
fun rememberMarkerBitmaps(places: List<Place>): Map<String, ImageBitmap> {
    val context = LocalContext.current
    var loaded by remember { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }
    val key = places.joinToString(",") { it.id + "|" + it.markerImageUrl() }
    LaunchedEffect(key) {
        loaded = emptyMap()
        loadMarkerBitmaps(context, places) { id, bmp -> loaded = loaded + (id to bmp) }
    }
    return loaded
}

/** A round marker: the place's logo/photo when loaded, otherwise its first letter on the brand color. */
@Composable
fun PlaceMarker(place: Place, image: ImageBitmap?, selected: Boolean = false) {
    // T21: the selected place is larger and ringed in dark charcoal (13.8:1 on the light map) so it stands out from its neighbours.
    Surface(
        modifier = Modifier.size(if (selected) 60.dp else 48.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        border = BorderStroke(if (selected) 4.dp else 3.dp, if (selected) JarrabtColors.DarkCharcoal else Color.White),
        shadowElevation = if (selected) 8.dp else 4.dp,
    ) {
        if (image != null) {
            Image(
                bitmap = image, contentDescription = place.name, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(CircleShape),
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    place.name.trim().take(1), style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}
