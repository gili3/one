package app.jarrabt.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.core.designsystem.jarrabtGradient
import app.jarrabt.core.designsystem.BrandChip
import app.jarrabt.data.OpenStatus
import app.jarrabt.data.SearchHit
import app.jarrabt.data.SearchSort
import app.jarrabt.data.formatClock
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

/**
 * Search tab (design page 2: بحث). Live in-memory search over the selected city's places, category chips,
 * «فعاليات» for upcoming events, «مفتوح الآن», «الأعلى تقييماً» and «الأقرب» (needs location, asked only on tap).
 */
@Composable
fun SearchScreen(
    onOpen: (String) -> Unit, onOpenEvent: (String) -> Unit,
    /** Opens the "suggest a place" form; null for guests (they cannot write). */
    onSuggest: (() -> Unit)? = null,
    vm: SearchViewModel = viewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    val resources = LocalContext.current.resources
    val location = rememberLocationRequester(onLocation = vm::setLocation, onFailed = vm::locationUnavailable)

    LaunchedEffect(Unit) {
        vm.refreshIfStale()
        // Already allowed earlier: distances appear without a prompt. The prompt only comes from tapping «الأقرب».
        if (!vm.ui.value.hasLocation) location.locateIfAllowed()
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            vm.tick()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.tab_discover), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
            OutlinedTextField(
                value = ui.query,
                onValueChange = vm::setQuery,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                placeholder = { Text(stringResource(R.string.search_placeholder)) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (ui.query.isNotEmpty()) {
                        IconButton(onClick = { vm.setQuery("") }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.search_clear))
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            )
        }

        if (ui.cities.size > 1) {
            LazyRow(Modifier.padding(top = 8.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ui.cities, key = { "city_" + it.id }) { c ->
                    SearchChip(selected = ui.cityId == c.id, label = c.name, onClick = { vm.selectCity(c.id) })
                }
            }
        }

        LazyRow(Modifier.padding(top = 8.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "chip_all") {
                SearchChip(selected = ui.scope == SearchScope.PLACES && ui.categoryId == null, label = stringResource(R.string.chip_all), onClick = vm::selectAll)
            }
            item(key = "chip_events") {
                SearchChip(selected = ui.scope == SearchScope.EVENTS, label = stringResource(R.string.search_chip_events), onClick = vm::selectEvents)
            }
            items(ui.categories, key = { "cat_" + it.id }) { c ->
                SearchChip(selected = ui.scope == SearchScope.PLACES && ui.categoryId == c.id, label = c.name, onClick = { vm.selectCategory(c.id) })
            }
        }

        // Open-now / rating / distance apply to places only.
        if (ui.scope == SearchScope.PLACES) {
            LazyRow(Modifier.padding(top = 8.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "chip_open") {
                    SearchChip(selected = ui.openNow, label = stringResource(R.string.search_open_now), onClick = vm::toggleOpenNow)
                }
                item(key = "chip_top") {
                    SearchChip(selected = ui.sort == SearchSort.TOP, label = stringResource(R.string.sort_top), onClick = vm::selectTopRated)
                }
                item(key = "chip_nearest") {
                    SearchChip(
                        selected = ui.sort == SearchSort.NEAREST,
                        label = stringResource(R.string.search_nearest),
                        loading = ui.locating,
                        onClick = {
                            if (!ui.locating) {
                                vm.selectNearest()
                                if (!ui.hasLocation) location.ask()
                            }
                        },
                    )
                }
            }
        }

        val placesScope = ui.scope == SearchScope.PLACES
        val waiting = if (placesScope) ui.loading else ui.eventsLoading
        val mixed = placesScope && ui.events.isNotEmpty()

        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                ui.metaLoaded && ui.cities.isEmpty() ->
                    item(key = "no_city") { CenteredMessage(stringResource(R.string.no_city)) }

                placesScope && ui.error != null ->
                    item(key = "error") {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.err_load), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                            Button(onClick = vm::load) { Text(stringResource(R.string.retry)) }
                        }
                    }

                else -> {
                    if (ui.locationFailed) item(key = "location_failed") {
                        Text(stringResource(R.string.search_location_failed), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    if (placesScope && ui.openNow) item(key = "open_note") {
                        Text(stringResource(R.string.search_open_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }

                    if (waiting && ui.resultCount == 0) {
                        item(key = "loading") { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                    } else {
                        if (ui.resultCount > 0) item(key = "count") {
                            Text(
                                resources.getQuantityString(R.plurals.search_results, ui.resultCount, ui.resultCount),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (mixed && ui.hits.isNotEmpty()) item(key = "places_header") {
                            Text(stringResource(R.string.search_places_header), style = MaterialTheme.typography.titleSmall)
                        }
                        items(ui.hits, key = { "p_" + it.place.id }) { hit -> SearchPlaceRow(hit, onClick = { onOpen(hit.place.id) }) }

                        if (mixed) item(key = "events_header") {
                            Text(stringResource(R.string.search_events_header), style = MaterialTheme.typography.titleSmall)
                        }
                        items(ui.events, key = { "e_" + it.id }) { event -> EventCard(event, onClick = { onOpenEvent(event.id) }) }

                        if (ui.showsEventsSection && ui.eventsFailed) item(key = "events_failed") {
                            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.err_load), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                                OutlinedButton(onClick = vm::retryEvents) { Text(stringResource(R.string.retry)) }
                            }
                        }

                        if (ui.resultCount == 0 && !(ui.showsEventsSection && ui.eventsFailed)) item(key = "empty") {
                            Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (placesScope) {
                                    Text(stringResource(R.string.search_none), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                                    Text(stringResource(R.string.search_none_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                                    if (onSuggest != null) Button(onClick = onSuggest) { Text(stringResource(R.string.search_suggest)) }
                                } else {
                                    Text(stringResource(R.string.search_events_none), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                                }
                                if (ui.hasActiveFilters) OutlinedButton(onClick = vm::clearFilters) { Text(stringResource(R.string.search_reset)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CenteredMessage(text: String) {
    Text(text, modifier = Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center)
}

/** Pill chip from the design; one shared look for Search and Map. */
@Composable
private fun SearchChip(selected: Boolean, label: String, onClick: () -> Unit, loading: Boolean = false) =
    BrandChip(selected = selected, label = label, onClick = onClick, loading = loading)

/**
 * Result row from the design: 72dp thumbnail, name, "category · distance · rating", then the open/closed line.
 * Shared with the favourites page; [actions] adds a row of buttons under the card content (e.g. remove, groups).
 */
@Composable
internal fun SearchPlaceRow(hit: SearchHit, onClick: () -> Unit, actions: (@Composable () -> Unit)? = null) {
    val place = hit.place
    val image = place.coverUrl.ifBlank { place.photos.firstOrNull().orEmpty() }.ifBlank { place.logoUrl }
    val meta = listOfNotNull(
        hit.categoryName.ifBlank { null },
        hit.distanceM?.let { distanceText(it) },
        ratingText(place),
    ).joinToString(" · ")
    val status = hit.status
    val statusText: String? = when (status) {
        is OpenStatus.Open -> {
            val closes = status.closesAtMin
            if (closes != null) stringResource(R.string.search_open_until, formatClock(closes)) else stringResource(R.string.search_open_always)
        }
        OpenStatus.Closed -> stringResource(R.string.search_closed)
        OpenStatus.Unknown -> null
    }

    Card(Modifier.fillMaxWidth().clickable(onClick = onClick), shape = RoundedCornerShape(18.dp)) {
      Column {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(72.dp).clip(RoundedCornerShape(14.dp))) {
                if (image.isNotBlank()) {
                    AsyncImage(model = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Box(Modifier.fillMaxSize().jarrabtGradient(), contentAlignment = Alignment.Center) {
                        Text(place.name.take(1), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(place.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                when {
                    statusText != null -> Text(
                        statusText, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold,
                        color = if (status is OpenStatus.Open) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    place.address.isNotBlank() -> Text(
                        place.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        actions?.invoke()
      }
    }
}
