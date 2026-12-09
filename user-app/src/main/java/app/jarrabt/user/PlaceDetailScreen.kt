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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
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
import app.jarrabt.data.sortExperiences
import app.jarrabt.data.ExperienceSort
import app.jarrabt.data.Place
import app.jarrabt.data.ShareKind
import coil3.compose.AsyncImage
import java.util.TimeZone
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Design page 4 (Place.dc.html): overview · activity · posts · ratings. */
private enum class PlaceTab(@androidx.annotation.StringRes val label: Int) {
    OVERVIEW(R.string.tab_overview), ACTIVITY(R.string.tab_activity), POSTS(R.string.tab_posts), RATINGS(R.string.tab_ratings),
}

/**
 * [modifier] carries the caller's insets (UserHome passes the Scaffold padding so the bottom navigation bar stays visible).
 * Opening an event closes the place (the event screen links back to it).
 */
@Composable
fun PlaceDetailScreen(
    placeId: String, session: AuthState.SignedIn, onBack: () -> Unit, onWriteExperience: () -> Unit,
    onOpenComments: (String) -> Unit, onOpenRatings: () -> Unit, onOpenEvent: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: PlaceDetailViewModel = viewModel(key = "place-$placeId") {
        PlaceDetailViewModel(placeId, session.uid, session.isGuest)
    }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(PlaceTab.OVERVIEW) }
    var sort by rememberSaveable { mutableStateOf(ExperienceSort.NEWEST) }
    LaunchedEffect(placeId) { Analytics.log(AnalyticsEvent.PLACE_OPEN, mapOf("place_id" to placeId)) }
    LaunchedEffect(placeId) { vm.reloadExperiences() }
    LaunchedEffect(placeId) { vm.refreshSaved() }
    LaunchedEffect(tab) { if (tab == PlaceTab.ACTIVITY) vm.loadEvents() }

    val blocked by BlockList.ids.collectAsStateWithLifecycle()
    val place = ui.place
    // LazyColumn (U-10): only the experience cards near the screen are composed, so a place with many posts and videos
    // no longer builds everything at once. The other tabs are short and stay as one item.
    RefreshBox(loading = ui.loading || ui.expLoading || ui.eventsLoading, onRefresh = { vm.load(); vm.reloadExperiences(); if (ui.eventsLoaded) vm.retryEvents() }, modifier = modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize()) {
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
                    item(key = "header") { PlaceHeader(place, ui, onBack = onBack, onToggleSaved = vm::toggleSaved) }
                    ui.error?.let { err ->
                        item(key = "error") { Text(stringResource(err), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) }
                    }
                    item(key = "tabs") {
                        TabRow(selectedTabIndex = tab.ordinal) {
                            PlaceTab.entries.forEach { t ->
                                Tab(
                                    selected = tab == t, onClick = { tab = t }, modifier = Modifier.heightIn(min = 48.dp),
                                    text = { Text(stringResource(t.label), maxLines = 1, fontWeight = FontWeight.Bold) },
                                )
                            }
                        }
                    }
                    when (tab) {
                        PlaceTab.POSTS -> postsItems(
                            ui = ui, session = session, blocked = blocked, onComments = onOpenComments, onAdd = { tab = PlaceTab.RATINGS },
                            onMore = vm::loadMoreExperiences, onRetry = vm::reloadExperiences, sort = sort, onSort = { sort = it },
                        )
                        else -> item(key = "tab-${tab.name}") {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                when (tab) {
                                    PlaceTab.OVERVIEW -> OverviewTab(place, context)
                                    PlaceTab.ACTIVITY -> ActivityTab(ui, onOpenEvent, vm::retryEvents)
                                    PlaceTab.RATINGS -> RatingsTab(place, ui, session, onWriteExperience, onOpenRatings, vm::onExperienceSent)
                                    PlaceTab.POSTS -> Unit
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Cover + overlapping round logo + name, status line and rating; then category / tag pills and the save control. Official images only. */
@Composable
private fun PlaceHeader(place: Place, ui: PlaceDetailUi, onBack: () -> Unit, onToggleSaved: () -> Unit) {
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (place.ratingCount > 0) Stars(place.ratingAvg.roundToInt().coerceIn(0, 5), size = 14)
                Text(ratingText(place), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Spacer(Modifier.height(28.dp))

    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ui.categoryName.isNotBlank()) InfoPill(ui.categoryName)
            placePriceLabelRes(place.priceLevel)?.let { InfoPill(stringResource(it)) }
            place.tags.forEach { InfoPill(stringResource(R.string.place_tag_fmt, it)) }
        }
        val count = shownSaveCount(place.saveCount, ui.savedWhenLoaded, ui.saved).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        Row(
            Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(onClick = onToggleSaved).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                if (ui.saved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                contentDescription = stringResource(if (ui.saved) R.string.btn_unsave_place else R.string.btn_save_place),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(stringResource(R.string.place_save_count, count), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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
private fun ContactRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, hint: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick),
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
private fun OverviewTab(place: Place, context: android.content.Context) {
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

// ------------------------------------------------------------------ النشاط

/** Upcoming published events at this place, then photos from visitors' approved experiences (never mixed with the official ones). */
@Composable
private fun ActivityTab(ui: PlaceDetailUi, onOpenEvent: (String) -> Unit, onRetryEvents: () -> Unit) {
    Text(stringResource(R.string.place_events_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    when {
        ui.eventsLoading || (!ui.eventsLoaded && !ui.eventsError) ->
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        ui.eventsError -> {
            LoadErrorText("place.events")
            Button(onClick = onRetryEvents, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.retry)) }
        }
        ui.events.isEmpty() -> Text(stringResource(R.string.place_events_none), style = MaterialTheme.typography.bodySmall)
        else -> ui.events.forEach { event -> EventCard(event, ui.zone, onClick = { onOpenEvent(event.id) }) }
    }

    val blocked by BlockList.ids.collectAsStateWithLifecycle()
    val photos = visitorPhotos(ui.experiences, blocked)
    Text(stringResource(R.string.photos_visitors), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    Text(stringResource(R.string.photos_visitors_note), style = MaterialTheme.typography.bodySmall)
    if (photos.isEmpty()) Text(stringResource(R.string.photos_visitors_empty), style = MaterialTheme.typography.bodySmall)
    else PhotoStrip(photos, null)
}

// ------------------------------------------------------------------ المنشورات

/** Approved experiences of this place (text, photos, video, likes, comments), newest first, without blocked authors. */
private fun LazyListScope.postsItems(
    ui: PlaceDetailUi, session: AuthState.SignedIn, blocked: Set<String>, onComments: (String) -> Unit, onAdd: () -> Unit,
    onMore: () -> Unit, onRetry: () -> Unit, sort: ExperienceSort, onSort: (ExperienceSort) -> Unit,
) {
    val rowPadding = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
    if (!session.isGuest && ui.mine == null) {
        item(key = "posts-add") {
            OutlinedButton(onClick = onAdd, modifier = rowPadding.heightIn(min = 48.dp)) { Text(stringResource(R.string.exp_write)) }
        }
    }
    // Batch 6: ordering of the experiences already loaded (newest / top rated / most helpful).
    item(key = "posts-sort") {
        Row(rowPadding, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ExperienceSort.entries.forEach { s ->
                androidx.compose.material3.FilterChip(
                    selected = sort == s, onClick = { onSort(s) },
                    label = { Text(stringResource(when (s) { ExperienceSort.NEWEST -> R.string.sort_newest; ExperienceSort.TOP_RATED -> R.string.sort_top; ExperienceSort.HELPFUL -> R.string.sort_helpful })) },
                )
            }
        }
    }
    items(sortExperiences(ui.experiences.filter { it.userId !in blocked }, sort), key = { "exp-" + it.id }) { e ->
        Box(rowPadding) { ExperienceCard(e, session, onComments = { onComments(e.id) }) }
    }
    item(key = "posts-footer") {
        Column(rowPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                ui.expLoading -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator() }
                ui.expError -> {
                    LoadErrorText("place.experiences")
                    Button(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.retry)) }
                }
                ui.experiences.isEmpty() -> Text(stringResource(R.string.posts_empty), style = MaterialTheme.typography.bodySmall)
                !ui.expEnd -> OutlinedButton(onClick = onMore, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.load_more)) }
            }
        }
    }
}

// ------------------------------------------------------------------ التقييمات

/**
 * Inline composer (design: "ما تقييمك لهذا المكان؟") when the user has no experience yet; otherwise the status of their own
 * (with edit). Below: the average and star distribution from `places` (computed server-side from approved experiences only).
 */
@Composable
private fun RatingsTab(
    place: Place, ui: PlaceDetailUi, session: AuthState.SignedIn, onEdit: () -> Unit, onOpenRatings: () -> Unit, onSent: () -> Unit,
) {
    val mine = ui.mine
    when {
        session.isGuest -> Text(stringResource(R.string.exp_guest_cant_write), style = MaterialTheme.typography.bodySmall)
        mine != null -> Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.rate_my_title), style = MaterialTheme.typography.titleSmall)
                Stars(mine.rating, size = 20)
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
                OutlinedButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.exp_edit)) }
            }
        }
        ui.justSent -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else -> RatingComposer(place.id, session, onSent)
    }

    Text(stringResource(R.string.rate_all_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    Histogram(place, selected = null, onSelect = { onOpenRatings() })
    Text(stringResource(R.string.reviews_approved_note), style = MaterialTheme.typography.bodySmall)
    if (place.ratingCount > 0) {
        OutlinedButton(onClick = onOpenRatings, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.btn_see_ratings)) }
    }
}

@Composable
private fun RatingComposer(placeId: String, session: AuthState.SignedIn, onSent: () -> Unit) {
    val context = LocalContext.current
    val vm: ExperienceFormViewModel = viewModel(key = "compose-$placeId") { ExperienceFormViewModel(placeId, session.uid, drafts = ExperienceDrafts(context.applicationContext)) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    var mediaDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.refreshIfStale(); vm.watchUploads(context) }
    LaunchedEffect(ui.done) { if (ui.done) { vm.consumeDone(); onSent() } }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_EXPERIENCE_PHOTOS)) { vm.addPhotos(it) }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { vm.addVideo(context, it) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.rate_question), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        DraftNotice(ui.draftRestored, onDiscard = vm::discardDraft)
        Stars(ui.rating, size = 36, onChange = vm::setRating, tint = MaterialTheme.colorScheme.primary)
        TagChips(selected = ui.tags, onToggle = vm::toggleTag)
        OutlinedTextField(
            value = ui.text, onValueChange = vm::setText, modifier = Modifier.fillMaxWidth(), minLines = 3,
            shape = RoundedCornerShape(18.dp), placeholder = { Text(stringResource(R.string.rate_text_hint)) },
            supportingText = { Text("${ui.text.length}/$MAX_EXPERIENCE_TEXT") },
        )

        if (ui.newPhotos.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ui.newPhotos) { uri -> PhotoThumb(uri) { vm.removeNew(uri) } }
            }
        }
        ui.newVideos.forEach { uri ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.exp_video_ready), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { vm.removeNewVideo(uri) }, enabled = !ui.saving, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.exp_video_remove))
                }
            }
        }
        OutlinedButton(
            // Video paused (VIDEO_ENABLED): the button goes straight to the photo picker instead of the photo-or-video dialog.
            onClick = { if (VIDEO_ENABLED) mediaDialog = true else photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            enabled = !ui.saving && (ui.photoCount < MAX_EXPERIENCE_PHOTOS || (VIDEO_ENABLED && ui.videoCount < MAX_EXPERIENCE_VIDEOS)),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text(stringResource(if (VIDEO_ENABLED) R.string.rate_add_media else R.string.exp_add_photos)) }
        if (VIDEO_ENABLED && (ui.photoCount > 0 || ui.videoCount > 0)) {
            Text(stringResource(R.string.rate_media_count, ui.photoCount, ui.videoCount), style = MaterialTheme.typography.bodySmall)
        } else if (!VIDEO_ENABLED && ui.photoCount > 0) {
            Text(stringResource(R.string.exp_photos, ui.photoCount, MAX_EXPERIENCE_PHOTOS), style = MaterialTheme.typography.bodySmall)
        }

        ui.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        if (ui.uploading) {
            val pct = ui.uploadPercent
            if (pct != null) androidx.compose.material3.LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
            Text(
                if (pct != null) stringResource(R.string.exp_upload_percent, pct) else stringResource(R.string.exp_upload_running),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        else if (ui.uploadFailed) Text(stringResource(R.string.exp_upload_failed), color = MaterialTheme.colorScheme.error)
        if (ui.rating == 0) Text(stringResource(R.string.rate_pick_stars), style = MaterialTheme.typography.bodySmall)
        Button(onClick = { vm.submit(context) }, enabled = ui.canSubmit, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            if (ui.saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.exp_submit))
        }
        Text(stringResource(R.string.exp_review_notice), style = MaterialTheme.typography.bodySmall)
    }

    if (mediaDialog) {
        AlertDialog(
            onDismissRequest = { mediaDialog = false },
            title = { Text(stringResource(R.string.rate_media_dialog_title)) },
            text = { Text(stringResource(R.string.exp_video_note)) },
            confirmButton = {
                TextButton(
                    enabled = ui.photoCount < MAX_EXPERIENCE_PHOTOS,
                    onClick = { mediaDialog = false; photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                ) { Text(stringResource(R.string.exp_add_photos)) }
            },
            dismissButton = {
                TextButton(
                    enabled = ui.videoCount < MAX_EXPERIENCE_VIDEOS,
                    onClick = { mediaDialog = false; videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                ) { Text(stringResource(R.string.exp_add_video)) }
            },
        )
    }
}

@Composable
fun ExperienceCard(
    e: app.jarrabt.data.Experience, session: AuthState.SignedIn, onComments: () -> Unit, onOpenPlace: (() -> Unit)? = null,
) {
    androidx.compose.material3.Card(Modifier.fillMaxWidth()) {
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
    val like: LikeViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "like-${e.id}") {
        LikeViewModel(e.id, session.uid, session.isGuest)
    }
    val l by like.ui.collectAsStateWithLifecycle()
    val helpful: HelpfulViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "helpful-${e.id}") {
        HelpfulViewModel(e.id, session.uid, session.isGuest)
    }
    val h by helpful.ui.collectAsStateWithLifecycle()
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        val likeCount = shownLikeCount(e.likeCount, l.delta, l.baseCount)
        val likeLabel = stringResource(R.string.a11y_like_count, likeCount.toInt())
        val likeState = stringResource(if (l.liked) R.string.a11y_liked else R.string.a11y_not_liked)
        TextButton(onClick = { like.toggle(e.likeCount) }, modifier = Modifier.semantics { contentDescription = likeLabel; stateDescription = likeState }) {
            androidx.compose.material3.Icon(if (l.liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, contentDescription = null, modifier = Modifier.size(18.dp))
            androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
            Text("$likeCount")
        }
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
    l.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    h.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}
