package app.jarrabt.user

import app.jarrabt.core.designsystem.IconLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import app.jarrabt.core.designsystem.jarrabtGradient
import app.jarrabt.data.Place
import kotlin.math.roundToInt
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.foundation.layout.size
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.auth.AuthState
import coil3.compose.AsyncImage

private enum class PlaceTab(@androidx.annotation.StringRes val label: Int) {
    OVERVIEW(R.string.tab_overview), PHOTOS(R.string.tab_photos), EXPERIENCES(R.string.tab_experiences), REVIEWS(R.string.tab_reviews),
}

@Composable
fun PlaceDetailScreen(
    placeId: String, session: AuthState.SignedIn, onBack: () -> Unit, onWriteExperience: () -> Unit,
    onOpenComments: (String) -> Unit, onOpenRatings: () -> Unit,
) {
    val vm: PlaceDetailViewModel = viewModel(key = "place-$placeId") {
        PlaceDetailViewModel(placeId, session.uid, session.isGuest)
    }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(PlaceTab.OVERVIEW) }
    androidx.compose.runtime.LaunchedEffect(placeId) { vm.reloadExperiences() }

    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState())) {
        val place = ui.place
        when {
            ui.loading -> Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton(onClick = onBack, modifier = Modifier.align(Alignment.Start)) { Text(stringResource(R.string.btn_back)) }
                CircularProgressIndicator()
            }
            place == null -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = onBack) { Text(stringResource(R.string.btn_back)) }
                Text(stringResource(ui.error ?: R.string.place_not_found), color = MaterialTheme.colorScheme.error)
                Button(onClick = vm::load) { Text(stringResource(R.string.retry)) }
            }
            else -> {
                PlaceHeader(place, ui, onBack = onBack, onToggleSaved = vm::toggleSaved)
                ui.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) }
                TabRow(selectedTabIndex = tab.ordinal) {
                    PlaceTab.entries.forEach { t ->
                        Tab(selected = tab == t, onClick = { tab = t }, text = { Text(stringResource(t.label), maxLines = 1) })
                    }
                }
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (tab) {
                        PlaceTab.OVERVIEW -> OverviewTab(place, context)
                        PlaceTab.PHOTOS -> PhotosTab(place, ui)
                        PlaceTab.EXPERIENCES ->
                            ExperiencesSection(ui, session, onOpenComments, onWriteExperience, vm::loadMoreExperiences, vm::reloadExperiences)
                        PlaceTab.REVIEWS -> ReviewsTab(place, onOpenRatings)
                    }
                }
            }
        }
    }
}

/** Cover image + overlapping logo + name / category / rating. Both images are the official ones set by staff. */
@Composable
private fun PlaceHeader(place: Place, ui: PlaceDetailUi, onBack: () -> Unit, onToggleSaved: () -> Unit) {
    val cover = place.coverUrl.ifBlank { place.photos.firstOrNull().orEmpty() }
    Box(Modifier.fillMaxWidth().height(200.dp)) {
        if (cover.isNotBlank()) {
            AsyncImage(model = cover, contentDescription = place.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize().jarrabtGradient())
        }
        FilledTonalIconButton(onClick = onBack, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.btn_back))
        }
        FilledTonalIconButton(onClick = onToggleSaved, modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
            Icon(
                if (ui.saved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                contentDescription = stringResource(if (ui.saved) R.string.btn_unsave_place else R.string.btn_save_place),
            )
        }
        // Logo straddles the bottom edge of the cover (offset leaves the box; the row below reserves the space).
        Box(
            Modifier.align(Alignment.BottomStart).padding(start = 16.dp).offset(y = 40.dp).size(88.dp)
                .clip(CircleShape).background(MaterialTheme.colorScheme.surface).padding(3.dp).clip(CircleShape)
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
        Spacer(Modifier.width(100.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(place.name, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            if (ui.categoryName.isNotBlank()) Text(ui.categoryName, style = MaterialTheme.typography.bodyMedium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (place.ratingCount > 0) Stars(place.ratingAvg.roundToInt().coerceIn(0, 5), size = 16)
                Text(ratingText(place), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    Spacer(Modifier.height(32.dp))
}

@Composable
private fun OverviewTab(place: Place, context: android.content.Context) {
    if (place.description.isNotBlank()) Text(place.description)
    if (place.address.isNotBlank()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(place.address)
        }
    }
    if (place.workingHours.isNotBlank()) {
        Text(stringResource(R.string.place_hours_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(place.workingHours)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = {
            val uri = Uri.parse("geo:${place.lat},${place.lng}?q=${place.lat},${place.lng}(${Uri.encode(place.name)})")
            try { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            catch (e: ActivityNotFoundException) {
                Toast.makeText(context, R.string.err_no_map_app, Toast.LENGTH_SHORT).show()
            }
        }) { IconLabel(Icons.Filled.Directions, stringResource(R.string.btn_open_maps)) }
        if (place.phone.isNotBlank()) {
            OutlinedButton(onClick = {
                try { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${place.phone}"))) }
                catch (e: ActivityNotFoundException) { /* no dialer */ }
            }) { IconLabel(Icons.Outlined.Call, stringResource(R.string.btn_call)) }
        }
    }
}

/** Two clearly labelled groups: official photos (staff) and photos from visitors' approved experiences. */
@Composable
private fun PhotosTab(place: Place, ui: PlaceDetailUi) {
    Text(stringResource(R.string.photos_official), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    if (place.photos.isEmpty()) Text(stringResource(R.string.photos_official_empty), style = MaterialTheme.typography.bodySmall)
    else PhotoStrip(place.photos, place.name)

    val blocked by BlockList.ids.collectAsStateWithLifecycle()
    val visitorPhotos = ui.experiences.filter { it.userId !in blocked }.flatMap { it.photos }
    Text(stringResource(R.string.photos_visitors), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    Text(stringResource(R.string.photos_visitors_note), style = MaterialTheme.typography.bodySmall)
    if (visitorPhotos.isEmpty()) Text(stringResource(R.string.photos_visitors_empty), style = MaterialTheme.typography.bodySmall)
    else PhotoStrip(visitorPhotos, null)
}

@Composable
private fun PhotoStrip(urls: List<String>, description: String?) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(urls) { url ->
            AsyncImage(
                model = url, contentDescription = description, contentScale = ContentScale.Crop,
                modifier = Modifier.width(220.dp).height(160.dp).clip(MaterialTheme.shapes.medium),
            )
        }
    }
}

/** The average and distribution come from `places` (computed server-side from approved experiences only). */
@Composable
private fun ReviewsTab(place: Place, onOpenRatings: () -> Unit) {
    Histogram(place, selected = null, onSelect = { onOpenRatings() })
    Text(stringResource(R.string.reviews_approved_note), style = MaterialTheme.typography.bodySmall)
    if (place.ratingCount > 0) {
        OutlinedButton(onClick = onOpenRatings, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.btn_see_ratings)) }
    }
}

@Composable
private fun ExperiencesSection(
    ui: PlaceDetailUi, session: AuthState.SignedIn, onComments: (String) -> Unit, onWrite: () -> Unit, onMore: () -> Unit, onRetry: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.exp_section_title), style = MaterialTheme.typography.titleLarge)

        val mine = ui.mine
        when {
            session.isGuest -> Text(stringResource(R.string.exp_guest_cant_write), style = MaterialTheme.typography.bodySmall)
            mine == null -> Button(onClick = onWrite, modifier = Modifier.fillMaxWidth()) { IconLabel(Icons.Filled.Add, stringResource(R.string.exp_write)) }
            else -> androidx.compose.material3.Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.exp_mine), style = MaterialTheme.typography.titleSmall)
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
                    OutlinedButton(onClick = onWrite) { Text(stringResource(R.string.exp_edit)) }
                }
            }
        }

        val blocked by BlockList.ids.collectAsStateWithLifecycle()
        ui.experiences.filter { it.userId !in blocked }.forEach { e -> ExperienceCard(e, session, onComments = { onComments(e.id) }) }
        when {
            ui.expLoading -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator() }
            ui.expError -> {
                Text(stringResource(R.string.err_load), color = MaterialTheme.colorScheme.error)
                Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            }
            ui.experiences.isEmpty() -> Text(stringResource(R.string.exp_empty), style = MaterialTheme.typography.bodySmall)
            !ui.expEnd -> OutlinedButton(onClick = onMore) { Text(stringResource(R.string.load_more)) }
        }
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
                Text(e.userName, style = MaterialTheme.typography.titleSmall)
                Stars(e.rating, size = 16)
            }
            if (e.visitDateMillis > 0) Text(formatDate(e.visitDateMillis), style = MaterialTheme.typography.bodySmall)
            if (e.text.isNotBlank()) Text(e.text)
            if (e.photos.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(e.photos) { url ->
                        AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.width(120.dp).height(120.dp))
                    }
                }
            }
            e.videos.forEach { url ->
                app.jarrabt.core.designsystem.InlineVideo(url, stringResource(R.string.video_play), stringResource(R.string.video_error))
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
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = like::toggle) {
            androidx.compose.material3.Icon(if (l.liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, contentDescription = null, modifier = Modifier.size(18.dp))
            androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
            Text("${(e.likeCount + l.delta).coerceAtLeast(0)}")
        }
        TextButton(onClick = onComments) { Text(stringResource(R.string.comments_count, e.commentCount.toInt())) }
        SafetyMenu("experience", e.id, e.userId, session)
    }
    l.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}
