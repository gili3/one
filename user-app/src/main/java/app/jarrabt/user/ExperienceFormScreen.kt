package app.jarrabt.user

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.filled.Close
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.auth.AuthState
import app.jarrabt.data.MAX_EXPERIENCE_PHOTOS
import app.jarrabt.data.MAX_EXPERIENCE_TEXT
import app.jarrabt.data.MAX_EXPERIENCE_VIDEOS
import app.jarrabt.data.VIDEO_ENABLED
import app.jarrabt.core.designsystem.InlineVideo
import app.jarrabt.core.designsystem.starTint
import coil3.compose.AsyncImage
import java.text.DateFormat
import java.util.Date

@Composable
fun Stars(
    rating: Int, size: Int = 28, onChange: ((Int) -> Unit)? = null,
    tint: androidx.compose.ui.graphics.Color = starTint(),
) {
    // TalkBack: read-only stars are one element ("rating 4 of 5"); editable stars are a radio group of five 48dp targets.
    val total = stringResource(R.string.a11y_rating_total, rating)
    val rowModifier = if (onChange == null) Modifier.clearAndSetSemantics { contentDescription = total } else Modifier.selectableGroup()
    Row(rowModifier) {
        (1..5).forEach { i ->
            val label = stringResource(R.string.a11y_star_n, i)
            androidx.compose.material3.Icon(
                if (i <= rating) Icons.Filled.Star else Icons.Outlined.StarBorder, contentDescription = null,
                tint = tint,
                modifier = if (onChange != null) {
                    Modifier
                        .minimumInteractiveComponentSize()
                        .semantics { contentDescription = label }
                        .selectable(selected = i == rating, role = Role.RadioButton, onClick = { onChange(i) })
                        .padding(horizontal = 2.dp).size(size.dp)
                } else Modifier.size(size.dp),
            )
        }
    }
}

fun formatDate(millis: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExperienceFormScreen(placeId: String, session: AuthState.SignedIn, onBack: () -> Unit, eventId: String = "", eventTitle: String = "") {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val vm: ExperienceFormViewModel = viewModel(key = "exp-form-$placeId-$eventId") { ExperienceFormViewModel(placeId, session.uid, eventId, eventTitle, drafts = ExperienceDrafts(appContext)) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    var showDate by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.refreshIfStale(); vm.watchUploads(context) }
    LaunchedEffect(ui.done) { if (ui.done) { vm.consumeDone(); onBack() } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_EXPERIENCE_PHOTOS)) { vm.addPhotos(it) }
    // T17: ask for the notification permission (Android 13+) the first time someone submits, so a failed upload can be reported.
    // The answer does not matter for the submit itself.
    // T17: asks for the notification permission once (Android 13+), then submits whatever the answer.
    val submitAfterNotificationAsk = rememberNotificationPermissionAsk { vm.submit(context) }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { vm.addVideo(context, it) }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = onBack, enabled = !ui.saving) { Text(stringResource(R.string.btn_back)) }
        if (ui.loading) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Column
        }
        val place = ui.place
        if (place == null) {
            Text(stringResource(ui.error ?: R.string.place_not_found), color = MaterialTheme.colorScheme.error)
            Button(onClick = vm::load) { Text(stringResource(R.string.retry)) }
            return@Column
        }

        Text(
            stringResource(if (ui.isEdit) R.string.exp_edit_title else R.string.exp_add_title),
            style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary,
        )
        Text(place.name, style = MaterialTheme.typography.titleMedium)
        DraftNotice(ui.draftRestored, onDiscard = vm::discardDraft)
        ui.rejectReason?.let {
            Text(stringResource(R.string.exp_reject_reason, it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }

        Text(stringResource(R.string.exp_rating))
        Stars(ui.rating, onChange = vm::setRating)
        TagChips(selected = ui.tags, onToggle = vm::toggleTag)

        OutlinedTextField(
            value = ui.text, onValueChange = vm::setText, modifier = Modifier.fillMaxWidth().height(160.dp),
            label = { Text(stringResource(R.string.exp_text_hint)) },
            supportingText = { Text("${ui.text.length}/$MAX_EXPERIENCE_TEXT") },
        )

        OutlinedButton(onClick = { showDate = true }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.exp_visit_date, formatDate(ui.visitDateMillis)))
        }

        Text(stringResource(R.string.exp_photos, ui.photoCount, MAX_EXPERIENCE_PHOTOS))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ui.keptPhotos) { url -> PhotoThumb(url) { vm.removeKept(url) } }
            items(ui.newPhotos) { uri -> PhotoThumb(uri) { vm.removeNew(uri) } }
        }
        OutlinedButton(
            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            enabled = ui.photoCount < MAX_EXPERIENCE_PHOTOS && !ui.saving,
        ) { Text(stringResource(R.string.exp_add_photos)) }
        if (ui.needsPhoto) Text(stringResource(R.string.exp_photo_required), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)

        // Video is paused (VIDEO_ENABLED): stored videos are kept untouched on save, just not shown.
        if (VIDEO_ENABLED) {
            Text(stringResource(R.string.exp_videos, ui.videoCount, MAX_EXPERIENCE_VIDEOS))
            ui.keptVideos.forEach { url -> VideoItem(url, ui.keptVideoThumbs.firstOrNull(), stringResource(R.string.exp_video_remove)) { vm.removeKeptVideo(url) } }
            ui.newVideos.forEach { uri ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.exp_video_ready), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { vm.removeNewVideo(uri) }, enabled = !ui.saving) { Text(stringResource(R.string.exp_video_remove)) }
                }
            }
            OutlinedButton(
                onClick = { videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                enabled = ui.videoCount < MAX_EXPERIENCE_VIDEOS && !ui.saving,
            ) { Text(stringResource(R.string.exp_add_video)) }
            Text(stringResource(R.string.exp_video_note), style = MaterialTheme.typography.bodySmall)
        }

        Text(stringResource(R.string.exp_review_notice), style = MaterialTheme.typography.bodySmall)
        ui.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        if (ui.uploading) {
            // The upload runs in the background (it survives leaving the screen), but its stage is shown here until it ends.
            val pct = ui.uploadPercent
            if (pct != null) androidx.compose.material3.LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
            else androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
            if (pct != null && ui.uploadAttempt == 0) Text(stringResource(R.string.exp_upload_percent, pct), style = MaterialTheme.typography.bodyMedium)
            else Text(
                stringResource(
                    when {
                        ui.uploadAttempt > 0 -> R.string.exp_upload_retrying
                        ui.uploadStage == PendingUploads.STAGE_UPLOAD -> R.string.exp_upload_stage_upload
                        ui.uploadStage == PendingUploads.STAGE_PREPARE -> R.string.exp_upload_stage_prepare
                        else -> R.string.exp_upload_stage_wait
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(stringResource(R.string.exp_upload_queued), style = MaterialTheme.typography.bodySmall)
        } else if (ui.uploadFailed) {
            Text(stringResource(R.string.exp_upload_failed), color = MaterialTheme.colorScheme.error)
            ui.uploadError?.let {
                Text(stringResource(R.string.exp_upload_reason, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }

        Button(onClick = submitAfterNotificationAsk, enabled = ui.canSubmit, modifier = Modifier.fillMaxWidth()) {
            if (ui.saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Text(stringResource(if (ui.isEdit) R.string.exp_save_changes else R.string.exp_submit))
        }
        if (ui.isEdit) {
            TextButton(onClick = { confirmDelete = true }, enabled = !ui.saving, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.exp_delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (showDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = ui.visitDateMillis,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= System.currentTimeMillis()
            },
        )
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(onClick = { state.selectedDateMillis?.let(vm::setDate); showDate = false }) { Text(stringResource(R.string.btn_ok)) }
            },
            dismissButton = { TextButton(onClick = { showDate = false }) { Text(stringResource(R.string.btn_cancel)) } },
        ) { DatePicker(state = state) }
    }

    if (confirmDelete) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.exp_delete)) },
            text = { Text(stringResource(R.string.exp_delete_confirm)) },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete() }) { Text(stringResource(R.string.btn_ok)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}

/** Batch 4: tells the person the fields came from a saved draft and lets them start over. Shows nothing otherwise. */
@Composable
internal fun DraftNotice(restored: Boolean, onDiscard: () -> Unit) {
    if (!restored) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.draft_restored), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
        TextButton(onClick = onDiscard) { Text(stringResource(R.string.draft_discard)) }
    }
}

@Composable
internal fun PhotoThumb(model: Any, onRemove: () -> Unit) {
    Box {
        AsyncImage(model = model, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(96.dp))
        val removeLabel = stringResource(R.string.exp_photo_remove)
        androidx.compose.material3.Icon(
            Icons.Filled.Close, contentDescription = null, tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.align(Alignment.TopEnd).minimumInteractiveComponentSize()
                .semantics { contentDescription = removeLabel }
                .clickable(role = Role.Button, onClick = onRemove).padding(6.dp).size(24.dp),
        )
    }
}

@Composable
private fun VideoItem(url: String, poster: String?, removeLabel: String, onRemove: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        InlineVideo(
            url, stringResource(R.string.video_play), stringResource(R.string.video_error),
            posterUrl = poster,
        )
        TextButton(onClick = onRemove) { Text(removeLabel) }
    }
}
