package app.jarrabt.user

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.data.Place
import coil3.compose.AsyncImage
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.clustering.ClusterItem
import com.google.maps.android.compose.Circle
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.MapsComposeExperimentalApi
import com.google.maps.android.compose.clustering.Clustering
import com.google.maps.android.compose.rememberCameraPositionState
import kotlinx.coroutines.launch

// Khartoum, the first market; used only until the city's places are loaded.
private val DEFAULT_CENTER = LatLng(15.5007, 32.5599)

private class PlaceItem(val place: Place) : ClusterItem {
    override fun getPosition(): LatLng = LatLng(place.lat, place.lng)
    override fun getTitle(): String = place.name
    override fun getSnippet(): String? = null
    override fun getZIndex(): Float? = null
}

private fun zoomForRadius(radiusM: Int): Float = when {
    radiusM <= 500 -> 15f
    radiusM <= 1000 -> 14f
    else -> 12.5f
}

@OptIn(MapsComposeExperimentalApi::class)
@Composable
fun MapScreen(onOpen: (String) -> Unit, vm: MapViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val camera = rememberCameraPositionState { position = CameraPosition.fromLatLngZoom(DEFAULT_CENTER, 11f) }
    val locationClient = remember { LocationServices.getFusedLocationProviderClient(context) }

    var hasLocation by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var mapLoaded by remember { mutableStateOf(false) }
    var pendingRadius by remember { mutableIntStateOf(0) }

    val categoryNames = ui.categories.associate { it.id to it.name }
    // Logos/photos as markers: items are rebuilt once the images arrive so the clusterer redraws them.
    val markerImages = rememberMarkerBitmaps(ui.visible)
    val items = remember(ui.visible, markerImages) { ui.visible.map { PlaceItem(it) } }

    // Nearby search around the user's location when allowed, otherwise around the current map center.
    fun runNearby(radius: Int, granted: Boolean) {
        fun go(lat: Double, lng: Double) {
            vm.showNearby(lat, lng, radius)
            scope.launch { camera.animate(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lng), zoomForRadius(radius))) }
        }
        val fallback = camera.position.target
        if (!granted) { go(fallback.latitude, fallback.longitude); return }
        try {
            locationClient.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
                .addOnSuccessListener { loc -> if (loc != null) go(loc.latitude, loc.longitude) else go(fallback.latitude, fallback.longitude) }
                .addOnFailureListener { go(fallback.latitude, fallback.longitude) }
        } catch (_: SecurityException) {
            go(fallback.latitude, fallback.longitude)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        hasLocation = result.values.any { it }
        if (pendingRadius != 0) runNearby(pendingRadius, hasLocation)
        pendingRadius = 0
    }

    fun onRadius(radius: Int) {
        if (ui.nearbyRadius == radius) { vm.clearNearby(); return }
        if (hasLocation) runNearby(radius, true)
        else {
            pendingRadius = radius
            permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    // Fit the camera to the city's places once the map and the data are ready.
    LaunchedEffect(mapLoaded, ui.places, ui.nearbyRadius) {
        if (!mapLoaded || ui.nearbyRadius != null || ui.places.isEmpty()) return@LaunchedEffect
        val pts = ui.places.map { LatLng(it.lat, it.lng) }
        if (pts.size == 1) {
            camera.animate(CameraUpdateFactory.newLatLngZoom(pts.first(), 15f))
        } else {
            val b = LatLngBounds.builder().also { bb -> pts.forEach { bb.include(it) } }.build()
            camera.animate(CameraUpdateFactory.newLatLngBounds(b, 120))
        }
    }

    Box(Modifier.fillMaxSize()) {
        GoogleMap(
            modifier = Modifier.fillMaxSize(),
            cameraPositionState = camera,
            properties = MapProperties(isMyLocationEnabled = hasLocation),
            uiSettings = MapUiSettings(zoomControlsEnabled = false, myLocationButtonEnabled = hasLocation, mapToolbarEnabled = false),
            onMapLoaded = { mapLoaded = true },
            onMapClick = { vm.select(null) },
        ) {
            Clustering(
                items = items,
                onClusterClick = { cluster ->
                    val b = LatLngBounds.builder().also { bb -> cluster.items.forEach { bb.include(it.position) } }.build()
                    scope.launch { camera.animate(CameraUpdateFactory.newLatLngBounds(b, 150)) }
                    true
                },
                onClusterItemClick = { item -> vm.select(item.place); false },
                clusterItemContent = { item -> PlaceMarker(item.place, markerImages[item.place.id]) },
            )
            val center = ui.nearbyCenter
            val radius = ui.nearbyRadius
            if (center != null && radius != null) {
                Circle(
                    center = LatLng(center.first, center.second), radius = radius.toDouble(),
                    strokeColor = MaterialTheme.colorScheme.primary, strokeWidth = 3f,
                    fillColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                )
            }
        }

        // Filters (top).
        Surface(
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(8.dp).alpha(0.95f),
            shape = MaterialTheme.shapes.large, tonalElevation = 3.dp,
        ) {
            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (ui.metaLoaded && ui.cities.isEmpty()) Text(stringResource(R.string.no_city))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ui.cities.forEach { c -> FilterChip(selected = ui.cityId == c.id, onClick = { vm.selectCity(c.id) }, label = { Text(c.name) }) }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = ui.categoryId == null, onClick = { vm.selectCategory(null) }, label = { Text(stringResource(R.string.chip_all)) })
                    ui.categories.forEach { c -> FilterChip(selected = ui.categoryId == c.id, onClick = { vm.selectCategory(c.id) }, label = { Text(c.name) }) }
                }
            }
        }

        // Bottom: selected place sheet, or the "around here" controls.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ui.loading) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            ui.error?.let { err ->
                Surface(shape = MaterialTheme.shapes.medium, tonalElevation = 3.dp) {
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(err), color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                        TextButton(onClick = vm::load) { Text(stringResource(R.string.retry)) }
                    }
                }
            }
            val sel = ui.selected
            if (sel != null) {
                val blocked by BlockList.ids.collectAsStateWithLifecycle()
                PlaceSheet(
                    sel, categoryNames[sel.categoryId], ui.selectedExperiences.filter { it.userId !in blocked },
                    onOpen = { onOpen(sel.id) }, onClose = { vm.select(null) },
                )
            } else {
                Surface(shape = MaterialTheme.shapes.large, tonalElevation = 3.dp) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.nearby_title), style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            NEARBY_RADII.forEach { r ->
                                FilterChip(
                                    selected = ui.nearbyRadius == r, onClick = { onRadius(r) },
                                    label = { Text(if (r >= 1000) stringResource(R.string.radius_km, r / 1000) else stringResource(R.string.radius_m, r)) },
                                )
                            }
                        }
                        if (ui.nearbyRadius != null && !ui.loading) {
                            Text(
                                if (ui.nearby.isEmpty()) stringResource(R.string.nearby_empty) else stringResource(R.string.nearby_count, ui.nearby.size),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceSheet(
    place: Place, categoryName: String?, latest: List<app.jarrabt.data.Experience>, onOpen: () -> Unit, onClose: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val image = place.cardImageUrl()
        if (image.isNotBlank()) {
            AsyncImage(
                model = image, contentDescription = place.name, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(120.dp).clip(MaterialTheme.shapes.medium),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (place.logoUrl.isNotBlank()) {
                AsyncImage(
                    model = place.logoUrl, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(48.dp).clip(CircleShape),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(place.name, style = MaterialTheme.typography.titleMedium)
                categoryName?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                Text(ratingText(place), style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onOpen) { Text(stringResource(R.string.btn_view_details)) }
            TextButton(onClick = onClose) { Text(stringResource(R.string.btn_close)) }
        }
        if (latest.isNotEmpty()) {
            Text(stringResource(R.string.map_latest_experiences), style = MaterialTheme.typography.titleSmall)
            latest.forEach { e ->
                Column(Modifier.clickable(onClick = onOpen), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(e.userName, style = MaterialTheme.typography.labelLarge)
                        Stars(e.rating, size = 14)
                    }
                    if (e.text.isNotBlank()) Text(e.text, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
      }
    }
}
