package app.jarrabt.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.auth.AuthState
import app.jarrabt.core.designsystem.jarrabtGradient
import app.jarrabt.data.EVENT_REPORT_REASONS
import app.jarrabt.data.Event
import app.jarrabt.data.Experience
import androidx.compose.material3.Card
import androidx.compose.ui.text.style.TextOverflow
import app.jarrabt.data.ShareKind
import app.jarrabt.data.formatEventRange
import app.jarrabt.data.shownInterestedCount
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import java.util.Locale
import java.util.TimeZone

/** Event details: cover, title, when, where, optional link to the place, description, and a report action. */
@Composable
fun EventDetailScreen(
    eventId: String, session: AuthState.SignedIn, onBack: () -> Unit, onOpenPlace: (String) -> Unit,
    onShareExperience: (placeId: String, eventId: String, title: String) -> Unit = { _, _, _ -> },
) {
    val vm: EventDetailViewModel = viewModel(key = "event-$eventId-${session.uid}") { EventDetailViewModel(eventId, if (session.isGuest) "" else session.uid) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val event = ui.event
    LaunchedEffect(Unit) { vm.refreshSaved() }

    RefreshBox(loading = ui.loading, onRefresh = vm::load, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onBack) { Text(stringResource(R.string.btn_back)) }
                // Events have no user author: reporting only (no blocking), with event-specific reasons. Hidden for guests.
                if (event != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ShareButton(ShareKind.EVENT, event.id, event.title, event.placeName.ifBlank { event.locationText })
                        SafetyMenu(
                            targetType = "event", targetId = event.id, authorId = "", session = session,
                            reasons = EVENT_REPORT_REASONS, canBlock = false,
                        )
                    }
                }
            }
            when {
                ui.loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                ui.failed -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LoadErrorText("event.load")
                    Button(onClick = vm::load) { Text(stringResource(R.string.retry)) }
                }
                event == null -> Text(stringResource(R.string.event_unavailable), modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
                else -> EventBody(
                    event, ui.zone, onOpenPlace, saved = ui.saved, canSave = !session.isGuest, busy = ui.savingBusy, saveFailed = ui.saveFailed, onToggleSaved = vm::toggleSaved,
                    interested = ui.interested, interestedCount = shownInterestedCount(event.interestedCount, ui.interestedAtLoad, ui.interested),
                    interestBusy = ui.interestBusy, interestFailed = ui.interestFailed, onToggleInterested = vm::toggleInterested,
                    attendees = ui.attendeeExperiences, canShareExperience = !session.isGuest,
                    onShareExperience = { onShareExperience(event.placeId, event.id, event.title) },
                )
            }
        }
    }
}

@Composable
private fun EventBody(
    event: Event, zone: TimeZone, onOpenPlace: (String) -> Unit,
    saved: Boolean, canSave: Boolean, busy: Boolean, saveFailed: Boolean, onToggleSaved: () -> Unit,
    interested: Boolean, interestedCount: Int, interestBusy: Boolean, interestFailed: Boolean, onToggleInterested: () -> Unit,
    attendees: List<Experience>, canShareExperience: Boolean, onShareExperience: () -> Unit,
) {
    val context = LocalContext.current
    val whenText = remember(event.startsAtMillis, event.endsAtMillis, zone) {
        formatEventRange(event.startsAtMillis, event.endsAtMillis, zone, Locale.getDefault())
    }
    if (event.coverUrl.isNotBlank()) {
        AsyncImage(
            model = event.coverUrl, contentDescription = event.title, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(9f / 5f),
        )
    } else {
        Box(Modifier.fillMaxWidth().aspectRatio(9f / 5f).jarrabtGradient(), contentAlignment = Alignment.Center) {
            Text(event.title.take(1), style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(event.title, style = MaterialTheme.typography.headlineSmall)
        Text(whenText, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            stringResource(R.string.event_location, event.locationText),
            style = MaterialTheme.typography.bodyLarge,
        )
        if (interestedCount > 0) Text(pluralStringResource(R.plurals.event_interested_count, interestedCount, interestedCount), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (canSave) {
            if (interested) OutlinedButton(onClick = onToggleInterested, enabled = !interestBusy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.event_not_interested))
            } else Button(onClick = onToggleInterested, enabled = !interestBusy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.event_interested))
            }
            if (interestFailed) Text(stringResource(R.string.err_action), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            // Saved events are listed under المفضلة ← فعاليات.
            if (saved) OutlinedButton(onClick = onToggleSaved, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.event_unsave))
            } else Button(onClick = onToggleSaved, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.event_save))
            }
            if (saveFailed) Text(stringResource(R.string.err_action), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        // Opens the calendar's own "new event" screen (no permission needed); the person confirms there.
        OutlinedButton(onClick = { addEventToCalendar(context, event) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.event_add_calendar))
        }
        if (event.placeId.isBlank() && eventMapSearchUri(event) != null) {
            OutlinedButton(onClick = { openEventLocation(context, event) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.event_open_map))
            }
        }
        if (event.placeId.isNotBlank()) {
            OutlinedButton(onClick = { onOpenPlace(event.placeId) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.event_view_place, event.placeName.ifBlank { event.locationText }))
            }
        }
        if (event.description.isNotBlank()) {
            Text(event.description, style = MaterialTheme.typography.bodyMedium)
        }
        // T28-5: attendee experiences. Only for an event at a listed place that has already started (the rules require both).
        val started = event.startsAtMillis <= System.currentTimeMillis()
        if (event.placeId.isNotBlank() && (attendees.isNotEmpty() || (started && canShareExperience))) {
            Text(stringResource(R.string.event_attendees_title), style = MaterialTheme.typography.titleMedium)
            attendees.forEach { e -> AttendeeExperience(e) }
            if (started && canShareExperience) {
                OutlinedButton(onClick = onShareExperience, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.event_share_experience))
                }
            }
        }
    }
}

@Composable
private fun AttendeeExperience(e: Experience) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(e.userName, style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.event_attendee_rating, e.rating), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            if (e.text.isNotBlank()) Text(e.text, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
    }
}
