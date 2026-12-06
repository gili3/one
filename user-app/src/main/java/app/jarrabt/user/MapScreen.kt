package app.jarrabt.user

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.core.designsystem.BrandChip
import app.jarrabt.core.designsystem.JarrabtColors
import app.jarrabt.data.Place
import app.jarrabt.data.hasCoordinates
import app.jarrabt.data.withCoordinates
import java.util.Locale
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
import com.google.maps.android.compose.MarkerComposable
import com.google.maps.android.compose.MarkerState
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

/** White floating panel with the brand card outline: the same look as the design's cards (no Material tonal tint). */
@Composable
private fun MapPanel(modifier: Modifier = Modifier, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(24.dp), content: @Composable () -> Unit) {
    Surface(
        modifier = modifier, shape = shape, color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, JarrabtColors.CardBorder), shadowElevation = 4.dp, content = content,
    )
}

/** Cluster bubble in brand teal (the library's default one is blue). */
@Composable
private fun ClusterBubble(count: Int) {
    Surface(
        modifier = Modifier.size(48.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary, border = BorderStroke(3.dp, Color.White), shadowElevation = 4.dp,
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Text(count.toString(), fontWeight = FontWeight.ExtraBold) }
    }
}

/** How many search matches the dropdown lists; the map itself shows them all. */
private const val MAP_RESULTS_SHOWN = 6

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
    val focus = LocalFocusManager.current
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
    var pendingLocate by remember { mutableStateOf(false) }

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

    // «موقعي»: centers the camera on the user's position; says so when there is none (denied permission, location off).
    fun locateMe() {
        val failed = { Toast.makeText(context, context.getString(R.string.map_locate_failed), Toast.LENGTH_SHORT).show() }
        try {
            locationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                .addOnSuccessListener { loc ->
                    if (loc != null) scope.launch { camera.animate(CameraUpdateFactory.newLatLngZoom(LatLng(loc.latitude, loc.longitude), 15f)) }
                    else failed()
                }
                .addOnFailureListener { failed() }
        } catch (_: SecurityException) {
            failed()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        hasLocation = result.values.any { it }
        if (pendingRadius != 0) runNearby(pendingRadius, hasLocation)
        if (pendingLocate) {
            if (hasLocation) locateMe()
            else Toast.makeText(context, context.getString(R.string.map_locate_failed), Toast.LENGTH_SHORT).show()
        }
        pendingRadius = 0
        pendingLocate = false
    }

    fun onLocate() {
        if (hasLocation) locateMe()
        else {
            pendingLocate = true
            permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    fun onRadius(radius: Int) {
        if (ui.nearbyRadius == radius) { vm.clearNearby(); return }
        if (hasLocation) runNearby(radius, true)
        else {
            pendingRadius = radius
            permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    // Choosing a search result selects the place and flies to it (places without a location just open their card).
    fun pick(place: Place) {
        vm.select(place)
        focus.clearFocus()
        if (place.hasCoordinates()) {
            scope.launch { camera.animate(CameraUpdateFactory.newLatLngZoom(LatLng(place.lat, place.lng), 16f)) }
        }
    }

    BackHandler(enabled = ui.selected != null || ui.searching) {
        if (ui.selected != null) vm.select(null) else vm.setQuery("")
    }

    // Fit the camera to the city's places once the map and the data are ready.
    LaunchedEffect(mapLoaded, ui.places, ui.nearbyRadius) {
        if (!mapLoaded || ui.nearbyRadius != null || ui.searching) return@LaunchedEffect
        val pts = ui.places.withCoordinates().map { LatLng(it.lat, it.lng) }
        if (pts.isEmpty()) return@LaunchedEffect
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
            // The built-in location button sits top-right, under the search and filter panels where it cannot be tapped: replaced by our own below.
            uiSettings = MapUiSettings(zoomControlsEnabled = false, myLocationButtonEnabled = false, mapToolbarEnabled = false),
            onMapLoaded = { mapLoaded = true },
            onMapClick = { focus.clearFocus(); vm.select(null) },
        ) {
            Clustering(
                items = items,
                onClusterClick = { cluster ->
                    val b = LatLngBounds.builder().also { bb -> cluster.items.forEach { bb.include(it.position) } }.build()
                    scope.launch { camera.animate(CameraUpdateFactory.newLatLngBounds(b, 150)) }
                    true
                },
                onClusterItemClick = { item -> vm.select(item.place); false },
                clusterContent = { cluster -> ClusterBubble(cluster.size) },
                clusterItemContent = { item -> PlaceMarker(item.place, markerImages[item.place.id]) },
            )
            // T21: the selected place is drawn again on top, larger and ringed (cluster item bitmaps are not redrawn on selection).
            ui.selected?.takeIf { it.lat != 0.0 || it.lng != 0.0 }?.let { p ->
                val pos = remember(p.id) { MarkerState(position = LatLng(p.lat, p.lng)) }
                MarkerComposable(keys = arrayOf<Any>(p.id, markerImages[p.id] ?: Unit), state = pos, zIndex = 2f, onClick = { true }) {
                    PlaceMarker(p, markerImages[p.id], selected = true)
                }
            }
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

        // Top: the map's own search box (design: «ابحث في الخريطة»), then either its matches or the filters.
        Column(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MapPanel(shape = RoundedCornerShape(24.dp)) {
                OutlinedTextField(
                    value = ui.query,
                    onValueChange = vm::setQuery,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    placeholder = { Text(stringResource(R.string.map_search_placeholder)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (ui.query.isNotEmpty()) {
                            IconButton(onClick = { vm.setQuery("") }) {
                                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.search_clear))
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { ui.results.firstOrNull()?.let { pick(it.place) } ?: focus.clearFocus() }),
                )
            }

            if (ui.searching && ui.selected == null) {
                MapPanel {
                    if (ui.results.isEmpty()) {
                        Text(stringResource(R.string.map_search_none), Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Column {
                            ui.results.take(MAP_RESULTS_SHOWN).forEach { hit ->
                                Column(
                                    Modifier.fillMaxWidth().clickable { pick(hit.place) }.padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(hit.place.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val sub = listOf(hit.categoryName, ratingText(hit.place)).filter { it.isNotBlank() }.joinToString(" · ")
                                    Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            } else if (!ui.searching) {
                // Chips float straight on the map (white pills, as in the design) instead of sitting in a tinted panel.
                if (ui.metaLoaded && ui.cities.isEmpty()) {
                    MapPanel { Text(stringResource(R.string.no_city), Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) }
                }
                if (ui.cities.size > 1) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ui.cities.forEach { c -> BrandChip(selected = ui.cityId == c.id, label = c.name, onClick = { vm.selectCity(c.id) }) }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BrandChip(selected = ui.categoryId == null, label = stringResource(R.string.chip_all), onClick = { vm.selectCategory(null) })
                    ui.categories.forEach { c -> BrandChip(selected = ui.categoryId == c.id, label = c.name, onClick = { vm.selectCategory(c.id) }) }
                }
                // «أماكن حولك»: a label pill then the three radii, all in one scrolling row under the categories.
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    MapPanel(shape = RoundedCornerShape(22.dp)) {
                        Text(
                            stringResource(R.string.nearby_title), Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    NEARBY_RADII.forEach { r ->
                        BrandChip(
                            selected = ui.nearbyRadius == r, onClick = { onRadius(r) },
                            label = if (r >= 1000) stringResource(R.string.radius_km, r / 1000) else stringResource(R.string.radius_m, r),
                        )
                    }
                }
            }
        }

        // Bottom: selected place sheet, or the "around here" controls.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!ui.searching) {
                // Always the first thing above the bottom sheet, so it never hides behind the place card or the Google logo.
                val side = if (LocalLayoutDirection.current == LayoutDirection.Rtl) Alignment.Start else Alignment.End
                MapPanel(Modifier.align(side), shape = CircleShape) {
                    IconButton(onClick = { onLocate() }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.MyLocation, contentDescription = stringResource(R.string.map_my_location), tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            if (ui.loading) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            ui.error?.let { err ->
                MapPanel(shape = MaterialTheme.shapes.medium) {
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(err), color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                        TextButton(onClick = vm::retry) { Text(stringResource(R.string.retry)) }
                    }
                }
            }
            val sel = ui.selected
            if (sel != null) {
                val blocked by BlockList.ids.collectAsStateWithLifecycle()
                PlaceSheet(
                    sel, categoryNames[sel.categoryId], ui.selectedExperiences.filter { it.userId !in blocked },
                    onOpen = { onOpen(sel.id) }, onDirections = { openDirections(context, sel) }, onClose = { vm.select(null) },
                )
            } else if (!ui.searching) {
                val cityEmpty = ui.metaLoaded && !ui.loading && ui.error == null && ui.cities.isNotEmpty() &&
                    ui.places.isEmpty() && ui.nearbyRadius == null
                if (cityEmpty) {
                    MapPanel(Modifier.align(Alignment.CenterHorizontally), shape = RoundedCornerShape(22.dp)) {
                        Text(
                            stringResource(if (ui.categoryId != null) R.string.map_empty_category else R.string.map_empty),
                            Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                if (ui.nearbyRadius != null && !ui.loading) {
                    MapPanel(Modifier.align(Alignment.CenterHorizontally), shape = RoundedCornerShape(22.dp)) {
                        Text(
                            if (ui.nearby.isEmpty()) stringResource(R.string.nearby_empty) else stringResource(R.string.nearby_count, ui.nearby.size),
                            Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceSheet(
    place: Place, categoryName: String?, latest: List<app.jarrabt.data.Experience>,
    onOpen: () -> Unit, onDirections: () -> Unit, onClose: () -> Unit,
) {
    val resources = LocalContext.current.resources
    val count = place.ratingCount.toInt()
    // Design: «12 تجربة في هذا الموقع · ★ 4.6». The star part only when there is a rating.
    val summary = resources.getQuantityString(R.plurals.map_experiences_here, count, count) +
        if (count > 0) stringResource(R.string.map_rating_suffix, String.format(Locale.US, "%.1f", place.ratingAvg)) else ""
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(place.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    categoryName?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                }
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.btn_close)) }
            }
            Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (latest.isNotEmpty()) {
                Text(stringResource(R.string.map_latest_experiences), style = MaterialTheme.typography.titleSmall)
                latest.forEach { e ->
                    Column(Modifier.clickable(onClick = onOpen), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(e.userName, style = MaterialTheme.typography.labelLarge)
                            Stars(e.rating, size = 14)
                        }
                        if (e.text.isNotBlank()) Text(e.text, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpen, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.btn_view_experiences)) }
                OutlinedButton(onClick = onDirections) { Text(stringResource(R.string.btn_directions)) }
            }
        }
    }
}
