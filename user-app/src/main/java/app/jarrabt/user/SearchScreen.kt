package app.jarrabt.user

import app.jarrabt.data.ShareKind
import app.jarrabt.data.findShareTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import app.jarrabt.data.addToSearchHistory
import app.jarrabt.data.removeFromSearchHistory
import app.jarrabt.data.formatClock
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import app.jarrabt.data.zoneForCity

/**
 * Search tab (design page 2: بحث). Live in-memory search over the selected city's places, category chips,
 * «فعاليات» for upcoming events, «مفتوح الآن», «الأعلى تقييماً» and «الأقرب» (needs location, asked only on tap).
 */
@Composable
fun SearchScreen(
    onOpen: (String) -> Unit, onOpenEvent: (String) -> Unit,
    /** A pasted experience link opens the experience detail (edit.md §4). */
    onOpenExperience: (String) -> Unit = {},
    /** Batch 5: account whose recent searches are kept on this device; blank turns the history off. */
    historyOwner: String = "",
    /** Opens the "suggest a place" form; null for guests (they cannot write). */
    onSuggest: (() -> Unit)? = null,
    vm: SearchViewModel = viewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    val resources = LocalContext.current.resources
    val location = rememberLocationRequester(onLocation = vm::setLocation, onFailed = vm::locationUnavailable)

    // Batch 5: recent searches. A query is remembered when the keyboard's search key is pressed or a result is opened with it typed.
    val appContext = LocalContext.current.applicationContext
    val historyStore = remember(historyOwner) { if (historyOwner.isBlank()) null else SearchHistoryStore(appContext, historyOwner) }
    var history by remember(historyStore) { mutableStateOf(historyStore?.load().orEmpty()) }
    fun commitHistory(next: List<String>) { if (next != history) { history = next; historyStore?.save(next) } }
    fun recordSearch(q: String) {
        if (q.trim().length >= 2) Analytics.log(AnalyticsEvent.SEARCH, mapOf("length_bucket" to searchLengthBucket(q)))
        commitHistory(addToSearchHistory(history, q))
    }
    val openPlaceRecorded: (String) -> Unit = { id -> recordSearch(ui.query); onOpen(id) }
    val openEventRecorded: (String) -> Unit = { id -> recordSearch(ui.query); onOpenEvent(id) }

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

    var sheetOpen by remember { mutableStateOf(false) }
    // Open-now and sort apply to places only; the city applies to both. With nothing to choose, the button is not shown.
    val showFilterButton = ui.scope == SearchScope.PLACES || ui.cities.size > 1

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.tab_discover), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = ui.query,
                    onValueChange = { text ->
                        // T24: a pasted share message (or its jarrabt:// code) opens the place or event instead of being searched for.
                        val shared = findShareTarget(text, BuildConfig.LINK_HOST)
                        if (shared == null) vm.setQuery(text)
                        else { vm.setQuery(""); focus.clearFocus(); when (shared.kind) { ShareKind.PLACE -> onOpen(shared.id); ShareKind.EVENT -> onOpenEvent(shared.id); ShareKind.EXPERIENCE -> onOpenExperience(shared.id) } }
                    },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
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
                    keyboardActions = KeyboardActions(onSearch = { recordSearch(ui.query); focus.clearFocus() }),
                )
                if (showFilterButton) {
                    FilterButton(count = ui.activeFilterCount, onClick = { sheetOpen = true })
                }
            }
        }

        // One slim strip of categories; city, open-now and sort live behind the filter button next to the search field.
        LazyRow(
            Modifier.padding(top = 8.dp), contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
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

        val placesScope = ui.scope == SearchScope.PLACES
        val waiting = if (placesScope) ui.loading else ui.eventsLoading
        val mixed = placesScope && ui.events.isNotEmpty()

        RefreshBox(loading = waiting, onRefresh = { if (placesScope) vm.retry() else vm.retryEvents() }, modifier = Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    ui.metaLoaded && ui.cities.isEmpty() ->
                        item(key = "no_city") { CenteredMessage(stringResource(R.string.no_city)) }

                    placesScope && ui.error != null ->
                        item(key = "error") {
                            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                LoadErrorText("search.city", textAlign = TextAlign.Center)
                                Button(onClick = vm::retry) { Text(stringResource(R.string.retry)) }
                            }
                        }

                    else -> {
                        if (placesScope && ui.query.isBlank() && history.isNotEmpty()) item(key = "recent_searches") {
                            RecentSearches(history, onPick = vm::setQuery, onRemove = { commitHistory(removeFromSearchHistory(history, it)) }, onClear = { commitHistory(emptyList()) })
                        }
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
                            items(ui.hits, key = { "p_" + it.place.id }) { hit -> SearchPlaceRow(hit, onClick = { openPlaceRecorded(hit.place.id) }) }

                            if (mixed) item(key = "events_header") {
                                Text(stringResource(R.string.search_events_header), style = MaterialTheme.typography.titleSmall)
                            }
                            items(ui.events, key = { "e_" + it.id }) { event -> EventCard(event, zoneForCity(ui.cities, event.cityId), onClick = { openEventRecorded(event.id) }) }

                            if (ui.showsEventsSection && ui.eventsFailed) item(key = "events_failed") {
                                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    LoadErrorText("search.events", textAlign = TextAlign.Center)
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

    if (sheetOpen && showFilterButton) {
        FiltersSheet(
            ui = ui, vm = vm,
            onNearest = {
                if (!ui.locating) {
                    vm.selectNearest()
                    if (!ui.hasLocation) location.ask()
                }
            },
            onDismiss = { sheetOpen = false },
        )
    }
}

/** Round outlined button beside the search field; a small badge counts the filters that are on. */
@Composable
private fun FilterButton(count: Int, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.5.dp, if (count > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.size(52.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            BadgedBox(badge = { if (count > 0) Badge { Text(count.toString()) } }) {
                Icon(Icons.Outlined.Tune, contentDescription = stringResource(R.string.filters_title), tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** City / open now / sort. Every tap applies at once; the button only closes the sheet and shows how many results there are. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FiltersSheet(ui: SearchUi, vm: SearchViewModel, onNearest: () -> Unit, onDismiss: () -> Unit) {
    val placesScope = ui.scope == SearchScope.PLACES
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.filters_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
            if (ui.cities.size > 1) {
                FilterGroup(stringResource(R.string.filters_city)) {
                    ui.cities.forEach { c -> SearchChip(selected = ui.cityId == c.id, label = c.name, onClick = { vm.selectCity(c.id) }) }
                }
            }
            if (placesScope) {
                FilterGroup(stringResource(R.string.filters_status)) {
                    SearchChip(selected = ui.openNow, label = stringResource(R.string.search_open_now), onClick = vm::toggleOpenNow)
                }
                FilterGroup(stringResource(R.string.filters_sort)) {
                    SearchChip(selected = ui.sort == SearchSort.TOP, label = stringResource(R.string.sort_top), onClick = vm::selectTopRated)
                    SearchChip(selected = ui.sort == SearchSort.NEAREST, label = stringResource(R.string.search_nearest), loading = ui.locating, onClick = onNearest)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (placesScope) OutlinedButton(onClick = vm::resetPlaceFilters, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.filters_reset))
                }
                Button(onClick = onDismiss, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.filters_show, ui.resultCount))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterGroup(title: String, chips: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { chips() }
    }
}

@Composable
private fun CenteredMessage(text: String) {
    Text(text, modifier = Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center)
}

/** Batch 5: the last searches (newest first) while the field is empty: tap one to search it again, × removes it, «مسح السجل» clears all. */
@Composable
private fun RecentSearches(history: List<String>, onPick: (String) -> Unit, onRemove: (String) -> Unit, onClear: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.search_recent), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            androidx.compose.material3.TextButton(onClick = onClear) { Text(stringResource(R.string.search_recent_clear)) }
        }
        history.forEach { q ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).heightIn(min = 48.dp).clickable { onPick(q) },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Outlined.History, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(q, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { onRemove(q) }) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.search_recent_remove, q))
                }
            }
        }
    }
}

private fun Modifier.clickable(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)

/** Slim pill chip from the design for the filter strips. */
@Composable
private fun SearchChip(selected: Boolean, label: String, onClick: () -> Unit, loading: Boolean = false) =
    BrandChip(selected = selected, label = label, onClick = onClick, loading = loading, compact = true)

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
