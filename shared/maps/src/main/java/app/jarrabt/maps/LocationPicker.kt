package app.jarrabt.maps

import android.Manifest
import android.content.pm.PackageManager
import android.location.Geocoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberMarkerState
import kotlinx.coroutines.launch

// Khartoum, the first market; only the starting view when nothing is chosen yet.
private val DEFAULT_CENTER = LatLng(15.5007, 32.5599)
private const val DEFAULT_ZOOM = 12f
private const val PICKED_ZOOM = 16f
private const val SEARCH_BIAS_DEG = 0.45

/**
 * Replaces typed latitude/longitude. Shows a small map preview of the chosen spot (or a hint when none) and opens
 * a full-screen map to choose it. The coordinates are produced by the map and never typed by the user.
 *
 * [lat]/[lng] are null until a location is chosen. [onPick] receives the confirmed coordinates.
 */
@Composable
fun LocationPickerField(
    lat: Double?,
    lng: Double?,
    onPick: (lat: Double, lng: Double) -> Unit,
    modifier: Modifier = Modifier,
    /** The place's name as typed in the form; when no location is set yet, the picker opens already searching for it. */
    searchHint: String = "",
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val chosen = if (lat != null && lng != null) LatLng(lat, lng) else null

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.loc_label), style = MaterialTheme.typography.titleSmall)

        if (chosen != null) {
            // Re-created when the point changes so the preview always shows the current choice.
            key(chosen) {
                val camera = rememberCameraPositionState { position = CameraPosition.fromLatLngZoom(chosen, PICKED_ZOOM) }
                val marker = rememberMarkerState(position = chosen)
                Box(Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(12.dp))) {
                    GoogleMap(
                        modifier = Modifier.fillMaxSize(),
                        cameraPositionState = camera,
                        googleMapOptionsFactory = { GoogleMapOptions().liteMode(true) },
                        uiSettings = MapUiSettings(
                            zoomControlsEnabled = false, scrollGesturesEnabled = false, zoomGesturesEnabled = false,
                            rotationGesturesEnabled = false, tiltGesturesEnabled = false, mapToolbarEnabled = false,
                            myLocationButtonEnabled = false, compassEnabled = false,
                        ),
                    ) { Marker(state = marker) }
                    // Lite-mode maps open the Google Maps app on tap; this layer keeps the tap inside our picker.
                    Box(Modifier.fillMaxSize().clickable { open = true })
                }
            }
        } else {
            Surface(
                modifier = Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(12.dp)).clickable { open = true },
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Box(contentAlignment = Alignment.Center) { Text(stringResource(R.string.loc_unset)) }
            }
        }

        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.LocationOn, contentDescription = null)
            Text(
                stringResource(if (chosen == null) R.string.loc_pick else R.string.loc_change),
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }

    if (open) {
        LocationPickerDialog(
            initial = chosen,
            initialQuery = if (chosen == null) searchHint.trim() else "",
            onConfirm = { p -> onPick(p.latitude, p.longitude); open = false },
            onDismiss = { open = false },
        )
    }
}

private class SearchHit(val title: String, val point: LatLng)

private sealed interface SearchState {
    data object Idle : SearchState
    data object Loading : SearchState
    data object Failed : SearchState
    data class Done(val hits: List<SearchHit>) : SearchState
}

/** Android's built-in Geocoder: no API key and no extra cost; needs Google Play services / network on most devices. */
private suspend fun geocode(context: android.content.Context, query: String, near: LatLng): SearchState = withContext(Dispatchers.IO) {
    if (!Geocoder.isPresent()) return@withContext SearchState.Failed
    try {
        val geocoder = Geocoder(context, Locale("ar"))
        // Prefer results around the map's current view (~50 km box); fall back to an unbiased search when that finds nothing.
        @Suppress("DEPRECATION")
        val biased = geocoder.getFromLocationName(
            query, 5, near.latitude - SEARCH_BIAS_DEG, near.longitude - SEARCH_BIAS_DEG,
            near.latitude + SEARCH_BIAS_DEG, near.longitude + SEARCH_BIAS_DEG,
        ).orEmpty()
        @Suppress("DEPRECATION")
        val found = biased.ifEmpty { geocoder.getFromLocationName(query, 5).orEmpty() }
        SearchState.Done(
            found.map { a ->
                SearchHit(a.getAddressLine(0) ?: a.featureName ?: query, LatLng(a.latitude, a.longitude))
            },
        )
    } catch (e: java.io.IOException) {
        SearchState.Failed
    }
}

@Composable
private fun LocationPickerDialog(initial: LatLng?, initialQuery: String, onConfirm: (LatLng) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val camera = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(initial ?: DEFAULT_CENTER, if (initial != null) PICKED_ZOOM else DEFAULT_ZOOM)
    }
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    // Title of the search result the pin was moved to; cleared as soon as the user taps elsewhere on the map.
    var pickedTitle by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf<SearchState>(SearchState.Idle) }
    var gpsFailed by remember { mutableStateOf(false) }

    fun moveTo(p: LatLng, zoom: Float = PICKED_ZOOM) {
        scope.launch { camera.animate(CameraUpdateFactory.newLatLngZoom(p, zoom)) }
    }

    fun runSearch() {
        val q = query.trim()
        if (q.isEmpty()) return
        search = SearchState.Loading
        scope.launch {
            val result = geocode(context, q, camera.position.target)
            search = result
            // A single clear match goes straight to the map.
            if (result is SearchState.Done && result.hits.size == 1) {
                val hit = result.hits.first()
                moveTo(hit.point); pickedTitle = hit.title; search = SearchState.Idle
            }
        }
    }

    fun goToMyLocation() {
        gpsFailed = false
        try {
            LocationServices.getFusedLocationProviderClient(context)
                .getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
                .addOnSuccessListener { loc -> if (loc != null) moveTo(LatLng(loc.latitude, loc.longitude)) else gpsFailed = true }
                .addOnFailureListener { gpsFailed = true }
        } catch (_: SecurityException) {
            gpsFailed = true
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) goToMyLocation() else gpsFailed = true
    }

    fun onMyLocationClick() {
        val granted = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        if (granted) goToMyLocation()
        else permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    // New place: the name typed in the form is searched as soon as the map opens.
    LaunchedEffect(Unit) { if (initial == null && query.isNotBlank()) runSearch() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                GoogleMap(
                    modifier = Modifier.fillMaxSize(),
                    cameraPositionState = camera,
                    uiSettings = MapUiSettings(zoomControlsEnabled = false, mapToolbarEnabled = false, myLocationButtonEnabled = false),
                    // A tap moves the map so the pin (fixed at the center) lands exactly there.
                    onMapClick = { p ->
                        search = SearchState.Idle
                        pickedTitle = null
                        scope.launch { camera.animate(CameraUpdateFactory.newLatLngZoom(p, maxOf(camera.position.zoom, TAP_ZOOM))) }
                    },
                )

                // The pin is fixed at the map center; its tip (bottom) sits on the center point.
                Icon(
                    Icons.Filled.LocationOn,
                    contentDescription = stringResource(R.string.loc_pin),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.align(Alignment.Center).size(48.dp).offset(y = (-24).dp),
                )

                // Top: hint + close, search box and results.
                Surface(
                    modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(8.dp),
                    shape = MaterialTheme.shapes.large, tonalElevation = 3.dp,
                ) {
                    Column(Modifier.padding(bottom = 8.dp)) {
                        Box(Modifier.fillMaxWidth()) {
                            Text(
                                stringResource(R.string.loc_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(start = 16.dp, end = 56.dp, top = 12.dp, bottom = 4.dp),
                            )
                            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterEnd)) {
                                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.loc_close))
                            }
                        }
                        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = query, onValueChange = { query = it }, singleLine = true,
                                modifier = Modifier.weight(1f),
                                placeholder = { Text(stringResource(R.string.loc_search_hint)) },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                            )
                            IconButton(onClick = ::runSearch) {
                                Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.loc_search))
                            }
                        }
                        when (val st = search) {
                            SearchState.Idle -> Unit
                            SearchState.Loading -> CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp))
                            SearchState.Failed -> Text(
                                stringResource(R.string.loc_search_failed), color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                            is SearchState.Done ->
                                if (st.hits.isEmpty()) {
                                    Text(stringResource(R.string.loc_no_results), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                                } else {
                                    st.hits.forEach { hit ->
                                        Text(
                                            hit.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.fillMaxWidth()
                                                .clickable { moveTo(hit.point); pickedTitle = hit.title; search = SearchState.Idle }
                                                .padding(horizontal = 16.dp, vertical = 10.dp),
                                        )
                                    }
                                }
                        }
                    }
                }

                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (gpsFailed) {
                        Surface(shape = MaterialTheme.shapes.medium, tonalElevation = 3.dp, modifier = Modifier.align(Alignment.End)) {
                            Text(stringResource(R.string.loc_no_gps), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
                        }
                    }
                    SmallFloatingActionButton(onClick = ::onMyLocationClick, modifier = Modifier.align(Alignment.End)) {
                        Icon(Icons.Filled.MyLocation, contentDescription = stringResource(R.string.loc_my_location))
                    }
                    pickedTitle?.let { t ->
                        Surface(shape = MaterialTheme.shapes.medium, tonalElevation = 3.dp, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                            Text(stringResource(R.string.loc_picked, t), modifier = Modifier.padding(8.dp), maxLines = 2)
                        }
                    }
                    val precise = canConfirm(camera.position.zoom)
                    if (!precise) {
                        Surface(shape = MaterialTheme.shapes.medium, tonalElevation = 3.dp, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                            Text(stringResource(R.string.loc_zoom_in), modifier = Modifier.padding(8.dp))
                        }
                    }
                    Button(
                        enabled = precise, modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val t = camera.position.target
                            onConfirm(LatLng(roundCoord(t.latitude), roundCoord(t.longitude)))
                        },
                    ) {
                        Text(stringResource(R.string.loc_confirm))
                    }
                }
            }
        }
    }
}
