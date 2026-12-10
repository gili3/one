package app.jarrabt.user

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
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.core.designsystem.jarrabtGradient
import app.jarrabt.data.Event
import app.jarrabt.data.forPhotoFeed
import app.jarrabt.data.formatEventStart
import app.jarrabt.data.splitOngoing
import coil3.compose.AsyncImage
import java.util.Locale
import java.util.TimeZone
import app.jarrabt.data.zoneForCity

/**
 * Home tab (edit.md §2). Greeting, search entry, nearby places (location), then the four sections: newest experiences, top-rated places,
 * new places, upcoming events. A section with nothing to show is not drawn (no empty headings, no invented ranking or stars); every
 * «عرض الكل» opens the full list of its section.
 */
@Composable
fun HomeScreen(
    userName: String,
    onOpen: (String) -> Unit,
    onSearch: () -> Unit,
    onOpenEvent: (String) -> Unit,
    /** Opens the notifications inbox; null (guests) hides the bell. */
    onNotifications: (() -> Unit)? = null,
    unread: Int = 0,
    onOpenExperience: (String) -> Unit = {},
    /** Opens the full list of a section; the second value is the city the home is showing (used by the two place lists). */
    onViewAll: (HomeList, String?) -> Unit = { _, _ -> },
    vm: HomeViewModel = viewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val blocked by BlockList.ids.collectAsStateWithLifecycle()
    val location = rememberLocationRequester(onLocation = vm::setLocation)
    // Already allowed earlier: fetch silently. Never prompts on its own; the user taps the card for that.
    LaunchedEffect(Unit) { if (ui.nearby == null) location.locateIfAllowed() }

    RefreshBox(loading = ui.loading, onRefresh = vm::load, modifier = Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(SectionGap)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (userName.isNotBlank()) {
                            Text(stringResource(R.string.home_hello, userName), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                        if (onNotifications != null) {
                            androidx.compose.material3.IconButton(onClick = onNotifications) {
                                androidx.compose.material3.BadgedBox(badge = { if (unread > 0) androidx.compose.material3.Badge { Text(if (unread > 9) "9+" else unread.toString()) } }) {
                                    Icon(Icons.Outlined.Notifications, contentDescription = stringResource(R.string.notifs_open))
                                }
                            }
                        }
                    }
                    Text(stringResource(R.string.home_tagline), style = MaterialTheme.typography.headlineMedium)
                    SearchEntry(onClick = onSearch)
                    if (ui.cities.size > 1) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(ui.cities, key = { it.id }) { c ->
                                FilterChip(selected = c.id == ui.cityId, onClick = { vm.selectCity(c.id) }, label = { Text(c.name) })
                            }
                        }
                    }
                }
            }

            // Nearby: the permission card and loading / error states stay; an empty result draws nothing (no empty section).
            val nearby = ui.nearby
            if (!(nearby != null && nearby.isEmpty() && !ui.nearbyLoading && !ui.nearbyFailed)) {
                item(key = "nearby") {
                    Column(verticalArrangement = Arrangement.spacedBy(SectionContentGap)) {
                        SectionHeader(stringResource(R.string.home_nearby))
                        when {
                            ui.nearbyLoading -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                            ui.nearbyFailed -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                LoadErrorText("home.nearby")
                                OutlinedButton(onClick = vm::loadNearby) { Text(stringResource(R.string.retry)) }
                            }
                            nearby == null -> NeedLocationCard(onAllow = location.ask)
                            else -> LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(nearby, key = { it.place.id }) { n ->
                                    NearbyCard(n, ui.categoryNames[n.place.categoryId], onClick = { onOpen(n.place.id) })
                                }
                            }
                        }
                    }
                }
            }

            // 2.1 Newest experiences (blocked authors removed; only experiences with a photo, S6).
            val latest = ui.latest.filter { it.userId !in blocked }.forPhotoFeed().take(HOME_LATEST_SHOWN)
            if (latest.isNotEmpty()) item(key = "latest") {
                Column(verticalArrangement = Arrangement.spacedBy(SectionContentGap)) {
                    SectionHeader(stringResource(R.string.home_latest), onViewAll = { onViewAll(HomeList.LATEST, ui.cityId) })
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(latest, key = { it.id }) { e ->
                            ExperienceCardSquare(e, onOpen = { onOpenExperience(e.id) }, onOpenPlace = { onOpen(e.placeId) })
                        }
                    }
                }
            } else if (ui.latestFailed) item(key = "latest_failed") {
                Column(verticalArrangement = Arrangement.spacedBy(SectionContentGap)) {
                    SectionHeader(stringResource(R.string.home_latest))
                    LoadErrorText("home.latest")
                    OutlinedButton(onClick = vm::loadLatest) { Text(stringResource(R.string.retry)) }
                }
            }

            // 2.2 Top rated: only places with real ratings, ranked by the Bayesian average.
            if (ui.top.isNotEmpty()) item(key = "top") {
                Column(verticalArrangement = Arrangement.spacedBy(SectionContentGap)) {
                    SectionHeader(stringResource(R.string.home_top), onViewAll = { onViewAll(HomeList.TOP_RATED, ui.cityId) })
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(ui.top, key = { it.id }) { place ->
                            PlaceCardWide(place, ui.categoryNames[place.categoryId], showRating = true, onClick = { onOpen(place.id) })
                        }
                    }
                }
            }

            // 2.3 New places: no ratings yet, newest first, no stars.
            if (ui.newPlaces.isNotEmpty()) item(key = "new_places") {
                Column(verticalArrangement = Arrangement.spacedBy(SectionContentGap)) {
                    SectionHeader(stringResource(R.string.home_new_places), onViewAll = { onViewAll(HomeList.NEW_PLACES, ui.cityId) })
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(ui.newPlaces, key = { it.id }) { place ->
                            PlaceCardWide(place, ui.categoryNames[place.categoryId], showRating = false, onClick = { onOpen(place.id) })
                        }
                    }
                }
            }

            // 2.4 Events: current design plus a «التفاصيل» button; no empty text, the section hides when there is nothing.
            val (ongoing, comingUp) = splitOngoing(ui.events, System.currentTimeMillis(), zoneForCity(ui.cities, ui.cityId))
            if (ongoing.isNotEmpty()) {
                item(key = "events_ongoing_title") { SectionHeader(stringResource(R.string.home_events_ongoing)) }
                items(ongoing, key = { "event_" + it.id }) { event -> EventCard(event, zoneForCity(ui.cities, event.cityId), onClick = { onOpenEvent(event.id) }, showDetails = true) }
            }
            when {
                ui.eventsLoading -> item(key = "events_loading") { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                ui.eventsFailed -> item(key = "events_failed") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeader(stringResource(R.string.home_events))
                        LoadErrorText("home.events")
                        OutlinedButton(onClick = vm::retryEvents) { Text(stringResource(R.string.retry)) }
                    }
                }
                comingUp.isNotEmpty() -> {
                    item(key = "events_title") { SectionHeader(stringResource(R.string.home_events)) }
                    items(comingUp, key = { "event_" + it.id }) { event -> EventCard(event, zoneForCity(ui.cities, event.cityId), onClick = { onOpenEvent(event.id) }, showDetails = true) }
                }
            }

            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        ui.loading -> CircularProgressIndicator()
                        ui.failed -> {
                            LoadErrorText("home.load")
                            OutlinedButton(onClick = vm::retry) { Text(stringResource(R.string.retry)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun distanceText(meters: Double): String =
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
internal fun EventCard(event: Event, zone: TimeZone, onClick: () -> Unit, showDetails: Boolean = false) {
    val whenText = remember(event.startsAtMillis, zone) { formatEventStart(event.startsAtMillis, zone, Locale.getDefault()) }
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
                if (event.featured) Text(stringResource(R.string.event_featured_badge), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                Text(event.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(whenText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                Text(event.locationText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // edit.md §2.4: the whole card opens the event; the button only makes that visible.
                if (showDetails) androidx.compose.material3.TextButton(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.event_details)) }
            }
        }
    }
}

/** How many of the newest experiences the home strip shows (after blocked authors are removed). */
private const val HOME_LATEST_SHOWN = 8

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
