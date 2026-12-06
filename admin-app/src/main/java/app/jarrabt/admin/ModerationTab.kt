package app.jarrabt.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.core.designsystem.InlineVideo
import app.jarrabt.data.Experience
import coil3.compose.AsyncImage
import java.text.DateFormat
import java.util.Date

@Composable
fun ModerationTab(snackbar: SnackbarHostState, vm: ModerationViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    ActionErrorSnackbar(ui.error, snackbar)
    var rejecting by remember { mutableStateOf<Experience?>(null) }
    var hiding by remember { mutableStateOf<Experience?>(null) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when (ui.filter) {
                        ModerationFilter.PENDING -> stringResource(R.string.mod_title, countLabel(ui.items.size, ui.endReached))
                        ModerationFilter.PUBLISHED -> stringResource(R.string.mod_title_published, countLabel(ui.items.size, ui.endReached))
                        ModerationFilter.REJECTED -> stringResource(R.string.mod_title_rejected, countLabel(ui.items.size, ui.endReached))
                        ModerationFilter.HIDDEN -> stringResource(R.string.mod_title_hidden, countLabel(ui.items.size, ui.endReached))
                    },
                    style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary,
                )
                OutlinedButton(onClick = vm::load, enabled = !ui.loading) { Text(stringResource(R.string.mod_refresh)) }
            }
            LazyRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ModerationFilter.entries) { f ->
                    FilterChip(
                        selected = ui.filter == f, onClick = { vm.select(f) },
                        label = {
                            Text(stringResource(when (f) {
                                ModerationFilter.PENDING -> R.string.mod_filter_pending
                                ModerationFilter.PUBLISHED -> R.string.mod_filter_published
                                ModerationFilter.REJECTED -> R.string.mod_filter_rejected
                                ModerationFilter.HIDDEN -> R.string.mod_filter_hidden
                            }))
                        },
                    )
                }
            }
            // A failed decision is shown as a Snackbar (visible wherever the list is scrolled, A-04); a load failure stays inline.
            ui.error?.takeIf { it == R.string.err_load }?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
        }
        items(ui.items, key = { it.id }) { e ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(e.placeName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${e.userName} · ${"★".repeat(e.rating)}${"☆".repeat(5 - e.rating)}" +
                            if (e.visitDateMillis > 0) " · ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(e.visitDateMillis))}" else "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (e.text.isNotBlank()) Text(e.text)
                    if (e.rejectReason.isNotBlank() && ui.filter != ModerationFilter.PENDING && ui.filter != ModerationFilter.PUBLISHED)
                        Text(stringResource(R.string.mod_reason_shown, e.rejectReason), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    if (e.photos.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(e.photos) { url ->
                                AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.width(120.dp).height(120.dp))
                            }
                        }
                    }
                    e.videos.forEachIndexed { i, url ->
                        val poster = e.videoThumbs.getOrNull(i)
                        InlineVideo(
                            url, stringResource(R.string.video_play), stringResource(R.string.video_error),
                            posterUrl = poster,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val busy = ui.busyId == e.id
                        if (vm.isOwn(e)) {
                            Text(stringResource(R.string.mod_own_experience), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            when (ui.filter) {
                                ModerationFilter.PENDING -> {
                                    Button(onClick = { vm.approve(e) }, enabled = ui.busyId == null) { Text(stringResource(R.string.mod_approve)) }
                                    OutlinedButton(onClick = { rejecting = e }, enabled = ui.busyId == null) { Text(stringResource(R.string.mod_reject)) }
                                }
                                ModerationFilter.PUBLISHED ->
                                    OutlinedButton(onClick = { hiding = e }, enabled = ui.busyId == null) { Text(stringResource(R.string.mod_hide)) }
                                ModerationFilter.HIDDEN, ModerationFilter.REJECTED ->
                                    Button(onClick = { vm.republish(e) }, enabled = ui.busyId == null) { Text(stringResource(R.string.mod_republish)) }
                            }
                        }
                        if (busy) CircularProgressIndicator(Modifier.height(20.dp).width(20.dp), strokeWidth = 2.dp)
                    }
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    ui.loading -> CircularProgressIndicator()
                    ui.error != null && ui.items.isEmpty() ->
                        Button(onClick = vm::load) { Text(stringResource(R.string.mod_refresh)) }
                    ui.error != null && !ui.endReached ->
                        OutlinedButton(onClick = vm::loadMore) { Text(stringResource(R.string.btn_load_more)) }
                    ui.items.isEmpty() -> Text(stringResource(if (ui.filter == ModerationFilter.PENDING) R.string.mod_empty else R.string.mod_empty_other))
                    ui.loadingMore -> CircularProgressIndicator()
                    !ui.endReached -> OutlinedButton(onClick = vm::loadMore) { Text(stringResource(R.string.btn_load_more)) }
                }
            }
        }
    }

    hiding?.let { target ->
        var reason by remember(target.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { hiding = null },
            title = { Text(stringResource(R.string.mod_hide_title)) },
            text = {
                OutlinedTextField(
                    value = reason, onValueChange = { reason = it.take(300) }, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.mod_reason)) },
                )
            },
            confirmButton = {
                TextButton(enabled = reason.isNotBlank(), onClick = { vm.hide(target, reason); hiding = null }) {
                    Text(stringResource(R.string.mod_hide))
                }
            },
            dismissButton = { TextButton(onClick = { hiding = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }

    rejecting?.let { target ->
        var reason by remember(target.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { rejecting = null },
            title = { Text(stringResource(R.string.mod_reject_title)) },
            text = {
                OutlinedTextField(
                    value = reason, onValueChange = { reason = it.take(300) }, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.mod_reason)) },
                )
            },
            confirmButton = {
                TextButton(enabled = reason.isNotBlank(), onClick = { vm.reject(target, reason); rejecting = null }) {
                    Text(stringResource(R.string.mod_reject))
                }
            },
            dismissButton = { TextButton(onClick = { rejecting = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}

/** «30+» while more pages exist, so a capped list never reads as the full count. */
internal fun countLabel(shown: Int, endReached: Boolean): String = if (endReached) shown.toString() else "$shown+"
