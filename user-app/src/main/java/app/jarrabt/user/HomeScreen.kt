package app.jarrabt.user

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.core.designsystem.jarrabtGradient
import app.jarrabt.data.Event
import app.jarrabt.data.formatEventStart
import coil3.compose.AsyncImage
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import java.util.Locale
import java.util.TimeZone

/** Home tab (design page 1: الرئيسية). Greeting, search entry, share card, nearby places (location), upcoming events, top-rated places. */
@Composable
fun HomeScreen(
    userName: String,
    onOpen: (String) -> Unit,
    onSearch: () -> Unit,
    onOpenEvent: (String) -> Unit,
    vm: HomeViewModel = viewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val client = remember { LocationServices.getFusedLocationProviderClient(context) }

    fun hasPermission() = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    fun locate() {
        try {
            client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
                .addOnSuccessListener { loc -> if (loc != null) vm.setLocation(loc.latitude, loc.longitude) }
        } catch (_: SecurityException) { /* permission revoked meanwhile: the "allow" card stays */ }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.any { it }) locate()
    }
    fun askLocation() {
        if (hasPermission()) locate()
        else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    // Already allowed earlier: fetch silently. Never prompts on its own; the user taps the card for that.
    LaunchedEffect(Unit) { if (ui.nearby == null && hasPermission()) locate() }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (userName.isNotBlank()) {
                    Text(stringResource(R.string.home_hello, userName), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(stringResource(R.string.home_tagline), style = MaterialTheme.typography.headlineMedium)
                SearchEntry(onClick = onSearch)
            }
        }
        item { ShareCard(onClick = onSearch) }

        item { Text(stringResource(R.string.home_nearby), style = MaterialTheme.typography.titleMedium) }
        item {
            val nearby = ui.nearby
            when {
                ui.nearbyLoading -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                ui.nearbyFailed -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.err_load), color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = vm::loadNearby) { Text(stringResource(R.string.retry)) }
                }
                nearby == null -> NeedLocationCard(onAllow = ::askLocation)
                nearby.isEmpty() -> Text(stringResource(R.string.home_nearby_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(nearby, key = { it.place.id }) { n ->
                        NearbyCard(n, ui.categoryNames[n.place.categoryId], onClick = { onOpen(n.place.id) })
                    }
                }
            }
        }

        item { Text(stringResource(R.string.home_events), style = MaterialTheme.typography.titleMedium) }
        when {
            ui.eventsLoading -> item(key = "events_loading") { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            ui.eventsFailed -> item(key = "events_failed") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.err_load), color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = vm::retryEvents) { Text(stringResource(R.string.retry)) }
                }
            }
            ui.events.isEmpty() -> item(key = "events_empty") {
                Text(stringResource(R.string.home_events_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> items(ui.events, key = { "event_" + it.id }) { event -> EventCard(event, onClick = { onOpenEvent(event.id) }) }
        }

        item { Text(stringResource(R.string.home_top), style = MaterialTheme.typography.titleMedium) }
        items(ui.top, key = { it.id }) { place ->
            PlaceCard(place, ui.categoryNames[place.categoryId], onClick = { onOpen(place.id) })
        }
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    ui.loading -> CircularProgressIndicator()
                    ui.failed -> {
                        Text(stringResource(R.string.err_load), color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = vm::load) { Text(stringResource(R.string.retry)) }
                    }
                    ui.top.isEmpty() -> Text(stringResource(R.string.empty_places))
                }
            }
        }
    }
}

@Composable
private fun distanceText(meters: Double): String =
    if (meters < 1000) stringResource(R.string.home_dist_m, (Math.round(meters / 10.0) * 10).toInt())
    else stringResource(R.string.home_dist_km, String.format(Locale.US, "%.1f", meters / 1000.0))

/** Compact horizontal card: cover (or logo / first letter on the brand gradient), name, category, distance, rating. */
@Composable
private fun NearbyCard(item: NearbyItem, categoryName: String?, onClick: () -> Unit) {
    val place = item.place
    val image = place.coverUrl.ifBlank { place.photos.firstOrNull().orEmpty() }.ifBlank { place.logoUrl }
    Card(Modifier.width(220.dp).clickable(onClick = onClick)) {
        Column {
            Box(Modifier.fillMaxWidth().height(110.dp)) {
                if (image.isNotBlank()) {
                    AsyncImage(model = image, contentDescription = place.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Box(Modifier.fillMaxSize().jarrabtGradient(), contentAlignment = Alignment.Center) {
                        Text(place.name.take(1), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(place.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                categoryName?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                Text(distanceText(item.distanceM), style = MaterialTheme.typography.bodySmall)
                Text(ratingText(place), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun NeedLocationCard(onAllow: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.home_nearby_need), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = onAllow, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.feed_allow_location)) }
        }
    }
}

/** Upcoming-event row: cover (or the brand gradient with the first letter), title, start line, location. */
@Composable
private fun EventCard(event: Event, onClick: () -> Unit) {
    val whenText = remember(event.startsAtMillis) { formatEventStart(event.startsAtMillis, TimeZone.getDefault(), Locale.getDefault()) }
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(72.dp).clip(RoundedCornerShape(14.dp))) {
                if (event.coverUrl.isNotBlank()) {
                    AsyncImage(model = event.coverUrl, contentDescription = event.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Box(Modifier.fillMaxSize().jarrabtGradient(), contentAlignment = Alignment.Center) {
                        Text(event.title.take(1), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(event.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(whenText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                Text(event.locationText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Pill-shaped fake search field; tapping it opens the search tab. */
@Composable
private fun SearchEntry(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
    ) {
        Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.search_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ShareCard(onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.home_share_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimary)
            Text(stringResource(R.string.home_share_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimary)
            Button(
                onClick = onClick,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.primary),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.home_share_btn)) }
        }
    }
}
