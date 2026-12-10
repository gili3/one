package app.jarrabt.user

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import app.jarrabt.data.facebookUrl
import app.jarrabt.data.instagramUrl
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.CardDefaults
import androidx.compose.material.icons.outlined.Language
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.auth.AuthState
import app.jarrabt.core.designsystem.IconLabel
import app.jarrabt.core.designsystem.jarrabtGradient
import app.jarrabt.data.MAX_EXPERIENCE_PHOTOS
import app.jarrabt.data.MAX_EXPERIENCE_TEXT
import app.jarrabt.data.MAX_EXPERIENCE_VIDEOS
import app.jarrabt.data.VIDEO_ENABLED
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.filled.ThumbUp
import app.jarrabt.data.PlaceFeedFilter
import app.jarrabt.data.PlaceFeedItem
import app.jarrabt.data.withoutLinesCoveredByCards
import app.jarrabt.data.Place
import app.jarrabt.data.ShareKind
import coil3.compose.AsyncImage
import java.util.TimeZone
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** edit.md §3.2: two fixed tabs, always both shown. Emptiness is handled inside «التجارب», never by removing a tab. */
private enum class PlaceTab { OVERVIEW, EXPERIENCES }

/**
 * [modifier] carries the caller's insets (UserHome passes the Scaffold padding so the bottom navigation bar stays visible).
 * Opening an event closes the place (the event screen links back to it).
 */
@Composable
fun PlaceDetailScreen(
    placeId: String, session: AuthState.SignedIn, onBack: () -> Unit, onWriteExperience: () -> Unit,
    onOpenComments: (String) -> Unit, onOpenRatings: () -> Unit, onOpenEvent: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenExperience: (String) -> Unit = {},
) {
    val vm: PlaceDetailViewModel = viewModel(key = "place-$placeId") {
        PlaceDetailViewModel(placeId, session.uid, session.isGuest)
    }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(PlaceTab.OVERVIEW) }
    var filter by rememberSaveable { mutableStateOf(PlaceFeedFilter.ALL) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(placeId) { Analytics.log(AnalyticsEvent.PLACE_OPEN, mapOf("place_id" to placeId)) }
    LaunchedEffect(placeId) { vm.reloadExperiences() }
    LaunchedEffect(placeId) { vm.refreshSaved() }
    // Upcoming events are an overview section (shown only when there are some), so they are read with the page.
    LaunchedEffect(placeId) { vm.loadEvents() }
    // The feed of the open filter starts when the tab is first shown, and again for a filter the first time it is chosen.
    LaunchedEffect(tab, filter) { if (tab == PlaceTab.EXPERIENCES) vm.loadFeed(filter) }

    val blocked by BlockList.ids.collectAsStateWithLifecycle()
    val place = ui.place
    val feed = ui.feeds[filter] ?: FeedUi()
    val feedBusy = tab == PlaceTab.EXPERIENCES && feed.loading
    // LazyColumn (U-10): only the feed items near the screen are composed. The overview is short and stays as one item.
    RefreshBox(
        loading = ui.loading || feedBusy || ui.eventsLoading,
        onRefresh = { vm.load(); vm.reloadExperiences(); vm.retryEvents(); if (tab == PlaceTab.EXPERIENCES) vm.loadFeed(filter) },
        modifier = modifier.fillMaxSize(),
    ) {
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            when {
                ui.loading -> item(key = "loading") {
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        TextButton(onClick = onBack, modifier = Modifier.align(Alignment.Start)) { Text(stringResource(R.string.btn_back)) }
                        CircularProgressIndicator()
                    }
                }
                place == null -> item(key = "missing") {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton(onClick = onBack) { Text(stringResource(R.string.btn_back)) }
                        LoadErrorText("place.load", ui.error ?: R.string.place_not_found)
                        Button(onClick = vm::load, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.retry)) }
                    }
                }
                else -> {
                    item(key = "header") {
                        PlaceHeader(
                            place, ui, onBack = onBack, onToggleSaved = vm::toggleSaved,
                            // edit.md §3.1: the rating summary leads to the experiences tab filtered to ratings.
                            onOpenRatings = { filter = PlaceFeedFilter.RATINGS; tab = PlaceTab.EXPERIENCES },
                        )
                    }
                    ui.error?.let { err ->
                        item(key = "error") { Text(stringResource(err), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) }
                    }
                    item(key = "tabs") {
                        TabRow(selectedTabIndex = tab.ordinal) {
                            Tab(
                                selected = tab == PlaceTab.OVERVIEW, onClick = { tab = PlaceTab.OVERVIEW }, modifier = Modifier.heightIn(min = 48.dp),
                                text = { Text(stringResource(R.string.tab_overview), maxLines = 1, fontWeight = FontWeight.Bold) },
                            )
                            // The number is the ratings count, the same one the header shows.
                            Tab(
                                selected = tab == PlaceTab.EXPERIENCES, onClick = { tab = PlaceTab.EXPERIENCES }, modifier = Modifier.heightIn(min = 48.dp),
                                text = { Text(stringResource(R.string.tab_experiences_count, place.ratingCount.toInt()), maxLines = 1, fontWeight = FontWeight.Bold) },
                            )
                        }
                    }
                    when (tab) {
                        PlaceTab.OVERVIEW -> item(key = "tab-overview") {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(SectionGap)) {
                                OverviewTab(place, context, ui, blocked, onOpenEvent, onOpenExperience, onShowAll = { filter = PlaceFeedFilter.ALL; tab = PlaceTab.EXPERIENCES })
                            }
                        }
                        PlaceTab.EXPERIENCES -> experiencesItems(
                            ui = ui, feed = feed, filter = filter, onFilter = { filter = it }, session = session, blocked = blocked,
                            onComments = onOpenComments, onOpenExperience = onOpenExperience, onWrite = onWriteExperience,
                            onRate = vm::rate, onClearRating = vm::clearRating,
                            onMore = { vm.loadFeed(filter) }, onRetry = { vm.retryFeed(filter) },
                            // «قيّم المكان» of the empty state brings the rating card (the first item after the tabs) into view.
                            onRatePrompt = { scope.launch { listState.animateScrollToItem(if (ui.error != null) 3 else 2) } },
                        )
                    }
                }
            }
        }
    }
}

/** Cover + overlapping round logo + name, status line and rating; then category / tag pills and the save control. Official images only. */
@Composable
private fun PlaceHeader(place: Place, ui: PlaceDetailUi, onBack: () -> Unit, onToggleSaved: () -> Unit, onOpenRatings: () -> Unit) {
    val context = LocalContext.current
    val cover = place.coverUrl.ifBlank { place.photos.firstOrNull().orEmpty() }
    Box(Modifier.fillMaxWidth().height(150.dp)) {
        if (cover.isNotBlank()) {
            AsyncImage(model = cover, contentDescription = place.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize().jarrabtGradient())
        }
        FilledTonalIconButton(onClick = onBack, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.btn_back))
        }
        ShareButton(ShareKind.PLACE, place.id, place.name, place.address, place.lat, place.lng, Modifier.align(Alignment.TopEnd).padding(8.dp), tonal = true)
        // The logo straddles the bottom edge of the cover; the row below reserves the space it overflows into.
        Box(
            Modifier.align(Alignment.BottomStart).padding(start = 16.dp).offset(y = 40.dp).size(84.dp)
                .clip(CircleShape).background(MaterialTheme.colorScheme.surface).padding(4.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            if (place.logoUrl.isNotBlank()) {
                AsyncImage(model = place.logoUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Text(place.name.take(1), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Spacer(Modifier.width(96.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(place.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
            StatusLine(place, ui.zone)
            // edit.md §3.1: average and count are one tap target that opens the experiences tab on the ratings filter.
            Row(
                (if (place.ratingCount > 0) Modifier.heightIn(min = 48.dp).clickable(onClickLabel = stringResource(R.string.place_rating_open), onClick = onOpenRatings) else Modifier),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (place.ratingCount > 0) Stars(place.ratingAvg.roundToInt().coerceIn(0, 5), size = 14)
                Text(ratingText(place), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Spacer(Modifier.height(28.dp))

    if (ui.categoryName.isNotBlank() || place.priceLevel > 0 || place.tags.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ui.categoryName.isNotBlank()) InfoPill(ui.categoryName)
            placePriceLabelRes(place.priceLevel)?.let { InfoPill(stringResource(it)) }
            place.tags.forEach { InfoPill(stringResource(R.string.place_tag_fmt, it)) }
        }
    }
    // The address opens the map (edit.md §3.1).
    if (place.address.isNotBlank()) {
        ContactRow(Icons.Outlined.LocationOn, place.address, stringResource(R.string.btn_open_maps), onClick = { openDirections(context, place) }, modifier = Modifier.padding(horizontal = 16.dp))
    }
    // Call · location · share · favourite (the favourite of the place, apart from saving an experience).
    val share = rememberShareAction(ShareKind.PLACE, place.id, place.name, place.address, place.lat, place.lng)
    val count = shownSaveCount(place.saveCount, ui.savedWhenLoaded, ui.saved).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (place.phone.isNotBlank()) PlaceAction(Icons.Outlined.Call, stringResource(R.string.btn_call), Modifier.weight(1f)) {
            try { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${place.phone}"))) }
            catch (e: ActivityNotFoundException) { /* no dialer */ }
        }
        PlaceAction(Icons.Filled.Directions, stringResource(R.string.btn_location), Modifier.weight(1f)) { openDirections(context, place) }
        if (share != null) PlaceAction(Icons.Filled.Share, stringResource(R.string.share), Modifier.weight(1f), onClick = share)
        PlaceAction(
            if (ui.saved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
            stringResource(if (ui.saved) R.string.btn_unsave_place else R.string.btn_save_place) + " · " + stringResource(R.string.place_save_count, count),
            Modifier.weight(1f), onClick = onToggleSaved,
        )
    }
}

/** One of the four header actions: icon over a short label, one 48dp-high tap target. */
@Composable
private fun PlaceAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** A read-only label (category, hashtag). Deliberately not clickable: it must not look like a button that does nothing. */
@Composable
private fun InfoPill(text: String) {
    Surface(
        shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Text(
            text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
}

/** "مفتوح · السبت–الخميس 9 ص – 11 م": open/closed is claimed only for hours the parser reads with confidence; refreshed every minute. */
@Composable
private fun StatusLine(place: Place, zone: TimeZone) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000L); now = System.currentTimeMillis() } }
    val line = remember(place.workingHours, place.schedule, zone, now / 60_000L) { placeStatusLineOf(place, now, zone) }
    when (line.kind) {
        PlaceStatusKind.NONE -> Unit
        PlaceStatusKind.OPEN -> Text(
            stringResource(R.string.place_status_open, line.hours), style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary,
        )
        PlaceStatusKind.CLOSED -> Text(
            stringResource(R.string.place_status_closed, line.hours), style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PlaceStatusKind.HOURS_ONLY -> Text(line.hours, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ------------------------------------------------------------------ نظرة عامة

/** The week as rows (design order, Saturday first); today's row is emphasised. Closed days say so. */
@Composable
private fun WeeklyHoursTable(rows: List<DayRow>) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        rows.forEach { r ->
            val weight = if (r.isToday) FontWeight.ExtraBold else FontWeight.Normal
            Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(r.dayName, fontWeight = weight, modifier = Modifier.weight(1f))
                Text(
                    when {
                        r.hours == null -> stringResource(R.string.place_day_closed)
                        r.aroundTheClock -> stringResource(R.string.place_day_24h)
                        else -> r.hours
                    },
                    fontWeight = weight,
                    color = if (r.hours == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/** A titled card: keeps the overview as a few calm groups instead of one long stack of loose controls. */
@Composable
private fun OverviewCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

/** One tappable line of the contact card: icon, label, and a small hint on the end side. */
@Composable
private fun ContactRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, hint: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(text, Modifier.weight(1f), maxLines = 2)
        if (hint != null) Text(hint, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Opening hours: today's line only until the person asks for the whole week, so the table no longer fills the page. */
@Composable
private fun HoursCard(place: Place, weekly: List<DayRow>) {
    var expanded by rememberSaveable(place.id) { mutableStateOf(false) }
    OverviewCard(stringResource(R.string.place_hours_title)) {
        if (weekly.isEmpty()) {
            Text(place.workingHours)
            return@OverviewCard
        }
        val today = weekly.firstOrNull { it.isToday } ?: weekly.first()
        if (expanded) {
            WeeklyHoursTable(weekly)
        } else {
            WeeklyHoursTable(listOf(today))
        }
        if (weekly.size > 1) {
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(if (expanded) R.string.place_hours_hide else R.string.place_hours_show))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OverviewTab(
    place: Place, context: android.content.Context, ui: PlaceDetailUi, blocked: Set<String>,
    onOpenEvent: (String) -> Unit, onOpenExperience: (String) -> Unit, onShowAll: () -> Unit,
) {
    if (place.description.isNotBlank()) Text(place.description, style = MaterialTheme.typography.bodyLarge)

    val weekly = remember(place.schedule) { weeklyRows(place, java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK)) }
    if (weekly.isNotEmpty() || place.workingHours.isNotBlank()) HoursCard(place, weekly)

    val hasLinks = place.website.isNotBlank() || place.instagram.isNotBlank() || place.facebook.isNotBlank()
    if (place.address.isNotBlank() || place.phone.isNotBlank() || hasLinks) {
        OverviewCard(stringResource(R.string.place_contact_title)) {
            if (place.address.isNotBlank()) {
                ContactRow(Icons.Outlined.LocationOn, place.address, stringResource(R.string.btn_open_maps)) { openDirections(context, place) }
            }
            if (place.phone.isNotBlank()) {
                ContactRow(Icons.Outlined.Call, place.phone, stringResource(R.string.btn_call)) {
                    try { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${place.phone}"))) }
                    catch (e: ActivityNotFoundException) { /* no dialer */ }
                }
            }
            if (place.website.isNotBlank()) {
                ContactRow(Icons.Outlined.Language, stringResource(R.string.place_link_website), null) { openWebLink(context, place.website) }
            }
            if (place.instagram.isNotBlank()) {
                ContactRow(Icons.Outlined.Language, stringResource(R.string.place_link_instagram), null) { openWebLink(context, instagramUrl(place.instagram)) }
            }
            if (place.facebook.isNotBlank()) {
                ContactRow(Icons.Outlined.Language, stringResource(R.string.place_link_facebook), null) { openWebLink(context, facebookUrl(place.facebook)) }
            }
        }
    }

    val amenityLabels = place.amenities.mapNotNull { placeAmenityLabelRes(it) }
    if (amenityLabels.isNotEmpty()) {
        OverviewCard(stringResource(R.string.place_amenities_title)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                amenityLabels.forEach { InfoPill(stringResource(it)) }
            }
        }
    }

    if (place.photos.isNotEmpty()) {
        OverviewCard(stringResource(R.string.photos_official)) { PhotoStrip(place.photos, place.name) }
    }

    // Upcoming events at this place: drawn only when there are some (no empty section, no spinner or error block here).
    if (ui.events.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(SectionContentGap)) {
            SectionHeader(stringResource(R.string.place_events_title))
            ui.events.forEach { event -> EventCard(event, ui.zone, onClick = { onOpenEvent(event.id) }) }
        }
    }

    // edit.md §3.2 أ-4: the newest three experiences; the section is absent when there are none.
    val preview = ui.preview.filter { it.userId !in blocked }.take(PLACE_PREVIEW_COUNT)
    if (preview.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(SectionContentGap)) {
            SectionHeader(stringResource(R.string.home_latest))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(preview, key = { it.id }) { e -> ExperienceCardSquare(e, onOpen = { onOpenExperience(e.id) }, onOpenPlace = {}) }
            }
            OutlinedButton(onClick = onShowAll, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.place_show_all_experiences)) }
        }
    }
}

@Composable
private fun PhotoStrip(urls: List<String>, description: String?) {
    var viewing by remember { mutableStateOf<Int?>(null) }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(urls) { i, url ->
            AsyncImage(
                model = url, contentDescription = description, contentScale = ContentScale.Crop,
                modifier = Modifier.width(220.dp).height(160.dp).clip(MaterialTheme.shapes.medium)
                    .clickable(onClickLabel = stringResource(R.string.viewer_open)) { viewing = i },
            )
        }
    }
    viewing?.let { ImageViewerDialog(urls, it) { viewing = null } }
}

// ------------------------------------------------------------------ التجارب

/**
 * edit.md §3.2 ب: the user's own rating and experience, the filter chips (الكل | صور | تقييمات), then ONE feed newest first with two kinds of
 * element: experience cards and compact rating lines. Empty states are handled here so both tabs always exist.
 */
private fun LazyListScope.experiencesItems(
    ui: PlaceDetailUi, feed: FeedUi, filter: PlaceFeedFilter, onFilter: (PlaceFeedFilter) -> Unit, session: AuthState.SignedIn, blocked: Set<String>,
    onComments: (String) -> Unit, onOpenExperience: (String) -> Unit, onWrite: () -> Unit, onRate: (Int) -> Unit, onClearRating: () -> Unit,
    onMore: () -> Unit, onRetry: () -> Unit, onRatePrompt: () -> Unit,
) {
    val rowPadding = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
    item(key = "feed-mine") { Box(rowPadding) { MyRatingBlock(ui, session, onWrite, onRate, onClearRating) } }
    item(key = "feed-filters") {
        Row(rowPadding, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            PlaceFeedFilter.entries.forEach { f ->
                androidx.compose.material3.FilterChip(
                    selected = filter == f, onClick = { onFilter(f) },
                    label = { Text(stringResource(when (f) { PlaceFeedFilter.ALL -> R.string.feed_filter_all; PlaceFeedFilter.MEDIA -> R.string.feed_filter_media; PlaceFeedFilter.RATINGS -> R.string.feed_filter_ratings })) },
                )
            }
        }
    }
    // Blocked authors are hidden; in «الكل» a user's rating line is dropped when their card is in the list (the card carries the stars).
    val visible = feed.items.filter { item ->
        when (item) {
            is PlaceFeedItem.ExperienceItem -> item.experience.userId !in blocked
            is PlaceFeedItem.RatingItem -> item.rating.userId !in blocked
        }
    }.let { if (filter == PlaceFeedFilter.ALL) it.withoutLinesCoveredByCards() else it }
    items(visible, key = { it.key }) { item ->
        Box(rowPadding) {
            when (item) {
                is PlaceFeedItem.ExperienceItem -> ExperienceCardFeed(item, session, onComments = { onComments(item.id) }, onOpen = { onOpenExperience(item.id) })
                is PlaceFeedItem.RatingItem -> RatingRow(item)
            }
        }
    }
    item(key = "feed-footer") {
        Column(rowPadding, verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            when {
                feed.loading -> CircularProgressIndicator()
                feed.error -> {
                    LoadErrorText("place.feed")
                    Button(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.retry)) }
                }
                feed.loaded && visible.isEmpty() && feed.end -> FeedEmptyState(filter, session.isGuest, onWrite, onRatePrompt)
                !feed.end -> {
                    // The footer scrolling into view reads the next batch; a batch that left the list unchanged cannot loop (loading / end / error stop it).
                    androidx.compose.runtime.LaunchedEffect(feed.items.size) { onMore() }
                }
            }
        }
    }
}

/** edit.md §3.2: «كن أول من يشارك تجربة» with «قيّم المكان»; the message follows the filter so «صور» and «تقييمات» never say something false. */
@Composable
private fun FeedEmptyState(filter: PlaceFeedFilter, isGuest: Boolean, onWrite: () -> Unit, onRate: () -> Unit) {
    EmptyState(
        stringResource(when (filter) { PlaceFeedFilter.ALL -> R.string.feed_empty_all; PlaceFeedFilter.MEDIA -> R.string.feed_empty_media; PlaceFeedFilter.RATINGS -> R.string.feed_empty_ratings }),
    ) {
        if (isGuest) {
            Text(stringResource(R.string.exp_guest_cant_write), style = MaterialTheme.typography.bodySmall)
        } else {
            Button(onClick = onWrite, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.feed_first_experience)) }
            OutlinedButton(onClick = onRate, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.feed_rate_place)) }
        }
    }
}

/** The user's quick rating (stars only, saved at once) and the status of their experience, with edit or a button that opens the form. */
@Composable
private fun MyRatingBlock(ui: PlaceDetailUi, session: AuthState.SignedIn, onWriteExperience: () -> Unit, onRate: (Int) -> Unit, onClearRating: () -> Unit) {
    val mine = ui.mine
    if (session.isGuest) {
        Text(stringResource(R.string.exp_guest_cant_write), style = MaterialTheme.typography.bodySmall)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(SectionContentGap)) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.rate_question), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Stars(ui.myStars ?: 0, size = 36, onChange = if (ui.ratingSaving) null else onRate, tint = MaterialTheme.colorScheme.primary)
                when {
                    ui.ratingError != null -> Text(stringResource(ui.ratingError), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    ui.ratingSaving -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    ui.myStars == null -> Text(stringResource(R.string.rate_quick_hint), style = MaterialTheme.typography.bodySmall)
                    else -> Text(stringResource(R.string.rate_saved), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                if (ui.myStars != null) {
                    TextButton(onClick = onClearRating, enabled = !ui.ratingSaving, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.rate_remove))
                    }
                }
            }
        }
        if (mine != null) Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.rate_my_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(
                        when (mine.status) {
                            "approved" -> R.string.exp_status_approved
                            "rejected" -> R.string.exp_status_rejected
                            else -> R.string.exp_status_pending
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                )
                app.jarrabt.data.visibleRejectReason(mine.status, mine.rejectReason)?.let {
                    Text(stringResource(R.string.exp_reject_reason, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                OutlinedButton(onClick = onWriteExperience, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.exp_edit)) }
            }
        } else OutlinedButton(onClick = onWriteExperience, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.exp_write))
        }
    }
}

/**
 * edit.md §9 `ExperienceCardFeed`: photo 1:1, author, date, stars (from the user's rating, when there is one), the start of the text,
 * then like / comment counts. A tap opens the experience.
 */
@Composable
private fun ExperienceCardFeed(item: PlaceFeedItem.ExperienceItem, session: AuthState.SignedIn, onComments: () -> Unit, onOpen: () -> Unit) {
    val e = item.experience
    Card(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Column {
            e.photos.firstOrNull { it.isNotBlank() }?.let { url ->
                Box {
                    AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
                    val more = e.photos.count { it.isNotBlank() } - 1
                    if (more > 0) Surface(
                        Modifier.align(Alignment.BottomEnd).padding(8.dp), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    ) { Text("+$more", Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium) }
                }
            }
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    val openAuthor = LocalOpenAuthor.current
                    val nameModifier = if (openAuthor != null && e.userId.isNotBlank()) {
                        Modifier.heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically).clickable(onClickLabel = stringResource(R.string.author_open)) { openAuthor(e.userId) }
                    } else Modifier
                    Text(e.userName, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = nameModifier)
                    item.stars?.let { Stars(it, size = 16) }
                }
                if (e.createdAtMillis > 0) Text(formatDate(e.createdAtMillis), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (e.text.isNotBlank()) Text(e.text, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                ExperienceFooter(e, session, onComments)
            }
        }
    }
}

/** edit.md §9 `RatingRow`: the compact line of a star rating with no text or photo: avatar, name, stars, date. */
@Composable
private fun RatingRow(item: PlaceFeedItem.RatingItem) {
    val r = item.rating
    val openAuthor = LocalOpenAuthor.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .let { if (openAuthor != null && r.userId.isNotBlank()) it.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = stringResource(R.string.author_open)) { openAuthor(r.userId) } else it },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            if (item.avatarUrl != null) AsyncImage(model = item.avatarUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Text(app.jarrabt.data.avatarInitial(item.userName), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.userName.ifBlank { stringResource(R.string.feed_unknown_user) }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (r.createdAtMillis > 0) Text(formatDate(r.createdAtMillis), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Stars(r.stars, size = 16)
    }
}

@Composable
fun ExperienceCard(
    e: app.jarrabt.data.Experience, session: AuthState.SignedIn, onComments: () -> Unit, onOpenPlace: (() -> Unit)? = null,
    /** edit.md §4: a tap on the card opens the experience detail; null where the card is not a link (previews). */
    onOpen: (() -> Unit)? = null,
) {
    androidx.compose.material3.Card(if (onOpen != null) Modifier.fillMaxWidth().clickable(onClick = onOpen) else Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (onOpenPlace != null) {
                Text(e.placeName, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(onClick = onOpenPlace))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                // Batch 6: the author's name opens their public profile (provided by UserHome; absent elsewhere, e.g. in previews).
                val openAuthor = LocalOpenAuthor.current
                if (openAuthor != null && e.userId.isNotBlank()) {
                    Text(
                        e.userName, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically)
                            .clickable(onClickLabel = stringResource(R.string.author_open)) { openAuthor(e.userId) },
                    )
                } else Text(e.userName, style = MaterialTheme.typography.titleSmall)
                Stars(e.rating, size = 16)
            }
            if (e.visitDateMillis > 0) Text(formatDate(e.visitDateMillis), style = MaterialTheme.typography.bodySmall)
            if (e.text.isNotBlank()) Text(e.text)
            val tagLabels = e.tags.mapNotNull { experienceTagLabelRes(it) }.map { stringResource(it) }
            if (tagLabels.isNotEmpty()) {
                Text(tagLabels.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            if (e.photos.isNotEmpty()) {
                var viewing by remember { mutableStateOf<Int?>(null) }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(e.photos) { i, url ->
                        AsyncImage(
                            model = url, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.width(120.dp).height(120.dp).clickable(onClickLabel = stringResource(R.string.viewer_open)) { viewing = i },
                        )
                    }
                }
                viewing?.let { ImageViewerDialog(e.photos, it) { viewing = null } }
            }
            if (VIDEO_ENABLED) e.videos.forEachIndexed { i, url ->
                val poster = e.videoThumbs.getOrNull(i) // T21: shown before play, so the list downloads no video
                app.jarrabt.core.designsystem.InlineVideo(
                    url, stringResource(R.string.video_play), stringResource(R.string.video_error),
                    posterUrl = poster,
                )
            }
            ExperienceFooter(e, session, onComments)
        }
    }
}

@Composable
private fun ExperienceFooter(e: app.jarrabt.data.Experience, session: AuthState.SignedIn, onComments: () -> Unit) {
    val helpful: HelpfulViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "helpful-${e.id}") {
        HelpfulViewModel(e.id, session.uid, session.isGuest)
    }
    val h by helpful.ui.collectAsStateWithLifecycle()
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        LikeButton(e.id, e.likeCount, session, authorId = e.userId)
        val helpfulCount = shownLikeCount(e.helpfulCount, h.delta, h.baseCount)
        val helpfulLabel = stringResource(R.string.a11y_helpful_count, helpfulCount.toInt())
        val helpfulState = stringResource(if (h.liked) R.string.a11y_helpful_on else R.string.a11y_helpful_off)
        TextButton(onClick = { helpful.toggle(e.helpfulCount) }, modifier = Modifier.semantics { contentDescription = helpfulLabel; stateDescription = helpfulState }) {
            androidx.compose.material3.Icon(if (h.liked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, contentDescription = null, modifier = Modifier.size(18.dp))
            androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
            Text(if (helpfulCount > 0) stringResource(R.string.helpful_with_count, helpfulCount.toInt()) else stringResource(R.string.helpful_label))
        }
        TextButton(onClick = onComments) { Text(stringResource(R.string.comments_count, e.commentCount.toInt())) }
        SafetyMenu("experience", e.id, e.userId, session)
    }
    h.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}
