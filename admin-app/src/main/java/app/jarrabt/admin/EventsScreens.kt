package app.jarrabt.admin

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.jarrabt.data.EVENT_CANCELLED
import app.jarrabt.data.EVENT_PUBLISHED
import app.jarrabt.data.EVENT_SCHEDULED
import app.jarrabt.data.EVENT_STATUSES
import app.jarrabt.data.Event
import app.jarrabt.data.EventDraft
import app.jarrabt.data.Place
import app.jarrabt.data.combineDateAndTime
import app.jarrabt.data.formatEventRange
import app.jarrabt.data.formatEventStart
import app.jarrabt.data.utcMidnightOfLocalDate
import app.jarrabt.data.zoneForCity
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

@Composable
private fun EventStatusLine(ui: EventsUi) {
    if (ui.busy || ui.loading) CircularProgressIndicator(Modifier.padding(4.dp))
    ui.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
    ui.info?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.primary) }
}

@Composable
private fun eventStatusLabel(s: String): String = stringResource(
    when (s) { EVENT_PUBLISHED -> R.string.ev_status_published; EVENT_SCHEDULED -> R.string.ev_status_scheduled; EVENT_CANCELLED -> R.string.ev_status_cancelled; else -> R.string.ev_status_draft },
)

// ---------------------------------------------------------------- list

@Composable
fun EventsTab(ui: EventsUi, onAdd: () -> Unit, onEdit: (Event) -> Unit, onRetry: () -> Unit) {
    val cityNames = ui.cities.associate { it.id to it.name }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAdd, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.btn_add_event)) }
                EventStatusLine(ui)
                if (ui.error == R.string.err_load) OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            }
        }
        if (ui.events.isEmpty() && !ui.loading && ui.error == null) item { Text(stringResource(R.string.empty_list)) }
        items(ui.events, key = { it.id }) { e ->
            Card(Modifier.fillMaxWidth().clickable { onEdit(e) }) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(e.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        formatEventRange(e.startsAtMillis, e.endsAtMillis, zoneForCity(ui.cities, e.cityId), Locale.getDefault()),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        stringResource(R.string.place_meta, cityNames[e.cityId].orEmpty(), eventStatusLabel(e.status)),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- form

@Composable
fun EventFormScreen(
    ui: EventsUi,
    initial: Event?,
    onSave: (EventDraft, Uri?) -> Unit,
    onDelete: (Event) -> Unit,
    onClose: () -> Unit,
) {
    var title by rememberSaveable { mutableStateOf(initial?.title.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(initial?.description.orEmpty()) }
    var location by rememberSaveable { mutableStateOf(initial?.locationText.orEmpty()) }
    var cityId by rememberSaveable { mutableStateOf(initial?.cityId.orEmpty()) }
    var placeId by rememberSaveable { mutableStateOf(initial?.placeId.orEmpty()) }
    var placeName by rememberSaveable { mutableStateOf(initial?.placeName.orEmpty()) }
    var startsAt by rememberSaveable { mutableStateOf<Long?>(initial?.startsAtMillis) }
    var endsAt by rememberSaveable { mutableStateOf<Long?>(initial?.endsAtMillis) }
    var status by rememberSaveable { mutableStateOf(initial?.status ?: EVENT_PUBLISHED) }
    var featured by rememberSaveable { mutableStateOf(initial?.featured ?: false) }
    var publishAt by rememberSaveable { mutableStateOf<Long?>(initial?.publishAtMillis) }
    var coverUrl by remember { mutableStateOf(initial?.coverUrl.orEmpty()) }
    var newCover by remember { mutableStateOf<Uri?>(null) }
    var cropSrc by remember { mutableStateOf<Uri?>(null) }
    var placePicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) cropSrc = uri }
    cropSrc?.let { src ->
        ImageCropDialog(
            uri = src, preset = CropPreset.COVER, title = stringResource(R.string.crop_cover_title),
            onDone = { newCover = it; cropSrc = null },
            onCancel = { cropSrc = null },
        )
    }

    if (placePicker) {
        PlacePickDialog(
            places = ui.places,
            onPick = { p ->
                placeId = p?.id.orEmpty(); placeName = p?.name.orEmpty()
                if (p != null && location.isBlank()) location = p.address.ifBlank { p.name }
                if (p != null && cityId.isBlank()) cityId = p.cityId
                placePicker = false
            },
            onDismiss = { placePicker = false },
        )
    }
    if (confirmDelete && initial != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.btn_delete)) },
            text = { Text(stringResource(R.string.ev_delete_confirm)) },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete(initial) }) { Text(stringResource(R.string.btn_delete)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(onClick = onClose) { Text(stringResource(R.string.btn_back)) }
        Text(
            stringResource(if (initial == null) R.string.ev_form_title_new else R.string.ev_form_title_edit),
            style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary,
        )

        OutlinedTextField(title, { title = it }, label = { Text(stringResource(R.string.ev_f_title)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(description, { description = it }, label = { Text(stringResource(R.string.f_description)) }, minLines = 3, modifier = Modifier.fillMaxWidth())

        // T30: times are the wall-clock times of the event's city, not of this phone.
        val zone = zoneForCity(ui.cities, cityId)
        DateTimeField(label = stringResource(R.string.ev_f_start), millis = startsAt, clearable = false, zone = zone, onChange = { startsAt = it })
        DateTimeField(label = stringResource(R.string.ev_f_end), millis = endsAt, clearable = true, zone = zone, onChange = { endsAt = it })
        Text(stringResource(R.string.ev_zone_note, zone.id), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Text(stringResource(R.string.f_city))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ui.cities.filter { it.active || it.id == cityId }.forEach { c ->
                FilterChip(selected = cityId == c.id, onClick = { cityId = c.id }, label = { Text(c.name) })
            }
        }

        OutlinedTextField(location, { location = it }, label = { Text(stringResource(R.string.ev_f_location)) }, minLines = 1, maxLines = 3, modifier = Modifier.fillMaxWidth())
        Text(stringResource(R.string.ev_f_place))
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { placePicker = true }) {
                Text(placeName.ifBlank { stringResource(R.string.ev_no_place) })
            }
            if (placeId.isNotBlank()) TextButton(onClick = { placeId = ""; placeName = "" }) { Text(stringResource(R.string.btn_remove)) }
        }

        Text(stringResource(R.string.f_status))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EVENT_STATUSES.forEach { s ->
                FilterChip(selected = status == s, onClick = { status = s }, label = { Text(eventStatusLabel(s)) })
            }
        }
        if (status == EVENT_SCHEDULED) {
            DateTimeField(label = stringResource(R.string.ev_f_publish_at), millis = publishAt, clearable = false, zone = zone, onChange = { publishAt = it })
        }
        Text(stringResource(R.string.ev_status_hint), style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.material3.Switch(checked = featured, onCheckedChange = { featured = it })
            Text(stringResource(R.string.ev_f_featured))
        }

        OfficialImageRow(
            label = stringResource(R.string.f_cover), shown = newCover?.toString() ?: coverUrl.ifBlank { null },
            preset = CropPreset.COVER,
            onPick = { coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onRemove = { newCover = null; coverUrl = "" },
        )

        EventStatusLine(ui)
        Button(
            enabled = !ui.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            onClick = {
                onSave(
                    EventDraft(
                        id = initial?.id, title = title, description = description, cityId = cityId,
                        placeId = placeId, placeName = placeName, locationText = location,
                        startsAtMillis = startsAt, endsAtMillis = endsAt, coverUrl = coverUrl, status = status,
                        featured = featured, publishAtMillis = publishAt,
                    ),
                    newCover,
                )
            },
        ) { Text(stringResource(R.string.btn_save)) }
        if (initial != null) {
            OutlinedButton(
                enabled = !ui.busy, onClick = { confirmDelete = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.btn_delete), color = MaterialTheme.colorScheme.error) }
        }
    }
}

// ---------------------------------------------------------------- pickers

/** Date, then time. The Material date picker returns UTC midnight; the helpers in EventTime.kt map it to the local instant. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateTimeField(label: String, millis: Long?, clearable: Boolean, zone: TimeZone, onChange: (Long?) -> Unit) {
    var step by remember { mutableStateOf(0) } // 0 closed, 1 date, 2 time
    var pickedDate by remember { mutableStateOf<Long?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label)
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { step = 1 }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (millis == null) stringResource(R.string.ev_pick_datetime) else formatEventStart(millis, zone, Locale.getDefault()))
            }
            if (clearable && millis != null) TextButton(onClick = { onChange(null) }) { Text(stringResource(R.string.btn_remove)) }
        }
    }

    if (step == 1) {
        val state = rememberDatePickerState(initialSelectedDateMillis = utcMidnightOfLocalDate(millis ?: System.currentTimeMillis(), zone))
        DatePickerDialog(
            onDismissRequest = { step = 0 },
            confirmButton = {
                TextButton(enabled = state.selectedDateMillis != null, onClick = { pickedDate = state.selectedDateMillis; step = 2 }) {
                    Text(stringResource(R.string.ev_next))
                }
            },
            dismissButton = { TextButton(onClick = { step = 0 }) { Text(stringResource(R.string.btn_cancel)) } },
        ) { DatePicker(state = state) }
    }
    if (step == 2) {
        val initial = Calendar.getInstance(zone).apply { timeInMillis = millis ?: System.currentTimeMillis() }
        val timeState = rememberTimePickerState(
            initialHour = initial.get(Calendar.HOUR_OF_DAY), initialMinute = initial.get(Calendar.MINUTE), is24Hour = false,
        )
        AlertDialog(
            onDismissRequest = { step = 0 },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { TimePicker(state = timeState) } },
            confirmButton = {
                TextButton(onClick = {
                    pickedDate?.let { onChange(combineDateAndTime(it, timeState.hour, timeState.minute, zone)) }
                    step = 0
                }) { Text(stringResource(R.string.ev_done)) }
            },
            dismissButton = { TextButton(onClick = { step = 0 }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}

/** Optional link to an active place: search by name, or pick "no place" for a free-text location only. */
@Composable
private fun PlacePickDialog(places: List<Place>, onPick: (Place?) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val shown = remember(query, places) {
        places.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }.take(50)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ev_place_pick_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(query, { query = it }, singleLine = true, label = { Text(stringResource(R.string.ev_place_search)) }, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    item { TextButton(onClick = { onPick(null) }) { Text(stringResource(R.string.ev_no_place)) } }
                    items(shown, key = { it.id }) { p -> TextButton(onClick = { onPick(p) }) { Text(p.name) } }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } },
    )
}
